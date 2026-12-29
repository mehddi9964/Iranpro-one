"""Local cross-language fixture. No public connection is made."""
import asyncio, contextlib, os, pathlib, ssl, struct, sys, tempfile, subprocess, time, socket
from relay import Server, MAGIC, CHUNK, HEADER, ACK, FIN_ACK, public_dial, exact, close
from ws_transport import serve_bond, Reader, Writer, PATH
from websockets.legacy.client import connect
TOKEN=bytes.fromhex("01"*32)

async def echo(r,w):
    try:
        while True:
            data=await r.read(CHUNK)
            if not data:break
            w.write(data);await w.drain()
        if w.can_write_eof():w.write_eof();await w.drain()
    finally:await close(w)

async def tls_edge(backend_port,ctx):
    """TLS terminating reverse proxy fixture: HTTP upgrade then bidirectional byte pump."""
    async def handler(r,w):
        upstream=None
        try:
            head=await asyncio.wait_for(r.readuntil(b"\r\n\r\n"),8)
            assert head.startswith(b"GET "+PATH.encode()+b" HTTP/1.1\r\n")
            assert b"upgrade: websocket" in head.lower()
            rr,upstream=await asyncio.open_connection("127.0.0.1",backend_port)
            upstream.write(head);await upstream.drain()
            async def pump(src,dst):
                while True:
                    data=await src.read(65536)
                    if not data:return
                    dst.write(data);await dst.drain()
            tasks=[asyncio.create_task(pump(r,upstream)),asyncio.create_task(pump(rr,w))]
            try:await asyncio.wait(tasks,return_when=asyncio.FIRST_COMPLETED)
            finally:
                for t in tasks:t.cancel()
                await asyncio.gather(*tasks,return_exceptions=True)
        except (Exception,asyncio.CancelledError):pass
        finally:
            if upstream:await close(upstream)
            await close(w)
    return await asyncio.start_server(handler,"127.0.0.1",0,ssl=ctx,ssl_handshake_timeout=5)

async def fixture(directory):
    directory=pathlib.Path(directory)
    echo_listener=await asyncio.start_server(echo,"127.0.0.1",0)
    echo_port=echo_listener.sockets[0].getsockname()[1]
    ctx=ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER);ctx.load_cert_chain(directory/"cert.pem",directory/"key.pem")
    async def dial(h,p):
        assert h=="example.test" and p==443
        return await asyncio.open_connection("127.0.0.1",echo_port)
    relay=Server(TOKEN,dial=dial)
    origin=await serve_bond(relay,"127.0.0.1",0)
    listener=await tls_edge(origin.sockets[0].getsockname()[1],ctx)
    relay_port=listener.sockets[0].getsockname()[1]
    async def socks(r,w):
        others=None
        try:
            version,n=await exact(r,2,5);assert version==5 and n>0
            methods=await exact(r,n,5);assert 2 in methods
            w.write(b"\x05\x02");await w.drain()
            version,n=await exact(r,2,5);assert version==1
            user=await exact(r,n,5);assert user in (b"node-0",b"node-1")
            n=(await exact(r,1,5))[0];assert await exact(r,n,5)==b"fixture-secret"
            w.write(b"\x01\x00");await w.drain()
            assert await exact(r,4,5)==b"\x05\x01\x00\x03"
            n=(await exact(r,1,5))[0];host=await exact(r,n,5)
            port=struct.unpack("!H",await exact(r,2,5))[0]
            if host==b"relay.test" and port==relay_port: target=relay_port
            elif host==b"example.test" and port==443:target=echo_port
            else:raise ValueError("fixture destination")
            other,others=await asyncio.open_connection("127.0.0.1",target)
            w.write(b"\x05\x00\x00\x01"+bytes(6));await w.drain()
            async def pump(src,dst):
                while True:
                    data=await src.read(65536)
                    if not data:break
                    dst.write(data);await dst.drain()
                if dst.can_write_eof():dst.write_eof();await dst.drain()
            await asyncio.gather(pump(r,others),pump(other,w))
        except (Exception,asyncio.CancelledError):pass
        finally:
            if others:await close(others)
            await close(w)
    proxy=await asyncio.start_server(socks,"127.0.0.1",0)
    proxy_port=proxy.sockets[0].getsockname()[1]
    temp=directory/"ports.tmp";temp.write_text(f"{relay_port} {proxy_port}\n");temp.rename(directory/"ports")
    async with listener,proxy,echo_listener,origin:await asyncio.gather(listener.serve_forever(),proxy.serve_forever(),echo_listener.serve_forever())

async def test(directory,count=2,fast=False,binary=None,slow=False):
    directory=pathlib.Path(directory)
    async def dial(h,p):
        assert h=="example.test" and p==443
        return await asyncio.open_connection("127.0.0.1",echo_port)
    echo_listener=await asyncio.start_server(echo,"127.0.0.1",0);echo_port=echo_listener.sockets[0].getsockname()[1]
    ctx=ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER);ctx.load_cert_chain(directory/"cert.pem",directory/"key.pem")
    client=ssl.create_default_context(cafile=str(directory/"cert.pem"))
    process=None
    if binary:
        with socket.socket() as sock:
            sock.bind(("127.0.0.1",0));origin_port=sock.getsockname()[1]
        tokenfile=directory/"token";tokenfile.write_text(TOKEN.hex())
        process=await asyncio.create_subprocess_exec(binary,"--listen","127.0.0.1","--port",str(origin_port),"--token-file",str(tokenfile),"--fixture-destination-port",str(echo_port),stdout=asyncio.subprocess.PIPE,stderr=asyncio.subprocess.PIPE)
        assert b"ready" in await asyncio.wait_for(process.stdout.readline(),10)
        origin=None
    else:
        srv=Server(TOKEN,dial=dial);origin=await serve_bond(srv,"127.0.0.1",0);origin_port=origin.sockets[0].getsockname()[1]
    listener=await tls_edge(origin_port,ctx)
    port=listener.sockets[0].getsockname()[1]
    async def lane(i,sid,token=TOKEN):
        ws=await connect(f"wss://relay.test:{port}"+PATH,host="127.0.0.1",port=port,ssl=client,server_hostname="relay.test",compression=None)
        r,w=Reader(ws),Writer(ws)
        h=b"example.test";hello=(b"IPB4"+token+sid+bytes([i,count,len(h)])) if fast else MAGIC+token+sid+bytes([i,len(h)]) if count==2 else b"IPB3"+token+sid+bytes([i,count,len(h)]);w.write(hello+h+struct.pack("!H",443));await w.drain()
        return r,w
    sid=os.urandom(16);paths=await asyncio.gather(*(lane(i,sid) for i in range(count)))
    assert all(v==b"\x00" for v in await asyncio.gather(*(exact(path[0],1,5) for path in paths)))
    size=8*1024*1024 if fast else 1024*1024; frame_size=32768 if fast else CHUNK;data=os.urandom(size);chunks=[(i,data[i:i+frame_size]) for i in range(0,len(data),frame_size)]
    async def write(path,frames):
        _,w=path
        for offset,buf in frames:
            w.write(HEADER.pack(offset,len(buf))+buf);await w.drain()
        w.write(HEADER.pack(len(data),0));await w.drain()
    async def read(path,index):
        r,w=path;received={};count=0;remote_fin=False;own_fin_ack=False
        while True:
            seq,n=HEADER.unpack(await exact(r,12,10))
            if fast and n==ACK:continue
            if fast and n==FIN_ACK:
                own_fin_ack=True
                if remote_fin:return received,count
                continue
            if n==0:
                assert seq==len(data)
                if not fast:return received,count
                remote_fin=True;w.write(HEADER.pack(seq,FIN_ACK));await w.drain()
                if own_fin_ack:return received,count
                continue
            received[seq]=await exact(r,n,10);count+=n
            if fast:
                if slow and index==4:await asyncio.sleep(.002)
                w.write(HEADER.pack(seq,ACK));await w.drain()
    # Deliberately submit second lane first to exercise reassembly.
    tasks=[asyncio.create_task(write(path,chunks[i::count])) for i,path in enumerate(paths)]
    started=time.perf_counter();values=await asyncio.gather(*(read(path,i) for i,path in enumerate(paths)));await asyncio.gather(*tasks);elapsed=time.perf_counter()-started
    ordered={k:v for received,_ in values for k,v in received.items()};assert b"".join(ordered[k] for k in sorted(ordered))==data
    assert all(n>0 for _,n in values),values
    await asyncio.gather(*(close(path[1]) for path in paths))
    bad=await lane(0,os.urandom(16),b"\x99"*32);assert await exact(bad[0],1,5)==b"\x01";await close(bad[1])
    for h in ["127.0.0.1","169.254.169.254","::1","10.0.0.2","224.0.0.1"]:
        try:await public_dial(h,443,set());raise AssertionError(h)
        except ValueError:pass
    listener.close();echo_listener.close();await listener.wait_closed();await echo_listener.wait_closed()
    if origin:origin.close();await origin.wait_closed()
    if process:process.terminate();await asyncio.wait_for(process.wait(),5)
    print(f"BENCH implementation={'rust' if binary else 'python'} count={count} fast={fast} slow={slow} seconds={elapsed:.3f} echo_mbps={size*8/elapsed/1e6:.1f} per_lane={[n for _,n in values]}")
    print(f"PASS WSS reverse proxy {count}-path {size//(1024*1024)} MiB full-duplex ordered echo, all lanes used, auth denial, private/multicast destination rejection")
if __name__=="__main__":
    binary=sys.argv[1]
    with tempfile.TemporaryDirectory() as d:
        subprocess.run(["openssl","req","-x509","-newkey","rsa:2048","-nodes","-keyout",d+"/key.pem","-out",d+"/cert.pem","-days","1","-subj","/CN=relay.test","-addext","subjectAltName=DNS:relay.test"],check=True,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
        asyncio.run(test(d,2,binary=binary))
        asyncio.run(test(d,5,binary=binary))
        asyncio.run(test(d,5,True,binary=binary,slow=True))
        asyncio.run(test(d,5,True,slow=True))
