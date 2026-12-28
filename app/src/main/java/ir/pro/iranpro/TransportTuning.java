package ir.pro.iranpro;
import org.json.*;
import java.util.*;
/** Do not guess server MUX support; do not modify Vision, Reality or QUIC handshakes. */
final class TransportTuning {
 static final int AUTO=0,OFF=1,COMPATIBLE_SERVER=2;
 static boolean muxEligible(JSONObject o){
  String type=o.optString("type"),flow=o.optString("flow");JSONObject t=o.optJSONObject("transport");
  return Arrays.asList("vless","vmess","trojan","shadowsocks").contains(type)&&flow.isEmpty()&&(t==null||Arrays.asList("ws","httpupgrade").contains(t.optString("type")));
 }
 static boolean enabled(JSONObject o,String key){JSONObject v=o.optJSONObject(key);return v!=null&&v.optBoolean("enabled");}
 static boolean fragmentEligible(JSONObject o){
  JSONObject tls=o.optJSONObject("tls");
  return Arrays.asList("vless","vmess","trojan").contains(o.optString("type"))&&o.optString("flow").isEmpty()&&tls!=null&&tls.optBoolean("enabled")&&!enabled(tls,"reality")&&!enabled(tls,"utls");
 }
 static String apply(String config,int mux,boolean ecoFragment,String tier,AdaptiveNetwork.Snapshot net)throws Exception{
  JSONObject root=new JSONObject(config);JSONArray out=root.getJSONArray("outbounds");
  for(int i=0;i<out.length();i++){
   JSONObject o=out.getJSONObject(i);if(muxEligible(o)){
    JSONObject explicit=o.optJSONObject("multiplex");boolean advertised=explicit!=null&&explicit.optBoolean("enabled");
    if(mux==OFF)o.remove("multiplex");
    else if(advertised){/* preserve server supplied protocol and limits */}
    else if(mux==COMPATIBLE_SERVER)o.put("multiplex",Profiles.obj("enabled",true,"protocol","smux","max_streams",net.metered?4:8));
   }else o.remove("multiplex");
   if(ecoFragment&&"eco".equals(tier)&&fragmentEligible(o)){
    JSONObject tls=o.getJSONObject("tls");tls.put("record_fragment",true);
   }
  }
  return root.toString();
 }
}
