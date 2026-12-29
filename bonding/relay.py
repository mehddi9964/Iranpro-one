#!/usr/bin/env python3
"""IranPro Bond v1: authenticated two-lane ordered TCP byte-stream relay."""
import argparse, asyncio, contextlib, hmac, ipaddress, os, re, socket, ssl, struct, logging, time
from dataclasses import dataclass, field

CHUNK=16384
WINDOW=2*1024*1024
HEADER=struct.Struct("!QI")
MAX_FLOWS=16
IDLE=120
PORTS={80,443}
MAGIC=b"IPB2"
MAGIC3=b"IPB3"
MAGIC4=b"IPB4"
FAST_CHUNK=32768
FAST_WINDOW=8*1024*1024
ACK=0xffffffff
FIN_ACK=0xfffffffe
MAX_PATHS=5
LOG=logging.getLogger("bond")
_LOG_TIMES={}
def log(reason):
    now=time.monotonic()
    if now-_LOG_TIMES.get(reason,-100)>10:
        _LOG_TIMES[reason]=now;LOG.warning("bond: %s",reason)

async def reject(writer,code,reason):
    log(reason)
    with contextlib.suppress(Exception):
        writer.write(bytes([code]));await writer.drain()

async def within(awaitable,timeout=IDLE):
    if hasattr(asyncio,"timeout"):
        async with asyncio.timeout(timeout):return await awaitable
    return await asyncio.wait_for(awaitable,timeout)

async def exact(reader,n,timeout=IDLE):
    return await within(reader.readexactly(n),timeout)

async def close(writer):
    writer.close()
    with contextlib.suppress(Exception):
        await asyncio.wait_for(writer.wait_closed(),2)

async def public_dial(host,port,blocked):
    if port not in PORTS or not host or len(host)>253:
        raise ValueError("destination")
    infos=await asyncio.wait_for(asyncio.get_running_loop().getaddrinfo(host,port,type=socket.SOCK_STREAM),5)
    allowed=[]
    for family,_,_,_,addr in infos:
        ip=ipaddress.ip_address(addr[0].split("%")[0])
        if not ip.is_global or ip.is_multicast or ip.is_reserved or str(ip) in blocked or (ip.version==6 and ip.ipv4_mapped and not ip.ipv4_mapped.is_global):
            raise ValueError("nonpublic destination")
        allowed.append((family,addr[0]))
    for family,address in allowed[:4]:
        try:
            return await asyncio.wait_for(asyncio.open_connection(address,port,family=family),5)
        except (OSError,asyncio.TimeoutError):
            pass
    raise OSError("destination unavailable")

class Reorder:
    def __init__(self,writer,count=2,window=WINDOW):
        self.count=count; self.window=window; self.writer=writer; self.next=0; self.pending={}; self.bytes=0; self.ends=0; self.end=None; self.lock=asyncio.Lock()
    async def accept(self,seq,data):
        async with self.lock:
            if not data:
                if self.end is not None and self.end!=seq: raise ValueError("end mismatch")
                self.end=seq; self.ends+=1
                if seq<self.next or seq-self.next>self.window: raise ValueError("invalid end")
            else:
                if seq<self.next or seq-self.next>self.window or seq in self.pending or self.bytes+len(data)>self.window: raise ValueError("window")
                if self.end is not None and seq+len(data)>self.end: raise ValueError("data after end")
                self.pending[seq]=data; self.bytes+=len(data)
                while self.next in self.pending:
                    buf=self.pending.pop(self.next); self.bytes-=len(buf); self.next+=len(buf)
                    self.writer.write(buf)
                    await within(self.writer.drain())
            if self.ends==self.count:
                if self.next!=self.end or self.pending: raise ValueError("missing bytes")
                if self.writer.can_write_eof(): self.writer.write_eof(); await self.writer.drain()

async def relay(lanes,dest,fast=False):
    dr,dw=dest
    queues=[asyncio.Queue(maxsize=12) for _ in lanes]
    frame_size=FAST_CHUNK if fast else CHUNK
    reorder=Reorder(dw,len(lanes),FAST_WINDOW if fast else WINDOW)
    ready=asyncio.Queue(maxsize=len(lanes))
    for i in range(len(lanes)):ready.put_nowait(i)
    pending={};progress=asyncio.Event();locks=[asyncio.Lock() for _ in lanes]
    async def source():
        seq=0; index=0
        while True:
            data=await within(dr.read(frame_size))
            if not data:
                for queue in queues: await queue.put((seq,b""))
                return
            while fast and pending and seq-min(pending)>=FAST_WINDOW//2:
                progress.clear();await progress.wait()
            index=await ready.get()
            if fast:pending[seq]=index
            await queues[index].put((seq,data));seq+=len(data)
    async def emit(writer,index,seq,n,data=b""):
        async with locks[index]:
            writer.write(HEADER.pack(seq,n)+data)
            await within(writer.drain())
    async def send(writer,queue,index):
        while True:
            seq,data=await queue.get()
            await emit(writer,index,seq,len(data),data)
            if not data:return
            ready.put_nowait(index)
    async def recv(reader,writer,index):
        remote_fin=False;own_fin_ack=False
        while True:
            seq,n=HEADER.unpack(await exact(reader,HEADER.size))
            if fast and n==ACK:
                if pending.get(seq)!=index:raise ValueError("invalid ack")
                pending.pop(seq);progress.set();continue
            if fast and n==FIN_ACK:
                if own_fin_ack:raise ValueError("duplicate fin ack")
                own_fin_ack=True
                if remote_fin:return
                continue
            if remote_fin or n>frame_size:raise ValueError("frame length or data after fin")
            data=await exact(reader,n) if n else b""
            await reorder.accept(seq,data)
            if fast:
                await emit(writer,index,seq,ACK if n else FIN_ACK)
                if not n:
                    remote_fin=True
                    if own_fin_ack:return
            elif not n:return
    tasks=[asyncio.create_task(source())]
    for i,(r,w) in enumerate(lanes): tasks.extend([asyncio.create_task(send(w,queues[i],i)),asyncio.create_task(recv(r,w,i))])
    try: await asyncio.gather(*tasks)
    finally:
        for t in tasks:t.cancel()
        await asyncio.gather(*tasks,return_exceptions=True)
        await close(dw)

@dataclass
class Flow:
    host:str
    port:int
    count:int=2
    fast:bool=False
    lanes:dict=field(default_factory=dict)
    ready:asyncio.Event=field(default_factory=asyncio.Event)
    done:asyncio.Event=field(default_factory=asyncio.Event)

class Server:
    def __init__(self,token,blocked=(),dial=None,max_flows=MAX_FLOWS):
        self.token=token;self.blocked=set(blocked);self.flows={};self.dial=dial or (lambda h,p:public_dial(h,p,self.blocked));self.max_flows=max_flows;self.clients=0;self.fast_flows=0
    async def handle(self,r,w):
        flow=None; sid=None; owner=False; joined=False
        if self.clients>=min(self.max_flows*MAX_PATHS+8,48):
            await reject(w,2,"capacity");await close(w);return
        self.clients+=1
        try:
            magic=await exact(r,4,8)
            if magic not in (MAGIC,MAGIC3,MAGIC4):await reject(w,5,"protocol");return
            if not hmac.compare_digest(await exact(r,32,8),self.token):await reject(w,1,"authentication");return
            sid=await exact(r,16,8)
            lane=(await exact(r,1,8))[0]
            count=(await exact(r,1,8))[0] if magic in (MAGIC3,MAGIC4) else 2
            n=(await exact(r,1,8))[0]
            if not 2<=count<=MAX_PATHS or lane>=count or not n:return
            host=(await exact(r,n,8)).decode("ascii");port=struct.unpack("!H",await exact(r,2,8))[0]
            if port not in PORTS or not re.fullmatch(r"[A-Za-z0-9.:-]{1,253}",host):return
            flow=self.flows.get(sid)
            if flow is None:
                if len(self.flows)>=self.max_flows:await reject(w,2,"capacity");return
                if magic==MAGIC4 and self.fast_flows>=4:await reject(w,2,"fast capacity");return
                flow=Flow(host,port,count,magic==MAGIC4);
                if flow.fast:self.fast_flows+=1
                self.flows[sid]=flow;owner=True
            if flow.host!=host or flow.port!=port or flow.count!=count or flow.fast!=(magic==MAGIC4) or lane in flow.lanes:return
            flow.lanes[lane]=(r,w);joined=True
            if len(flow.lanes)==flow.count:flow.ready.set()
            if owner:
                try:
                    try:await asyncio.wait_for(flow.ready.wait(),12)
                    except asyncio.TimeoutError:
                        await reject(w,3,"additional lane timeout");return
                    try:dest=await self.dial(host,port)
                    except (OSError,ValueError,asyncio.TimeoutError):
                        for _,writer in flow.lanes.values():await reject(writer,4,"destination unavailable")
                        return
                    try:
                        for _,writer in flow.lanes.values():writer.write(b"\x00")
                        await asyncio.gather(*(writer.drain() for _,writer in flow.lanes.values()))
                        await relay(list(flow.lanes.values()),dest,flow.fast)
                    finally: await close(dest[1])
                finally:flow.done.set()
            else: await flow.done.wait()
        except (OSError,ValueError,UnicodeError,asyncio.TimeoutError,asyncio.IncompleteReadError):
            log("stream closed or malformed")
        finally:
            if owner and flow:
                flow.done.set()
                if self.flows.get(sid) is flow:
                    self.flows.pop(sid,None)
                    if flow.fast:self.fast_flows-=1
                for _,writer in flow.lanes.values():writer.close()
            self.clients-=1
            await close(w)

async def main():
    p=argparse.ArgumentParser()
    p.add_argument("--listen",default="127.0.0.1");p.add_argument("--port",type=int,default=18443)
    p.add_argument("--cert");p.add_argument("--key");p.add_argument("--token-file",required=True)
    p.add_argument("--blocked",action="append",default=[]);p.add_argument("--max-flows",type=int,default=16)
    a=p.parse_args()
    token=bytes.fromhex(open(a.token_file).read().strip())
    if len(token)!=32 or not 1<=a.max_flows<=32:raise SystemExit("invalid token or flow limit")
    if a.listen not in ("127.0.0.1","::1"):raise SystemExit("origin must listen on loopback")
    if bool(a.cert)!=bool(a.key):raise SystemExit("cert and key pair required")
    ctx=None
    if a.cert:
        ctx=ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER);ctx.minimum_version=ssl.TLSVersion.TLSv1_2;ctx.load_cert_chain(a.cert,a.key)
    from ws_transport import serve_bond
    server=Server(token,a.blocked,max_flows=a.max_flows)
    listener=await serve_bond(server,a.listen,a.port,ctx)
    print("IranPro Bond relay 0.4 WSS origin ready (v2 + v3 + v4)",flush=True)
    async with listener:await listener.serve_forever()
if __name__=="__main__":asyncio.run(main())
