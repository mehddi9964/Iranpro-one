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
  self.tmp=tempfile.TemporaryDirectory();self.key=Fernet.generate_key();self.store=Store(self.tmp.name+'/test.db',self.key)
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
  uid=str(uuid.uuid4());sub=uuid.UUID(uid).hex[:20];email='client-'+sub[:8]
  s=Session(Reply({},404),Reply({'success':True}),Reply({'success':True,'obj':[{'id':1,'protocol':'vless'}]}),Reply({},404),Reply({'success':True}))
  out=Adapter(self.store.panel(self.elite),s).create('client',5,30,1,uid)
  self.assertEqual(out['client_id'],uid);self.assertIn(sub,out['subscription'])
  self.assertEqual(json.loads(s.calls[-1][1]['json']['settings'])['clients'][0]['totalGB'],5*1024**3)
  s=Session(Reply({'uuid':uid}),Reply({'uuid':uid}))
  self.assertEqual(Adapter(self.store.panel(self.eco),s).create('customer',5,30,None,uid)['subscription'],'https://sub.example/'+uid)
  with self.assertRaises(Indeterminate):Adapter(self.store.panel(self.eco),Session(Reply({}),Reply({'uuid':'wrong'}))).create('customer',5,30,None,uid)
 def test_modern_through_token(self):
  from connections import GIB
  panel=dict(self.store.panel(self.elite),credential=json.dumps({'token':'test-api'}));uid=str(uuid.uuid4());sub=uuid.UUID(uid).hex[:20];email='client-'+sub[:8]
  record={'email':email,'totalGB':5*GIB,'expiryTime':1900000000000,'subId':sub,'id':uid}
  s=Session(Reply({'success':True,'obj':[{'id':1,'protocol':'vless'}]}),Reply({'success':True,'obj':[]}),Reply({'success':True}),Reply({'success':True,'obj':record}))
  a=Adapter(panel,s);out=a.create('client',5,30,1,uid)
  self.assertEqual(s.headers['Authorization'],'Bearer test-api')
  self.assertTrue(s.calls[2][0][1].endswith('/panel/api/clients/add'))
  self.assertEqual(s.calls[2][1]['json']['inboundIds'],[1])
  self.assertEqual(out['remote_ref'],email)
  traffic={'email':email,'up':GIB,'down':2*GIB,'total':5*GIB,'expiryTime':1900000000000,'enable':True}
  s=Session(Reply({'success':True,'obj':[]}),Reply({'success':True,'obj':record}),Reply({'success':True,'obj':traffic}))
  self.assertEqual(Adapter(panel,s).usage(email)['remaining_gb'],2)
  after=dict(record,totalGB=8*GIB,expiryTime=1900000000000+10*86400000)
  s=Session(Reply({'success':True,'obj':[]}),Reply({'success':True,'obj':record}),Reply({'success':True}),Reply({'success':True,'obj':after}))
  Adapter(panel,s).adjust(email,3,10)
  self.assertEqual(s.calls[2][1]['json'],{'totalGB':8*GIB,'expiryTime':after['expiryTime']})
  s=Session(Reply({'success':True,'obj':[]}),Reply({'success':True,'obj':record}),Reply({'success':True}),Reply({},404))
  Adapter(panel,s).delete_user(email)
  self.assertTrue(s.calls[2][0][1].endswith('/panel/api/clients/del/'+email))
  s=Session(Reply({'success':True,'obj':[]}),Reply({'success':True,'obj':record}),Reply({'success':True,'obj':{'nodePending':True}}))
  with self.assertRaises(Indeterminate):Adapter(panel,s).adjust(email,1,0)
 def test_modern_csrf_and_eco_lifecycle(self):
  s=Session(Reply({'success':True,'obj':'before'}),Reply({'success':True}),Reply({'success':True,'obj':'after'}),Reply({'success':True,'obj':[{'id':1,'protocol':'vless'}]}),Reply({'success':True,'obj':[]}))
  a=Adapter(self.store.panel(self.elite),s);self.assertEqual(a.test()['api'],'3.x')
  self.assertEqual(s.headers['X-CSRF-Token'],'after');self.assertIn('json',s.calls[1][1])
  uid=str(uuid.uuid4());record={'uuid':uid,'name':'test','usage_limit_GB':10,'current_usage_GB':3,'package_days':30,'start_date':None,'enable':True}
  s=Session(Reply(record));self.assertEqual(Adapter(self.store.panel(self.eco),s).usage(uid)['remaining_gb'],7)
  s=Session(Reply(record),Reply({},204),Reply(dict(record,usage_limit_GB=15,package_days=40)))
  Adapter(self.store.panel(self.eco),s).adjust(uid,5,10)
  self.assertEqual(s.calls[1][0][0],'PATCH');self.assertEqual(s.calls[1][1]['json'],{'usage_limit_GB':15.0,'package_days':40})
  self.assertEqual(s.headers['Hiddify-API-Key'],'secret-eco')
  s=Session(Reply(record),Reply({},204),Reply({},404));Adapter(self.store.panel(self.eco),s).delete_user(uid)
  self.assertEqual(s.calls[1][0][0],'DELETE')
 def test_legacy_update_delete(self):
  from connections import GIB
  record={'email':'legacy','id':str(uuid.uuid4()),'totalGB':5*GIB,'expiryTime':1900000000000,'subId':'abc','enable':True}
  inb=lambda c:{'id':1,'protocol':'vless','settings':json.dumps({'clients':c})}
  success=lambda v:Reply({'success':True,'obj':v})
  base=[Reply({},404),Reply({'success':True}),Reply({},404)]
  s=Session(*base,success([inb([record])]),success(None),success([inb([dict(record,totalGB=7*GIB)])]))
  Adapter(self.store.panel(self.elite),s).adjust('legacy',2,0,1)
  self.assertTrue(s.calls[4][0][1].endswith('/updateClient/'+record['id']))
  self.assertEqual(json.loads(s.calls[4][1]['json']['settings'])['clients'][0]['subId'],'abc')
  s=Session(*base,success([inb([record])]),success(None),success([inb([])]))
  Adapter(self.store.panel(self.elite),s).delete_user('legacy',1)
 def test_remote_idempotence(self):
  class Fake:
   def __init__(self,p):pass
   def adjust(self,*a):pass
  op=str(uuid.uuid4());ref=str(uuid.uuid4())
  self.assertEqual(self.store.manage(self.eco,ref,None,'adjust',2,10,op,'test',Fake)[0],'done')
  with self.assertRaises(ValueError):self.store.manage(self.eco,ref,None,'adjust',2,10,op,'test',Fake)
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
 def test_separate_panel_settings(self):
  app=create_app(self.store,generate_password_hash('safe-test-password'),'test-secret')
  app.testing=True;c=app.test_client()
  with c.session_transaction() as s:s.update(admin=True,csrf='test-csrf')
  elite=c.get('/?page=panels-elite');eco=c.get('/?page=panels-eco')
  self.assertEqual(elite.status_code,200);self.assertEqual(eco.status_code,200)
  self.assertIn(b'name="elite_token"',elite.data);self.assertNotIn(b'name="api_key"',elite.data)
  self.assertIn(b'name="api_key"',eco.data);self.assertNotIn(b'name="elite_token"',eco.data)
  self.assertIn(b'Elite panel',elite.data);self.assertNotIn(b'Eco panel',elite.data)
  self.assertIn(b'Eco panel',eco.data);self.assertNotIn(b'Elite panel',eco.data)
  self.assertEqual(c.get('/?page=panels-eco&edit='+str(self.elite)).status_code,404)
  self.assertIn('panels-elite',c.get('/?page=panels&edit='+str(self.elite)).location)
  form={'csrf':'test-csrf','op':'panel.save','page':'panels-eco','id':self.eco,'tier':'Eco','name':'Eco updated'}
  self.assertEqual(c.post('/action',data=form).status_code,302)
  self.assertEqual(self.store.panel(self.eco)['name'],'Eco updated')
  self.assertEqual(self.store.panel(self.eco)['credential'],'secret-eco')
  c.post('/action',data=dict(form,id=self.elite,name='wrong service'))
  self.assertEqual(self.store.panel(self.elite)['name'],'Elite panel')
  c.post('/action',data={'csrf':'test-csrf','op':'panel.delete','page':'panels-eco','id':self.elite})
  self.assertEqual(self.store.panel(self.elite)['tier'],'Elite')
  c.post('/action',data=dict(form,id='',tier='Elite',name='wrong tier',url='https://panel.example/admin',template='https://sub.example/{uuid}',api_key='test'))
  self.assertEqual(len(self.store.list('panels')),2)
 def test_app_sales_lifecycle(self):
  import io
  plan=self.store.add_plan('Eco live','Eco',125000,25,30,self.eco)
  app=create_app(self.store,generate_password_hash('safe-test-password'),'test-secret');app.testing=True;c=app.test_client()
  catalog=c.get('/api/v1/plans').get_json()['plans'];self.assertEqual(catalog,[{'id':plan,'name':'Eco live','tier':'Eco','price':125000,'gb':25.0,'days':30}])
  self.assertNotIn('panel_id',catalog[0])
  oid,token=str(uuid.uuid4()),str(uuid.uuid4())
  def send(price=125000):
   return c.post('/api/v1/orders',data={'id':oid,'token':token,'plan_id':str(plan),'price':str(price),'receipt':(io.BytesIO(b'%PDF-test'),'receipt.pdf')})
  self.assertEqual(send(1).status_code,400);self.assertEqual(send().status_code,201);self.assertEqual(send().status_code,201)
  self.assertEqual(len(self.store.order_list()),1);self.assertEqual(len(self.store.list('receipts')),1)
  self.assertEqual(c.get('/api/v1/orders/'+oid).status_code,404)
  self.assertEqual(c.get('/api/v1/orders/'+oid,headers={'Authorization':'Bearer '+str(uuid.uuid4())}).status_code,404)
  headers={'Authorization':'Bearer '+token};self.assertEqual(c.get('/api/v1/orders/'+oid,headers=headers).get_json()['status'],'pending')
  with self.assertRaises(ValueError):self.store.receipt_status(self.store.order_list()[0]['receipt_id'],'approved','test')
  class Fake:
   def __init__(self,p):pass
   def create(self,*a):return {'subscription':'https://example.com/sub/test'}
  self.assertEqual(self.store.order_decide(oid,'approve',None,'test',Fake),'fulfilled')
  out=c.get('/api/v1/orders/'+oid,headers=headers).get_json();self.assertEqual(out['subscription'],'https://example.com/sub/test');self.assertEqual(out['order_code'],'Eco-1')
  with self.assertRaises(ValueError):self.store.order_decide(oid,'approve',None,'test',Fake)
  self.assertEqual(len(self.store.list('configs')),1)
  self.assertEqual(c.get('/?page=orders').status_code,302)
  with c.session_transaction() as s:s.update(admin=True,csrf='test')
  self.assertIn(b'Eco live',c.get('/?page=orders').data)
 def test_independent_order_codes(self):
  eco=self.store.add_plan('Eco order','Eco',1000,10,30,self.eco)
  elite=self.store.add_plan('Elite order','Elite',1000,10,30,self.elite)
  def make(plan):
   oid,token=str(uuid.uuid4()),str(uuid.uuid4())
   self.store.order_create(oid,token,plan,1000,'',b'%PDF-test','application/pdf')
   self.store.order_create(oid,token,plan,1000,'ignored',b'%PDF-test','application/pdf')
   return self.store.order_status(oid,token)['order_code']
  self.assertEqual([make(eco),make(elite),make(eco),make(elite)],['Eco-1','Elite-1','Eco-2','Elite-2'])
 def test_chunk_receipt_upload(self):
  import base64,hashlib
  plan=self.store.add_plan('Chunk plan','Eco',1000,10,30,self.eco)
  app=create_app(self.store,generate_password_hash('safe-test-password'),'test-secret');app.testing=True;c=app.test_client()
  oid,token=str(uuid.uuid4()),str(uuid.uuid4());raw=b'%PDF-'+b'x'*70000;chunks=[raw[:65536],raw[65536:]]
  def send(i,secret=token):
   return c.post('/api/v1/orders/upload',json=dict(id=oid,token=secret,index=i,count=2,data=base64.b64encode(chunks[i]).decode(),sha256=hashlib.sha256(raw).hexdigest(),plan_id=plan,price=1000,mime='application/pdf'))
  self.assertEqual(send(0).get_json()['status'],'receiving')
  self.assertEqual(send(0,str(uuid.uuid4())).status_code,400)
  self.assertEqual(send(0).status_code,200)
  self.assertEqual(send(1).get_json()['status'],'submitted')
  self.assertEqual(send(1).status_code,201)
  self.assertEqual(len(self.store.order_list()),1)
  self.assertEqual(self.store.receipt_file(self.store.order_list()[0]['receipt_id'])[0],raw)
 def test_upload_consistency_and_malformed_requests(self):
  import base64,hashlib
  from concurrent.futures import ThreadPoolExecutor
  plan=self.store.add_plan('A','Eco',1000,10,30,self.eco);other=self.store.add_plan('B','Eco',1000,20,30,self.eco)
  oid,token=str(uuid.uuid4()),str(uuid.uuid4());raw=b'%PDF-testing';parts=[raw[:6],raw[6:]];digest=hashlib.sha256(raw).hexdigest()
  app=create_app(self.store,generate_password_hash('safe-test-password'),'test-secret');app.testing=True;c=app.test_client()
  payload=dict(id=oid,token=token,index=0,count=2,data=base64.b64encode(parts[0]).decode(),sha256=digest,plan_id=plan,price=1000,mime='application/pdf')
  for bad in (dict(id=None),dict(token=[]),dict(count=True),dict(index=1.5),dict(plan_id=10**100),dict(mime=[])):
   self.assertEqual(c.post('/api/v1/orders/upload',json=dict(payload,**bad)).status_code,400,bad)
  self.assertEqual(c.post('/api/v1/orders/upload',json=payload).status_code,200)
  finish=dict(payload,index=1,data=base64.b64encode(parts[1]).decode())
  self.assertEqual(c.post('/api/v1/orders/upload',json=dict(finish,plan_id=other)).status_code,400)
  def send():
   with app.test_client() as client:return client.post('/api/v1/orders/upload',json=finish).status_code
  with ThreadPoolExecutor(max_workers=4) as pool:
   self.assertEqual(list(pool.map(lambda _:send(),range(4))),[201]*4)
  self.assertEqual(len(self.store.order_list()),1);self.assertEqual(len(self.store.list('receipts')),1)
  self.assertEqual(self.store.order_status(oid,token)['order_code'],'Eco-1')
  with self.store.db() as d:self.assertEqual(d.execute('SELECT count(*) FROM receipt_uploads').fetchone()[0],0)
 def test_restart_recovery_and_revocation(self):
  plan=self.store.add_plan('A','Eco',1000,10,30,self.eco)
  a,b=[str(uuid.uuid4()) for _ in range(2)];ta,tb=[str(uuid.uuid4()) for _ in range(2)]
  for oid,tok in ((a,ta),(b,tb)):self.store.order_create(oid,tok,plan,1000,'',b'%PDF-test','application/pdf')
  class Fake:
   def __init__(self,p):pass
   def create(self,*args):return {'subscription':'https://example.com/sub/test'}
   def delete_user(self,*args):pass
  self.assertEqual(self.store.order_decide(a,'approve',None,'test',Fake),'fulfilled')
  # A crash after remote creation but before the order record update.
  with self.store.db() as d:
   d.execute("UPDATE app_orders SET status='processing',config_id=NULL WHERE id IN (?,?)",(a,b))
  reopened=Store(self.store.path,self.key)
  self.assertEqual(reopened.order_status(a,ta)['status'],'fulfilled')
  self.assertEqual(reopened.order_status(b,tb)['status'],'uncertain')
  cfg=reopened.list('configs')[0]
  self.assertEqual(reopened.manage(self.eco,cfg['remote_ref'],None,'delete',0,0,str(uuid.uuid4()),'test',Fake)[0],'done')
  cancelled=reopened.order_status(a,ta);self.assertEqual(cancelled['status'],'revoked');self.assertNotIn('subscription',cancelled)
  with self.assertRaises(ValueError):reopened.link(cfg['id'])
 def test_telegram_receipt_buttons(self):
  from bot import Bot
  plan=self.store.add_plan('Eco live','Eco',1000,10,30,self.eco)
  oid,token=str(uuid.uuid4()),str(uuid.uuid4())
  self.store.order_create(oid,token,plan,1000,'customer',b'%PDF-test','application/pdf')
  b=Bot(self.store,'fake',{123});b.http=Mock();reply=Mock(status_code=200);reply.json.return_value={'ok':True,'result':{'message_id':17}};b.http.post.return_value=reply
  b.notify_orders();b.http.post.assert_called_once()
  args,kw=b.http.post.call_args;self.assertTrue(args[0].endswith('/sendDocument'));self.assertEqual(kw['files']['document'][1],b'%PDF-test')
  kb=json.loads(kw['data']['reply_markup'])['inline_keyboard'][0];self.assertEqual(kb[0]['callback_data'],'order:approve:'+oid);self.assertEqual(kb[1]['callback_data'],'order:reject:'+oid)
  self.assertEqual(self.store.pending_notifications(123),[])
  b.notify_orders();b.http.post.assert_called_once()
  b.api=Mock();b.send=Mock()
  q={'id':'callback','from':{'id':456},'message':{'chat':{'id':456,'type':'private'}},'data':'order:reject:'+oid}
  b.callback(q);b.api.assert_not_called();self.assertEqual(self.store.order_info(oid)['status'],'pending')
  q['from']['id']=123;q['message']['chat']['id']=123;b.callback(q)
  self.assertEqual(self.store.order_info(oid)['status'],'rejected')
  self.assertEqual(self.store.list('receipts')[0]['status'],'rejected')
  self.assertTrue(any(x.args[0]=='editMessageReplyMarkup' for x in b.api.call_args_list))
  b.callback(q);self.assertEqual(self.store.order_info(oid)['status'],'rejected')
 def test_telegram_elite_requires_inbound(self):
  from bot import Bot
  plan=self.store.add_plan('Elite live','Elite',1000,10,30,self.elite)
  oid=str(uuid.uuid4());self.store.order_create(oid,str(uuid.uuid4()),plan,1000,'customer',b'%PDF-test','application/pdf')
  b=Bot(self.store,'fake',{123});b.api=Mock();b.send=Mock();self.store.test=Mock(return_value={'inbounds':[{'id':5,'protocol':'vless','remark':'demo'}]})
  q={'id':'callback','from':{'id':123},'message':{'chat':{'id':123,'type':'private'}},'data':'order:approve:'+oid}
  b.callback(q);self.assertEqual(b.state[123],'order.inbound:'+oid);self.assertEqual(self.store.order_info(oid)['status'],'pending')
  b.decide_order=Mock();b.handle({'from':{'id':123},'chat':{'id':123,'type':'private'},'text':'5'})
  b.decide_order.assert_called_once_with(123,oid,'approve',5,'telegram:123')
 def test_bot_menu_and_web_decision_sync(self):
  from bot import Bot
  b=Bot(self.store,'fake',{123});b.api=Mock()
  b.handle({'chat':{'type':'private','id':123},'from':{'id':123},'text':'/start'})
  payload=b.api.call_args.kwargs
  self.assertIn('IranPro One',payload['text'])
  self.assertIn('🏠 داشبورد',payload['reply_markup']['keyboard'][0][0]['text'])
  b.handle({'chat':{'type':'private','id':123},'from':{'id':123},'text':'📦 پلن‌ها'})
  self.assertIn('پلن‌های فروش',b.api.call_args.kwargs['text'])
  b.state[123]='plan.add'
  b.handle({'chat':{'type':'private','id':123},'from':{'id':123},'text':'wrong'})
  self.assertEqual(b.state[123],'plan.add')
  b.handle({'chat':{'type':'private','id':123},'from':{'id':123},'text':'↩️ لغو'})
  self.assertNotIn(123,b.state)
  plan=self.store.add_plan('Eco live','Eco',1000,10,30,self.eco)
  oid=str(uuid.uuid4());self.store.order_create(oid,str(uuid.uuid4()),plan,1000,'customer',b'%PDF-test','application/pdf')
  self.store.mark_notification(oid,123,17)
  self.store.order_decide(oid,'reject',None,'web')
  self.assertEqual(len(self.store.terminal_notifications(123)),1)
  b.notify_orders()
  self.assertEqual(self.store.terminal_notifications(123),[])
  self.assertEqual(b.api.call_args.args[0],'editMessageReplyMarkup')
 def test_bot_notification_failure_isolated(self):
  from bot import Bot
  plan=self.store.add_plan('Eco live','Eco',1000,10,30,self.eco)
  for _ in range(2):self.store.order_create(str(uuid.uuid4()),str(uuid.uuid4()),plan,1000,'customer',b'%PDF-test','application/pdf')
  b=Bot(self.store,'fake',{123});b.send_order_receipt=Mock(side_effect=[RuntimeError('test'),None])
  b.notify_orders()
  self.assertEqual(b.send_order_receipt.call_count,2)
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


