import json,subprocess,tempfile,time,socket,threading,http.server,sys,pathlib
root=pathlib.Path("app/build/fixture")
core=sys.argv[1]
for p in sorted(root.glob('test-*.json')):
 subprocess.run([core,'check','-c',str(p)],check=True)
assert len(list(root.glob("test-*.json")))==5
assert len(list(root.glob("policy-*.json")))==2
for p in root.glob('policy-*.json'):
 subprocess.run([core,'check','-c',str(p)],check=True)
print('PASS two additional route policies')
assert len(list(root.glob("extended-*.json")))==3
for p in root.glob('extended-*.json'):
 subprocess.run([core,'check','-c',str(p)],check=True)
print('PASS Hysteria2, TUIC and Iran domain routing config validation')
class Handler(http.server.BaseHTTPRequestHandler):
 def do_GET(self):
  self.send_response(204);self.end_headers()
server=http.server.HTTPServer(('127.0.0.1',19839),Handler)
threading.Thread(target=server.serve_forever,daemon=True).start()
def launch(tag,inp,out):
 p=root/(tag+'.json')
 p.write_text(json.dumps(dict(inbounds=[dict(inp,listen='127.0.0.1')],outbounds=[out])))
 return subprocess.Popen([core,'run','-c',str(p)])
def probe():
 return subprocess.run(['curl','-s','--max-time','4','--noproxy','','--socks5-hostname','127.0.0.1:19837','-o','/dev/null','-w','%{http_code}','http://127.0.0.1:19839/'],capture_output=True).stdout
client=launch('client',dict(type='socks',listen_port=19837),json.loads((root/'out.json').read_text()))
try:
 for i in range(2):
  peer=launch('peer',dict(type='shadowsocks',listen_port=19838,method='aes-256-gcm',password='test'),dict(type='direct'))
  try:
   time.sleep(1); assert client.poll() is None and peer.poll() is None
   assert probe()==b'204','proxy failed'
  finally:
   peer.terminate();peer.wait()
  assert probe()!=b'204','unexpected bypass'
 print('PASS 5 configs, Shadowsocks 204, disconnect, reconnect, no direct fallback in fixture')
finally:
 client.terminate();client.wait();server.shutdown()
