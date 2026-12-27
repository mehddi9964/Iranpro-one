import os, tempfile, unittest, uuid, json, re
from unittest.mock import Mock
from cryptography.fernet import Fernet
from werkzeug.security import generate_password_hash
from app import create_app
from store import Store
from connections import Adapter, PanelError, Indeterminate

class Reply:
 def __init__(self,data,status=200): self.data=data;self.status_code=status
 def json(self):return self.data
class Session:
 def __init__(self,*responses):self.responses=iter(responses);self.headers={};self.calls=[]
 def request(self,*a,**k):self.calls.append((a,k));return next(self.responses)
class PanelTest(unittest.TestCase):
 def setUp(self):
  self.tmp=tempfile.TemporaryDirectory();self.store=Store(self.tmp.name+'/test.db',Fernet.generate_key())
  self.eco=self.store.add_panel('Eco panel','Eco','https://panel.example/admin','secret-eco','https://sub.example/{uuid}')
  self.elite=self.store.add_panel('Elite panel','Elite','https://panel.example/admin',json.dumps({'username':'fake','password':'secret-elite'}),'https://sub.example/sub/{sub_id}')
 def tearDown(self):self.tmp.cleanup()
 def test_bad_values_and_foreign_key(self):
  for vals in [('x','Eco',-1,10,30,self.eco),('x','Eco',1,0,30,self.eco),('x','Eco',1,10,-1,self.eco),('x','Eco',1,10,30,999),('x','Elite',1,10,30,self.eco)]:
   with self.assertRaises(ValueError):self.store.add_plan(*vals)
  p=self.store.add_plan('good','Eco',1000,10,30,self.eco)
  with self.assertRaises(ValueError):self.store.delete('panels',self.eco,'test')
  with self.assertRaises(ValueError):self.store.receipt_status(999,'approved','test')
  with self.assertRaises(ValueError):self.store.delete('plans',999,'test')
  self.store.delete('plans',p,'test')
 def test_secrets_and_receipts(self):
  with open(self.store.path,'rb') as f:raw=f.read()
  self.assertNotIn(b'secret-eco',raw);self.assertNotIn(b'secret-elite',raw)
  i=self.store.receipt('order',b'%PDF-test','application/pdf','test')
  self.assertEqual(self.store.receipt_file(i),(b'%PDF-test','application/pdf'))
  self.store.receipt_status(i,'approved','test')
  with self.assertRaises(ValueError):self.store.receipt_status(i,'rejected','test')
  with self.assertRaises(ValueError):self.store.receipt('invalid',b'not pdf','application/pdf','test')
  with self.assertRaises(ValueError):self.store.manual('bad','Eco','javascript:alert(1)','test')
 def test_api_false_success_and_creation(self):
  with self.assertRaises(PanelError):Adapter(self.store.panel(self.eco),Session(Reply({'unexpected':True}))).test()
  with self.assertRaises(PanelError):Adapter(self.store.panel(self.elite),Session(Reply({'unexpected':True}))).test()
  with self.assertRaises(PanelError):Adapter(self.store.panel(self.elite),Session(Reply({'success':True}),Reply({'success':True,'obj':{}}))).test()
  uid=str(uuid.uuid4());s=Session(Reply({'success':True}),Reply({'success':True,'obj':[{'id':1,'protocol':'vless'}]}),Reply({'success':True}))
  out=Adapter(self.store.panel(self.elite),s).create('client',5,30,1,uid)
  self.assertEqual(out['client_id'],uid);self.assertIn(uuid.UUID(uid).hex[:20],out['subscription'])
  self.assertEqual(json.loads(s.calls[-1][1]['json']['settings'])['clients'][0]['totalGB'],5*1024**3)
  s=Session(Reply({'uuid':uid}),Reply({'uuid':uid}))
  self.assertEqual(Adapter(self.store.panel(self.eco),s).create('customer',5,30,None,uid)['subscription'],'https://sub.example/'+uid)
  with self.assertRaises(Indeterminate):Adapter(self.store.panel(self.eco),Session(Reply({}),Reply({'uuid':'wrong'}))).create('customer',5,30,None,uid)
 def test_idempotence(self):
  class Uncertain:
   def __init__(self,p):pass
   def create(self,*a):raise Indeterminate('unknown')
  op=str(uuid.uuid4());i,status=self.store.create('customer',self.eco,10,30,None,op,'test',Uncertain)
  self.assertEqual(status,'uncertain')
  with self.assertRaises(ValueError):self.store.create('customer',self.eco,10,30,None,op,'test',Uncertain)
  self.assertEqual(len(self.store.list('configs')),1)
 def test_web_auth_and_templates(self):
  app=create_app(self.store,generate_password_hash('safe-test-password'),'test-secret')
  app.testing=True;c=app.test_client()
  self.assertEqual(c.get('/').status_code,302)
  self.assertEqual(c.post('/login',data={'password':'safe-test-password'}).status_code,403)
  self.assertEqual(c.get('/login').status_code,200)
  with c.session_transaction() as s:csrf=s['csrf']
  self.assertEqual(c.post('/login',data={'password':'safe-test-password','csrf':csrf}).status_code,302)
  for page in ('overview','panels','plans','configs','receipts','audit'):
   r=c.get('/?page='+page);self.assertEqual(r.status_code,200);self.assertNotIn(b'secret-eco',r.data);self.assertIn('Content-Security-Policy',r.headers)
  self.assertEqual(c.post('/action',data={'op':'receipt.approved','id':'999'}).status_code,403)
 def test_bot_rejects_non_admin(self):
  from bot import Bot
  b=Bot(self.store,'fake',{123});b.send=Mock()
  b.handle({'chat':{'type':'private','id':456},'from':{'id':456},'text':'/start'})
  b.send.assert_not_called()
  b.handle({'chat':{'type':'group','id':456},'from':{'id':123},'text':'/start'})
  b.send.assert_not_called()
  b.handle({'chat':{'type':'private','id':123},'from':{'id':123},'text':'/start'})
  b.send.assert_called_once()

if __name__=='__main__':unittest.main()
