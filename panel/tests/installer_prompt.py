"""Run just the interactive config generator under a real pseudoterminal."""
import os,pty,tempfile,pathlib,subprocess,select,time,sys,termios,fcntl
source=pathlib.Path('install.sh').read_text().split("<<'PY'\n",1)[1].split('\nPY\n',1)[0]
with tempfile.TemporaryDirectory() as d:
 p=pathlib.Path(d)/'.env'
 master,slave=pty.openpty()
 def terminal():
  os.setsid();fcntl.ioctl(0,termios.TIOCSCTTY,0)
 proc=subprocess.Popen([sys.executable,'-c',source,str(p)],stdin=slave,stdout=slave,stderr=slave,preexec_fn=terminal)
 os.close(slave)
 try:
  prompts=[(b'Admin password',b'local-test-password-123\n'),(b'Telegram bot token',b'\n'),(b'Telegram admin numeric IDs',b'\n'),(b'Local web port',b'\n')]
  buf=b''
  for label,value in prompts:
   deadline=time.monotonic()+10
   while label not in buf:
    if time.monotonic()>deadline:raise RuntimeError('Prompt not reached: '+str(label))
    if select.select([master],[],[],.2)[0]:buf+=os.read(master,4096)
   buf=b'';os.write(master,value)
  assert proc.wait(timeout=10)==0
  assert p.exists() and p.stat().st_mode&0o777==0o600 and 'PORT="8081"' in p.read_text()
  assert 'local-test-password-123' not in p.read_text()
  print('PASS interactive installer prompt, password hash, file permissions')
 finally:
  os.close(master)
  if proc.poll() is None:proc.kill();proc.wait()
