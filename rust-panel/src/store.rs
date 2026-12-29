use anyhow::{bail,Context,Result};
use rusqlite::{params,Connection,OptionalExtension};
use serde::{Deserialize,Serialize};
use serde_json::{json,Value};
use std::path::Path;
use crate::model::{User,new_user,today,GIB};

#[derive(Clone,Serialize,Deserialize)]
pub struct Plan { pub id:Option<i64>,pub name:String,pub tier:String,pub gb:f64,pub days:i64,pub price:i64 }
#[derive(Clone)]
pub struct Store { path:std::path::PathBuf }
impl Store {
    pub fn open(path:impl AsRef<Path>)->Result<Self>{
        let s=Self{path:path.as_ref().to_owned()};
        let d=s.db()?;
        d.execute_batch("PRAGMA journal_mode=WAL;
        CREATE TABLE IF NOT EXISTS users(uuid TEXT PRIMARY KEY, payload TEXT NOT NULL);
        CREATE TABLE IF NOT EXISTS plans(id INTEGER PRIMARY KEY,name TEXT NOT NULL,tier TEXT NOT NULL,gb REAL NOT NULL,days INTEGER NOT NULL,price INTEGER NOT NULL);
        CREATE TABLE IF NOT EXISTS orders(id INTEGER PRIMARY KEY, customer TEXT NOT NULL, plan TEXT NOT NULL, receipt BLOB NOT NULL,mime TEXT NOT NULL,status TEXT NOT NULL DEFAULT 'pending',uuid TEXT UNIQUE,created TEXT DEFAULT CURRENT_TIMESTAMP);
        CREATE TABLE IF NOT EXISTS telegram_updates(id INTEGER PRIMARY KEY);
        CREATE TABLE IF NOT EXISTS audit(id INTEGER PRIMARY KEY,actor TEXT NOT NULL,event TEXT NOT NULL,detail TEXT NOT NULL,created TEXT DEFAULT CURRENT_TIMESTAMP);")?;
        Ok(s)
    }
    fn db(&self)->Result<Connection>{let d=Connection::open(&self.path)?;d.busy_timeout(std::time::Duration::from_secs(8))?;Ok(d)}
    fn audit(d:&Connection,actor:&str,event:&str,detail:&str)->Result<()> { d.execute("INSERT INTO audit(actor,event,detail) VALUES(?,?,?)",params![actor,event,detail])?;Ok(()) }
    pub fn claim_update(&self,id:i64)->Result<bool>{Ok(self.db()?.execute("INSERT OR IGNORE INTO telegram_updates VALUES(?)",[id])?==1)}
    pub fn users(&self)->Result<Vec<User>>{
        let d=self.db()?;let mut q=d.prepare("SELECT payload FROM users ORDER BY uuid")?;
        let rows=q.query_map([],|r|r.get::<_,String>(0))?;
        let mut result=Vec::new();for row in rows{result.push(serde_json::from_str(&row?)?)}Ok(result)
    }
    pub fn import(&self,users:&[User],apply:bool)->Result<Value>{
        let mut d=self.db()?; let tx=d.transaction_with_behavior(rusqlite::TransactionBehavior::Immediate)?;
        let mut inserted=0;let mut skipped=0;let mut reset=0;let mut inactive=0;let mut unstarted=0;
        for u in users{
            let exists:bool=tx.query_row("SELECT EXISTS(SELECT 1 FROM users WHERE uuid=?)",[&u.uuid],|r|r.get(0))?;
            if exists{skipped+=1;continue}
            inserted+=1;if !u.active(today()){inactive+=1}if u.mode!="no_reset"{reset+=1}if u.start_date.is_none(){unstarted+=1}
            if apply{tx.execute("INSERT INTO users VALUES(?,?)",params![u.uuid,serde_json::to_string(u)?])?;}
        }
        if apply{Self::audit(&tx,"web","hiddify.import",&format!("inserted={inserted}; skipped={skipped}"))?;tx.commit()?;}
        Ok(json!({"applied":apply,"total":users.len(),"new":inserted,"duplicates_skipped":skipped,"inactive":inactive,"reset_mode_requires_review":reset,"unstarted":unstarted}))
    }
    pub fn create(&self,u:&User,actor:&str)->Result<()>{
        let mut d=self.db()?;let tx=d.transaction()?;tx.execute("INSERT INTO users VALUES(?,?)",params![u.uuid,serde_json::to_string(u)?])?;Self::audit(&tx,actor,"user.create",&u.uuid)?;tx.commit()?;Ok(())
    }
    pub fn modify(&self,id:&str,action:&str,gb:Option<f64>,days:Option<i64>,actor:&str)->Result<User>{
        let mut d=self.db()?;let tx=d.transaction_with_behavior(rusqlite::TransactionBehavior::Immediate)?;
        let payload:String=tx.query_row("SELECT payload FROM users WHERE uuid=?",[id],|r|r.get(0)).optional()?.context("user not found")?;
        let mut u:User=serde_json::from_str(&payload)?;
        match action {
            "enable"=>{if u.deleted{bail!("deleted user cannot be enabled")}u.enabled=true},
            "disable"=>u.enabled=false,
            "delete"=>{u.deleted=true;u.enabled=false},
            "renew"=>{if u.deleted{bail!("deleted user")};let n=days.unwrap_or(0);let g=gb.unwrap_or(0.0);if !(0..=36500).contains(&n)||!g.is_finite()||!(0.0..=1_000_000.0).contains(&g)||(n==0&&g==0.0){bail!("invalid renewal")}
                if n>0 {let remaining=u.expiry().map(|e|(e-today()).num_days().max(0)).unwrap_or(u.package_days);u.start_date=Some(today());u.package_days=remaining.checked_add(n).context("days overflow")?;}
                u.quota_bytes=u.quota_bytes.checked_add((g*GIB).round() as i64).context("quota overflow")?;},
            _=>bail!("invalid action")
        }
        tx.execute("UPDATE users SET payload=? WHERE uuid=?",params![serde_json::to_string(&u)?,id])?;Self::audit(&tx,actor,&format!("user.{action}"),id)?;tx.commit()?;Ok(u)
    }
    pub fn plans(&self)->Result<Vec<Plan>>{
        let d=self.db()?;let mut q=d.prepare("SELECT id,name,tier,gb,days,price FROM plans ORDER BY id")?;
        let rows=q.query_map([],|r|Ok(Plan{id:Some(r.get(0)?),name:r.get(1)?,tier:r.get(2)?,gb:r.get(3)?,days:r.get(4)?,price:r.get(5)?}))?;
        Ok(rows.collect::<rusqlite::Result<Vec<_>>>()?)
    }
    pub fn save_plan(&self,p:Plan,actor:&str)->Result<i64>{
        new_user(p.name.clone(),p.tier.clone(),p.gb,p.days)?;
        if p.price<0 {bail!("invalid price")}
        let mut d=self.db()?;let tx=d.transaction()?;
        let id=if let Some(id)=p.id{if tx.execute("UPDATE plans SET name=?,tier=?,gb=?,days=?,price=? WHERE id=?",params![p.name,p.tier,p.gb,p.days,p.price,id])?!=1{bail!("plan not found")}id}else{tx.execute("INSERT INTO plans(name,tier,gb,days,price) VALUES(?,?,?,?,?)",params![p.name,p.tier,p.gb,p.days,p.price])?;tx.last_insert_rowid()};
        Self::audit(&tx,actor,"plan.save",&id.to_string())?;tx.commit()?;Ok(id)
    }
    pub fn receipt(&self,customer:&str,id:i64,mime:&str,data:&[u8],actor:&str)->Result<i64>{
        if customer.trim().is_empty()||customer.len()>512||data.is_empty()||data.len()>8*1024*1024{bail!("invalid receipt")}
        let valid=match mime{"image/jpeg"=>data.starts_with(&[0xff,0xd8,0xff]),"image/png"=>data.starts_with(b"\x89PNG\r\n\x1a\n"),"application/pdf"=>data.starts_with(b"%PDF-"),_=>false};
        if !valid{bail!("unsupported receipt format")}
        let plan=self.plans()?.into_iter().find(|x|x.id==Some(id)).context("plan not found")?;
        let mut d=self.db()?;let tx=d.transaction()?;tx.execute("INSERT INTO orders(customer,plan,receipt,mime) VALUES(?,?,?,?)",params![customer,serde_json::to_string(&plan)?,data,mime])?;let id=tx.last_insert_rowid();Self::audit(&tx,actor,"receipt.create",&id.to_string())?;tx.commit()?;Ok(id)
    }
    pub fn orders(&self)->Result<Vec<Value>>{
        let d=self.db()?;let mut q=d.prepare("SELECT id,customer,plan,status,uuid,created FROM orders ORDER BY id DESC LIMIT 1000")?;
        let rows=q.query_map([],|r|Ok((r.get::<_,i64>(0)?,r.get::<_,String>(1)?,r.get::<_,String>(2)?,r.get::<_,String>(3)?,r.get::<_,Option<String>>(4)?,r.get::<_,String>(5)?)))?;
        let mut result=vec![];for r in rows{let(id,customer,p,status,uuid,created)=r?;result.push(json!({"id":id,"customer":customer,"plan":serde_json::from_str::<Plan>(&p)?,"status":status,"uuid":uuid,"created":created}));}Ok(result)
    }
    pub fn receipt_file(&self,id:i64)->Result<(String,Vec<u8>)>{Ok(self.db()?.query_row("SELECT mime,receipt FROM orders WHERE id=?",[id],|r|Ok((r.get(0)?,r.get(1)?)))?)}
    pub fn decide(&self,id:i64,approve:bool,actor:&str)->Result<Value>{
        let mut d=self.db()?;let tx=d.transaction_with_behavior(rusqlite::TransactionBehavior::Immediate)?;
        let (customer,p,status,uuid):(String,String,String,Option<String>)=tx.query_row("SELECT customer,plan,status,uuid FROM orders WHERE id=?",[id],|r|Ok((r.get(0)?,r.get(1)?,r.get(2)?,r.get(3)?)))?;
        if status!="pending"{return Ok(json!({"status":status,"uuid":uuid,"unchanged":true}))}
        let (status,uuid)=if approve{let p:Plan=serde_json::from_str(&p)?;let u=new_user(customer,p.tier,p.gb,p.days)?;tx.execute("INSERT INTO users VALUES(?,?)",params![u.uuid,serde_json::to_string(&u)?])?;("approved_staged",Some(u.uuid))}else{("rejected",None)};
        tx.execute("UPDATE orders SET status=?,uuid=? WHERE id=?",params![status,uuid,id])?;Self::audit(&tx,actor,"receipt.decide",&format!("{id}:{status}"))?;tx.commit()?;Ok(json!({"status":status,"uuid":uuid}))
    }
    pub fn audit_log(&self)->Result<Vec<Value>>{
        let d=self.db()?;let mut q=d.prepare("SELECT actor,event,detail,created FROM audit ORDER BY id DESC LIMIT 200")?;
        let rows=q.query_map([],|r|Ok(json!({"actor":r.get::<_,String>(0)?,"event":r.get::<_,String>(1)?,"detail":r.get::<_,String>(2)?,"created":r.get::<_,String>(3)?})))?;
        Ok(rows.collect::<rusqlite::Result<Vec<_>>>()?)
    }
}
