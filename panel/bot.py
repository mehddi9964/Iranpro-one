"""Private admin Telegram bot, no panel passwords accepted in chat."""
import time, uuid, requests, json, threading, logging
from connections import PanelError

LOG=logging.getLogger('iranpro.bot')
ICONS={'داشبورد':'🏠','پنل‌ها':'🖥','پلن‌ها':'📦','ساخت اشتراک':'➕','کانفیگ دستی':'🔗','رسیدها':'🧾','ثبت رسید':'📎','سفارش‌های اپ':'🛒','کاربران پنل':'👥','گزارش عملیات':'📊','راهنما':'❔','لغو':'↩️','بازگشت':'↩️','تست پنل':'🔌','حذف پنل':'🗑','پلن جدید':'➕','ویرایش پلن':'✏️','حذف پلن':'🗑','فهرست کاربران':'👥','مصرف کاربر':'📈','تمدید و افزایش حجم':'⏳','حذف کاربر':'🗑','تأیید سفارش اپ':'✅','رد سفارش اپ':'❌','مشاهده رسید سفارش':'🧾','تأیید رسید':'✅','رد رسید':'❌','مشاهده رسید':'🔍'}
MENU=[['داشبورد'],['سفارش‌های اپ','رسیدها'],['پنل‌ها','پلن‌ها'],['ساخت اشتراک','کانفیگ دستی'],['کاربران پنل','گزارش عملیات'],['راهنما']]
STATUS={'pending':'🟡 در انتظار بررسی','processing':'🔄 در حال صدور','fulfilled':'🟢 صادر شد','rejected':'🔴 رد شد','failed':'⚠️ صدور ناموفق','uncertain':'⚠️ نیازمند بررسی','approved':'✅ تأیید شده','created':'🟢 ساخته شد','revoked':'⛔ اشتراک حذف شده'}
def menu_labels(keyboard):
    return [[{'text':(ICONS.get(k,'')+' '+k).strip()} for k in row] for row in keyboard]
def normalize(text):
    return next((k for k,v in ICONS.items() if text==v+' '+k),text)
def compact_rows(rows,formatter,limit=12):
    lines=[]
    for r in rows[:limit]:
        line=formatter(r)
        if sum(len(x)+2 for x in lines)+len(line)>3400:break
        lines.append(line)
    if len(rows)>len(lines):lines.append(f'… {len(rows)-len(lines)} مورد دیگر؛ فهرست کامل در وب‌پنل.')
    return '\n\n'.join(lines)
class Bot:
    def __init__(self,store,token,admins):
        self.store=store;self.token=token;self.admins=admins;self.state={};self.http=requests.Session();self.http.trust_env=False;self.notice_retry={};self.poll_error_at=0
    def api(self,method,**payload):
        r=self.http.post('https://api.telegram.org/bot'+self.token+'/'+method,json=payload,timeout=(8,40),allow_redirects=False)
        r.raise_for_status();body=r.json()
        if not body.get('ok'):raise RuntimeError('Telegram error')
        return body.get('result')
    def send(self,chat,text,keyboard=None):
        keys=MENU if keyboard is None else keyboard
        self.api('sendMessage',chat_id=chat,text=str(text)[:3900],reply_markup={'keyboard':menu_labels(keys),'resize_keyboard':True,'is_persistent':True,'input_field_placeholder':'گزینه را انتخاب کنید یا پاسخ را بنویسید'})
    def home(self,chat):
        stats=self.store.bot_stats()
        self.send(chat,f"🛡 IranPro One | مدیریت\n━━━━━━━━━━━━━━━━\n🛒 سفارش در انتظار: {stats['pending']}\n🧾 رسید در انتظار: {stats['receipts']}\n🖥 پنل‌ها: {stats['panels']}   •   📦 پلن‌ها: {stats['plans']}\n🔗 اشتراک‌های ثبت‌شده: {stats['configs']}\n━━━━━━━━━━━━━━━━\nاز منوی پایین بخش مورد نظر را انتخاب کنید.")

    def send_order_receipt(self,admin,row):
        data,mime=self.store.receipt_file(row['receipt_id'])
        oid=row['id']
        keyboard={'inline_keyboard':[[{'text':'✅ تأیید رسید','callback_data':'order:approve:'+oid},{'text':'❌ عدم تأیید رسید','callback_data':'order:reject:'+oid}]]} if row.get('status','pending')=='pending' else {'inline_keyboard':[]}
        caption=f"🧾 IranPro One | رسید سفارش\n━━━━━━━━━━━━━━\n🔢 کد اشتراک: {row['customer']}\n📦 پلن: {row['plan_name']} ({row['tier']})\n💾 حجم: {row['gb']} GB | مدت: {row['days']} روز\n💳 مبلغ: {row['price']:,} تومان\n{STATUS.get(row.get('status','pending'),row.get('status','pending'))}\n🔖 سفارش: {oid}"
        payload={'chat_id':str(admin),'caption':caption[:1000],'reply_markup':json.dumps(keyboard,ensure_ascii=False),'protect_content':'true'}
        ext={'image/jpeg':'jpg','image/png':'png','application/pdf':'pdf'}[mime]
        def upload(method,field):
            r=self.http.post('https://api.telegram.org/bot'+self.token+'/'+method,data=payload,files={field:('receipt.'+ext,data,mime)},timeout=(10,60),allow_redirects=False)
            # If Telegram rejects the image format, fall back to the original document.
            if method=='sendPhoto' and r.status_code==400:return None
            r.raise_for_status();body=r.json()
            if not body.get('ok'):raise RuntimeError('Telegram receipt rejected')
            return body['result']
        result=upload('sendPhoto','photo') if mime.startswith('image/') else None
        if result is None:result=upload('sendDocument','document')
        self.store.mark_notification(oid,admin,result['message_id'])
    def notify_orders(self):
        now=time.monotonic()
        self.notice_retry={k:v for k,v in self.notice_retry.items() if v>now}
        for admin in self.admins:
            sent=0;attempts=0
            for row in self.store.pending_notifications(admin):
                key=(admin,row['id'])
                if key in self.notice_retry:continue
                attempts+=1
                try:self.send_order_receipt(admin,row);sent+=1
                except Exception:
                    self.notice_retry[key]=time.monotonic()+120
                    LOG.warning('Receipt notification failed; will retry (admin=%s order=%s)',admin,row['id'])
                if sent>=3 or attempts>=5:break
            for row in self.store.terminal_notifications(admin):
                self.clear_message(row['order_id'],admin,row['message_id'])
    def clear_message(self,oid,admin,message_id):
        try:
            self.api('editMessageReplyMarkup',chat_id=admin,message_id=message_id,reply_markup={'inline_keyboard':[]})
        except requests.HTTPError as e:
            # Missing/unchanged Telegram messages can't be edited; avoid retry loops.
            if e.response is None or e.response.status_code!=400:return
            try:description=e.response.json().get('description','').lower()
            except Exception:return
            if 'message is not modified' not in description and 'message to edit not found' not in description:return
        except Exception:return
        self.store.mark_notification_cleared(oid,admin)
    def clear_order_buttons(self,oid):
        for row in self.store.notification_messages(oid):
            if row['admin_id'] not in self.admins:continue
            self.clear_message(oid,row['admin_id'],row['message_id'])
    def notify_loop(self):
        while True:
            try:self.notify_orders()
            except Exception:LOG.warning('Order notification scan failed; will retry')
            time.sleep(8)
    def decide_order(self,chat,oid,decision,inbound,actor):
        result=self.store.order_decide(oid,decision,inbound,actor)
        self.clear_order_buttons(oid)
        message={'fulfilled':'✅ رسید تأیید شد و اشتراک ساخته شد.','rejected':'❌ رسید رد شد.','failed':'رسید تأیید شد اما صدور اشتراک ناموفق بود؛ در وب‌پنل بررسی کنید.','uncertain':'رسید تأیید شد اما وضعیت صدور نامشخص است؛ درخواست را تکرار نکنید.'}[result]
        self.send(chat,message+'\nسفارش: '+oid)
    def callback(self,q):
        m=q.get('message',{});chat=m.get('chat',{});user=q.get('from',{}).get('id')
        if chat.get('type')!='private' or user not in self.admins or chat.get('id')!=user:return
        try:
            prefix,decision,oid=q.get('data','').split(':',2)
            if prefix!='order' or decision not in ('approve','reject'):raise ValueError('عملیات نامعتبر است.')
            oid=str(uuid.UUID(oid));info=self.store.order_info(oid)
            if info['status']!='pending':
                self.api('answerCallbackQuery',callback_query_id=q['id'],text='این سفارش قبلاً بررسی شده است.',show_alert=True);self.clear_order_buttons(oid)
                if m.get('message_id'):
                    try:self.api('editMessageReplyMarkup',chat_id=user,message_id=m['message_id'],reply_markup={'inline_keyboard':[]})
                    except Exception:pass
                return
            self.api('answerCallbackQuery',callback_query_id=q['id'],text='در حال بررسی…')
            if decision=='approve' and info['tier']=='Elite':
                self.state[user]='order.inbound:'+oid
                try:
                    rows=self.store.test(info['panel_id']).get('inbounds',[])
                    hint='\n'.join(str(r['id'])+' • '+r['protocol']+' • '+r['remark'] for r in rows[:30])
                except Exception:hint=''
                self.send(user,'برای صدور ثنایی، شناسه Inbound را وارد کنید.\n'+hint,[['لغو']]);return
            self.decide_order(user,oid,decision,None,'telegram:'+str(user))
            if m.get('message_id'):
                try:self.api('editMessageReplyMarkup',chat_id=user,message_id=m['message_id'],reply_markup={'inline_keyboard':[]})
                except Exception:pass
        except (ValueError,PanelError) as e:
            try:self.api('answerCallbackQuery',callback_query_id=q['id'],text=str(e)[:180],show_alert=True)
            except Exception:pass
            self.send(user,str(e))
        except Exception:
            self.send(user,'عملیات ناموفق بود؛ وضعیت سفارش را در وب‌پنل بررسی کنید.')
    def pending(self,chat,action,hint):
        self.state[chat]=action;self.send(chat,hint,[['لغو']])
    def rows(self,table):
        rows=self.store.list(table)
        if table=='panels':return compact_rows(rows,lambda r:f"🖥 #{r['id']}  |  {r['name']}\n{r['tier']}")
        if table=='plans':return compact_rows(rows,lambda r:f"📦 #{r['id']}  |  {r['name']}\n{r['tier']} • {r['gb']:g} GB • {r['days']} روز\n💳 {r['price']:,} تومان")
        if table=='receipts':return compact_rows(rows,lambda r:f"🧾 #{r['id']}  |  {r['reference']}\n{STATUS.get(r['status'],r['status'])}")
        return compact_rows(rows,lambda r:f"#{r['id']} • {r['action']}\n{r['created']}")
    def send_saved_receipt(self,chat,receipt_id):
        data,mime=self.store.receipt_file(receipt_id)
        ext={'image/jpeg':'jpg','image/png':'png','application/pdf':'pdf'}[mime]
        r=self.http.post('https://api.telegram.org/bot'+self.token+'/sendDocument',data={'chat_id':str(chat),'caption':'🧾 رسید #'+str(receipt_id),'protect_content':'true'},files={'document':('receipt.'+ext,data,mime)},timeout=(10,60),allow_redirects=False)
        r.raise_for_status()
        if not r.json().get('ok'):raise RuntimeError('Telegram receipt rejected')
    def file(self,m):
        if m.get('photo'):
            f=m['photo'][-1];mime='image/jpeg'
        else:
            f=m.get('document',{});mime=f.get('mime_type')
        if not f or f.get('file_size',0)>8*1024*1024:raise ValueError('فایل نامعتبر یا بیش از ۸ مگابایت است.')
        meta=self.api('getFile',file_id=f['file_id']);path=meta['file_path']
        with self.http.get('https://api.telegram.org/file/bot'+self.token+'/'+path,timeout=(8,25),stream=True,allow_redirects=False) as r:
            r.raise_for_status();data=bytearray()
            for chunk in r.iter_content(65536):
                data.extend(chunk)
                if len(data)>8*1024*1024:raise ValueError('حجم رسید بیش از حد است.')
        return bytes(data),mime
    def handle(self,m):
        # No group/channel operations or unauthorized file retrieval.
        if m.get('chat',{}).get('type')!='private' or m.get('from',{}).get('id') not in self.admins or m['chat'].get('id')!=m['from']['id']:return
        chat=m['chat']['id'];actor='telegram:'+str(m['from']['id']);text=normalize(m.get('text','').strip())
        if text.split(' ',1)[0] in ('/start','/help') or text in ('لغو','بازگشت','داشبورد'):
            self.state.pop(chat,None);self.home(chat);return
        if text=='راهنما':
            self.state.pop(chat,None);self.send(chat,'❔ راهنمای مدیریت\n━━━━━━━━━━━━━━\n🛒 سفارش‌ها: مشاهده و تأیید رسید و صدور\n🧾 رسیدها: ثبت و مشاهده فایل\n📦 پلن‌ها: مدیریت قیمت و اعتبار\n👥 کاربران: مشاهده مصرف و تمدید\n🔒 اطلاعات محرمانه پنل فقط در وب‌پنل ثبت شوند.');return
        if text in ICONS:self.state.pop(chat,None)
        if m.get('photo') or m.get('document'):
            if self.state.get(chat)!='receipt.add':self.send(chat,'ابتدا دکمه ثبت رسید را بزنید.');return
            ref=m.get('caption','').strip()
            if not ref:raise ValueError('نام یا شماره سفارش را در توضیح فایل بنویسید.')
            data,mime=self.file(m);i=self.store.receipt(ref,data,mime,actor);self.state.pop(chat,None);self.send(chat,'رسید ثبت شد: #'+str(i));return
        action=self.state.pop(chat,None)
        if action:
            parts=[p.strip() for p in text.split('|')]
            expected={'plan.add':6,'plan.edit':7,'config.create':5,'config.manual':3,'user.usage':3,'user.adjust':5,'user.delete':4}
            if action in expected and len(parts)!=expected[action]:
                self.state[chat]=action
                self.send(chat,f'⚠️ ورودی باید {expected[action]} بخش داشته باشد که با | جدا شوند. دوباره وارد کنید.',[['لغو']]);return
            if action.startswith('order.inbound:'):
                oid=action.split(':',1)[1]
                try:
                    inbound=int(text)
                    if inbound<=0:raise ValueError('inbound')
                except ValueError:self.state[chat]=action;self.send(chat,'شناسه عددی معتبر وارد کنید.',[['لغو']]);return
                self.decide_order(chat,oid,'approve',inbound,actor);return
            elif action=='panel.test':
                res=self.store.test(int(text));msg='اتصال API تأیید شد: '+res.get('api','')
                if 'inbounds' in res:msg+='\n'+'\n'.join(str(i['id'])+' '+i['protocol']+' '+i['remark'] for i in res['inbounds'][:30])
            elif action in ('plan.add','plan.edit'):
                if action=='plan.edit':id,*parts=parts
                else:id=None
                name,tier,price,gb,days,panel=parts;self.store.add_plan(name,tier,price,gb,days,panel,actor,id);msg='پلن ذخیره شد.'
            elif action in ('plan.delete','panel.delete'):
                self.store.delete('plans' if action=='plan.delete' else 'panels',int(text),actor);msg='حذف شد.'
            elif action=='config.create':
                name,panel,gb,days,inbound=parts
                i,status=self.store.create(name,panel,gb,days,inbound,str(uuid.uuid4()),actor);msg=f'اشتراک #{i}: {status}'
                if status=='created':msg+='\n'+self.store.link(i)
                elif status=='uncertain':msg+='\nقبل از تکرار در پنل بررسی کنید.'
            elif action=='order.approve':
                if len(parts) not in (1,2):
                    self.state[chat]=action;self.send(chat,'شناسه سفارش | inbound (فقط Elite) را وارد کنید.',[['لغو']]);return
                oid,*rest=parts;self.decide_order(chat,oid,'approve',rest[0] if rest else None,actor);return
            elif action=='order.reject':self.decide_order(chat,text,'reject',None,actor);return
            elif action=='config.manual':
                name,tier,link=parts;msg='کانفیگ ثبت شد: #'+str(self.store.manual(name,tier,link,actor))
            elif action=='user.list':
                rows=self.store.users(int(text));msg='\n'.join(f"{r['ref']} | {r['name']} | inbound {r['inbound'] or '-'}" for r in rows[:30]) or 'کاربری پیدا نشد.'
                msg+='\nبرای مشاهده مصرف، تمدید و حذف از منوی کاربران استفاده کنید.'
            elif action=='user.usage':
                panel,ref,inbound=parts
                u=self.store.usage(panel,ref,inbound or None)
                msg=f"مصرف: {u['used_gb']:.2f} GB\nسقف: {u['limit_gb']:.2f} GB\nاعتبار: {u['expiry']}\nفعال: {u['enabled']}"
            elif action=='user.adjust':
                panel,ref,inbound,gb,days=parts
                _,msg=self.store.manage(panel,ref,inbound or None,'adjust',gb,days,str(uuid.uuid4()),actor)
            elif action=='user.delete':
                panel,ref,inbound,confirm=parts
                if confirm!='DELETE':raise ValueError('برای حذف باید DELETE را دقیق وارد کنید.')
                _,msg=self.store.manage(panel,ref,inbound or None,'delete',0,0,str(uuid.uuid4()),actor)
            elif action=='receipt.add':
                self.state[chat]=action;self.send(chat,'تصویر یا PDF را با شماره سفارش در توضیح ارسال کنید.',[['لغو']]);return
            elif action in ('receipt.approved','receipt.rejected'):
                self.store.receipt_status(int(text),action.split('.')[1],actor);msg='وضعیت رسید ثبت شد.'
            elif action=='receipt.view':
                self.send_saved_receipt(chat,int(text));self.send(chat,'🧾 فایل رسید ارسال شد.');return
            elif action=='order.view':
                self.send_order_receipt(chat,self.store.order_details(text));self.send(chat,'🧾 رسید سفارش ارسال شد.',[['مشاهده رسید سفارش'],['بازگشت']]);return
            else:raise ValueError('عملیات نامعتبر.')
            self.send(chat,msg);return
        actions={'مشاهده رسید سفارش':('order.view','شناسه کامل سفارش را وارد کنید.'),'تأیید سفارش اپ':('order.approve','شناسه سفارش | inbound (فقط Elite)؛ ابتدا رسید را در وب بررسی کنید.'),'رد سفارش اپ':('order.reject','شناسه سفارش را ارسال کنید.'),'فهرست کاربران':('user.list','شناسه پنل را ارسال کنید.'),'مصرف کاربر':('user.usage','شناسه پنل | email یا UUID | inbound (برای API جدید و Eco خالی)'),'تمدید و افزایش حجم':('user.adjust','شناسه پنل | email یا UUID | inbound (اختیاری) | GB اضافه | روز اضافه'),'حذف کاربر':('user.delete','شناسه پنل | email یا UUID | inbound (اختیاری) | DELETE'),'تست پنل':('panel.test','شناسه پنل را ارسال کنید.'),'حذف پنل':('panel.delete','شناسه پنل را برای حذف ارسال کنید.'),'پلن جدید':('plan.add','نام | Eco یا Elite | قیمت تومان | حجم GB | روز | شناسه پنل'),'ویرایش پلن':('plan.edit','شناسه پلن | نام | Eco یا Elite | قیمت | حجم | روز | شناسه پنل'),'حذف پلن':('plan.delete','شناسه پلن را ارسال کنید.'),'ساخت اشتراک':('config.create','نام | شناسه پنل | حجم GB | روز | inbound (برای Eco خالی)'),'کانفیگ دستی':('config.manual','نام | Eco یا Elite | لینک'),'ثبت رسید':('receipt.add','تصویر یا PDF رسید را با شماره سفارش در توضیح ارسال کنید.'),'تأیید رسید':('receipt.approved','شناسه رسید را ارسال کنید.'),'رد رسید':('receipt.rejected','شناسه رسید را ارسال کنید.'),'مشاهده رسید':('receipt.view','شناسه رسید را ارسال کنید.')}
        if text in actions:self.pending(chat,*actions[text]);return
        if text=='کاربران پنل':self.send(chat,'🖥 پنل‌های فروش\n━━━━━━━━━━━━━━\n'+(self.rows('panels') or 'پنلی ثبت نشده.'),[['فهرست کاربران','مصرف کاربر'],['تمدید و افزایش حجم','حذف کاربر'],['بازگشت']])
        elif text=='پنل‌ها':self.send(chat,'🖥 پنل‌های فروش\n━━━━━━━━━━━━━━\n'+(self.rows('panels') or 'پنلی ثبت نشده.'),[['تست پنل','حذف پنل'],['بازگشت']])
        elif text=='پلن‌ها':self.send(chat,'📦 پلن‌های فروش\n━━━━━━━━━━━━━━\n'+(self.rows('plans') or 'پلنی ثبت نشده.'),[['پلن جدید','ویرایش پلن','حذف پلن'],['بازگشت']])
        elif text=='سفارش‌های اپ':
            rows=self.store.order_list();rows.sort(key=lambda r:r['status']!='pending')
            content=compact_rows(rows,lambda r:f"{STATUS.get(r['status'],r['status'])} • {r['customer']}\n📦 {r['plan_name']} • {r['tier']}\n💳 {r['price']:,} تومان | رسید #{r['receipt_id']}\n🔖 {r['id']}")
            self.send(chat,'🛒 سفارش‌های اپلیکیشن\n━━━━━━━━━━━━━━\n'+(content or 'سفارشی وجود ندارد.'),[['مشاهده رسید سفارش'],['تأیید سفارش اپ','رد سفارش اپ'],['بازگشت']])
        elif text=='رسیدها':self.send(chat,'🧾 رسیدهای پرداخت\n━━━━━━━━━━━━━━\n'+(self.rows('receipts') or 'رسیدی ثبت نشده.'),[['ثبت رسید','مشاهده رسید'],['تأیید رسید','رد رسید'],['بازگشت']])
        elif text=='گزارش عملیات':self.send(chat,self.rows('audit') or 'عملیاتی ثبت نشده.')
        else:self.send(chat,'از دکمه‌های مدیریت استفاده کنید.')
    def run(self):
        offset=int(self.store.get_meta('telegram_offset','0'))
        try:
            webhook=self.api('getWebhookInfo') or {}
            if webhook.get('url'):LOG.warning('An active Telegram webhook conflicts with polling; disable it only if this bot is dedicated to IranPro.')
        except Exception:LOG.warning('Telegram bot startup connectivity check failed; polling will retry')
        # Separate HTTP session: slow receipt transfers must not block button callbacks.
        notifier=Bot(self.store,self.token,self.admins)
        threading.Thread(target=notifier.notify_loop,daemon=True,name='receipt-notifier').start()
        while True:
            try:
                for u in self.api('getUpdates',offset=offset,timeout=8,allowed_updates=['message','callback_query']) or []:
                    offset=u['update_id']+1;self.store.set_meta('telegram_offset',offset)
                    m=u.get('message',{})
                    if u.get('callback_query'):
                        self.callback(u['callback_query']);continue
                    try:self.handle(m)
                    except (ValueError,PanelError) as e:
                        if m.get('chat',{}).get('type')=='private' and m.get('from',{}).get('id') in self.admins:self.send(m['chat']['id'],str(e))
                    except Exception:
                        if m.get('chat',{}).get('type')=='private' and m.get('from',{}).get('id') in self.admins:self.send(m['chat']['id'],'عملیات ناموفق بود؛ قبل از تکرار وضعیت را بررسی کنید.')
            except Exception:
                now=time.monotonic()
                if now-self.poll_error_at>=60:
                    LOG.warning('Telegram polling failed; check connectivity, token or active webhook')
                    self.poll_error_at=now
                time.sleep(5)


