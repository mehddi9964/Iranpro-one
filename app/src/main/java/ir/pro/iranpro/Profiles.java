package ir.pro.iranpro;
import android.util.Base64;
import org.json.*;
import java.util.*;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.HttpsURLConnection;

final class Profiles {
 static final int LIMIT=2_000_000;
 static class Profile {
  final String label, type, host; final int port; final JSONObject outbound;
  Profile(String n, String t, String h, int p, JSONObject o){label=n;type=t;host=h;port=p;outbound=o;}
 }
 static String dec(String s){try{return URLDecoder.decode(s.replace("+","%2B"),"UTF-8");}catch(Exception e){return s;}}
 static String b64(String v){return new String(Base64.decode(v.trim().replaceAll("\\s","").replace('-','+').replace('_','/'),Base64.DEFAULT),StandardCharsets.UTF_8);}
 static String get(Map<String,String> m,String k,String d){String v=m.get(k);return v==null||v.isEmpty()?d:v;}
 static Map<String,String> query(String q){Map<String,String> m=new HashMap<>();if(q!=null)for(String s:q.split("&")){int i=s.indexOf('=');if(i>0)m.put(dec(s.substring(0,i)),dec(s.substring(i+1)));}return m;}
 static JSONObject obj(Object... kv)throws JSONException{JSONObject o=new JSONObject();for(int i=0;i<kv.length;i+=2)o.put((String)kv[i],kv[i+1]);return o;}
 static JSONArray array(Object... o){JSONArray a=new JSONArray();for(Object v:o)a.put(v);return a;}
 static String cleanHost(String h){if(h==null)throw new IllegalArgumentException("Invalid host");h=h.replaceFirst("^\\[","").replaceFirst("\\]$","");if(h.isEmpty()||h.contains(" ")||h.contains("/")||h.length()>253)throw new IllegalArgumentException("Invalid host");return h;}
 static void port(int p){if(p<1||p>65535)throw new IllegalArgumentException("Invalid port");}
 static Profile parse(String input)throws Exception{
  String line=input.trim();int ix=line.indexOf("://");if(ix<0)throw new IllegalArgumentException("Unknown scheme");
  String type=line.substring(0,ix).toLowerCase(Locale.ROOT);
  if(type.equals("vmess")){
   JSONObject v=new JSONObject(b64(line.substring(ix+3)));String h=cleanHost(v.getString("add"));int p=Integer.parseInt(v.getString("port"));port(p);
   String id=UUID.fromString(v.getString("id")).toString();JSONObject o=obj("type",type,"server",h,"server_port",p,"uuid",id,"security",v.optString("scy","auto"),"alter_id",v.optInt("aid",0));
   Map<String,String> q=new HashMap<>();for(String k:new String[]{"net","host","path","sni","alpn","fp","tls","type"})q.put(k,v.optString(k));
   q.put("security",v.optString("tls").equals("tls")?"tls":"none");q.put("type",v.optString("net","tcp"));if("tcp".equals(q.get("type"))&&!"none".equals(v.optString("type","none")))throw new IllegalArgumentException("Unsupported VMess TCP header");
   addTransport(o,q);addTls(o,q,h,false);return new Profile(v.optString("ps","VMess • "+h),type,h,p,o);
  }
  if(type.equals("ss")){
   String body=line.substring(ix+3);String label="";int hash=body.indexOf('#');if(hash>=0){label=dec(body.substring(hash+1));body=body.substring(0,hash);}
   int qm=body.indexOf('?');if(qm>=0){Map<String,String> q=query(body.substring(qm+1));if(!get(q,"plugin","").isEmpty())throw new IllegalArgumentException("SS plugins not supported");body=body.substring(0,qm);}
   if(body.endsWith("/"))body=body.substring(0,body.length()-1);
   if(!body.contains("@"))body=b64(body);int at=body.lastIndexOf('@');if(at<=0)throw new IllegalArgumentException("Invalid Shadowsocks");
   String auth=dec(body.substring(0,at));if(!auth.contains(":"))auth=b64(auth);int sep=auth.indexOf(':');if(sep<=0)throw new IllegalArgumentException("Invalid SS credentials");
   URI addr=new URI("ss://"+body.substring(at+1));String h=cleanHost(addr.getHost());int p=addr.getPort();port(p);
   String method=auth.substring(0,sep),pass=auth.substring(sep+1);if(pass.isEmpty())throw new IllegalArgumentException("Missing password");
   return new Profile(label.isEmpty()?"Shadowsocks • "+h:label,type,h,p,obj("type","shadowsocks","server",h,"server_port",p,"method",method,"password",pass));
  }
  if(Arrays.asList("hy2","hysteria2","tuic").contains(type)){
   URI u=new URI(line);String h=cleanHost(u.getHost());int pr=u.getPort()<0?443:u.getPort();port(pr);
   String auth=u.getRawUserInfo();if(auth==null||auth.isEmpty())throw new IllegalArgumentException("Missing credentials");
   Map<String,String> q=query(u.getRawQuery());
   if(Arrays.asList("1","true").contains(get(q,"insecure","0").toLowerCase(Locale.ROOT))||q.containsKey("pinSHA256")||q.containsKey("mport"))throw new IllegalArgumentException("Unsupported TLS or port hopping");
   boolean tuic=type.equals("tuic");type=tuic?"tuic":"hysteria2";
   JSONObject o=obj("type",type,"server",h,"server_port",pr);
   if(tuic){int split=auth.indexOf(':');if(split<1)throw new IllegalArgumentException("TUIC credentials");
    o.put("uuid",UUID.fromString(dec(auth.substring(0,split))).toString());o.put("password",dec(auth.substring(split+1)));
    o.put("congestion_control",get(q,"congestion_control","bbr"));o.put("udp_relay_mode",get(q,"udp_relay_mode","native"));
   }else{o.put("password",dec(auth));String obfs=get(q,"obfs","");if(!obfs.isEmpty()){if(!obfs.equals("salamander")||get(q,"obfs-password","").isEmpty())throw new IllegalArgumentException("Unsupported obfs");o.put("obfs",obj("type",obfs,"password",q.get("obfs-password")));}}
   q.put("security","tls");addTls(o,q,h,true);return new Profile(u.getRawFragment()==null?type+" • "+h:dec(u.getRawFragment()),type,h,pr,o);
  }
  if(!type.equals("vless")&&!type.equals("trojan"))throw new IllegalArgumentException("Unsupported scheme");
  URI u=new URI(line);String h=cleanHost(u.getHost());int p=u.getPort();port(p);String id=u.getRawUserInfo()==null?"":dec(u.getRawUserInfo());if(id.isEmpty())throw new IllegalArgumentException("Missing credentials");
  Map<String,String> q=query(u.getRawQuery());JSONObject o=obj("type",type,"server",h,"server_port",p);
  if(type.equals("vless")){o.put("uuid",UUID.fromString(id).toString());String flow=get(q,"flow","");if(!flow.isEmpty())o.put("flow",flow);if(!"none".equals(get(q,"encryption","none")))throw new IllegalArgumentException("Unsupported VLESS encryption");}
  else o.put("password",id);
  addTransport(o,q);addTls(o,q,h,type.equals("trojan"));String label=u.getRawFragment()==null?type.toUpperCase(Locale.ROOT)+" • "+h:dec(u.getRawFragment());return new Profile(label,type,h,p,o);
 }
 static void addTransport(JSONObject o,Map<String,String> q)throws Exception{
  String t=get(q,"type","tcp").toLowerCase(Locale.ROOT);String hdr=get(q,"headerType","none");
  if(t.equals("tcp")||t.equals("raw")||t.equals("none")){if(!hdr.equals("none"))throw new IllegalArgumentException("Unsupported TCP header");return;}
  JSONObject tr=obj("type",t);
  if(t.equals("ws")||t.equals("httpupgrade")){tr.put("path",get(q,"path","/"));String h=get(q,"host","");if(!h.isEmpty()){if(t.equals("ws"))tr.put("headers",obj("Host",h));else tr.put("host",h);}}
  else if(t.equals("grpc"))tr.put("service_name",get(q,"serviceName",get(q,"service_name",get(q,"path",""))));
  else if(t.equals("http")||t.equals("h2")){tr.put("type","http");tr.put("path",get(q,"path","/"));String h=get(q,"host","");if(!h.isEmpty())tr.put("host",array((Object[])h.split(",")));}
  else throw new IllegalArgumentException("Transport not supported: "+t);
  o.put("transport",tr);
 }
 static void addTls(JSONObject o,Map<String,String> q,String h,boolean defaultTls)throws Exception{
  String security=get(q,"security",defaultTls?"tls":"none");
  if(security.equals("none"))return;
  if(!security.equals("tls")&&!security.equals("reality"))throw new IllegalArgumentException("Unsupported TLS");
  JSONObject tls=obj("enabled",true,"server_name",get(q,"sni",get(q,"peer",h)));
  String alpn=get(q,"alpn","");if(!alpn.isEmpty())tls.put("alpn",array((Object[])alpn.split(",")));
  String fp=get(q,"fp","");if(!fp.isEmpty()||security.equals("reality"))tls.put("utls",obj("enabled",true,"fingerprint",fp.isEmpty()?"chrome":fp));
  if(security.equals("reality")){String key=get(q,"pbk","");if(key.isEmpty())throw new IllegalArgumentException("Reality key missing");tls.put("reality",obj("enabled",true,"public_key",key,"short_id",get(q,"sid","")));}
  if("1".equals(get(q,"allowInsecure","0"))||"true".equalsIgnoreCase(get(q,"allowInsecure","false")))throw new IllegalArgumentException("Insecure TLS profile not allowed");
  o.put("tls",tls);
 }
 static class Quota {
  long updated=0,upload=-1,download=-1,total=-1,expire=-1;
  void parse(String s){if(s==null)return;for(String item:s.split(";")){
   String[] kv=item.trim().split("=",2);if(kv.length!=2)continue;
   try{long n=Long.parseLong(kv[1].trim());if(n<0||n>Long.MAX_VALUE/2)continue;
    switch(kv[0].trim().toLowerCase(Locale.ROOT)){case "upload":upload=n;break;case "download":download=n;break;case "total":total=n;break;case "expire":expire=n;break;}
   }catch(NumberFormatException ignored){}
  }}
  long used(){return upload<0||download<0?-1:upload+download;}
  long remaining(){return used()<0||total<=0?-1:Math.max(0,total-used());}
 }
 static String fetch(String url,Quota q)throws Exception{
  URL u=new URL(url);for(int redirect=0;redirect<4;redirect++){
   if(!"https".equals(u.getProtocol())||u.getUserInfo()!=null)throw new IOException("HTTPS required");
   HttpsURLConnection c=(HttpsURLConnection)u.openConnection();c.setInstanceFollowRedirects(false);c.setConnectTimeout(15000);c.setReadTimeout(20000);c.setRequestProperty("User-Agent","IranPro-One/1.0");
   try{int status=c.getResponseCode();if(status>=300&&status<400){String loc=c.getHeaderField("Location");if(loc==null)throw new IOException("Bad redirect");u=new URL(u,loc);continue;}if(status!=200)throw new IOException("HTTP "+status);
    q.parse(c.getHeaderField("Subscription-Userinfo"));try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(out.size()+n>LIMIT)throw new IOException("Subscription too large");out.write(b,0,n);}return out.toString("UTF-8");}
   }finally{c.disconnect();}
  }throw new IOException("Too many redirects");
 }
 static ArrayList<Profile> parseAll(String input)throws Exception{return parseAll(input,new Quota());}
 static ArrayList<Profile> parseAll(String input,Quota q)throws Exception{
  String data=input.trim();if(data.length()>LIMIT)throw new IllegalArgumentException("Too large");
  if(data.startsWith("https://")&&!data.contains("\n"))data=fetch(data,q);
  if(data.startsWith("{")||data.startsWith("[")||data.contains("proxies:"))return StructuredProfiles.parse(data);
  if(!data.contains("://"))data=b64(data);
  if(data.startsWith("{")||data.startsWith("[")||data.contains("proxies:"))return StructuredProfiles.parse(data);
  ArrayList<Profile> list=new ArrayList<>();Set<String> seen=new HashSet<>();
  for(String l:data.split("[\\r\\n]+")){l=l.trim();if(l.isEmpty()||!seen.add(l))continue;try{list.add(parse(l));}catch(Exception ignored){}if(list.size()>=200)break;}
  if(list.isEmpty())throw new IllegalArgumentException("No supported profiles");
  return list;
 }
 static String config(ArrayList<Profile> list,int selected)throws Exception{
  return config(list,selected,false,false,1400,5);
 }
 static int restoredIndex(Profile previous,List<Profile> nodes){
  if(previous==null)return -1;
  for(int i=0;i<nodes.size();i++)if(previous.outbound.toString().equals(nodes.get(i).outbound.toString()))return i;
  return -1;
 }
 static String config(ArrayList<Profile> list,int selected,boolean lan,boolean google,int mtu,int minutes)throws Exception{
  return config(list,selected,lan,google,mtu,minutes,false);
 }
 static String config(ArrayList<Profile> list,int selected,boolean lan,boolean google,int mtu,int minutes,boolean iran)throws Exception{
  if(list.isEmpty()||selected < -1||selected>=list.size())throw new IllegalArgumentException("Invalid selection");
  if(mtu!=1280&&mtu!=1400&&mtu!=1500)mtu=1400;
  if(minutes!=1&&minutes!=5&&minutes!=10)minutes=5;
  JSONArray outs=new JSONArray(),tags=new JSONArray();
  if(selected>=0){Profile p=list.get(selected);JSONObject o=new JSONObject(p.outbound.toString());o.put("tag","proxy");outs.put(o);}
  else {for(int i=0;i<list.size();i++){JSONObject o=new JSONObject(list.get(i).outbound.toString());String tag="node-"+i;o.put("tag",tag);outs.put(o);tags.put(tag);}
   outs.put(obj("type","urltest","tag","proxy","outbounds",tags,"url","https://www.gstatic.com/generate_204","interval",minutes+"m","tolerance",80));}
  JSONArray rules=array(obj("action","sniff"),obj("protocol","dns","action","hijack-dns"));
  if(lan||iran){
   outs.put(obj("type","direct","tag","lan"));
   if(lan)rules.put(obj("ip_cidr",array("10.0.0.0/8","172.16.0.0/12","192.168.0.0/16","fc00::/7"),"action","route","outbound","lan"));
  }
  if(iran)rules.put(obj("domain_suffix",array(".ir"),"action","route","outbound","lan"));
  return obj("log",obj("level","warn"),
   "dns",obj("servers",array(obj("type","local","tag","local"),obj("type","https","tag","secure","server",google?"8.8.8.8":"1.1.1.1","detour","proxy")),"final","secure"),
   "inbounds",array(obj("type","tun","tag","tun-in","address",array("172.19.0.1/30","fdfe:dcba:9876::1/126"),"mtu",mtu,"auto_route",true,"strict_route",true,"stack","mixed")),
   "outbounds",outs,
   "route",obj("auto_detect_interface",true,"default_domain_resolver","local","rules",rules,"final","proxy")).toString();
 }
}
