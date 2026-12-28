import os, io, json, time, secrets, uuid, threading, base64, binascii
from collections import defaultdict,deque
from flask import Flask, request, session, redirect, abort, render_template, flash, send_file, url_for, jsonify
from werkzeug.security import check_password_hash
from store import Store
from connections import PanelError

PANEL_PAGES={'panels-elite':'Elite','panels-eco':'Eco'}

def create_app(store, password_hash, secret, secure=False):
    app=Flask(__name__);app.secret_key=secret
    app.config.update(MAX_CONTENT_LENGTH=9*1024*1024,SESSION_COOKIE_HTTPONLY=True,SESSION_COOKIE_SAMESITE='Strict',SESSION_COOKIE_SECURE=secure,PERMANENT_SESSION_LIFETIME=1800)
    failures=defaultdict(deque);lock=threading.Lock()
    def csrf():
        if not secrets.compare_digest(session.get('csrf',''),request.form.get('csrf','')) or not session.get('csrf'):abort(403)
    @app.before_request
    def guard():
        if request.endpoint in ('api_plans','api_order_create','api_order_status','api_order_upload'):return
        if request.endpoint not in ('login','static','health') and not session.get('admin'):return redirect(url_for('login'))
        if request.method=='POST':csrf()
    @app.errorhandler(413)
    def too_large(e):
        if request.path.startswith('/api/v1/'):return jsonify(error='receipt_too_large'),413
        return 'File too large',413
    @app.after_request
    def headers(r):
        r.headers['Cache-Control']='no-store'
        r.headers['X-Content-Type-Options']='nosniff'
        r.headers['X-Frame-Options']='DENY'
        r.headers['Referrer-Policy']='no-referrer'
        r.headers['Content-Security-Policy']="default-src 'self'; style-src 'self'; script-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'; img-src 'self' data:"
        return r
    @app.get('/healthz')
    def health():return 'iranpro-panel-v3.2.5'
    @app.route('/login',methods=['GET','POST'])
    def login():
        session.setdefault('csrf',secrets.token_urlsafe(32))
        if request.method=='POST':
            key=request.remote_addr or 'local';now=time.monotonic()
            with lock:
                q=failures[key]
                while q and now-q[0]>300:q.popleft()
                if len(q)>=5:return render_template('login.html',error='چند دقیقه دیگر دوباره تلاش کنید.'),429
                q.append(now)
            if check_password_hash(password_hash,request.form.get('password','')):
                with lock:failures.pop(key,None)
                session.clear();session.update(admin=True,csrf=secrets.token_urlsafe(32));session.permanent=True;return redirect('/')
            return render_template('login.html',error='رمز نامعتبر است.'),401
        return render_template('login.html')
    @app.post('/logout')
    def logout():session.clear();return redirect('/login')
    @app.get('/')
    def dashboard():
        page=request.args.get('page','overview')
        if page not in ('overview','panels','plans','receipts','configs','audit','orders',*PANEL_PAGES):page='overview'
        data={t:store.list(t) for t in ('panels','plans','receipts','configs','audit')}
        data['orders']=store.order_list() if page=='orders' else []
        stats=store.bot_stats() if page=='overview' else {}
        edit=None
        if request.args.get('edit'):
            if page=='panels':
                old=next((x for x in data['panels'] if str(x['id'])==request.args['edit']),None)
                if old:return redirect(url_for('dashboard',page='panels-'+old['tier'].lower(),edit=old['id']))
            elif page in PANEL_PAGES:
                edit=next((x for x in data['panels'] if str(x['id'])==request.args['edit'] and x['tier']==PANEL_PAGES[page]),None)
                if edit is None:abort(404)
            elif page=='plans':
                edit=next((x for x in data['plans'] if str(x['id'])==request.args['edit']),None)
        if page in PANEL_PAGES:
            data['panels']=[x for x in data['panels'] if x['tier']==PANEL_PAGES[page]]
        return render_template('dashboard.html',page=page,data=data,stats=stats,edit=edit,op_id=str(uuid.uuid4()))
    @app.post('/action')
    def action():
        f=request.form;op=f.get('op');page=f.get('page','overview')
        actor='web'
        try:
            if op in ('panel.save','panel.test','panel.delete'):
                tier=PANEL_PAGES.get(page)
                if not tier:raise ValueError('ابتدا بخش اختصاصی پنل را انتخاب کنید.')
                if f.get('id') and store.panel(f['id'])['tier']!=tier:raise ValueError('این پنل متعلق به سرویس دیگری است.')
            if op=='panel.save':
                old=store.panel(f['id']) if f.get('id') else {}
                if f.get('tier') not in (None,tier):raise ValueError('نوع سرویس با بخش انتخاب‌شده یکسان نیست.')
                if tier=='Elite' and bool(f.get('username'))!=bool(f.get('password')) and not f.get('elite_token'):raise ValueError('نام کاربری و رمز را با هم وارد کنید.')
                credential=(json.dumps({'token':f['elite_token']}) if f.get('elite_token') else json.dumps({'username':f['username'],'password':f['password']}) if f.get('username') and f.get('password') else '') if tier=='Elite' else f.get('api_key','')
                store.add_panel(f['name'],tier,f.get('url') or old.get('url',''),credential or old.get('credential',''),f.get('template') or old.get('sub_template',''),actor,f.get('id'))
                flash('پنل ذخیره شد.')
            elif op=='panel.test':
                result=store.test(f['id']);flash('اتصال API تأیید شد: '+result.get('api',''))
                if 'inbounds' in result:flash('Inbound: '+', '.join(str(x['id'])+' '+x['protocol']+' '+x['remark'] for x in result['inbounds'][:30]))
            elif op=='plan.save':store.add_plan(f['name'],f['tier'],f['price'],f['gb'],f['days'],f['panel_id'],actor,f.get('id'));flash('پلن ذخیره شد.')
            elif op in ('panel.delete','plan.delete'):store.delete('panels' if op=='panel.delete' else 'plans',f['id'],actor);flash('حذف شد.')
            elif op=='order.decide':
                status=store.order_decide(f['id'],f['decision'],f.get('inbound'),actor);flash('وضعیت سفارش: '+status)
            elif op=='receipt.add':
                file=request.files.get('receipt');data=file.read(8*1024*1024+1) if file and file.filename else None
                store.receipt(f['reference'],data,file.mimetype if data else None,actor);flash('رسید ثبت شد.')
            elif op in ('receipt.approved','receipt.rejected'):store.receipt_status(f['id'],op.split('.')[1],actor);flash('وضعیت رسید ثبت شد.')
            elif op=='config.manual':store.manual(f['name'],f['tier'],f['link'],actor);flash('کانفیگ ثبت شد.')
            elif op=='config.create':
                if f.get('plan'):
                    plan=next((p for p in store.list('plans') if str(p['id'])==f['plan']),None)
                    if not plan:raise ValueError('پلن پیدا نشد.')
                    panel_id,gb,days=plan['panel_id'],plan['gb'],plan['days']
                else:panel_id,gb,days=f['panel_id'],f['gb'],f['days']
                i,status=store.create(f['name'],panel_id,gb,days,f.get('inbound'),f['op_id'],actor)
                flash('اشتراک #'+str(i)+' — '+{'created':'ساخته شد؛ لینک در فهرست موجود است.','failed':'پنل درخواست را رد کرد.','uncertain':'نتیجه نامشخص؛ پیش از تکرار پنل را بررسی کنید.'}[status])
            else:abort(400)
        except (ValueError,PanelError) as e:flash(str(e),'error')
        except Exception:flash('عملیات انجام نشد. اطلاعات ورودی را بررسی کنید.','error')
        return redirect(url_for('dashboard',page=page))
    @app.get('/api/v1/plans')
    def api_plans():return jsonify(version=1,plans=store.catalog())
    @app.post('/api/v1/orders')
    def api_order_create():
        try:
            f=request.form;file=request.files.get('receipt')
            if not file:raise ValueError('رسید الزامی است.')
            oid=store.order_create(f['id'],f['token'],f['plan_id'],f['price'],f.get('customer',''),file.read(8*1024*1024+1),file.mimetype)
            return jsonify(id=oid,status='submitted',order_code=store.order_status(oid,f['token'])['order_code']),201
        except (ValueError,KeyError,TypeError):return jsonify(error='receipt_or_plan_invalid'),400
    @app.post('/api/v1/orders/upload')
    def api_order_upload():
        try:
            if request.content_length is None or request.content_length>100000:return jsonify(error='chunk_too_large'),413
            f=request.get_json(silent=True)
            if not isinstance(f,dict):return jsonify(error='invalid_json'),400
            raw=base64.b64decode(f['data'],validate=True)
            out=store.receive_part(f['id'],f['token'],f['index'],f['count'],raw,f['plan_id'],f['price'],f.get('customer',''),f['mime'],f['sha256'])
            return jsonify(out),201 if out['status']=='submitted' else 200
        except (ValueError,TypeError,KeyError,binascii.Error,OverflowError,AttributeError):return jsonify(error='receipt_or_plan_invalid'),400
    @app.get('/api/v1/orders/<oid>')
    def api_order_status(oid):
        try:return jsonify(store.order_status(oid,request.headers.get('Authorization','').removeprefix('Bearer ')))
        except (ValueError,TypeError):return jsonify(error='not_found'),404
    @app.get('/users')
    def users():
        panel_id=request.args.get('panel_id');panels=store.list('panels');rows=[];selected=None;error=None
        if panel_id:
            try:
                selected=next((x for x in panels if str(x['id'])==panel_id),None)
                if selected is None:raise ValueError('پنل یافت نشد.')
                rows=store.users(panel_id)
            except (ValueError,PanelError) as e:error=str(e)
            except Exception:error='دریافت کاربران ناموفق بود.'
        q=request.args.get('q','').strip().casefold()
        if q:rows=[r for r in rows if q in r['name'].casefold() or q in r['ref'].casefold()]
        return render_template('users.html',panels=panels,selected=selected,rows=rows[:200],total=len(rows),error=error,q=q)
    @app.get('/user')
    def user():
        panel_id=request.args.get('panel_id','');ref=request.args.get('ref','');inbound=request.args.get('inbound') or None
        try:
            panel=store.panel(panel_id);usage=store.usage(panel_id,ref,inbound)
        except (ValueError,PanelError) as e:flash(str(e),'error');return redirect(url_for('users',panel_id=panel_id))
        except Exception:flash('مصرف قابل دریافت نیست.','error');return redirect(url_for('users',panel_id=panel_id))
        return render_template('user.html',panel=panel,ref=ref,inbound=inbound,usage=usage,adjust_id=str(uuid.uuid4()),delete_id=str(uuid.uuid4()))
    @app.post('/user/action')
    def user_action():
        f=request.form;panel_id=f.get('panel_id','');ref=f.get('ref','');inbound=f.get('inbound') or None
        try:
            kind=f['kind']
            if kind=='delete' and f.get('confirm')!='DELETE':raise ValueError('برای حذف عبارت DELETE را بنویسید.')
            status,msg=store.manage(panel_id,ref,inbound,kind,f.get('gb'),f.get('days'),f['op_id'],'web')
            flash(msg,'message' if status=='done' else 'error')
            if kind=='delete' and status=='done':return redirect(url_for('users',panel_id=panel_id))
        except (ValueError,PanelError) as e:flash(str(e),'error')
        except Exception:flash('عملیات ناموفق بود.','error')
        return redirect(url_for('user',panel_id=panel_id,ref=ref,inbound=inbound or ''))
    @app.get('/receipt/<int:id>')
    def receipt_file(id):
        try:data,mime=store.receipt_file(id)
        except ValueError:abort(404)
        return send_file(io.BytesIO(data),mimetype=mime,as_attachment=True,download_name='receipt-'+str(id)+{'image/png':'.png','image/jpeg':'.jpg','application/pdf':'.pdf'}[mime])
    @app.get('/config/<int:id>')
    def config_link(id):
        try:link=store.link(id)
        except ValueError:abort(404)
        return render_template('link.html',link=link)
    return app

if __name__=='__main__':
    from waitress import serve
    from bot import Bot
    store=Store(os.environ['DB'],os.environ['DATA_KEY'].encode())
    app=create_app(store,os.environ['ADMIN_HASH'],os.environ['SESSION_KEY'],os.getenv('SECURE_COOKIE')=='1')
    token=os.getenv('BOT_TOKEN','');admins={int(x) for x in os.getenv('BOT_ADMINS','').split(',') if x.strip()}
    if token and admins:threading.Thread(target=Bot(store,token,admins).run,daemon=True).start()
    serve(app,host='127.0.0.1',port=int(os.getenv('PORT','8081')),threads=6)


