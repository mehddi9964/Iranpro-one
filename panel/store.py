import os, sqlite3, uuid, datetime, hashlib, secrets
from contextlib import contextmanager
from cryptography.fernet import Fernet
from connections import https_url, template_url, limits, adjustment, Adapter, Indeterminate, PanelError, email_for

class Store:
    def __init__(self,path,key):
        self.path=path;self.crypto=Fernet(key)
        with self.db() as d:
            d.executescript("""
            CREATE TABLE IF NOT EXISTS panels(id INTEGER PRIMARY KEY,name TEXT NOT NULL,tier TEXT NOT NULL CHECK(tier IN('Eco','Elite')),url BLOB NOT NULL,credential BLOB NOT NULL,sub_template BLOB NOT NULL);
            CREATE TABLE IF NOT EXISTS plans(id INTEGER PRIMARY KEY,name TEXT NOT NULL,tier TEXT NOT NULL,price INTEGER NOT NULL CHECK(price>=0),gb REAL NOT NULL CHECK(gb>0),days INTEGER NOT NULL CHECK(days>0),panel_id INTEGER NOT NULL REFERENCES panels(id) ON DELETE RESTRICT);
            CREATE TABLE IF NOT EXISTS receipts(id INTEGER PRIMARY KEY,reference TEXT NOT NULL,status TEXT NOT NULL DEFAULT 'pending' CHECK(status IN('pending','approved','rejected')),file BLOB,mime TEXT,created TEXT DEFAULT CURRENT_TIMESTAMP);
            CREATE TABLE IF NOT EXISTS configs(id INTEGER PRIMARY KEY,name TEXT NOT NULL,tier TEXT NOT NULL,panel_id INTEGER REFERENCES panels(id) ON DELETE RESTRICT,gb REAL,days INTEGER,client_id TEXT,link BLOB,status TEXT NOT NULL,op_id TEXT UNIQUE,created TEXT DEFAULT CURRENT_TIMESTAMP);
            CREATE TABLE IF NOT EXISTS audit(id INTEGER PRIMARY KEY,actor TEXT NOT NULL,action TEXT NOT NULL,detail TEXT NOT NULL,created TEXT DEFAULT CURRENT_TIMESTAMP);
            CREATE TABLE IF NOT EXISTS app_orders(id TEXT PRIMARY KEY,token_hash TEXT NOT NULL,plan_id INTEGER NOT NULL,plan_name TEXT NOT NULL,tier TEXT NOT NULL,price INTEGER NOT NULL,gb REAL NOT NULL,days INTEGER NOT NULL,panel_id INTEGER NOT NULL REFERENCES panels(id) ON DELETE RESTRICT,customer TEXT NOT NULL,receipt_id INTEGER NOT NULL REFERENCES receipts(id),status TEXT NOT NULL DEFAULT 'pending',config_id INTEGER REFERENCES configs(id),created TEXT DEFAULT CURRENT_TIMESTAMP);
            CREATE TABLE IF NOT EXISTS receipt_uploads(id TEXT PRIMARY KEY,token_hash TEXT NOT NULL,parts INTEGER NOT NULL,file_hash TEXT NOT NULL,created TEXT DEFAULT CURRENT_TIMESTAMP);
            CREATE TABLE IF NOT EXISTS receipt_parts(id TEXT NOT NULL REFERENCES receipt_uploads(id) ON DELETE CASCADE,part INTEGER NOT NULL,data BLOB NOT NULL,PRIMARY KEY(id,part));
            CREATE TABLE IF NOT EXISTS order_notifications(order_id TEXT NOT NULL REFERENCES app_orders(id),admin_id INTEGER NOT NULL,message_id INTEGER NOT NULL,created TEXT DEFAULT CURRENT_TIMESTAMP,PRIMARY KEY(order_id,admin_id));
            CREATE TABLE IF NOT EXISTS meta(key TEXT PRIMARY KEY,value TEXT NOT NULL);
            CREATE TABLE IF NOT EXISTS remote_ops(op_id TEXT PRIMARY KEY,panel_id INTEGER NOT NULL,remote_ref TEXT NOT NULL,kind TEXT NOT NULL,status TEXT NOT NULL,created TEXT DEFAULT CURRENT_TIMESTAMP);
            """)
            ocols={r[1] for r in d.execute('PRAGMA table_info(app_orders)')}
            if 'order_code' not in ocols:d.execute('ALTER TABLE app_orders ADD COLUMN order_code TEXT')
            d.execute('CREATE UNIQUE INDEX IF NOT EXISTS unique_app_order_code ON app_orders(order_code) WHERE order_code IS NOT NULL')
            ncols={r[1] for r in d.execute('PRAGMA table_info(order_notifications)')}
            if 'cleared' not in ncols:d.execute('ALTER TABLE order_notifications ADD COLUMN cleared INTEGER NOT NULL DEFAULT 0')
            cols={r[1] for r in d.execute('PRAGMA table_info(configs)')}
            if 'remote_ref' not in cols:d.execute('ALTER TABLE configs ADD COLUMN remote_ref TEXT')
            if 'remote_inbound' not in cols:d.execute('ALTER TABLE configs ADD COLUMN remote_inbound INTEGER')
            for r in d.execute("SELECT id,name,tier,client_id FROM configs WHERE remote_ref IS NULL AND client_id IS NOT NULL"):
                try:ref=email_for(r['name'],r['client_id']) if r['tier']=='Elite' else str(uuid.UUID(r['client_id']))
                except (ValueError,TypeError):continue
                d.execute('UPDATE configs SET remote_ref=? WHERE id=?',(ref,r['id']))
            ucols={r[1] for r in d.execute('PRAGMA table_info(receipt_uploads)')}
            for col,kind in [('plan_id','INTEGER'),('price','INTEGER'),('mime','TEXT')]:
                if col not in ucols:d.execute('ALTER TABLE receipt_uploads ADD COLUMN '+col+' '+kind)
            # Never repeat a possibly completed remote mutation on a service restart.
            d.execute("UPDATE configs SET status='uncertain' WHERE status='creating'")
            d.execute("UPDATE remote_ops SET status='uncertain' WHERE status='running'")
            d.execute("""UPDATE app_orders SET
                config_id=(SELECT id FROM configs WHERE op_id=app_orders.id),
                status=COALESCE((SELECT CASE status WHEN 'created' THEN 'fulfilled' WHEN 'failed' THEN 'failed' ELSE 'uncertain' END FROM configs WHERE op_id=app_orders.id),'uncertain')
                WHERE status='processing'""")
            d.execute("UPDATE app_orders SET status='revoked' WHERE status='fulfilled' AND config_id IN (SELECT id FROM configs WHERE status='deleted')")
        os.chmod(path,0o600)
    @contextmanager
    def db(self):
        d=sqlite3.connect(self.path,timeout=10);d.row_factory=sqlite3.Row;d.execute('PRAGMA foreign_keys=ON')
        try:
            with d: yield d
        finally:d.close()
    def enc(self,s):return self.crypto.encrypt(s.encode() if isinstance(s,str) else s)
    def dec(self,s):return self.crypto.decrypt(s).decode()
    def audit(self,d,actor,action,detail):d.execute('INSERT INTO audit(actor,action,detail) VALUES(?,?,?)',(actor,action,str(detail)))
    def list(self,table):
        if table not in ('panels','plans','receipts','configs','audit'):raise ValueError('نام جدول نامعتبر است.')
        cols={'panels':'id,name,tier','plans':'*','receipts':'id,reference,status,mime,created,EXISTS(SELECT 1 FROM app_orders WHERE receipt_id=receipts.id) AS is_app_order','configs':'id,name,tier,panel_id,gb,days,client_id,status,created,remote_ref,remote_inbound','audit':'*'}[table]
        with self.db() as d:return [dict(r) for r in d.execute('SELECT '+cols+' FROM '+table+' ORDER BY id DESC LIMIT 200')]
    def panel(self,i):
        with self.db() as d:r=d.execute('SELECT * FROM panels WHERE id=?',(int(i),)).fetchone()
        if not r:raise ValueError('پنل یافت نشد.')
        v=dict(r)
        for k in ('url','credential','sub_template'):v[k]=self.dec(v[k])
        return v
    def add_panel(self,name,tier,url,credential,template,actor='web',id=None):
        name=validate_name(name)
        if tier not in ('Eco','Elite'):raise ValueError('نوع سرویس نامعتبر است.')
        url=https_url(url);template=template_url(template,tier)
        if not credential or len(credential)>4096:raise ValueError('اطلاعات ورود نامعتبر است.')
        if tier=='Elite':
            import json
            try:a=json.loads(credential)
            except ValueError:raise ValueError('اطلاعات ثنایی باید با نام کاربری و رمز ثبت شود.') from None
            if not isinstance(a,dict) or not (a.get('token') or (a.get('username') and a.get('password'))):raise ValueError('اطلاعات ورود ثنایی ناقص است.')
        with self.db() as d:
            vals=(name,tier,self.enc(url),self.enc(credential),self.enc(template))
            if id:
                old=d.execute('SELECT tier FROM panels WHERE id=?',(int(id),)).fetchone()
                if not old:raise ValueError('پنل یافت نشد.')
                if old['tier']!=tier:raise ValueError('نوع سرویس پنل موجود قابل تغییر نیست.')
                d.execute('UPDATE panels SET name=?,tier=?,url=?,credential=?,sub_template=? WHERE id=?',vals+(int(id),));i=int(id)
            else:i=d.execute('INSERT INTO panels(name,tier,url,credential,sub_template) VALUES(?,?,?,?,?)',vals).lastrowid
            self.audit(d,actor,'panel.save',i)
        return i
    def add_plan(self,name,tier,price,gb,days,panel_id,actor='web',id=None):
        name=validate_name(name);gb,days=limits(gb,days);price=int(price)
        if price<0 or price>10**12:raise ValueError('قیمت نامعتبر است.')
        if self.panel(panel_id)['tier']!=tier:raise ValueError('نوع سرویس و پنل یکسان نیست.')
        with self.db() as d:
            vals=(name,tier,price,gb,days,int(panel_id))
            if id:
                cur=d.execute('UPDATE plans SET name=?,tier=?,price=?,gb=?,days=?,panel_id=? WHERE id=?',vals+(int(id),))
                if not cur.rowcount:raise ValueError('پلن یافت نشد.')
                i=int(id)
            else:i=d.execute('INSERT INTO plans(name,tier,price,gb,days,panel_id) VALUES(?,?,?,?,?,?)',vals).lastrowid
            self.audit(d,actor,'plan.save',i)
        return i
    def delete(self,table,id,actor):
        if table not in ('plans','panels'):raise ValueError('حذف مجاز نیست.')
        try:
            with self.db() as d:
                if not d.execute('DELETE FROM '+table+' WHERE id=?',(int(id),)).rowcount:raise ValueError('مورد یافت نشد.')
                self.audit(d,actor,table+'.delete',id)
        except sqlite3.IntegrityError:raise ValueError('پنل به پلن یا اشتراک مرتبط است؛ ابتدا وابستگی را بررسی کنید.') from None
    def receipt(self,reference,data,mime,actor):
        reference=validate_name(reference)
        if data:validate_receipt(data,mime)
        with self.db() as d:
            i=d.execute('INSERT INTO receipts(reference,file,mime) VALUES(?,?,?)',(reference,self.enc(data) if data else None,mime if data else None)).lastrowid
            self.audit(d,actor,'receipt.add',i);return i
    def receipt_file(self,id):
        with self.db() as d:r=d.execute('SELECT file,mime FROM receipts WHERE id=?',(int(id),)).fetchone()
        if not r or not r['file']:raise ValueError('فایل رسید موجود نیست.')
        return self.crypto.decrypt(r['file']),r['mime']
    def receipt_status(self,id,status,actor):
        if status not in ('approved','rejected'):raise ValueError('وضعیت نامعتبر است.')
        with self.db() as d:
            if d.execute('SELECT 1 FROM app_orders WHERE receipt_id=?',(int(id),)).fetchone():raise ValueError('رسید سفارش اپ را از منوی سفارش‌ها بررسی کنید.')
            if not d.execute('UPDATE receipts SET status=? WHERE id=? AND status=\'pending\'',(status,int(id))).rowcount:raise ValueError('رسید یافت نشد یا قبلاً بررسی شده است.')
            self.audit(d,actor,'receipt.'+status,id)
    def manual(self,name,tier,link,actor):
        name=validate_name(name);link=link.strip()
        if tier not in ('Eco','Elite') or not (1<=len(link)<=65536) or not link.startswith(('https://','vless://','vmess://','trojan://','ss://','hysteria2://','hy2://','tuic://')):raise ValueError('لینک کانفیگ نامعتبر است.')
        with self.db() as d:
            i=d.execute('INSERT INTO configs(name,tier,link,status) VALUES(?,?,?,?)',(name,tier,self.enc(link),'manual')).lastrowid
            self.audit(d,actor,'config.manual',i);return i
    def create(self,name,panel_id,gb,days,inbound,op_id,actor,adapter=Adapter):
        name=validate_name(name);gb,days=limits(gb,days);panel=self.panel(panel_id);op_id=str(uuid.UUID(op_id));identity=str(uuid.uuid4())
        if panel['tier']=='Elite' and (not inbound or int(inbound)<=0):raise ValueError('شناسه inbound لازم است.')
        with self.db() as d:
            try:i=d.execute('INSERT INTO configs(name,tier,panel_id,gb,days,client_id,status,op_id) VALUES(?,?,?,?,?,?,?,?)',(name,panel['tier'],int(panel_id),gb,days,identity,'creating',op_id)).lastrowid
            except sqlite3.IntegrityError:raise ValueError('این درخواست قبلاً ثبت شده؛ وضعیت را در اشتراک‌ها بررسی کنید.') from None
        try:
            res=adapter(panel).create(name,gb,days,inbound,identity)
            status='created';link=self.enc(res['subscription'])
        except Indeterminate:status='uncertain';link=None
        except PanelError:status='failed';link=None
        except Exception:status='uncertain';link=None
        with self.db() as d:
            ref=email_for(name,identity) if panel['tier']=='Elite' else identity
            d.execute('UPDATE configs SET status=?,link=?,remote_ref=?,remote_inbound=? WHERE id=?',(status,link,ref,int(inbound) if panel['tier']=='Elite' else None,i));self.audit(d,actor,'config.'+status,i)
        return i,status
    def link(self,id):
        with self.db() as d:r=d.execute("SELECT link FROM configs WHERE id=? AND status IN ('created','manual')",(int(id),)).fetchone()
        if not r or not r['link']:raise ValueError('لینک موجود نیست.')
        return self.dec(r['link'])
    def test(self,id,adapter=Adapter):return adapter(self.panel(id)).test()
    def users(self,panel_id,adapter=Adapter):return adapter(self.panel(panel_id)).users()
    def usage(self,panel_id,ref,inbound=None,adapter=Adapter):
        return adapter(self.panel(panel_id)).usage(validate_name(ref),inbound)
    def manage(self,panel_id,ref,inbound,kind,gb,days,op_id,actor,adapter=Adapter):
        panel=self.panel(panel_id);ref=validate_name(ref);op_id=str(uuid.UUID(op_id))
        if kind not in ('adjust','delete'):raise ValueError('عملیات نامعتبر است.')
        if kind=='adjust':gb,days=adjustment(gb,days)
        with self.db() as d:
            d.execute('BEGIN IMMEDIATE')
            if d.execute("SELECT 1 FROM remote_ops WHERE panel_id=? AND remote_ref=? AND status='running'",(int(panel_id),ref)).fetchone():raise ValueError('درخواست دیگری در جریان است؛ وضعیت پنل را بررسی کنید.')
            try:d.execute('INSERT INTO remote_ops(op_id,panel_id,remote_ref,kind,status) VALUES(?,?,?,?,?)',(op_id,int(panel_id),ref,kind,'running'))
            except sqlite3.IntegrityError:raise ValueError('این درخواست قبلاً ثبت شده؛ آن را تکرار نکنید.') from None
        try:
            a=adapter(panel)
            if kind=='adjust':a.adjust(ref,gb,days,inbound)
            else:a.delete_user(ref,inbound)
            status='done';message='عملیات در پنل تأیید شد.'
        except Indeterminate as e:status='uncertain';message=str(e)
        except (PanelError,ValueError) as e:status='failed';message=str(e)
        except Exception:status='uncertain';message='نتیجه نامشخص؛ در پنل اصلی بررسی کنید.'
        with self.db() as d:
            d.execute('UPDATE remote_ops SET status=? WHERE op_id=?',(status,op_id));self.audit(d,actor,'user.'+kind+'.'+status,panel_id)
            if kind=='delete' and status=='done':
                if inbound:d.execute("UPDATE configs SET status='deleted' WHERE panel_id=? AND remote_ref=? AND (remote_inbound=? OR remote_inbound IS NULL)",(int(panel_id),ref,int(inbound)))
                else:d.execute("UPDATE configs SET status='deleted' WHERE panel_id=? AND remote_ref=?",(int(panel_id),ref))
                d.execute("UPDATE app_orders SET status='revoked' WHERE status='fulfilled' AND config_id IN (SELECT id FROM configs WHERE status='deleted')")
        return status,message
    def catalog(self):
        with self.db() as d:return [dict(r) for r in d.execute("SELECT id,name,tier,price,gb,days FROM plans ORDER BY tier,price,id LIMIT 500")]
    def receive_part(self,oid,token,index,count,raw,plan_id,price,name,mime,file_hash):
        oid,token=order_identity(oid,token);index=integer(index);count=integer(count);plan_id=integer(plan_id);price=integer(price)
        if not isinstance(file_hash,str) or len(file_hash)!=64 or any(c not in "0123456789abcdef" for c in file_hash):raise ValueError("Invalid file digest")
        if not isinstance(mime,str) or mime not in ('image/jpeg','image/png','application/pdf'):raise ValueError('نوع فایل نامعتبر است.')
        if not (1<=count<=128 and 0<=index<count and 0<len(raw)<=64*1024):raise ValueError('اندازه یا شماره بخش فایل نامعتبر است.')
        digest=hashlib.sha256(token.encode()).hexdigest()
        with self.db() as d:
            d.execute('BEGIN IMMEDIATE')
            done=d.execute('SELECT token_hash,order_code FROM app_orders WHERE id=?',(oid,)).fetchone()
            if done:
                if not secrets.compare_digest(done['token_hash'],digest):raise ValueError('سفارش نامعتبر است.')
                return {'id':oid,'status':'submitted','order_code':done['order_code']}
            p=d.execute('SELECT price FROM plans WHERE id=?',(plan_id,)).fetchone()
            if not p or price!=p['price']:raise ValueError('پلن یا قیمت تغییر کرده است.')
            d.execute("DELETE FROM receipt_uploads WHERE created<datetime('now','-2 hours')")
            row=d.execute('SELECT * FROM receipt_uploads WHERE id=?',(oid,)).fetchone()
            if not row:
                if d.execute('SELECT count(*) FROM receipt_uploads').fetchone()[0]>=30:raise ValueError('ظرفیت موقت ارسال پر است.')
                d.execute('INSERT INTO receipt_uploads(id,token_hash,parts,file_hash,plan_id,price,mime) VALUES(?,?,?,?,?,?,?)',(oid,digest,count,file_hash,plan_id,price,mime))
            else:
                if not secrets.compare_digest(row['token_hash'],digest):raise ValueError('شناسه نامعتبر است.')
                changed=(row['file_hash']!=file_hash or row['parts']!=count or (row['plan_id'] is not None and (row['plan_id'],row['price'],row['mime'])!=(plan_id,price,mime)))
                if changed:
                    if index!=0:raise ValueError('ارسال را از ابتدا شروع کنید.')
                    d.execute('DELETE FROM receipt_parts WHERE id=?',(oid,))
                d.execute("UPDATE receipt_uploads SET parts=?,file_hash=?,plan_id=?,price=?,mime=?,created=CURRENT_TIMESTAMP WHERE id=?",(count,file_hash,plan_id,price,mime,oid))
            d.execute('INSERT INTO receipt_parts(id,part,data) VALUES(?,?,?) ON CONFLICT(id,part) DO UPDATE SET data=excluded.data',(oid,index,self.enc(raw)))
            if d.execute('SELECT count(*) FROM receipt_parts WHERE id=?',(oid,)).fetchone()[0]!=count:return {'id':oid,'status':'receiving'}
            data=b''.join(self.crypto.decrypt(r['data']) for r in d.execute('SELECT data FROM receipt_parts WHERE id=? ORDER BY part',(oid,)))
            if hashlib.sha256(data).hexdigest()!=file_hash:raise ValueError("Receipt checksum mismatch")
            validate_receipt(data,mime)
            self._order_create_tx(d,oid,digest,plan_id,price,data,mime)
            d.execute('DELETE FROM receipt_uploads WHERE id=?',(oid,))
            code=d.execute('SELECT order_code FROM app_orders WHERE id=?',(oid,)).fetchone()['order_code']
            return {'id':oid,'status':'submitted','order_code':code}
    def order_create(self,oid,token,plan_id,price,name,data,mime):
        oid,token=order_identity(oid,token);plan_id=integer(plan_id);price=integer(price);validate_receipt(data,mime)
        digest=hashlib.sha256(token.encode()).hexdigest()
        with self.db() as d:
            d.execute('BEGIN IMMEDIATE')
            self._order_create_tx(d,oid,digest,plan_id,price,data,mime)
        return oid
    def _order_create_tx(self,d,oid,digest,plan_id,price,data,mime):
        old=d.execute('SELECT token_hash FROM app_orders WHERE id=?',(oid,)).fetchone()
        if old:
            if not secrets.compare_digest(old['token_hash'],digest):raise ValueError('سفارش نامعتبر است.')
            return oid
        p=d.execute('SELECT * FROM plans WHERE id=?',(int(plan_id),)).fetchone()
        if not p or int(price)!=p['price']:raise ValueError('پلن یا قیمت تغییر کرده است؛ فهرست را تازه کنید.')
        if d.execute("SELECT count(*) FROM app_orders WHERE created>datetime('now','-1 hour')").fetchone()[0]>=60:raise ValueError('ظرفیت ثبت سفارش موقتاً پر است.')
        # Allocate independently per tier in the same locked transaction as the receipt.
        key='order_counter_'+p['tier']
        row=d.execute('SELECT value FROM meta WHERE key=?',(key,)).fetchone()
        number=int(row['value']) if row else 0
        if row is None:
            for existing in d.execute('SELECT customer AS name FROM app_orders WHERE tier=? UNION SELECT name FROM configs WHERE tier=?',(p['tier'],p['tier'])):
                prefix=p['tier']+'-'
                value=existing['name']
                if value.startswith(prefix) and value[len(prefix):].isdigit():number=max(number,int(value[len(prefix):]))
        while True:
            number+=1
            code=f"{p['tier']}-{number}"
            if not d.execute('SELECT 1 FROM app_orders WHERE customer=? OR order_code=? UNION SELECT 1 FROM configs WHERE name=?',(code,code,code)).fetchone():break
        d.execute('INSERT INTO meta(key,value) VALUES(?,?) ON CONFLICT(key) DO UPDATE SET value=excluded.value',(key,str(number)))
        receipt=d.execute('INSERT INTO receipts(reference,file,mime) VALUES(?,?,?)',('App '+code,self.enc(data),mime)).lastrowid
        d.execute('INSERT INTO app_orders(id,token_hash,plan_id,plan_name,tier,price,gb,days,panel_id,customer,receipt_id,order_code) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)',(oid,digest,p['id'],p['name'],p['tier'],p['price'],p['gb'],p['days'],p['panel_id'],code,receipt,code))
        self.audit(d,'app','order.create',oid)
    def order_list(self):
        with self.db() as d:return [dict(r) for r in d.execute("SELECT id,plan_name,tier,price,gb,days,customer,receipt_id,status,config_id,created FROM app_orders ORDER BY (status='pending') DESC,created DESC LIMIT 200")]
    def order_status(self,oid,token):
        oid,token=order_identity(oid,token);digest=hashlib.sha256(token.encode()).hexdigest()
        with self.db() as d:r=d.execute('SELECT * FROM app_orders WHERE id=?',(oid,)).fetchone()
        if not r or not secrets.compare_digest(r['token_hash'],digest):raise ValueError('سفارش یافت نشد.')
        result={k:r[k] for k in ('id','plan_name','tier','price','gb','days','status','created','order_code')}
        if r['status']=='fulfilled' and r['config_id']:
            try:result['subscription']=self.link(r['config_id'])
            except ValueError:result['status']='revoked'
        return result
    def pending_notifications(self,admin_id):
        with self.db() as d:return [dict(r) for r in d.execute("SELECT id,customer,plan_name,tier,price,gb,days,receipt_id FROM app_orders o WHERE status='pending' AND NOT EXISTS(SELECT 1 FROM order_notifications n WHERE n.order_id=o.id AND n.admin_id=?) ORDER BY created,id LIMIT 200",(int(admin_id),))]
    def mark_notification(self,oid,admin_id,message_id):
        with self.db() as d:d.execute('INSERT OR IGNORE INTO order_notifications(order_id,admin_id,message_id) VALUES(?,?,?)',(str(uuid.UUID(oid)),int(admin_id),int(message_id)))
    def order_info(self,oid):
        with self.db() as d:r=d.execute('SELECT id,tier,panel_id,status FROM app_orders WHERE id=?',(str(uuid.UUID(oid)),)).fetchone()
        if not r:raise ValueError('سفارش یافت نشد.')
        return dict(r)
    def notification_messages(self,oid):
        with self.db() as d:return [dict(r) for r in d.execute('SELECT admin_id,message_id FROM order_notifications WHERE order_id=? AND cleared=0',(str(uuid.UUID(oid)),))]
    def bot_stats(self):
        with self.db() as d:
            result={k:d.execute('SELECT count(*) FROM '+k).fetchone()[0] for k in ('panels','plans','configs')}
            result['pending']=d.execute("SELECT count(*) FROM app_orders WHERE status='pending'").fetchone()[0]
            result['receipts']=d.execute("SELECT count(*) FROM receipts WHERE status='pending' AND NOT EXISTS(SELECT 1 FROM app_orders WHERE receipt_id=receipts.id)").fetchone()[0]
            result['receipt_total']=d.execute('SELECT count(*) FROM receipts').fetchone()[0]
            return result
    def order_details(self,oid):
        with self.db() as d:r=d.execute('SELECT id,customer,plan_name,tier,price,gb,days,receipt_id,status FROM app_orders WHERE id=?',(str(uuid.UUID(oid)),)).fetchone()
        if not r:raise ValueError('سفارش یافت نشد.')
        return dict(r)
    def terminal_notifications(self,admin_id):
        with self.db() as d:return [dict(r) for r in d.execute("SELECT n.order_id,n.message_id,n.admin_id,o.status FROM order_notifications n JOIN app_orders o ON o.id=n.order_id WHERE n.admin_id=? AND n.cleared=0 AND o.status!='pending' ORDER BY n.created LIMIT 20",(int(admin_id),))]
    def mark_notification_cleared(self,oid,admin_id):
        with self.db() as d:d.execute('UPDATE order_notifications SET cleared=1 WHERE order_id=? AND admin_id=?',(str(uuid.UUID(oid)),int(admin_id)))
    def order_decide(self,oid,decision,inbound,actor,adapter=Adapter):
        oid=str(uuid.UUID(oid))
        if decision not in ('approve','reject'):raise ValueError('عملیات نامعتبر.')
        with self.db() as d:
            d.execute('BEGIN IMMEDIATE')
            r=d.execute('SELECT * FROM app_orders WHERE id=?',(oid,)).fetchone()
            if not r or r['status']!='pending':raise ValueError('سفارش در انتظار نیست؛ وضعیت را بررسی کنید.')
            if decision=='approve' and r['tier']=='Elite' and (not inbound or int(inbound)<=0):raise ValueError('شناسه inbound ثنایی لازم است.')
            d.execute('UPDATE app_orders SET status=? WHERE id=?',('processing' if decision=='approve' else 'rejected',oid))
            d.execute('UPDATE receipts SET status=? WHERE id=?',('approved' if decision=='approve' else 'rejected',r['receipt_id']))
            self.audit(d,actor,'order.'+decision,oid)
        if decision=='reject':return 'rejected'
        try:
            cid,status=self.create(r['customer'],r['panel_id'],r['gb'],r['days'],inbound,oid,actor,adapter)
            status={'created':'fulfilled','failed':'failed','uncertain':'uncertain'}[status]
        except Exception:cid=None;status='uncertain'
        with self.db() as d:d.execute('UPDATE app_orders SET status=?,config_id=? WHERE id=?',(status,cid,oid));self.audit(d,actor,'order.'+status,oid)
        return status
    def get_meta(self,key,default):
        with self.db() as d:r=d.execute('SELECT value FROM meta WHERE key=?',(key,)).fetchone()
        return r['value'] if r else default
    def set_meta(self,key,value):
        with self.db() as d:d.execute('INSERT INTO meta(key,value) VALUES(?,?) ON CONFLICT(key) DO UPDATE SET value=excluded.value',(key,str(value)))

def order_identity(oid,token):
    if not isinstance(oid,str) or not isinstance(token,str):raise ValueError('شناسه سفارش نامعتبر است.')
    return str(uuid.UUID(oid)),str(uuid.UUID(token))

def integer(value):
    # Reject JSON booleans, floats, oversized SQLite integers and malformed input.
    if isinstance(value,bool) or not isinstance(value,(int,str)):raise ValueError('مقدار عددی نامعتبر است.')
    if isinstance(value,str) and (len(value)>19 or not value.isascii() or not value.isdecimal()):raise ValueError('مقدار عددی نامعتبر است.')
    n=int(value)
    if not 0<=n<=2**63-1:raise ValueError('مقدار عددی نامعتبر است.')
    return n

def validate_name(value):
    value=str(value).strip()
    if not value or len(value)>120 or any(ord(c)<32 for c in value):raise ValueError('نام یا شناسه نامعتبر است.')
    return value

def validate_receipt(data,mime):
    signatures={'image/jpeg':b'\xff\xd8\xff','image/png':b'\x89PNG\r\n\x1a\n','application/pdf':b'%PDF-'}
    if not isinstance(mime,str) or mime not in signatures or not data.startswith(signatures[mime]) or len(data)>8*1024*1024:raise ValueError('فایل رسید باید JPEG، PNG یا PDF و حداکثر ۸ مگابایت باشد.')


