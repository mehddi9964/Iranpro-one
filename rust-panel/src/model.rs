use anyhow::{bail, Context, Result};
use chrono::{Days, NaiveDate, Utc};
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use std::collections::HashSet;
use uuid::Uuid;

pub const GIB: f64 = 1073741824.0;
#[derive(Clone, Debug, Serialize, Deserialize)]
pub struct User {
    pub uuid: String,
    pub name: String,
    pub comment: String,
    pub tier: String,
    pub enabled: bool,
    pub deleted: bool,
    pub quota_bytes: i64,
    pub used_bytes: i64,
    pub package_days: i64,
    pub start_date: Option<NaiveDate>,
    pub mode: String,
    pub last_reset: Option<NaiveDate>,
    pub telegram_id: Option<i64>,
    pub max_ips: Option<i64>,
    pub source: String,
}
impl User {
    pub fn active(&self, today: NaiveDate) -> bool {
        self.enabled && !self.deleted && self.used_bytes <= self.quota_bytes
            && self.package_days > 0
            && self.start_date.map_or(true, |s| (today-s).num_days() <= self.package_days)
    }
    pub fn expiry(&self) -> Option<NaiveDate> {
        self.start_date?.checked_add_days(Days::new(self.package_days.try_into().ok()?))
    }
}
pub fn today() -> NaiveDate { Utc::now().date_naive() }
fn date(v: Option<&Value>) -> Result<Option<NaiveDate>> {
    match v {
        None | Some(Value::Null) => Ok(None),
        Some(Value::String(s)) if s.is_empty() => Ok(None),
        Some(Value::String(s)) => Ok(Some(NaiveDate::parse_from_str(s.get(..10).context("invalid date")?, "%Y-%m-%d")?)),
        _ => bail!("invalid date"),
    }
}
fn number(v: &Value) -> Result<f64> {
    let n = v.as_f64().or_else(|| v.as_str().and_then(|x| x.parse().ok())).context("number required")?;
    if !n.is_finite() || n < 0.0 || n > i64::MAX as f64 / 2.0 { bail!("number out of range") }
    Ok(n)
}
fn bytes(row: &Value, gb: &str, raw: &str) -> Result<i64> {
    if let Some(v) = row.get(gb).filter(|x| !x.is_null()) {
        let n=number(v)?*GIB;
        if n>i64::MAX as f64/2.0 { bail!("traffic out of range") }
        Ok(n.round() as i64)
    } else {
        Ok(number(row.get(raw).context(format!("missing {gb}"))?)?.round() as i64)
    }
}
fn flag(row: &Value, k: &str, default: bool) -> Result<bool> {
    match row.get(k) {
        None|Some(Value::Null) => Ok(default),
        Some(Value::Bool(v)) => Ok(*v),
        Some(Value::Number(v)) if v.as_i64()==Some(0) => Ok(false),
        Some(Value::Number(v)) if v.as_i64()==Some(1) => Ok(true),
        _ => bail!("invalid {k}")
    }
}
fn optional_int(row: &Value, k: &str) -> Result<Option<i64>> {
    match row.get(k) {
        None|Some(Value::Null) => Ok(None),
        Some(v) => Ok(Some(v.as_i64().or_else(||v.as_str().and_then(|s|s.parse().ok())).context(format!("invalid {k}"))?))
    }
}
pub fn parse_backup(v: &Value) -> Result<Vec<User>> {
    let rows = v.as_array().or_else(|| v.get("users").and_then(Value::as_array)).context("expected Hiddify JSON users array")?;
    if rows.len()>100_000 { bail!("too many users") }
    let mut ids=HashSet::new();
    let mut out=Vec::with_capacity(rows.len());
    for (i,row) in rows.iter().enumerate() {
        let result=(|| -> Result<User> {
            let uuid=Uuid::parse_str(row.get("uuid").and_then(Value::as_str).context("missing UUID")?)?.to_string();
            if !ids.insert(uuid.clone()) { bail!("duplicate UUID") }
            let name=row.get("name").and_then(Value::as_str).unwrap_or("").trim().to_owned();
            if name.len()>512 { bail!("name too long") }
            let mode=row.get("mode").and_then(Value::as_str).unwrap_or("no_reset");
            if !["no_reset","daily","weekly","monthly","disable"].contains(&mode) { bail!("unsupported reset mode") }
            let days=optional_int(row,"package_days")?.context("missing package_days")?;
            if !(0..=36500).contains(&days) { bail!("invalid package_days") }
            Ok(User{uuid,name,comment:row.get("comment").and_then(Value::as_str).unwrap_or("").chars().take(4000).collect(),
                tier:"Eco".into(),enabled: flag(row,"enable",true)? && mode!="disable",deleted:flag(row,"deleted",false)?,
                quota_bytes:bytes(row,"usage_limit_GB","usage_limit")?,used_bytes:bytes(row,"current_usage_GB","current_usage")?,
                package_days:days,start_date:date(row.get("start_date"))?,mode:if mode=="disable" {"no_reset".into()}else{mode.into()},
                last_reset:date(row.get("last_reset_time"))?,telegram_id:optional_int(row,"telegram_id")?,
                max_ips:optional_int(row,"max_ips")?,source:"hiddify".into()})
        })().with_context(||format!("invalid user at row {}",i+1))?;
        out.push(result);
    }
    Ok(out)
}
pub fn new_user(name: String,tier: String,gb:f64,days:i64) -> Result<User> {
    if name.trim().is_empty() || name.len()>512 || !["Eco","Elite"].contains(&tier.as_str()) || !gb.is_finite() || gb<=0.0 || gb>1_000_000.0 || !(1..=36500).contains(&days) { bail!("invalid account") }
    Ok(User{uuid:Uuid::new_v4().to_string(),name,comment:String::new(),tier,enabled:true,deleted:false,quota_bytes:(gb*GIB).round() as i64,used_bytes:0,package_days:days,start_date:Some(today()),mode:"no_reset".into(),last_reset:None,telegram_id:None,max_ips:None,source:"local".into()})
}
/// Only explicitly selected inbounds are changed. All other config fields remain intact.
/// Existing clients on selected inbounds are replaced, so output must be staged, never applied to a live Hiddify instance blindly.
pub fn render_xray(mut template: Value, tags: &[String], tier: &str, users: &[User]) -> Result<Value> {
    if tags.is_empty() || !["Eco","Elite"].contains(&tier) { bail!("choose inbound tags and tier") }
    if users.iter().any(|u|u.tier==tier && u.active(today()) && u.mode!="no_reset"){bail!("active periodic-reset users require migration review before rendering")}
    let inbounds=template.get_mut("inbounds").and_then(Value::as_array_mut).context("missing inbounds")?;
    let mut found=HashSet::new();
    for inbound in inbounds {
        let tag=inbound.get("tag").and_then(Value::as_str).unwrap_or("").to_owned();
        if !tags.contains(&tag) { continue }
        if !found.insert(tag.clone()) { bail!("duplicate inbound tag") }
        let protocol=inbound.get("protocol").and_then(Value::as_str).unwrap_or("").to_owned();
        let settings=inbound.get_mut("settings").and_then(Value::as_object_mut).context("missing inbound settings")?;
        let old=settings.get("clients").and_then(Value::as_array).context("selected inbound must have clients array")?;
        let mut clients=Vec::new();
        if !["vless","vmess","trojan"].contains(&protocol.as_str()) { bail!("unsupported inbound protocol: {protocol}") }
        let flows:HashSet<&str>=old.iter().map(|u|u.get("flow").and_then(Value::as_str).unwrap_or("")).collect();
        if protocol=="vless" && flows.len()>1 { bail!("mixed VLESS flows require explicit migration") }
        let flow=flows.iter().next().copied().unwrap_or("").to_string();
        for user in users.iter().filter(|u|u.tier==tier && u.active(today()) && u.mode=="no_reset") {
            let key=if protocol=="trojan" {"password"} else {"id"};
            let existing=old.iter().find(|c|c.get(key).and_then(Value::as_str)==Some(user.uuid.as_str()));
            let mut c=existing.cloned().unwrap_or_else(||json!({}));
            let obj=c.as_object_mut().context("invalid existing client")?;
            obj.insert(key.into(),json!(user.uuid));
            obj.insert("email".into(),json!(user.uuid));
            if protocol=="vless" && !flow.is_empty(){obj.insert("flow".into(),json!(flow));}
            clients.push(c);
        }
        settings.insert("clients".into(),json!(clients));
    }
    if found.len()!=tags.iter().collect::<HashSet<_>>().len() { bail!("one or more inbound tags were not found") }
    Ok(template)
}
