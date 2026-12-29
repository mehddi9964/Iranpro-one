package ir.pro.iranpro;

import java.io.Closeable;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.json.*;
import io.nekohasekai.libbox.Libbox;

/** Native Go outbound configuration and status only. No local SOCKS or Java transport. */
final class BondClient implements Closeable {
 static final class Config {
  final String host; final int port; final String token;final boolean speed;final int paths;
  Config(String host,int port,String token){this(host,port,token,2);}
  Config(String host,int port,String token,boolean speed){this(host,port,token,speed?5:2);}
  Config(String host,int port,String token,int paths){if(paths<2||paths>5)throw new IllegalArgumentException("Path count");this.paths=paths;this.speed=paths>2;
   this.host=host.trim().toLowerCase(Locale.ROOT);this.port=port;this.token=token.trim();
   if(!this.host.matches("[a-z0-9][a-z0-9.-]{0,251}[a-z0-9]")||!this.host.contains(".")||port<1||port>65535||!this.token.matches("[0-9a-fA-F]{64}"))throw new IllegalArgumentException("Bond settings");
  }
  static Config from(JSONObject o){return new Config(o.optString("host"),"wss".equals(o.optString("transport"))?o.optInt("port",443):443,o.optString("token"),Math.max(2,Math.min(5,o.optInt("paths",o.optBoolean("speed",false)?5:2))));}
  JSONObject json()throws Exception{return Profiles.obj("host",host,"port",port,"token",token,"transport","wss","speed",speed,"paths",paths);}
 }
 static int[] nodes(ArrayList<Profiles.Profile> profiles,int selected){
  if(profiles.isEmpty())return null;
  ArrayList<Integer> indices=new ArrayList<>();Set<String> seen=new HashSet<>();
  if(selected>=0&&selected<profiles.size()){indices.add(selected);seen.add(profiles.get(selected).outbound.toString());}
  for(int i=0;i<profiles.size();i++)if(seen.add(profiles.get(i).outbound.toString()))indices.add(i);
  int[] out=new int[indices.size()];for(int i=0;i<out.length;i++)out[i]=indices.get(i);return out;
 }
 final Config config;final int[] nodes;final int selected; int smartPingMode=3;
 final AtomicLongArray up=new AtomicLongArray(5),down=new AtomicLongArray(5);
 final AtomicLong tested=new AtomicLong(),total=new AtomicLong();
 final AtomicReferenceArray<String> laneTags=new AtomicReferenceArray<>(new String[]{"","","","",""});
 final AtomicLongArray pings=new AtomicLongArray(new long[]{-1,-1,-1,-1,-1});
 final AtomicLong activePaths=new AtomicLong(),activeMax=new AtomicLong(),healthy=new AtomicLong(),v3Healthy=new AtomicLong(),fastHealthy=new AtomicLong(),fastActive=new AtomicLong();
 final AtomicLong desiredPaths=new AtomicLong();
 final AtomicLong paired=new AtomicLong(),failures=new AtomicLong(),fallback=new AtomicLong();
 final AtomicReferenceArray<String> laneStatus=new AtomicReferenceArray<>(new String[]{"آماده","آماده","آماده","آماده","آماده"});
 BondClient(Config c,int[] n,int selected){config=c;nodes=n.clone();this.selected=selected;}
 String tag(int idx){return selected==nodes[idx]?"proxy":"node-"+nodes[idx];}
 String routeConfig(String base)throws Exception{
  JSONObject root=new JSONObject(base);JSONArray outs=root.getJSONArray("outbounds");Set<String> tags=new HashSet<>();
  for(int i=0;i<outs.length();i++)tags.add(outs.getJSONObject(i).optString("tag"));
  JSONArray candidates=new JSONArray();for(int i=0;i<nodes.length;i++){if(!tags.contains(tag(i)))throw new IllegalArgumentException("Bond route");candidates.put(tag(i));}
  outs.put(Profiles.obj("type","iranpro-bond","tag","eco-bond","server",config.host,"server_port",config.port,"token",config.token,"outbounds",candidates,"fallback","proxy","max_paths",config.paths,"smart_ping",smartPingMode!=3));
  root.getJSONObject("route").getJSONArray("rules").put(Profiles.obj("network","tcp","port",Profiles.array(80,443),"action","route","outbound","eco-bond"));return root.toString();
 }
 void refresh(){
  try{
   JSONObject s=new JSONObject(Libbox.iranProBondStatus());
   desiredPaths.set(s.optLong("DesiredPaths",config.paths));paired.set(s.optLong("Active"));activePaths.set(s.optLong("ActivePaths"));activeMax.set(s.optLong("ActiveMax"));healthy.set(s.optLong("Healthy"));v3Healthy.set(s.optLong("V3Healthy"));fastHealthy.set(s.optLong("FastHealthy"));fastActive.set(s.optLong("FastActive"));failures.set(s.optLong("Failures"));fallback.set(s.optLong("Fallback"));
   tested.set(s.optLong("Tested"));total.set(s.optLong("Total"));JSONArray names=s.optJSONArray("tags"),ping=s.optJSONArray("pings");if(names!=null&&ping!=null)for(int i=0;i<5;i++){laneTags.set(i,names.optString(i));pings.set(i,ping.optLong(i,-1));}
   JSONArray lanes=s.optJSONArray("lanes"),u=s.optJSONArray("Up"),d=s.optJSONArray("Down");
   if(lanes!=null&&u!=null&&d!=null)for(int i=0;i<5;i++){laneStatus.set(i,translate(lanes.optString(i)));up.set(i,u.optLong(i));down.set(i,d.optLong(i));}
  }catch(Exception|LinkageError ignored){}
 }
 static String translate(String s){
  switch(s){
  case "probing":return "در حال تست مسیرها";
  case "only-one":return "فقط یک مسیر سالم";
  case "unavailable":return "مسیر سالم پیدا نشد";
  case "connected":return "WSS برقرار";
  case "dialing":return "در حال اتصال مستقیم هسته";
  case "dial-tls-error":return "مسیر یا TLS ناموفق";
  case "route-dial":return "اتصال به سرور مسیر ناموفق";
  case "route-dns":return "DNS مسیر ناموفق";
  case "route-timeout":return "اتصال مسیر زمان‌بر";
  case "tls-ca":return "مرجع گواهی TLS نامعتبر";
  case "tls-host":return "نام دامنه گواهی TLS نامعتبر";
  case "tls-cert":return "اعتبار یا تاریخ گواهی TLS";
  case "tls-timeout":return "TLS زمان‌بر";
  case "tls-eof":return "ارتباط هنگام TLS قطع شد";
  case "tls-error":return "دست‌دهی TLS ناموفق";
  case "wss-upgrade":return "ارتقا به WebSocket ناموفق";
  case "canceled":return "مسیر لغو شد";
  case "relay-io":return "ارسال به هسته ناموفق";
  case "relay-timeout":return "پاسخ هسته زمان‌بر";
  case "relay-1":return "کلید نامعتبر";
  case "relay-2":return "ظرفیت تکمیل";
  case "relay-3":return "مسیر دوم نرسید";
  case "relay-4":return "مقصد ناموفق";
  case "relay-5":return "نسخه پروتکل";
  default:return s.startsWith("http-")?s.toUpperCase(Locale.ROOT):"آماده";
  }
 }
 public void close(){} // native lifecycle owns all active connections
}
