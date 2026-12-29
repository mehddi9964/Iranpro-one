"""Prove the actual production binary rejects unauthorised/private destinations."""
import asyncio, os, pathlib, socket, struct, sys, tempfile
from websockets.legacy.client import connect
async def main(binary):
    with tempfile.TemporaryDirectory() as d:
        token=b"\x01"*32
        path=pathlib.Path(d)/"token";path.write_text(token.hex())
        with socket.socket() as s:s.bind(("127.0.0.1",0));port=s.getsockname()[1]
        proc=await asyncio.create_subprocess_exec(binary,"--port",str(port),"--token-file",str(path),stdout=asyncio.subprocess.PIPE)
        try:
            assert b"ready" in await asyncio.wait_for(proc.stdout.readline(),8)
            async def lane(sid,i,host,t):
                w=await connect(f"ws://127.0.0.1:{port}/iranpro-bonding/v2",compression=None)
                await w.send(b"IPB2"+t+sid+bytes([i,len(host)])+host+struct.pack("!H",443))
                return w
            w=await lane(os.urandom(16),0,b"127.0.0.1",b"\x02"*32)
            assert await asyncio.wait_for(w.recv(),5)==b"\x01";await w.close()
            for h in [b"127.0.0.1",b"169.254.169.254",b"::1",b"10.0.0.2"]:
                sid=os.urandom(16)
                lanes=await asyncio.gather(*(lane(sid,i,h,token) for i in range(2)))
                assert all(x==b"\x04" for x in await asyncio.gather(*(asyncio.wait_for(w.recv(),5) for w in lanes)))
                await asyncio.gather(*(w.close() for w in lanes))
            print("PASS production binary authentication and private destination denial")
        finally:proc.terminate();await proc.wait()
if __name__=="__main__":asyncio.run(main(sys.argv[1]))
