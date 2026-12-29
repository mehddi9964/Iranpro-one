mod model;
mod store;
use axum::{extract::{DefaultBodyLimit,Multipart,Path,Query,State},http::{header,HeaderMap,StatusCode},response::{Html,IntoResponse,Response},routing::{get,post},Json,Router};
use serde::Deserialize;
use serde_json::{json,Value};
use std::{sync::Arc,net::SocketAddr};
use subtle::ConstantTimeEq;
use store::{Store,Plan};
use anyhow::{Context,Result};
use tokio::time::{sleep,Duration};

#[derive(Clone)]
struct App { store:Store, token:Arc<String> }
struct ApiError(anyhow::Error);
impl IntoResponse for ApiError {
    fn into_response(self)->Response { (StatusCode::BAD_REQUEST,Json(json!({"error":self.0.to_string()}))).into_response() }
}
impl<E:Into<anyhow::Error>> From<E> for ApiError {fn from(e:E)->Self{Self(e.into())}}
type ApiResult=Result<Json<Value>,ApiError>;
fn auth(s:&App,h:&HeaderMap)->Result<(),ApiError>{
    let supplied=h.get(header::AUTHORIZATION).and_then(|v|v.to_str().ok()).and_then(|v|v.strip_prefix("Bearer ")).unwrap_or("");
    use sha2::{Sha256,Digest};
    if !bool::from(Sha256::digest(supplied).ct_eq(&Sha256::digest(s.token.as_bytes()))) {return Err(ApiError(anyhow::anyhow!("authentication required")))}
    Ok(())
}
async fn security(req:axum::extract::Request,next:axum::middleware::Next)->Response{
    let mut r=next.run(req).await;let h=r.headers_mut();
    h.insert(header::CACHE_CONTROL,header::HeaderValue::from_static("no-store"));
    h.insert(header::X_CONTENT_TYPE_OPTIONS,header::HeaderValue::from_static("nosniff"));
    h.insert(header::X_FRAME_OPTIONS,header::HeaderValue::from_static("DENY"));
    h.insert(header::REFERRER_POLICY,header::HeaderValue::from_static("no-referrer"));
    h.insert(header::CONTENT_SECURITY_POLICY,header::HeaderValue::from_static("default-src 'self'; script-src 'self'; style-src 'self'; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'"));
    r
}
async fn index()->Html<&'static str>{Html(include_str!("../static/index.html"))}
async fn script()->impl IntoResponse{([(header::CONTENT_TYPE,"application/javascript; charset=utf-8")],include_str!("../static/app.js"))}
async fn css()->impl IntoResponse{([(header::CONTENT_TYPE,"text/css; charset=utf-8")],include_str!("../static/style.css"))}
async fn users(State(s):State<App>,h:HeaderMap)->ApiResult{auth(&s,&h)?;let users=s.store.users()?;let today=model::today();let data:Vec<_>=users.into_iter().map(|u|{let a=u.active(today);let exp=u.expiry();let mut v=serde_json::to_value(u).unwrap();v["active"]=json!(a);v["expiry"]=json!(exp);v}).collect();Ok(Json(json!(data)))}
#[derive(Deserialize)]struct Create{name:String,tier:String,gb:f64,days:i64}
async fn create(State(s):State<App>,h:HeaderMap,Json(v):Json<Create>)->ApiResult{auth(&s,&h)?;let u=model::new_user(v.name,v.tier,v.gb,v.days)?;s.store.create(&u,"web")?;Ok(Json(json!({"uuid":u.uuid,"status":"staged"})))}
#[derive(Deserialize)]struct Modify{action:String,gb:Option<f64>,days:Option<i64>}
async fn modify(State(s):State<App>,h:HeaderMap,Path(id):Path<String>,Json(v):Json<Modify>)->ApiResult{auth(&s,&h)?;Ok(Json(json!(s.store.modify(&id,&v.action,v.gb,v.days,"web")?)))}
#[derive(Deserialize)]struct ImportQuery{#[serde(default)]apply:bool}
async fn import(State(s):State<App>,h:HeaderMap,Query(q):Query<ImportQuery>,Json(v):Json<Value>)->ApiResult{auth(&s,&h)?;let u=model::parse_backup(&v)?;Ok(Json(s.store.import(&u,q.apply)?))}
async fn plans(State(s):State<App>,h:HeaderMap)->ApiResult{auth(&s,&h)?;Ok(Json(json!(s.store.plans()?)))}
async fn save_plan(State(s):State<App>,h:HeaderMap,Json(p):Json<Plan>)->ApiResult{auth(&s,&h)?;Ok(Json(json!({"id":s.store.save_plan(p,"web")?})))}
async fn orders(State(s):State<App>,h:HeaderMap)->ApiResult{auth(&s,&h)?;Ok(Json(json!(s.store.orders()?)))}
async fn upload(State(s):State<App>,h:HeaderMap,mut m:Multipart)->ApiResult{
    auth(&s,&h)?;let mut customer=String::new();let mut plan=0;let mut mime=String::new();let mut data=vec![];
    while let Some(f)=m.next_field().await?{
        match f.name().unwrap_or(""){"customer"=>customer=f.text().await?,"plan_id"=>plan=f.text().await?.parse::<i64>()?,"receipt"=>{mime=f.content_type().unwrap_or("").to_string();data=f.bytes().await?.to_vec()},_=>{}}
    }
    Ok(Json(json!({"id":s.store.receipt(&customer,plan,&mime,&data,"web")?})))
}
#[derive(Deserialize)]struct Decide{approve:bool}
async fn decide(State(s):State<App>,h:HeaderMap,Path(id):Path<i64>,Json(v):Json<Decide>)->ApiResult{auth(&s,&h)?;Ok(Json(s.store.decide(id,v.approve,"web")?))}
async fn receipt_file(State(s):State<App>,h:HeaderMap,Path(id):Path<i64>)->Result<Response,ApiError>{auth(&s,&h)?;let(mime,data)=s.store.receipt_file(id)?;Ok(([(header::CONTENT_TYPE,mime),(header::CONTENT_DISPOSITION,"attachment".to_owned())],data).into_response())}
async fn audit(State(s):State<App>,h:HeaderMap)->ApiResult{auth(&s,&h)?;Ok(Json(json!(s.store.audit_log()?)))}
#[derive(Deserialize)]struct Render{template:Value,tags:Vec<String>,tier:String}
async fn render(State(s):State<App>,h:HeaderMap,Json(v):Json<Render>)->ApiResult{
    auth(&s,&h)?;Ok(Json(model::render_xray(v.template,&v.tags,&v.tier,&s.store.users()?)?))
}
async fn health()->Json<Value>{Json(json!({"status":"ok","version":env!("CARGO_PKG_VERSION"),"mode":"staging"}))}

async fn telegram(store:Store,token:String,admins:Vec<i64>) {
    let client=match reqwest::Client::builder().timeout(Duration::from_secs(40)).build(){Ok(c)=>c,Err(_)=>return};
    let base=format!("https://api.telegram.org/bot{token}");
    let mut offset=0i64;
    loop {
        let response=client.post(format!("{base}/getUpdates")).json(&json!({"offset":offset,"timeout":25,"allowed_updates":["message"]})).send().await;
        let v=match response{Ok(r)=>r.json::<Value>().await.ok(),Err(_)=>None};
        let Some(v)=v else{sleep(Duration::from_secs(5)).await;continue};
        if v["ok"]!=true{sleep(Duration::from_secs(15)).await;continue;}
        let Some(updates)=v["result"].as_array() else{sleep(Duration::from_secs(5)).await;continue};
        for update in updates {
            let Some(update_id)=update["update_id"].as_i64() else{continue};offset=offset.max(update_id+1);if !store.claim_update(update_id).unwrap_or(false){continue}
            let m=&update["message"];
            let Some(id)=m["from"]["id"].as_i64() else{continue};
            if !admins.contains(&id)||m["chat"]["type"]!="private"||m["chat"]["id"].as_i64()!=Some(id){continue}
            let Some(t)=m["text"].as_str() else{continue};
            let mut args=t.split_whitespace();
            let command=args.next().unwrap_or("").split('@').next().unwrap_or("");
            if command=="/receipt" {
                if let Some(n)=args.next().and_then(|x|x.parse::<i64>().ok()){
                    if let Ok((mime,data))=store.receipt_file(n){
                        if let Ok(part)=reqwest::multipart::Part::bytes(data).file_name(format!("receipt-{n}")).mime_str(&mime){
                            let form=reqwest::multipart::Form::new().text("chat_id",id.to_string()).part("document",part);
                            let _=client.post(format!("{base}/sendDocument")).multipart(form).send().await;continue
                        }
                    }
                }
            }
            let answer=(||->Result<String>{
                Ok(match command {
                    "/start"|"/help"=>"IranPro One\n/users — کاربران\n/plans — پلن‌ها\n/pending — رسیدهای در انتظار\n/receipt ID — فایل رسید\n/approve ID — تایید و ایجاد کاربر در مرحله آماده‌سازی\n/reject ID — رد رسید\n/create Eco 50 30 Name — ساخت کاربر\n/addplan Eco 50 30 100000 Name — ساخت پلن".into(),
                    "/users"=>{let u=store.users()?;format!("Users: {} | Active: {} (database only)",u.len(),u.iter().filter(|x|x.active(model::today())).count())},
                    "/plans"=>store.plans()?.iter().take(30).map(|p|format!("#{} {} {} {}GB {}d {}",p.id.unwrap_or(0),p.name,p.tier,p.gb,p.days,p.price)).collect::<Vec<_>>().join("\n"),
                    "/pending"=>store.orders()?.iter().filter(|o|o["status"]=="pending").take(30).map(|o|format!("#{} {}",o["id"],o["customer"].as_str().unwrap_or(""))).collect::<Vec<_>>().join("\n"),
                    "/approve"|"/reject"=>{let n=args.next().context("missing ID")?.parse::<i64>()?;store.decide(n,command=="/approve",&format!("telegram:{id}"))?.to_string()},
                    "/create"|"/addplan"=>{let tier=args.next().context("tier")?.to_owned();let gb=args.next().context("GB")?.parse::<f64>()?;let days=args.next().context("days")?.parse::<i64>()?;if command=="/create"{let u=model::new_user(args.collect::<Vec<_>>().join(" "),tier,gb,days)?;store.create(&u,&format!("telegram:{id}"))?;format!("Staged: {}",u.uuid)}else{let price=args.next().context("price")?.parse::<i64>()?;let p=Plan{id:None,name:args.collect::<Vec<_>>().join(" "),tier,gb,days,price};format!("Plan #{}",store.save_plan(p,&format!("telegram:{id}"))?)}},
                    _=>"Unknown command. /help".into()
                })
            })().unwrap_or_else(|_|"عملیات انجام نشد؛ ورودی را بررسی کنید.".into());
            let text:String=if answer.is_empty(){"موردی پیدا نشد.".into()}else{answer.chars().take(3800).collect()};
            let _=client.post(format!("{base}/sendMessage")).json(&json!({"chat_id":id,"text":text})).send().await;
        }
    }
}
#[tokio::main]
async fn main()->Result<()>{
    let token=std::env::var("ADMIN_TOKEN").context("ADMIN_TOKEN is required (random 32+ characters)")?;
    anyhow::ensure!(token.len()>=32,"ADMIN_TOKEN must be at least 32 characters");
    let path=std::env::var("DB_PATH").unwrap_or_else(|_|"data/iranpro.db".into());
    let p=std::path::Path::new(&path);if let Some(dir)=p.parent().filter(|p|!p.as_os_str().is_empty()){std::fs::create_dir_all(dir)?}
    let s=Store::open(p)?;
    #[cfg(unix)] {use std::os::unix::fs::PermissionsExt;std::fs::set_permissions(p,std::fs::Permissions::from_mode(0o600))?;}
    if let Ok(bot)=std::env::var("TELEGRAM_TOKEN"){
        if !bot.is_empty(){let admins=std::env::var("TELEGRAM_ADMINS").unwrap_or_default().split(',').filter_map(|x|x.trim().parse::<i64>().ok()).collect::<Vec<_>>();anyhow::ensure!(!admins.is_empty(),"Telegram admin IDs required");tokio::spawn(telegram(s.clone(),bot,admins));}
    }
    let app=Router::new().route("/",get(index)).route("/app.js",get(script)).route("/style.css",get(css)).route("/healthz",get(health))
        .route("/api/users",get(users).post(create)).route("/api/users/{id}",post(modify))
        .route("/api/import/hiddify",post(import)).route("/api/plans",get(plans).post(save_plan))
        .route("/api/orders",get(orders).post(upload)).route("/api/orders/{id}",post(decide)).route("/api/orders/{id}/receipt",get(receipt_file))
        .route("/api/audit",get(audit)).route("/api/core/render",post(render)).layer(DefaultBodyLimit::max(32*1024*1024))
        .layer(axum::middleware::from_fn(security)).with_state(App{store:s,token:Arc::new(token)});
    let address:SocketAddr=std::env::var("LISTEN").unwrap_or_else(|_|"127.0.0.1:8082".into()).parse()?;
    anyhow::ensure!(address.ip().is_loopback(),"LISTEN must use loopback; configure HTTPS reverse proxy");
    let listener=tokio::net::TcpListener::bind(address).await?;
    println!("IranPro One Rust panel listening on {address} (staging)");
    axum::serve(listener,app).await?;Ok(())
}

#[cfg(test)]
mod tests{
    use super::*;
    #[test]fn backup_and_render(){
        let id="cbd78516-d92e-40f3-b3f5-9d9990fbc591";
        let backup=json!({"users":[{"uuid":id,"name":"کاربر","usage_limit_GB":50,"current_usage_GB":12.5,"package_days":30,"enable":true,"mode":"no_reset"}]});
        let users=model::parse_backup(&backup).unwrap();assert_eq!(users[0].uuid,id);assert_eq!(users[0].used_bytes,13421772800);assert_eq!(users[0].start_date,None);
        let x=model::render_xray(json!({"inbounds":[{"tag":"eco","protocol":"vless","settings":{"clients":[],"decryption":"none"}}],"outbounds":[]}),&["eco".into()],"Eco",&users).unwrap();
        assert_eq!(x["inbounds"][0]["settings"]["clients"][0]["id"],id);
        assert!(model::parse_backup(&json!({"users":[backup["users"][0].clone(),backup["users"][0].clone()]})).is_err());
    }
    #[test]fn migration_and_approval_are_idempotent(){
        let path=std::env::temp_dir().join(format!("iranpro-test-{}.db",uuid::Uuid::new_v4()));
        let s=Store::open(&path).unwrap();let u=model::new_user("test".into(),"Eco".into(),10.,30).unwrap();
        assert_eq!(s.import(&[u.clone()],false).unwrap()["new"],1);assert!(s.users().unwrap().is_empty());
        s.import(&[u.clone()],true).unwrap();assert_eq!(s.import(&[u],true).unwrap()["duplicates_skipped"],1);
        let plan=s.save_plan(Plan{id:None,name:"test".into(),tier:"Eco".into(),gb:10.,days:30,price:100},"test").unwrap();
        let order=s.receipt("buyer",plan,"application/pdf",b"%PDF-test","test").unwrap();let a=s.decide(order,true,"test").unwrap();let b=s.decide(order,true,"test").unwrap();assert_eq!(a["uuid"],b["uuid"]);assert_eq!(s.users().unwrap().len(),2);let _=std::fs::remove_file(path);
    }
}
