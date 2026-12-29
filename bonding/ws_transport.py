"""Binary WebSocket stream adapter using the maintained websockets library."""
import asyncio, contextlib, http
from websockets.legacy.server import serve
from websockets.exceptions import ConnectionClosed

PATH="/iranpro-bonding/v2"
LIMIT=65536

class Reader:
    def __init__(self,ws):self.ws=ws;self.buf=bytearray()
    async def readexactly(self,n):
        while len(self.buf)<n:
            try: data=await self.ws.recv()
            except ConnectionClosed:raise asyncio.IncompleteReadError(bytes(self.buf),n) from None
            if not isinstance(data,bytes):raise ValueError("binary only")
            if len(data)+len(self.buf)>LIMIT*2:raise ValueError("ws buffer")
            self.buf.extend(data)
        out=bytes(self.buf[:n]);del self.buf[:n];return out
    async def read(self,n):
        if not self.buf:
            try: data=await self.ws.recv()
            except ConnectionClosed:return b""
            if not isinstance(data,bytes):raise ValueError("binary only")
            self.buf.extend(data)
        out=bytes(self.buf[:n]);del self.buf[:n];return out

class Writer:
    def __init__(self,ws):self.ws=ws;self.buf=bytearray();self.task=None
    def write(self,data):
        if len(self.buf)+len(data)>LIMIT:raise ValueError("ws buffer")
        self.buf.extend(data)
    async def drain(self):
        if self.buf:
            data=bytes(self.buf);self.buf.clear()
            try:await self.ws.send(data)
            except ConnectionClosed:raise OSError("websocket closed") from None
    def close(self):
        if self.task is None:self.task=asyncio.create_task(self.ws.close(code=1000))
    async def wait_closed(self):
        if self.task is not None:
            with contextlib.suppress(Exception):await self.task

async def serve_bond(server,host,port,ssl_context=None):
    async def check(path,headers):
        if path!=PATH:return http.HTTPStatus.NOT_FOUND,[("Content-Type","text/plain")],b"Not found\n"
        if headers.get("Upgrade","").lower()!="websocket":return http.HTTPStatus.UPGRADE_REQUIRED,[("Content-Type","text/plain"),("Upgrade","websocket")],b"WebSocket required\n"
        return None
    async def handler(ws,path=None):
        await server.handle(Reader(ws),Writer(ws))
    return await serve(handler,host,port,ssl=ssl_context,process_request=check,extra_headers={"X-IranPro-Bonding":"3","X-IranPro-Fast":"4"},max_size=LIMIT,max_queue=8,read_limit=LIMIT,write_limit=LIMIT,compression=None,ping_interval=20,ping_timeout=20,close_timeout=2)
