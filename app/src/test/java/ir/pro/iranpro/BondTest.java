package ir.pro.iranpro;
import static org.junit.Assert.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import java.nio.file.*;
import java.util.*;
import org.json.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34)
public class BondTest {
 @Test public void panelEgressIsSafeDefault()throws Exception{
  assertFalse(BondClient.relayEnabled(null));
  assertFalse(BondClient.relayEnabled(Profiles.obj("auto",true)));
  assertFalse(BondClient.relayEnabled(Profiles.obj("auto",false,"allowDirectRelay",true)));
  assertTrue(BondClient.relayEnabled(Profiles.obj("auto",true,"allowDirectRelay",true)));
 }
 @Test public void exitCountryTrace(){
  assertEquals("DE",ExitCountry.parse("ip=203.0.113.1\nloc=DE\ncolo=FRA\n"));
  assertEquals("US",ExitCountry.parse("loc=US\r\n"));
  assertNull(ExitCountry.parse("colo=FRA\n"));
  assertNull(ExitCountry.parse("loc=DE\nloc=US\n"));
  assertNull(ExitCountry.parse("loc=XX\n"));
 }
 @Test public void subscriptionAutoSettings()throws Exception{
  String own="12345678-1234-4234-8234-123456789abc",other="12345678-1234-4234-8234-123456789abd";
  ArrayList<Profiles.Profile> p=Profiles.parseAll("vless://"+own+"@one.example:8443#One\ntrojan://"+own+"@two.example:8443#Two\nvless://"+own+"@three.example:443#Three\nvless://"+other+"@four.example:8443#Other\nvless://"+other+"@five.example:8443#Other2");
  BondClient.Config c=BondClient.subscription("https://sub.example:443/path/12345678-1234-4234-8234-123456789abc/all.txt",p,-1);
  assertEquals("sub.example",c.host);assertEquals(8443,c.port);assertEquals("495042322d555345522d55554944312112345678123442348234123456789abc",c.token);
  assertArrayEquals(new int[]{0,1},BondClient.subscriptionNodes(p,-1,c));
  assertEquals(443,BondClient.subscription("https://sub.example/path/12345678-1234-4234-8234-123456789abc/",p,2).port);
  try{BondClient.subscription("https://sub.example/path/"+own+"/",p,3);fail("foreign account accepted");}catch(IllegalArgumentException expected){}
  for(String bad:new String[]{"http://sub.example/path/12345678-1234-4234-8234-123456789abc/","https://sub.example/path/no-user","https://sub.example/path/12345678-1234-4234-8234-123456789abc/12345678-1234-4234-8234-123456789abc"}){
   try{BondClient.subscription(bad,p,-1);fail("invalid subscription accepted");}catch(IllegalArgumentException expected){}
  }
 }

 @Test public void nativeRoutes()throws Exception{
  ArrayList<Profiles.Profile> p=Profiles.parseAll("ss://YWVzLTI1Ni1nY206dGVzdA@one.example:443#One\nss://YWVzLTI1Ni1nY206dGVzdA@two.example:443#Two");
  assertArrayEquals(new int[]{0,1},BondClient.nodes(p,-1));
  assertArrayEquals(new int[]{1,0},BondClient.nodes(p,1));
  ArrayList<Profiles.Profile> same=Profiles.parseAll("ss://YWVzLTI1Ni1nY206dGVzdA@one.example:443#One\nss://YWVzLTI1Ni1nY206b3RoZXI@one.example:443#Other");assertArrayEquals(new int[]{0,1},BondClient.nodes(same,-1));
  ArrayList<Profiles.Profile> candidates=new ArrayList<>(p);candidates.add(p.get(0));candidates.add(Profiles.parse("ss://YWVzLTI1Ni1nY206dGVzdA@three.example:443#Three"));
  assertArrayEquals(new int[]{0,1,3},BondClient.nodes(candidates,-1));
  assertArrayEquals(new int[]{0},BondClient.nodes(new ArrayList<>(p.subList(0,1)), -1));
  StringBuilder token=new StringBuilder();for(int i=0;i<64;i++)token.append("a");
  for(int selected:new int[]{-1,1}){
   Diagnostics.Session sess=new Diagnostics.Session(19997,2,"fixture",0);
   String base=Diagnostics.config(Profiles.config(p,selected),p,selected,sess);
   BondClient b=new BondClient(new BondClient.Config("relay.test",443,token.toString()),BondClient.nodes(p,selected),selected);
   String config=b.routeConfig(base);JSONObject root=new JSONObject(config);JSONArray out=root.getJSONArray("outbounds");
   JSONObject nativeBond=out.getJSONObject(out.length()-1);assertEquals("iranpro-bond",nativeBond.getString("type"));assertEquals(selected==1?"proxy":"node-0",nativeBond.getJSONArray("outbounds").getString(0));
   assertEquals("proxy",nativeBond.getString("fallback"));assertEquals(2,nativeBond.getJSONArray("outbounds").length());assertFalse(nativeBond.has("username"));assertFalse(nativeBond.has("password"));assertEquals(new JSONObject(base).getJSONArray("inbounds").length(),root.getJSONArray("inbounds").length());
   JSONArray rules=root.getJSONObject("route").getJSONArray("rules");assertEquals("eco-bond",rules.getJSONObject(rules.length()-1).getString("outbound"));assertEquals("proxy",root.getJSONObject("route").getString("final"));
   Path path=Paths.get("build/fixture/bond-native-"+selected+".json");Files.createDirectories(path.getParent());Files.write(path,config.getBytes("UTF-8"));
  }
  System.out.println("PASS native Bonding outbound, exact manual/auto profile tags, no SOCKS transport");
 }
}
