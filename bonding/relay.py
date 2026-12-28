#!/usr/bin/env python3
"""IranPro Bond v1: authenticated two-lane ordered TCP byte-stream relay."""
import argparse, asyncio, contextlib, hmac, ipaddress, os, re, socket, ssl, struct
from dataclasses import dataclass, field

CHUNK=16384
WINDOW=2*1024*1024
HEADER=struct.Struct("!QI")
MAX_FLOWS=16
IDLE=120
PORTS={80,443}
MAGIC=b"IPB1"

async def exact(reader,n,timeout=IDLE):
    return await asyncio.wait_for(reader.readexactly(n),timeout)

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
    def __init__(self,writer):
        self.writer=writer; self.next=0; self.pending={}; self.bytes=0; self.ends=0; self.end=None; self.lock=asyncio.Lock()
    async def accept(self,seq,data):
        async with self.lock:
            if not data:
                if self.end is not None and self.end!=seq: raise ValueError("end mismatch")
                self.end=seq; self.ends+=1
                if seq<self.next or seq-self.next>WINDOW: raise ValueError("invalid end")
            else:
                if seq<self.next or seq-self.next>WINDOW or seq in self.pending or self.bytes+len(data)>WINDOW: raise ValueError("window")
                if self.end is not None and seq+len(data)>self.end: raise ValueError("data after end")
                self.pending[seq]=data; self.bytes+=len(data)
                while self.next in self.pending:
                    buf=self.pending.pop(self.next); self.bytes-=len(buf); self.next+=len(buf)
                    self.writer.write(buf)
                    await asyncio.wait_for(self.writer.drain(),IDLE)
            if self.ends==2:
                if self.next!=self.end or self.pending: raise ValueError("missing bytes")
                if self.writer.can_write_eof(): self.writer.write_eof(); await self.writer.drain()

async def relay(lanes,dest):
    dr,dw=dest
    queues=[asyncio.Queue(maxsize=12) for _ in lanes]
    reorder=Reorder(dw)
    async def source():
        seq=0; index=0
        while True:
            data=await asyncio.wait_for(dr.read(CHUNK),IDLE)
            if not data:
                for queue in queues: await queue.put((seq,b""))
                return
            await queues[index%2].put((seq,data));index+=1;seq+=len(data)
    async def send(writer,queue):
        while True:
            seq,data=await queue.get()
            writer.write(HEADER.pack(seq,len(data))+data)
            await asyncio.wait_for(writer.drain(),IDLE)
            if not data:return
    async def recv(reader):
        while True:
            seq,n=HEADER.unpack(await exact(reader,HEADER.size))
            if n>CHUNK:raise ValueError("frame length")
            data=await exact(reader,n) if n else b""
            await reorder.accept(seq,data)
            if not n:return
    tasks=[asyncio.create_task(source())]
    for i,(r,w) in enumerate(lanes): tasks.extend([asyncio.create_task(send(w,queues[i])),asyncio.create_task(recv(r))])
    try: await asyncio.gather(*tasks)
    finally:
        for t in tasks:t.cancel()
        await asyncio.gather(*tasks,return_exceptions=True)
        await close(dw)

@dataclass
class Flow:
    host:str
    port:int
    lanes:dict=field(default_factory=dict)
    ready:asyncio.Event=field(default_factory=asyncio.Event)
    done:asyncio.Event=field(default_factory=asyncio.Event)

class Server:
    def __init__(self,token,blocked=(),dial=None,max_flows=MAX_FLOWS):
        self.token=token;self.blocked=set(blocked);self.flows={};self.dial=dial or (lambda h,p:public_dial(h,p,self.blocked));self.max_flows=max_flows;self.clients=0
    async def handle(self,r,w):
        flow=None; sid=None; owner=False; joined=False
        if self.clients>=self.max_flows*2+8:
            await close(w);return
        self.clients+=1
        try:
            if await exact(r,4,8)!=MAGIC:return
            if not hmac.compare_digest(await exact(r,32,8),self.token):return
            sid=await exact(r,16,8)
            lane=(await exact(r,1,8))[0]
            n=(await exact(r,1,8))[0]
            if lane not in (0,1) or not n:return
            host=(await exact(r,n,8)).decode("ascii");port=struct.unpack("!H",await exact(r,2,8))[0]
            if port not in PORTS or not re.fullmatch(r"[A-Za-z0-9.:-]{1,253}",host):return
            flow=self.flows.get(sid)
            if flow is None:
                if len(self.flows)>=self.max_flows:return
                flow=Flow(host,port);self.flows[sid]=flow;owner=True
            if flow.host!=host or flow.port!=port or lane in flow.lanes:return
            flow.lanes[lane]=(r,w);joined=True
            if len(flow.lanes)==2:flow.ready.set()
            if owner:
                try:
                    await asyncio.wait_for(flow.ready.wait(),12)
                    dest=await self.dial(host,port)
                    try:
                        for _,writer in flow.lanes.values():writer.write(b"\x00")
                        await asyncio.gather(*(writer.drain() for _,writer in flow.lanes.values()))
                        await relay(list(flow.lanes.values()),dest)
                    finally: await close(dest[1])
                finally:flow.done.set()
            else: await flow.done.wait()
        except (OSError,ValueError,UnicodeError,asyncio.TimeoutError,asyncio.IncompleteReadError):
            pass
        finally:
            if owner and flow:
                flow.done.set()
                if self.flows.get(sid) is flow:self.flows.pop(sid,None)
                for _,writer in flow.lanes.values():writer.close()
            self.clients-=1
            await close(w)

async def main():
    p=argparse.ArgumentParser()
    p.add_argument("--listen",default="0.0.0.0");p.add_argument("--port",type=int,default=8443)
    p.add_argument("--cert",required=True);p.add_argument("--key",required=True);p.add_argument("--token-file",required=True)
    p.add_argument("--blocked",action="append",default=[]);p.add_argument("--max-flows",type=int,default=16)
    a=p.parse_args()
    token=bytes.fromhex(open(a.token_file).read().strip())
    if len(token)!=32 or not 1<=a.max_flows<=32:raise SystemExit("invalid token or flow limit")
    ctx=ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER);ctx.minimum_version=ssl.TLSVersion.TLSv1_2;ctx.load_cert_chain(a.cert,a.key)
    server=Server(token,a.blocked,max_flows=a.max_flows)
    listener=await asyncio.start_server(server.handle,a.listen,a.port,ssl=ctx,ssl_handshake_timeout=8,limit=65536,backlog=64)
    print("IranPro Bond relay ready",flush=True)
    async with listener:await listener.serve_forever()
if __name__=="__main__":asyncio.run(main())
