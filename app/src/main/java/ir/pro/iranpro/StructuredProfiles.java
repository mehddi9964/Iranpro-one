package ir.pro.iranpro;

import java.util.*;
import org.json.*;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.constructor.SafeConstructor;

// Import individual proxy nodes only. Never accept subscription routing, listeners,
// executable options, credential files or arbitrary transport extensions.
final class StructuredProfiles {
 static final Set<String> TYPES=new HashSet<>(Arrays.asList("vless","vmess","trojan","shadowsocks","hysteria2","tuic"));
 static ArrayList<Profiles.Profile> parse(String data)throws Exception{
  if(data.length()>Profiles.LIMIT)throw new IllegalArgumentException("Too large");
  JSONArray nodes;boolean clash=false;
  if(data.trim().startsWith("["))nodes=new JSONArray(data);
  else if(data.trim().startsWith("{")){
   JSONObject root=new JSONObject(data);nodes=root.optJSONArray("outbounds");if(nodes==null){nodes=root.optJSONArray("proxies");clash=nodes!=null;}if(nodes==null)nodes=Profiles.array(root);
  }else{
   LoaderOptions limits=new LoaderOptions();limits.setMaxAliasesForCollections(0);limits.setNestingDepthLimit(24);limits.setCodePointLimit(Profiles.LIMIT);limits.setAllowDuplicateKeys(false);
   Object doc=new Yaml(new SafeConstructor(limits)).load(data);
   if(!(doc instanceof Map)||!(((Map<?,?>)doc).get("proxies") instanceof List))throw new IllegalArgumentException("No proxies");
   nodes=new JSONArray((Collection<?>)((Map<?,?>)doc).get("proxies"));clash=true;
  }
  ArrayList<Profiles.Profile> result=new ArrayList<>();Set<String> seen=new HashSet<>();
  for(int i=0;i<nodes.length()&&i<1000&&result.size()<200;i++){
   try{JSONObject n=nodes.getJSONObject(i);Profiles.Profile p=clash?clash(n):node(n);if(seen.add(p.outbound.toString()))result.add(p);}catch(Exception ignored){}
  }
  if(result.isEmpty())throw new IllegalArgumentException("No supported proxy nodes");
  return result;
 }
 static void keys(JSONObject o,String allowed)throws Exception{
  Set<String> set=new HashSet<>(Arrays.asList(allowed.split(" ")));Iterator<String> it=o.keys();while(it.hasNext())if(!set.contains(it.next()))throw new IllegalArgumentException("Unsupported option");
 }
 static void copy(JSONObject from,JSONObject to,String... keys)throws JSONException{for(String k:keys)if(from.has(k))to.put(k,from.get(k));}
 static Profiles.Profile node(JSONObject n)throws Exception{
  String type=n.getString("type");if(!TYPES.contains(type))throw new IllegalArgumentException("Unsupported proxy");
  String host=Profiles.cleanHost(n.getString("server"));int port=n.getInt("server_port");Profiles.port(port);
  JSONObject o=Profiles.obj("type",type,"server",host,"server_port",port);
  String common="type tag server server_port tls transport ";
  switch(type){
   case "vless":keys(n,common+"uuid flow packet_encoding multiplex");UUID.fromString(n.getString("uuid"));copy(n,o,"uuid","flow","packet_encoding");break;
   case "vmess":keys(n,common+"uuid security alter_id packet_encoding multiplex");UUID.fromString(n.getString("uuid"));copy(n,o,"uuid","security","alter_id","packet_encoding");break;
   case "shadowsocks":keys(n,"type tag server server_port method password multiplex");n.getString("method");copy(n,o,"method","password");break;
   case "trojan":keys(n,common+"password multiplex");copy(n,o,"password");break;
   case "hysteria2":keys(n,common+"password obfs up_mbps down_mbps");copy(n,o,"password","up_mbps","down_mbps");if(n.has("obfs")){JSONObject ob=n.getJSONObject("obfs");keys(ob,"type password");o.put("obfs",ob);}break;
   case "tuic":keys(n,common+"uuid password congestion_control udp_relay_mode");UUID.fromString(n.getString("uuid"));copy(n,o,"uuid","password","congestion_control","udp_relay_mode");break;
  }
  if(n.has("multiplex")){
   JSONObject mux=n.getJSONObject("multiplex");keys(mux,"enabled protocol max_connections min_streams max_streams padding");
   if(mux.has("protocol")&&!Arrays.asList("smux","yamux","h2mux").contains(mux.getString("protocol")))throw new IllegalArgumentException("Invalid MUX");
   for(String k:new String[]{"max_connections","min_streams","max_streams"})if(mux.has(k)&&(mux.getInt(k)<0||mux.getInt(k)>64))throw new IllegalArgumentException("Invalid MUX limit");
   if(mux.optInt("max_streams")>0&&(mux.optInt("max_connections")>0||mux.optInt("min_streams")>0))throw new IllegalArgumentException("Conflicting MUX limits");
   o.put("multiplex",mux);
  }
  if(!type.equals("vless")&&!type.equals("vmess")&&o.optString("password").isEmpty())throw new IllegalArgumentException("Missing password");
  if(n.has("tls")){
   JSONObject tls=n.getJSONObject("tls");keys(tls,"enabled server_name insecure alpn utls reality");
   if(tls.optBoolean("insecure"))throw new IllegalArgumentException("Insecure TLS");
   if(tls.has("utls"))keys(tls.getJSONObject("utls"),"enabled fingerprint");
   if(tls.has("reality"))keys(tls.getJSONObject("reality"),"enabled public_key short_id");
   o.put("tls",tls);
  }
  if(Arrays.asList("hysteria2","tuic","trojan").contains(type)&&(o.optJSONObject("tls")==null||!o.getJSONObject("tls").optBoolean("enabled")))throw new IllegalArgumentException("TLS required");
  if(n.has("transport")){
   JSONObject t=n.getJSONObject("transport");String tr=t.getString("type");
   if(tr.equals("ws")||tr.equals("httpupgrade")){keys(t,"type path host headers");if(t.has("headers"))keys(t.getJSONObject("headers"),"Host");}
   else if(tr.equals("grpc"))keys(t,"type service_name");
   else if(tr.equals("http"))keys(t,"type host path method");
   else throw new IllegalArgumentException("Unsupported transport");
   o.put("transport",t);
  }
  return new Profiles.Profile(n.optString("tag",type+" • "+host),type,host,port,o);
 }
 static Profiles.Profile clash(JSONObject n)throws Exception{
  keys(n,"name type server port uuid password cipher alterId flow tls servername sni skip-cert-verify network ws-opts grpc-opts reality-opts client-fingerprint udp alpn obfs obfs-password congestion-controller udp-relay-mode");
  if(n.optBoolean("skip-cert-verify"))throw new IllegalArgumentException("Insecure TLS");
  String type=n.getString("type");if(type.equals("ss"))type="shadowsocks";
  JSONObject o=Profiles.obj("type",type,"tag",n.optString("name",type),"server",n.getString("server"),"server_port",n.getInt("port"));
  copy(n,o,"uuid","password","flow");
  if(type.equals("vmess")){o.put("alter_id",n.optInt("alterId",0));o.put("security",n.optString("cipher","auto"));}
  if(type.equals("shadowsocks"))o.put("method",n.getString("cipher"));
  if(type.equals("hysteria2")&&n.has("obfs"))o.put("obfs",Profiles.obj("type",n.getString("obfs"),"password",n.getString("obfs-password")));
  if(type.equals("tuic")){o.put("congestion_control",n.optString("congestion-controller","bbr"));o.put("udp_relay_mode",n.optString("udp-relay-mode","native"));}
  if(n.optBoolean("tls")||n.has("reality-opts")||Arrays.asList("trojan","tuic","hysteria2").contains(type)){
   JSONObject tls=Profiles.obj("enabled",true,"server_name",n.optString("servername",n.optString("sni",n.getString("server"))));
   copy(n,tls,"alpn");
   if(n.has("client-fingerprint"))tls.put("utls",Profiles.obj("enabled",true,"fingerprint",n.getString("client-fingerprint")));
   if(n.has("reality-opts")){JSONObject r=n.getJSONObject("reality-opts");keys(r,"public-key short-id");tls.put("reality",Profiles.obj("enabled",true,"public_key",r.getString("public-key"),"short_id",r.optString("short-id")));if(!tls.has("utls"))tls.put("utls",Profiles.obj("enabled",true,"fingerprint","chrome"));}
   o.put("tls",tls);
  }
  String network=n.optString("network","tcp");
  if(network.equals("ws")){JSONObject w=n.optJSONObject("ws-opts");if(w==null)w=new JSONObject();keys(w,"path headers");JSONObject tr=Profiles.obj("type","ws","path",w.optString("path","/"));copy(w,tr,"headers");o.put("transport",tr);}
  else if(network.equals("grpc")){JSONObject g=n.getJSONObject("grpc-opts");keys(g,"grpc-service-name");o.put("transport",Profiles.obj("type","grpc","service_name",g.optString("grpc-service-name")));}
  else if(!network.equals("tcp"))throw new IllegalArgumentException("Unsupported network");
  return node(o);
 }
}
