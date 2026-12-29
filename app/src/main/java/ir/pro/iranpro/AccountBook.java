package ir.pro.iranpro;
import java.util.*;
import org.json.*;

/** One atomic encrypted document; each account owns its quota, nodes and selection. */
final class AccountBook {
 final JSONObject root;
 AccountBook(JSONObject raw)throws Exception{
  if(raw==null)root=Profiles.obj("schema",2,"active","","accounts",new JSONArray());
  else if(raw.has("accounts"))root=new JSONObject(raw.toString());
  else {root=Profiles.obj("schema",2,"active","","accounts",new JSONArray());
   if(raw.optJSONArray("profiles")!=null&&raw.getJSONArray("profiles").length()>0){
    JSONObject old=new JSONObject(raw.toString());old.put("id","legacy");old.put("name","اشتراک قبلی");old.put("tier","unknown");old.put("order","");accounts().put(old);root.put("active",old.getString("id"));
   }
  }
  if(active()==null&&accounts().length()>0)root.put("active",accounts().getJSONObject(0).getString("id"));
 }
 JSONArray accounts(){return root.optJSONArray("accounts");}
 JSONObject find(String id){for(int i=0;i<accounts().length();i++){JSONObject a=accounts().optJSONObject(i);if(a!=null&&id.equals(a.optString("id")))return a;}return null;}
 JSONObject active(){return find(root.optString("active"));}
 String activeId(){return root.optString("active");}
 static String tier(String value){return "eco".equalsIgnoreCase(value)?"eco":"elite".equalsIgnoreCase(value)?"elite":"unknown";}
 static String tierLabel(String x){return "eco".equals(x)?"IranPro Eco":"elite".equals(x)?"IranPro Elite":"اشتراک شخصی";}
 JSONObject match(String source,String order,JSONArray nodes){
  for(int i=0;i<accounts().length();i++){JSONObject a=accounts().optJSONObject(i);if(a==null)continue;
   if(!order.isEmpty()&&order.equals(a.optString("order")))return a;
   if(!source.isEmpty()&&source.equals(a.optString("source")))return a;
   if(source.isEmpty()&&nodes!=null&&a.optString("source").isEmpty()&&nodes.toString().equals(String.valueOf(a.optJSONArray("profiles"))))return a;
  }return null;
 }
 boolean hasSource(String source){return !source.isEmpty()&&match(source,"",null)!=null;}
 static JSONObject snapshot(ArrayList<Profiles.Profile> list,String source,int selected,Profiles.Quota q)throws Exception{
  JSONArray arr=new JSONArray();for(Profiles.Profile p:list)arr.put(Profiles.obj("label",p.label,"type",p.type,"host",p.host,"port",p.port,"outbound",p.outbound));
  return Profiles.obj("profiles",arr,"source",source,"selected",selected,"upload",q.upload,"download",q.download,"total",q.total,"expire",q.expire,"updated",q.updated);
 }
 static ArrayList<Profiles.Profile> nodes(JSONObject a)throws Exception{
  ArrayList<Profiles.Profile> out=new ArrayList<>();if(a==null)return out;JSONArray arr=a.getJSONArray("profiles");
  for(int i=0;i<arr.length();i++){JSONObject p=arr.getJSONObject(i);out.add(new Profiles.Profile(p.getString("label"),p.getString("type"),p.getString("host"),p.getInt("port"),p.getJSONObject("outbound")));}return out;
 }
 static Profiles.Quota quota(JSONObject a){Profiles.Quota q=new Profiles.Quota();if(a!=null){q.upload=a.optLong("upload",-1);q.download=a.optLong("download",-1);q.total=a.optLong("total",-1);q.expire=a.optLong("expire",-1);q.updated=a.optLong("updated",0);}return q;}
 String put(JSONObject snapshot,String id,String name,String tier,String order,boolean activate)throws Exception{
  JSONObject a=find(id);if(a==null)a=match(snapshot.optString("source"),order,snapshot.optJSONArray("profiles"));
  if(a!=null){id=a.getString("id");if(name.isEmpty())name=a.optString("name");if("unknown".equals(tier))tier=a.optString("tier","unknown");if(order.isEmpty())order=a.optString("order");}
  else {if(accounts().length()>=20)throw new IllegalStateException("Account limit");id=UUID.randomUUID().toString();}
  if(name.isEmpty())name=tierLabel(tier)+" "+(accounts().length()+1);
  long expiry=snapshot.optLong("expire",-1);
  snapshot.put("validityStart",SubscriptionMonitor.baseline(a==null?0:a.optLong("validityStart",0),a==null?-1:a.optLong("expire",-1),expiry,System.currentTimeMillis()/1000));
  snapshot.put("id",id).put("name",name).put("tier",tier(tier)).put("order",order);
  boolean replaced=false;for(int i=0;i<accounts().length();i++){if(id.equals(accounts().getJSONObject(i).optString("id"))){accounts().put(i,snapshot);replaced=true;break;}}
  if(!replaced)accounts().put(snapshot);if(activate||active()==null)root.put("active",id);return id;
 }
 void select(String id)throws Exception{if(find(id)==null)throw new IllegalArgumentException("Account not found");root.put("active",id);}
 void remove(String id)throws Exception{for(int i=0;i<accounts().length();i++)if(id.equals(accounts().getJSONObject(i).optString("id"))){accounts().remove(i);break;}if(active()==null)root.put("active",accounts().length()==0?"":accounts().getJSONObject(0).getString("id"));}
}

