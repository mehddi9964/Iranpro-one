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
   assertEquals("proxy",nativeBond.getString("fallback"));assertEquals(2,nativeBond.getInt("max_paths"));BondClient speed=new BondClient(new BondClient.Config("relay.test",443,token.toString(),true),BondClient.nodes(p,selected),selected);JSONArray fast=new JSONObject(speed.routeConfig(base)).getJSONArray("outbounds");assertEquals(5,fast.getJSONObject(fast.length()-1).getInt("max_paths"));for(int count=2;count<=5;count++){BondClient.Config cc=new BondClient.Config("relay.test",443,token.toString(),count);assertEquals(count,BondClient.Config.from(cc.json()).paths);JSONArray manual=new JSONObject(new BondClient(cc,BondClient.nodes(p,selected),selected).routeConfig(base)).getJSONArray("outbounds");assertEquals(count,manual.getJSONObject(manual.length()-1).getInt("max_paths"));}assertEquals(2,nativeBond.getJSONArray("outbounds").length());assertFalse(nativeBond.has("username"));assertFalse(nativeBond.has("password"));assertEquals(new JSONObject(base).getJSONArray("inbounds").length(),root.getJSONArray("inbounds").length());
   JSONArray rules=root.getJSONObject("route").getJSONArray("rules");assertEquals("eco-bond",rules.getJSONObject(rules.length()-1).getString("outbound"));assertEquals("proxy",root.getJSONObject("route").getString("final"));
   Path path=Paths.get("build/fixture/bond-native-"+selected+".json");Files.createDirectories(path.getParent());Files.write(path,config.getBytes("UTF-8"));
  }
  System.out.println("PASS native Bonding outbound, exact manual/auto profile tags, no SOCKS transport");
 }
}
