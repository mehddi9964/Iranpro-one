"""Version-aware, strict API adapters. Never retry a remote mutation automatically."""
import datetime, json, math, time, uuid
from urllib.parse import urlsplit, quote
import requests

GIB=1024**3
class PanelError(Exception): pass
class Indeterminate(PanelError): pass
class HTTPError(PanelError):
    def __init__(self,status):self.status=status;super().__init__('خطای HTTP پنل: '+str(status))

def https_url(value):
    u=urlsplit(value.strip())
    if u.scheme!='https' or not u.hostname or u.username or u.password or u.fragment or u.query:raise ValueError('نشانی باید HTTPS و بدون نام کاربری، رمز یا query باشد.')
    return value.strip().rstrip('/')
def template_url(value,tier):
    key='{sub_id}' if tier=='Elite' else '{uuid}'
    if value.count(key)!=1 or '{' in value.replace(key,'') or '}' in value.replace(key,''):raise ValueError('قالب لینک باید یک بار شامل '+key+' باشد.')
    https_url(value.replace(key,'sample-value'));return value.strip()
def subscription(panel,client,sub_id):
    return panel['sub_template'].replace('{sub_id}',sub_id).replace('{uuid}',client)
def limits(gb,days):
    gb=float(gb);days=int(days)
    if not math.isfinite(gb) or not 0<gb<=100000 or not 1<=days<=3650:raise ValueError('حجم یا اعتبار نامعتبر است.')
    return gb,days
def adjustment(gb,days):
    gb=float(gb or 0);days=int(days or 0)
    if not math.isfinite(gb) or not 0<=gb<=100000 or not 0<=days<=3650 or not (gb or days):raise ValueError('حجم یا مدت افزایش نامعتبر است.')
    return gb,days
def number(x):
    if isinstance(x,bool):raise PanelError('مقدار عددی API نامعتبر است.')
    try:v=float(x)
    except (ValueError,TypeError):raise PanelError('مقدار عددی API نامعتبر است.') from None
    if not math.isfinite(v) or v<0:raise PanelError('مقدار عددی API نامعتبر است.')
    return v
def email_for(name,identity):return name+'-'+uuid.UUID(identity).hex[:8]
def obj(d,kind=None):
    if not isinstance(d,dict) or d.get('success') is not True:raise PanelError('پاسخ موفق ثنایی تأیید نشد.')
    v=d.get('obj')
    if kind is not None and not isinstance(v,kind):raise PanelError('ساختار پاسخ ثنایی نامعتبر است.')
    return v
def eco_obj(d,kind=dict):
    if isinstance(d,dict) and isinstance(d.get('data'),kind):d=d['data']
    if not isinstance(d,kind):raise PanelError('ساختار پاسخ هیدیفای نامعتبر است.')
    return d

class Adapter:
    def __init__(self,panel,session=None):
        self.panel=panel;self.base=https_url(panel['url']);self.s=session or requests.Session();self.s.trust_env=False
        self.s.headers['Accept']='application/json';self.authed=False;self.modern=None;self._inbounds=None
    def req(self,method,path,mutation=False,empty=False,**kw):
        try:r=self.s.request(method,self.base+path,timeout=(6,25),allow_redirects=False,**kw)
        except requests.RequestException:
            if mutation:raise Indeterminate('نتیجه عملیات نامشخص است؛ قبل از تکرار پنل را بررسی کنید.') from None
            raise PanelError('ارتباط با پنل برقرار نشد.') from None
        if not 200<=r.status_code<300:
            if mutation and r.status_code>=500:raise Indeterminate('نتیجه درخواست نامشخص؛ پنل را بررسی کنید.')
            raise HTTPError(r.status_code)
        if empty and r.status_code==204:return None
        try:d=r.json()
        except ValueError:
            if mutation:raise Indeterminate('پاسخ عملیات قابل تشخیص نیست؛ پنل را بررسی کنید.') from None
            raise PanelError('پاسخ JSON معتبر نیست.') from None
        if isinstance(d,dict) and d.get('success') is False:
            if mutation and self.modern is True:raise Indeterminate('عملیات ثنایی ممکن است روی بخشی از سرورها اعمال شده باشد؛ قبل از تکرار بررسی کنید.')
            raise PanelError('پنل درخواست را رد کرد.')
        return d
    def csrf(self,optional=False):
        try:d=self.req('GET','/csrf-token')
        except HTTPError as e:
            if optional and e.status in (404,405):return False
            raise
        token=obj(d,str)
        if not token:raise PanelError('CSRF token نامعتبر است.')
        self.s.headers['X-CSRF-Token']=token;return True
    def elite_login(self):
        if self.authed:return
        try:auth=json.loads(self.panel['credential'])
        except (ValueError,TypeError):raise PanelError('اطلاعات ورود ثنایی معتبر نیست.') from None
        if not isinstance(auth,dict):raise PanelError('اطلاعات ورود ثنایی نامعتبر است.')
        if auth.get('token'):
            self.s.headers['Authorization']='Bearer '+auth['token'];self.authed=True;return
        if not auth.get('username') or not auth.get('password'):raise PanelError('اطلاعات ورود ثنایی ناقص است.')
        newer=self.csrf(optional=True)
        data={'username':auth['username'],'password':auth['password']}
        d=self.req('POST','/login',**({'json':data} if newer else {'data':data}))
        obj(d)
        if newer:self.csrf()
        self.authed=True
    def inbounds_raw(self):
        self.elite_login()
        if self._inbounds is None:
            self._inbounds=obj(self.req('GET','/panel/api/inbounds/list'),list)
            if any(not isinstance(i,dict) or 'id' not in i or 'protocol' not in i for i in self._inbounds):raise PanelError('ساختار inbound نامعتبر است.')
        return self._inbounds
    def inbounds(self):
        return [{'id':int(i['id']),'remark':str(i.get('remark','')),'protocol':str(i['protocol']).lower()} for i in self.inbounds_raw()]
    def modern_clients(self):
        self.elite_login()
        try:v=obj(self.req('GET','/panel/api/clients/list'),list);self.modern=True;return v
        except HTTPError as e:
            if e.status not in (404,405):raise
            self.modern=False;return None
    def detect(self):
        if self.modern is None:self.modern_clients()
        return self.modern
    def eco_auth(self):
        if not self.panel['credential']:raise PanelError('کلید API خالی است.')
        self.s.headers['Hiddify-API-Key']=self.panel['credential']
    def test(self):
        if self.panel['tier']=='Elite':
            inbound=self.inbounds();return {'inbounds':inbound,'api':'3.x' if self.detect() else 'legacy'}
        self.eco_auth();v=eco_obj(self.req('GET','/api/v2/admin/me/'))
        if not v.get('uuid'):raise PanelError('هویت API هیدیفای تأیید نشد.')
        return {'admin_verified':True,'api':'v2'}
    def check_mutation(self,d):
        try:v=obj(d)
        except PanelError:raise Indeterminate('نتیجه عملیات تأیید نشد.') from None
        if isinstance(v,dict) and (v.get('nodePending') or any(x.get('status')!='applied' for x in (v.get('nodeResults') or []) if isinstance(x,dict))):raise Indeterminate('تغییر در نودهای ثنایی هنوز تأیید نشده است.')
        return v
    def create(self,name,gb,days,inbound=None,identity=None):
        gb,days=limits(gb,days);client=identity or str(uuid.uuid4());sub_id=uuid.UUID(client).hex[:20]
        if self.panel['tier']=='Elite':
            matches=[i for i in self.inbounds() if i['id']==int(inbound)]
            if not matches:raise PanelError('شناسه inbound یافت نشد.')
            proto=matches[0]['protocol'];modern=self.detect()
            if proto not in (('vless','vmess','trojan','shadowsocks','hysteria','hysteria2','tuic') if modern else ('vless','vmess','trojan')):raise PanelError('ساخت خودکار این inbound پشتیبانی نمی‌شود.')
            email=email_for(name,client)
            data={'email':email,'enable':True,'totalGB':int(gb*GIB),'expiryTime':int((time.time()+days*86400)*1000),'subId':sub_id,'limitIp':0}
            if proto in ('vless','vmess'):data['id']=client
            elif proto=='trojan':data['password']=client
            if modern:
                self.check_mutation(self.req('POST','/panel/api/clients/add',mutation=True,json={'client':data,'inboundIds':[int(inbound)]}))
                try:v=self.elite_get(email)
                except PanelError:raise Indeterminate('ساخت ارسال شد اما تأیید خواندن کاربر ناموفق بود.') from None
                if v.get('subId')!=sub_id:raise Indeterminate('شناسه اشتراک تأیید نشد.')
            else:
                self.check_mutation(self.req('POST','/panel/api/inbounds/addClient',mutation=True,json={'id':int(inbound),'settings':json.dumps({'clients':[data]})}))
            remote=email
        else:
            self.eco_auth()
            self.req('POST','/api/v2/admin/user/',mutation=True,json={'uuid':client,'name':name,'usage_limit_GB':gb,'package_days':days,'mode':'no_reset'})
            try:self.eco_get(client)
            except PanelError:raise Indeterminate('ساخت ارسال شد اما UUID هیدیفای تأیید نشد.') from None
            remote=client
        return {'client_id':client,'remote_ref':remote,'subscription':subscription(self.panel,client,sub_id)}
    def elite_get(self,email):
        self.elite_login();v=obj(self.req('GET','/panel/api/clients/get/'+quote(email,safe='')),dict)
        if isinstance(v.get('client'),dict):v=v['client']
        if v.get('email')!=email:raise PanelError('کاربر ثنایی تأیید نشد.')
        return v
    def eco_get(self,ref):
        self.eco_auth();ref=str(uuid.UUID(ref));v=eco_obj(self.req('GET','/api/v2/admin/user/'+ref+'/'))
        if str(v.get('uuid'))!=ref:raise PanelError('شناسه کاربر هیدیفای تأیید نشد.')
        return v
    def legacy_entries(self):
        rows=[]
        for inbound in self.inbounds_raw():
            settings=inbound.get('settings') or {}
            try:settings=json.loads(settings) if isinstance(settings,str) else settings
            except ValueError:raise PanelError('تنظیمات inbound نامعتبر است.') from None
            if not isinstance(settings,dict):raise PanelError('تنظیمات inbound نامعتبر است.')
            for c in settings.get('clients',[]):
                if isinstance(c,dict) and c.get('email'):rows.append((inbound,c))
        return rows
    def legacy_get(self,email,inbound=None):
        matches=[(i,c) for i,c in self.legacy_entries() if c['email']==email and (not inbound or int(i['id'])==int(inbound))]
        if len(matches)!=1:raise PanelError('کاربر یکتا یافت نشد؛ شناسه inbound را بررسی کنید.')
        return matches[0]
    def users(self):
        if self.panel['tier']=='Eco':
            self.eco_auth();v=eco_obj(self.req('GET','/api/v2/admin/user/'),list)
            return [{'ref':str(x['uuid']),'name':str(x.get('name','')),'inbound':None} for x in v if isinstance(x,dict) and x.get('uuid')]
        rows=self.modern_clients()
        if rows is not None:return [{'ref':str(x['email']),'name':str(x['email']),'inbound':None} for x in rows if isinstance(x,dict) and x.get('email')]
        return [{'ref':str(c['email']),'name':str(c['email']),'inbound':int(i['id'])} for i,c in self.legacy_entries()]
    def usage(self,ref,inbound=None):
        if self.panel['tier']=='Eco':
            v=self.eco_get(ref);used=number(v['current_usage_GB']);cap=number(v['usage_limit_GB'])
            return {'used_gb':used,'limit_gb':cap,'remaining_gb':max(0,cap-used) if cap else None,'expiry':eco_expiry(v),'enabled':v.get('enable'),'mode':v.get('mode')}
        modern=self.detect()
        if modern:
            self.elite_get(ref);v=obj(self.req('GET','/panel/api/clients/traffic/'+quote(ref,safe='')),dict)
        else:
            self.legacy_get(ref,inbound);v=obj(self.req('GET','/panel/api/inbounds/getClientTraffics/'+quote(ref,safe='')),dict)
        if v.get('email')!=ref:raise PanelError('مصرف کاربر تأیید نشد.')
        up=number(v['up']);down=number(v['down']);cap=number(v['total']);expiry=number(v['expiryTime'])
        return {'used_gb':(up+down)/GIB,'limit_gb':cap/GIB,'remaining_gb':max(0,cap-up-down)/GIB if cap else None,'download_gb':down/GIB,'upload_gb':up/GIB,'expiry':datetime.datetime.fromtimestamp(expiry/1000,datetime.timezone.utc).isoformat() if expiry else 'نامحدود','enabled':v.get('enable')}
    def adjust(self,ref,gb,days,inbound=None):
        gb,days=adjustment(gb,days)
        if self.panel['tier']=='Eco':
            v=self.eco_get(ref);fields={}
            if gb:
                cap=number(v['usage_limit_GB'])
                if not cap:raise PanelError('سقف صفر/نامحدود؛ از پنل اصلی بررسی کنید.')
                fields['usage_limit_GB']=round(cap+gb,4)
            if days:
                old=int(number(v['package_days']));start=parse_date(v.get('start_date'))
                elapsed=max(0,(datetime.date.today()-start).days) if start else 0
                fields['package_days']=max(old,elapsed)+days
            self.req('PATCH','/api/v2/admin/user/'+str(uuid.UUID(ref))+'/',mutation=True,empty=True,json=fields)
            try:after=self.eco_get(ref)
            except PanelError:raise Indeterminate('تغییر ارسال شد اما خواندن تأیید ناموفق بود.') from None
            if any(abs(number(after.get(k))-val)>.0001 for k,val in fields.items()):raise Indeterminate('مقدار تمدید/حجم تأیید نشد.')
            return
        modern=self.detect()
        if modern:v=self.elite_get(ref)
        else:i,v=self.legacy_get(ref,inbound)
        fields={}
        if gb:
            cap=number(v['totalGB'])
            if not cap:raise PanelError('حجم کاربر نامحدود است؛ افزایش اعمال نشد.')
            fields['totalGB']=int(cap+gb*GIB)
        if days:
            expiry=number(v['expiryTime'])
            if not expiry:raise PanelError('اعتبار کاربر نامحدود است؛ افزایش اعمال نشد.')
            fields['expiryTime']=int(max(expiry,time.time()*1000)+days*86400000)
        if modern:
            self.check_mutation(self.req('POST','/panel/api/clients/update/'+quote(ref,safe=''),mutation=True,json=fields))
            try:after=self.elite_get(ref)
            except PanelError:raise Indeterminate('تغییر ارسال شد اما خواندن تأیید ناموفق بود.') from None
        else:
            client=dict(v);client.update(fields);key=legacy_credential(i,v)
            self.check_mutation(self.req('POST','/panel/api/inbounds/updateClient/'+quote(key,safe=''),mutation=True,json={'id':int(i['id']),'settings':json.dumps({'clients':[client]})}))
            self._inbounds=None
            try:_,after=self.legacy_get(ref,int(i['id']))
            except PanelError:raise Indeterminate('تغییر ارسال شد اما خواندن تأیید ناموفق بود.') from None
        if any(number(after.get(k))!=val for k,val in fields.items()):raise Indeterminate('مقدار تمدید/حجم تأیید نشد.')
    def delete_user(self,ref,inbound=None):
        if self.panel['tier']=='Eco':
            self.eco_get(ref);path='/api/v2/admin/user/'+str(uuid.UUID(ref))+'/'
            self.req('DELETE',path,mutation=True,empty=True)
            try:self.eco_get(ref)
            except HTTPError as e:
                if e.status==404:return
                raise Indeterminate('تأیید حذف ناموفق است.') from None
            except PanelError:raise Indeterminate('تأیید حذف ناموفق است.') from None
            raise Indeterminate('کاربر هنوز در پنل موجود است.')
        if self.detect():
            self.elite_get(ref);self.check_mutation(self.req('POST','/panel/api/clients/del/'+quote(ref,safe=''),mutation=True))
            try:self.elite_get(ref)
            except HTTPError as e:
                if e.status==404:return
                raise Indeterminate('تأیید حذف ناموفق است.') from None
            except PanelError:
                # A success:false get can mean absence or another failure. Verify via list.
                try:rows=self.modern_clients()
                except PanelError:raise Indeterminate('تأیید حذف ناموفق است.') from None
                if rows is not None and not any(x.get('email')==ref for x in rows):return
                raise Indeterminate('تأیید حذف ناموفق است.') from None
            raise Indeterminate('کاربر هنوز در پنل موجود است.')
        i,v=self.legacy_get(ref,inbound);key=legacy_credential(i,v)
        self.check_mutation(self.req('POST','/panel/api/inbounds/'+str(i['id'])+'/delClient/'+quote(key,safe=''),mutation=True))
        self._inbounds=None
        if any(int(b['id'])==int(i['id']) and c['email']==ref for b,c in self.legacy_entries()):raise Indeterminate('کاربر هنوز در پنل موجود است.')

def legacy_credential(i,c):
    proto=str(i['protocol']).lower();key=c.get('password' if proto=='trojan' else 'id')
    if proto not in ('vless','vmess','trojan') or not key:raise PanelError('شناسه کلاینت نسخه قدیمی پشتیبانی نمی‌شود.')
    return str(key)
def parse_date(value):
    if not value:return None
    try:return datetime.date.fromisoformat(str(value)[:10])
    except ValueError:raise PanelError('تاریخ شروع هیدیفای نامعتبر است.') from None
def eco_expiry(v):
    start=parse_date(v.get('start_date'))
    return (start+datetime.timedelta(days=int(number(v['package_days'])))).isoformat() if start else 'هنوز شروع نشده'
