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
 client.terminate();client.wait();server.shutdown();server.server_close()
# Validate actual generated diagnostic routing for manual and automatic modes.
for p in root.glob('diagnostics-*.json'):
 subprocess.run([core,'check','-c',str(p)],check=True)
assert len(list(root.glob('diagnostics-*.json')))==3
# Use generated routes without TUN for deterministic local, authenticated two-node routing.
cfg=json.loads((root/'diagnostics-0.json').read_text())
cfg['inbounds']=[i for i in cfg['inbounds'] if i['type']=='socks']
cfg['route'].pop('auto_detect_interface',None)
cfg['route'].pop('default_domain_resolver',None)
cfg.pop('dns',None)
cfg['route']['rules']=cfg['route']['rules'][:3]
p=root/'diagnostic-runtime.json';p.write_text(json.dumps(cfg))
server=http.server.HTTPServer(('127.0.0.1',19839),Handler)
threading.Thread(target=server.serve_forever,daemon=True).start()
client=subprocess.Popen([core,'run','-c',str(p)])
peer=launch('peer',dict(type='shadowsocks',listen_port=19838,method='aes-256-gcm',password='test'),dict(type='direct'))
def diag(user,password):
 return subprocess.run(['curl','-s','--max-time','4','--noproxy','','--socks5-hostname','127.0.0.1:19841','--proxy-user',user+':'+password,'-o','/dev/null','-w','%{http_code}','http://127.0.0.1:19839/'],capture_output=True).stdout
try:
 time.sleep(1)
 assert client.poll() is None and peer.poll() is None
 assert diag('node-0','fixture-secret')==b'204'
 assert diag('node-1','fixture-secret')!=b'204','wrong server or direct fallback'
 assert diag('node-0','wrong')!=b'204','authentication bypass'
finally:
 client.terminate();client.wait();peer.terminate();peer.wait();server.shutdown()
print('PASS authenticated per-node routing, unavailable node and invalid password have no fallback')

# Exercise the exact output produced by the Android client with a MUX-aware local peer.
server.server_close()
server=http.server.HTTPServer(('127.0.0.1',19839),Handler)
threading.Thread(target=server.serve_forever,daemon=True).start()
client=launch('mux-client',dict(type='socks',listen_port=19837),json.loads((root/'mux-out.json').read_text()))
peer=launch('mux-peer',dict(type='shadowsocks',listen_port=19838,method='aes-256-gcm',password='test',multiplex=dict(enabled=True)),dict(type='direct'))
try:
 time.sleep(1)
 assert client.poll() is None and peer.poll() is None
 with __import__('concurrent.futures').futures.ThreadPoolExecutor(max_workers=4) as pool:
  assert all(x==b'204' for x in pool.map(lambda _:probe(),range(8)))
 print('PASS MUX eight concurrent requests with compatible local peer')
finally:
 client.terminate();client.wait();peer.terminate();peer.wait()
# A local TLS peer with a fixture-only trusted certificate; no insecure mode.
with tempfile.TemporaryDirectory() as d:
 cert=str(pathlib.Path(d)/'cert.pem');key=str(pathlib.Path(d)/'key.pem')
 subprocess.run(['openssl','req','-x509','-newkey','rsa:2048','-nodes','-days','1','-subj','/CN=localhost','-addext','subjectAltName=DNS:localhost','-keyout',key,'-out',cert],check=True,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
 out=json.loads((root/'fragment-out.json').read_text());out['tls']['certificate_path']=cert
 client=launch('fragment-client',dict(type='socks',listen_port=19837),out)
 peer=launch('fragment-peer',dict(type='trojan',listen_port=19838,users=[dict(password='test')],tls=dict(enabled=True,certificate_path=cert,key_path=key)),dict(type='direct'))
 try:
  time.sleep(1);assert client.poll() is None and peer.poll() is None
  assert probe()==b'204','TLS fragment failed'
  print('PASS Eco TLS record fragment with certificate verification')
 finally:
  client.terminate();client.wait();peer.terminate();peer.wait();server.shutdown();server.server_close()
