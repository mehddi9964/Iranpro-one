"""Small strict adapters. No retries for remote mutations."""
import json, math, secrets, time, uuid
from urllib.parse import urlsplit
import requests

class PanelError(Exception): pass
class Indeterminate(PanelError): pass

def https_url(value):
    u=urlsplit(value.strip())
    if u.scheme!='https' or not u.hostname or u.username or u.password or u.fragment or u.query:
        raise ValueError('نشانی باید HTTPS و بدون نام کاربری، رمز یا query باشد.')
    return value.strip().rstrip('/')

def template_url(value,tier):
    key='{sub_id}' if tier=='Elite' else '{uuid}'
    if value.count(key)!=1 or '{' in value.replace(key,'') or '}' in value.replace(key,''):
        raise ValueError('قالب لینک باید یک بار شامل '+key+' باشد.')
    https_url(value.replace(key,'sample-value'))
    return value.strip()

def subscription(panel,client,sub_id):
    return panel['sub_template'].replace('{sub_id}',sub_id).replace('{uuid}',client)

def limits(gb,days):
    gb=float(gb);days=int(days)
    if not math.isfinite(gb) or not 0<gb<=100000 or not 1<=days<=3650: raise ValueError('حجم یا اعتبار نامعتبر است.')
    return gb,days

class Adapter:
    def __init__(self,panel,session=None):
        self.panel=panel;self.base=https_url(panel['url']);self.s=session or requests.Session()
        self.s.trust_env=False
    def req(self,method,path,mutation=False,**kw):
        try:
            r=self.s.request(method,self.base+path,timeout=(6,20),allow_redirects=False,**kw)
        except requests.RequestException:
            if mutation: raise Indeterminate('نتیجه ساخت نامشخص است؛ قبل از تکرار در پنل بررسی کنید.') from None
            raise PanelError('ارتباط با پنل برقرار نشد.') from None
        if not 200<=r.status_code<300:
            if mutation and r.status_code>=500: raise Indeterminate('نتیجه درخواست نامشخص؛ پنل را بررسی کنید.')
            raise PanelError('خطای HTTP پنل: '+str(r.status_code))
        try: d=r.json()
        except ValueError:
            if mutation: raise Indeterminate('پاسخ ساخت قابل تشخیص نیست؛ پنل را بررسی کنید.') from None
            raise PanelError('پاسخ JSON معتبر نیست.') from None
        if isinstance(d,dict) and d.get('success') is False: raise PanelError('پنل درخواست را رد کرد.')
        return d
    def elite_login(self):
        try: auth=json.loads(self.panel['credential'])
        except (ValueError,TypeError): raise PanelError('اطلاعات ورود ثنایی معتبر نیست.')
        if not isinstance(auth,dict) or not auth.get('username') or not auth.get('password'): raise PanelError('اطلاعات ورود ثنایی ناقص است.')
        d=self.req('POST','/login',data={'username':auth['username'],'password':auth['password']})
        if not isinstance(d,dict) or d.get('success') is not True: raise PanelError('ورود ثنایی تأیید نشد.')
    def inbounds(self):
        self.elite_login()
        d=self.req('GET','/panel/api/inbounds/list')
        if not isinstance(d,dict) or d.get('success') is not True or not isinstance(d.get('obj'),list): raise PanelError('ساختار پاسخ ثنایی نامعتبر است.')
        if any(not isinstance(i,dict) or 'id' not in i or 'protocol' not in i for i in d['obj']): raise PanelError('ساختار inbound نامعتبر است.')
        return [{'id':int(i['id']),'remark':str(i.get('remark','')),'protocol':str(i['protocol']).lower()} for i in d['obj']]
    def eco_auth(self):
        if not self.panel['credential']: raise PanelError('کلید API خالی است.')
        self.s.headers['Hiddify-API-Key']=self.panel['credential']
    def test(self):
        if self.panel['tier']=='Elite': return {'inbounds':self.inbounds()}
        self.eco_auth();d=self.req('GET','/api/v2/admin/me/')
        if not isinstance(d,dict) or not (d.get('uuid') or (isinstance(d.get('data'),dict) and d['data'].get('uuid'))):
            raise PanelError('هویت API هیدیفای تأیید نشد؛ نسخه API را بررسی کنید.')
        return {'admin_verified':True}
    def create(self,name,gb,days,inbound=None,identity=None):
        gb,days=limits(gb,days);client=identity or str(uuid.uuid4());sub_id=uuid.UUID(client).hex[:20]
        if self.panel['tier']=='Elite':
            matches=[i for i in self.inbounds() if i['id']==int(inbound)]
            if not matches: raise PanelError('شناسه inbound یافت نشد.')
            proto=matches[0]['protocol']
            if proto not in ('vless','vmess','trojan'): raise PanelError('ساخت خودکار این inbound پشتیبانی نمی‌شود.')
            email=name+'-'+sub_id[:8]
            data={'email':email,'enable':True,'totalGB':int(gb*1024**3),'expiryTime':int((time.time()+days*86400)*1000),'subId':sub_id,'limitIp':0,'flow':''}
            data['password' if proto=='trojan' else 'id']=client
            d=self.req('POST','/panel/api/inbounds/addClient',mutation=True,json={'id':int(inbound),'settings':json.dumps({'clients':[data]})})
            if not isinstance(d,dict) or d.get('success') is not True: raise Indeterminate('ساخت کاربر ثنایی تأیید نشد؛ شناسه را در پنل بررسی کنید.')
        else:
            self.eco_auth()
            self.req('POST','/api/v2/admin/user/',mutation=True,json={'uuid':client,'name':name,'usage_limit_GB':gb,'package_days':days,'mode':'no_reset'})
            try: d=self.req('GET','/api/v2/admin/user/'+client+'/')
            except PanelError: raise Indeterminate('کاربر ارسال شد اما تأیید نهایی هیدیفای ناموفق بود.') from None
            if not isinstance(d,dict) or not (d.get('uuid')==client or (isinstance(d.get('data'),dict) and d['data'].get('uuid')==client)):
                raise Indeterminate('شناسه کاربر هیدیفای تأیید نشد.')
        return {'client_id':client,'subscription':subscription(self.panel,client,sub_id)}
