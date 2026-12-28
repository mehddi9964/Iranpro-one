package ir.pro.iranpro;
import static org.junit.Assert.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import android.view.*;
import android.widget.*;
import java.nio.file.*;
import java.util.*;
import org.json.*;
@RunWith(RobolectricTestRunner.class)
@Config(sdk=34)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class MobileTest {
 int errors;String context; void check(View v){
  if(v instanceof TextView){TextView t=(TextView)v;
   assertTrue("zero width "+t.getText(),t.getWidth()>0);
   if(t.getLayout()!=null && !(v instanceof EditText) && t.getLayout().getHeight()>t.getHeight()+1){errors++;System.out.println("CLIP "+context+" "+t.getText()+" "+t.getLayout().getHeight()+" vs "+t.getHeight()+" width "+t.getWidth());}
  }
  if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){
   View c=g.getChildAt(i);if(c.getVisibility()!=View.VISIBLE)continue;
   assertTrue("outside "+g.getWidth()+" child "+c,c.getLeft()>=-1&&c.getRight()<=g.getWidth()+1);check(c);
  }}
 }
 @Test public void receiptCompression()throws Exception{
  android.graphics.Bitmap image=android.graphics.Bitmap.createBitmap(1800,1200,android.graphics.Bitmap.Config.ARGB_8888);
  image.eraseColor(android.graphics.Color.WHITE);
  java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);image.recycle();
  byte[] result=SalesApi.optimize(out.toByteArray());
  assertTrue(result.length>0&&result.length<320*1024);assertEquals(255,result[0]&255);assertEquals(216,result[1]&255);
  assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",SalesApi.digest("abc".getBytes("UTF-8")));
  assertEquals(8192,SalesApi.CHUNK);
 }
 @Test public void adaptiveReceiptRetry()throws Exception{
  byte[] receipt=new byte[40000];new java.util.Random(1).nextBytes(receipt);
  JSONObject plan=new JSONObject().put("id",1).put("price",1000);ArrayList<Integer> counts=new ArrayList<>();java.io.ByteArrayOutputStream received=new java.io.ByteArrayOutputStream();
  JSONObject response=SalesApi.uploadPrepared("order","token",plan,receipt,"application/pdf",body->{
   JSONObject part=new JSONObject(new String(body,java.nio.charset.StandardCharsets.UTF_8));int count=part.getInt("count"),i=part.getInt("index");counts.add(count);
   assertEquals("order",part.getString("id"));assertEquals("token",part.getString("token"));
   if(count==5)throw new SalesApi.HttpFailure(408,"timeout");
   assertEquals(20,count);assertEquals(SalesApi.digest(receipt),part.getString("sha256"));
   byte[] raw=android.util.Base64.decode(part.getString("data"),android.util.Base64.NO_WRAP);assertTrue(raw.length<=2048);received.write(raw);
   return new JSONObject().put("status",i==count-1?"submitted":"receiving");
  });
  assertEquals("submitted",response.getString("status"));assertEquals(Arrays.asList(5,5),counts.subList(0,2));assertArrayEquals(receipt,received.toByteArray());
  assertEquals(65536,SalesApi.chunkSize(8*1024*1024,2048));assertFalse(SalesApi.retryable(new SalesApi.HttpFailure(400,"bad")));assertFalse(SalesApi.retryable(new javax.net.ssl.SSLHandshakeException("cert")));
 }
 @Test public void salesPanelDnsFallback()throws Exception{
  okhttp3.Dns missing=host->{throw new java.net.UnknownHostException(host);};
  java.util.List<java.net.InetAddress> fixed=SalesApi.resolve(SalesApi.PANEL_HOST,missing);
  assertEquals(1,fixed.size());assertEquals("185.179.154.166",fixed.get(0).getHostAddress());
  java.net.InetAddress normal=java.net.InetAddress.getByAddress(new byte[]{1,2,3,4});
  assertEquals(normal,SalesApi.resolve(SalesApi.PANEL_HOST,host->java.util.Collections.singletonList(normal)).get(0));
  try{SalesApi.resolve("other.example",missing);fail("DNS fallback outside the panel host");}catch(java.net.UnknownHostException expected){}
  assertEquals(SalesApi.PANEL_HOST,SalesApi.request("/plans").build().url().host());
  assertTrue(SalesApi.request("/plans").build().url().isHttps());assertFalse(SalesApi.HTTP.followRedirects());
  System.out.println("PASS sales-panel DNS recovery preserves HTTPS hostname");
 }
 @Test public void screens() throws Exception {
  for(int[] s:new int[][]{{320,568,100},{360,640,100},{393,852,100},{430,932,130},{320,568,180},{800,360,100},{640,320,150}}){
   RuntimeEnvironment.setQualifiers("w"+s[0]+"dp-h"+s[1]+"dp-"+(s[0]>s[1]?"land":"port")+"-mdpi");
   RuntimeEnvironment.setFontScale(s[2]/100f);
   try(org.robolectric.android.controller.ActivityController<MainActivity> ctl=Robolectric.buildActivity(MainActivity.class).setup()){
    MainActivity a=ctl.get();assertEquals(s[0],a.width());
    a.profiles=Profiles.parseAll("ss://YWVzLTI1Ni1nY206dGVzdA@127.0.0.1:19838#Alpha\nss://YWVzLTI1Ni1nY206dGVzdA@127.0.0.1:19840#Beta");
    a.resumed=false;
    JSONObject order=new JSONObject().put("id","test-id").put("name","Test plan").put("order_code","Eco-1").put("status","fulfilled").put("gb",20).put("days",30).put("price",1000);a.saveOrder(order);
    a.quota.total=500L<<30;a.quota.download=123L<<30;a.quota.upload=15L<<30;
    a.book=new AccountBook(null);a.book.put(AccountBook.snapshot(a.profiles,"https://sample.example/one",-1,a.quota),"","Eco-1","eco","one",true);
    a.book.put(AccountBook.snapshot(a.profiles,"https://sample.example/two",0,new Profiles.Quota()),"","Elite-2","elite","two",false);a.applyAccount();
    for(int page=0;page<11;page++){
     context=Arrays.toString(s)+" page="+page;if(page==5||page==6){a.catalogBusy=true;a.salePlan=new JSONObject("{\"id\":1,\"name\":\"Test plan\",\"tier\":\"Eco\",\"price\":1000,\"gb\":20,\"days\":30}");a.catalog=new JSONArray().put(a.salePlan);}a.go(page);ViewGroup parent=a.findViewById(android.R.id.content);View root=parent.getChildAt(0);
     root.measure(View.MeasureSpec.makeMeasureSpec(s[0],View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(s[1]-64,View.MeasureSpec.EXACTLY));
     root.layout(0,0,s[0],s[1]-64);check(root);assertTrue(((ViewGroup)root).getChildAt(0).getHeight()>80);
    }
    context=Arrays.toString(s)+" drawer";View drawer=a.drawerContent(()->{});int dw=Math.min(420,(int)(s[0]*.88f));drawer.measure(View.MeasureSpec.makeMeasureSpec(dw,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));drawer.layout(0,0,dw,drawer.getMeasuredHeight());check(drawer);
    a.go(0);for(String state:new String[]{"starting","tunnel","connected","stopping","idle","error"}){
      IranVpnService.state=state;a.updateStatus();assertEquals(state.equals("connected"),a.signal.getText().toString().equals("متصل"));if(state.equals("connected")){assertEquals(MainActivity.CONNECTED,a.signal.getCurrentTextColor());assertEquals("قطع اتصال",a.orbLabel.getText().toString());}
    }IranVpnService.state="idle";
   }
  }
  assertEquals(0,errors);System.out.println("PASS 77 screen layouts and 7 menu layouts");assertEquals("connected",IranVpnService.verifiedState(204));
  for(int code:new int[]{-1,200,302,500})assertEquals("tunnel",IranVpnService.verifiedState(code));
 }
 @Test public void atlasScreenshot()throws Exception{
  RuntimeEnvironment.setQualifiers("w393dp-h852dp-port-mdpi");RuntimeEnvironment.setFontScale(1f);
  try(org.robolectric.android.controller.ActivityController<MainActivity> ctl=Robolectric.buildActivity(MainActivity.class).setup()){
   MainActivity a=ctl.get();a.resumed=false;
   a.profiles=Profiles.parseAll("ss://YWVzLTI1Ni1nY206dGVzdA@127.0.0.1:19838#🇩🇪 آلمان");
   a.quota.total=30L<<30;a.quota.download=(long)(5.0*(1L<<30));a.quota.upload=(long)(.5*(1L<<30));a.quota.expire=System.currentTimeMillis()/1000+18*86400-60;
   a.book=new AccountBook(null);a.book.put(AccountBook.snapshot(a.profiles,"https://sample.example/one",0,a.quota),"","حساب اصلی","eco","one",true);a.applyAccount();
   Path out=Paths.get("build/atlas-preview");Files.createDirectories(out);
   for(String state:new String[]{"idle","starting","connected"}){
    IranVpnService.state=state;IranVpnService.latencyMs=128;a.go(0);a.updateStatus();
    ViewGroup parent=a.findViewById(android.R.id.content);View root=parent.getChildAt(0);
    root.measure(View.MeasureSpec.makeMeasureSpec(393,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(804,View.MeasureSpec.EXACTLY));root.layout(0,0,393,804);
    a.content.animate().cancel();a.content.setAlpha(1);a.content.setTranslationY(0);a.signal.animate().cancel();a.signal.setAlpha(1);a.signal.setScaleX(1);a.signal.setScaleY(1);
    check(root);
    assertTrue("atlas info cards below viewport",a.homePing.getBottom()>0);
    assertEquals("four tabs",4,((ViewGroup)((ViewGroup)((ViewGroup)root).getChildAt(1)).getChildAt(0)).getChildCount());
    android.graphics.Bitmap image=android.graphics.Bitmap.createBitmap(393,804,android.graphics.Bitmap.Config.ARGB_8888);
    root.draw(new android.graphics.Canvas(image));try(java.io.OutputStream stream=Files.newOutputStream(out.resolve("atlas-"+state+".png"))){image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,stream);}image.recycle();
   }
   IranVpnService.state="idle";IranVpnService.latencyMs=-1;
  }
  System.out.println("PASS screenshot rendering of Atlas connected, starting and idle");
 }
 @Test public void adaptiveNetworkPolicy()throws Exception{
  AdaptiveNetwork.Tuning wifi=AdaptiveNetwork.recommend(new AdaptiveNetwork.Snapshot(AdaptiveNetwork.Kind.WIFI,false,true,1500,20000,-50));
  assertEquals(1400,wifi.mtu);assertEquals(5,wifi.minutes);assertEquals(60,wifi.verifySeconds);
  AdaptiveNetwork.Tuning weak=AdaptiveNetwork.recommend(new AdaptiveNetwork.Snapshot(AdaptiveNetwork.Kind.WIFI,false,true,1500,800,-85));assertEquals(1280,weak.mtu);
  AdaptiveNetwork.Tuning mobile=AdaptiveNetwork.recommend(new AdaptiveNetwork.Snapshot(AdaptiveNetwork.Kind.CELLULAR,true,true,1500,10000,-80));
  assertEquals(1280,mobile.mtu);assertEquals(10,mobile.minutes);assertEquals(120,mobile.verifySeconds);
  assertEquals(1500,AdaptiveNetwork.recommend(new AdaptiveNetwork.Snapshot(AdaptiveNetwork.Kind.ETHERNET,false,true,1500,100000,Integer.MIN_VALUE)).mtu);
  assertEquals(1280,AdaptiveNetwork.recommend(new AdaptiveNetwork.Snapshot(AdaptiveNetwork.Kind.NONE,true,false,0,0,Integer.MIN_VALUE)).mtu);
  assertEquals(1400,AdaptiveNetwork.manual(500,99).mtu);assertEquals(5,AdaptiveNetwork.manual(500,99).minutes);
  ArrayList<Profiles.Profile> ps=Profiles.parseAll("ss://YWVzLTI1Ni1nY206dGVzdA@127.0.0.1:19838");
  JSONObject cfg=new JSONObject(Profiles.config(ps,-1,false,false,mobile.mtu,mobile.minutes,false));
  assertEquals(1280,cfg.getJSONArray("inbounds").getJSONObject(0).getInt("mtu"));
  assertEquals("10m",cfg.getJSONArray("outbounds").getJSONObject(1).getString("interval"));
  System.out.println("PASS adaptive MTU and probe policy");
 }
 @Test public void startupPolicy(){
  assertEquals(4500,StartupPolicy.timeoutMs(false));assertEquals(8000,StartupPolicy.timeoutMs(true));
  assertEquals(250,StartupPolicy.retryMs(false,1,true));assertEquals(750,StartupPolicy.retryMs(false,2,true));assertEquals(1500,StartupPolicy.retryMs(false,3,true));
  assertEquals(250,StartupPolicy.retryMs(false,1,false));assertEquals(30000,StartupPolicy.retryMs(false,4,true));
  assertEquals(5000,StartupPolicy.retryMs(true,1,true));assertEquals(10000,StartupPolicy.retryMs(true,2,true));
  assertEquals("tunnel",IranVpnService.verifiedState(200));assertEquals("connected",IranVpnService.verifiedState(204));
  System.out.println("PASS rapid startup probe schedule and strict verified state");
 }
 @Test public void multiAccountMigration()throws Exception{
  ArrayList<Profiles.Profile> one=Profiles.parseAll("ss://YWVzLTI1Ni1nY206dGVzdA@127.0.0.1:19838");
  ArrayList<Profiles.Profile> two=Profiles.parseAll("ss://YWVzLTI1Ni1nY206dGVzdA@127.0.0.1:19840");
  Profiles.Quota qa=new Profiles.Quota();qa.total=100;qa.upload=10;qa.download=20;
  AccountBook book=new AccountBook(AccountBook.snapshot(one,"https://sample.example/one",0,qa));String original=book.activeId();
  assertEquals(1,book.accounts().length());assertEquals(70,AccountBook.quota(book.active()).remaining());
  String other=book.put(AccountBook.snapshot(two,"https://sample.example/two",-1,new Profiles.Quota()),"","Elite-1","elite","order-2",false);
  assertEquals(original,book.activeId());assertEquals(2,book.accounts().length());
  assertEquals(other,book.put(AccountBook.snapshot(two,"https://sample.example/two",0,new Profiles.Quota()),"","","unknown","order-2",false));
  assertEquals(2,book.accounts().length());assertTrue(book.hasSource("https://sample.example/two"));book.select(other);
  AccountBook reopened=new AccountBook(new JSONObject(book.root.toString()));assertEquals(other,reopened.activeId());assertEquals(19840,AccountBook.nodes(reopened.active()).get(0).port);assertEquals("elite",reopened.active().getString("tier"));
  reopened.select(original);assertEquals(19838,AccountBook.nodes(reopened.active()).get(0).port);assertEquals(70,AccountBook.quota(reopened.active()).remaining());reopened.remove(original);assertEquals(other,reopened.activeId());reopened.remove(other);assertNull(reopened.active());
  System.out.println("PASS encrypted-vault schema migration, deduplication, separate quota and account selection");
 }
 @Test public void transportPolicy()throws Exception{
  Path dir=Paths.get("build/fixture");Files.createDirectories(dir);
  AdaptiveNetwork.Snapshot net=new AdaptiveNetwork.Snapshot(AdaptiveNetwork.Kind.CELLULAR,true,true,1500,10000,-80);
  ArrayList<Profiles.Profile> ss=Profiles.parseAll("ss://YWVzLTI1Ni1nY206dGVzdA@127.0.0.1:19838");
  String base=Profiles.config(ss,0);
  assertFalse(new JSONObject(TransportTuning.apply(base,0,true,"eco",net)).getJSONArray("outbounds").getJSONObject(0).has("multiplex"));
  JSONObject mux=new JSONObject(TransportTuning.apply(base,2,true,"eco",net)).getJSONArray("outbounds").getJSONObject(0);assertEquals(4,mux.getJSONObject("multiplex").getInt("max_streams"));
  Files.write(dir.resolve("mux-out.json"),mux.toString().getBytes("UTF-8"));
  JSONObject advertised=new JSONObject(mux.toString());advertised.remove("tag");
  ArrayList<Profiles.Profile> imported=StructuredProfiles.parse(advertised.toString());assertTrue(new JSONObject(TransportTuning.apply(Profiles.config(imported,0),0,true,"eco",net)).getJSONArray("outbounds").getJSONObject(0).getJSONObject("multiplex").getBoolean("enabled"));
  assertFalse(new JSONObject(TransportTuning.apply(Profiles.config(imported,0),1,true,"eco",net)).getJSONArray("outbounds").getJSONObject(0).has("multiplex"));
  ArrayList<Profiles.Profile> tls=Profiles.parseAll("trojan://test@127.0.0.1:19838?security=tls&sni=localhost");
  String tlsBase=Profiles.config(tls,0);
  JSONObject eco=new JSONObject(TransportTuning.apply(tlsBase,0,true,"eco",net)).getJSONArray("outbounds").getJSONObject(0);
  assertTrue(eco.getJSONObject("tls").getBoolean("record_fragment"));
  assertFalse(new JSONObject(TransportTuning.apply(tlsBase,0,true,"elite",net)).getJSONArray("outbounds").getJSONObject(0).getJSONObject("tls").has("record_fragment"));
  assertFalse(new JSONObject(TransportTuning.apply(tlsBase,0,false,"eco",net)).getJSONArray("outbounds").getJSONObject(0).getJSONObject("tls").has("record_fragment"));
  Files.write(dir.resolve("fragment-out.json"),eco.toString().getBytes("UTF-8"));
  ArrayList<Profiles.Profile> reality=Profiles.parseAll("vless://7ba5056b-97cf-42d2-8b84-e7bc2f709689@localhost:443?security=reality&pbk=sample&flow=xtls-rprx-vision");
  JSONObject safe=new JSONObject(TransportTuning.apply(Profiles.config(reality,0),2,true,"eco",net)).getJSONArray("outbounds").getJSONObject(0);assertFalse(safe.has("multiplex"));assertFalse(safe.getJSONObject("tls").has("record_fragment"));
  System.out.println("PASS MUX capability policy and Eco-only TLS record fragmentation");
 }
 @Test public void autoImportPolicy()throws Exception{
  JSONObject x=new JSONObject().put("status","pending");assertTrue(MainActivity.needsStatus(x));assertFalse(MainActivity.canAutoImport(x,true,true));
  x.put("status","fulfilled");assertTrue(MainActivity.canAutoImport(x,true,true));assertTrue(MainActivity.canAutoImport(x,false,true));assertFalse(MainActivity.canAutoImport(x,true,false));x.put("imported",true);assertFalse(MainActivity.needsStatus(x));assertFalse(MainActivity.canAutoImport(x,true,true));
 }
 @Test public void profiles()throws Exception{
  Path dir=Paths.get("build/fixture");Files.createDirectories(dir);
  Smoke.main(new String[]{dir.toString()});
  ArrayList<Profiles.Profile> ps=Profiles.parseAll("ss://YWVzLTI1Ni1nY206dGVzdA@127.0.0.1:19838");
  assertEquals(0,Profiles.restoredIndex(ps.get(0),ps));
  assertEquals(-1,Profiles.restoredIndex(null,ps));
  assertEquals(-1,Profiles.restoredIndex(Profiles.parse("ss://YWVzLTI1Ni1nY206dGVzdA@127.0.0.1:19840"),ps));
  for(int i=0;i<2;i++){
   JSONObject variant=new JSONObject(Profiles.config(ps,-1,i==1,true,1280,10));
   JSONArray rules=variant.getJSONObject("route").getJSONArray("rules");
   assertEquals(i+2,rules.length());assertEquals("hijack-dns",rules.getJSONObject(1).getString("action"));
   assertEquals("proxy",variant.getJSONObject("route").getString("final"));
   assertEquals("8.8.8.8",variant.getJSONObject("dns").getJSONArray("servers").getJSONObject(1).getString("server"));
   assertEquals(1280,variant.getJSONArray("inbounds").getJSONObject(0).getInt("mtu"));
   assertEquals("10m",variant.getJSONArray("outbounds").getJSONObject(1).getString("interval"));
   Files.write(dir.resolve("policy-"+i+".json"),variant.toString().getBytes("UTF-8"));
  }
  JSONObject cfg=new JSONObject(Profiles.config(ps,0));
  Files.write(dir.resolve("out.json"),cfg.getJSONArray("outbounds").getJSONObject(0).toString().getBytes("UTF-8"));
 }
 @Test public void extendedProfiles()throws Exception{
  Path dir=Paths.get("build/fixture");Files.createDirectories(dir);
  String id="7ba5056b-97cf-42d2-8b84-e7bc2f709689";
  ArrayList<Profiles.Profile> list=Profiles.parseAll("hy2://sample@example.com:443?sni=example.com#HY2\ntuic://"+id+":sample@example.com:443?sni=example.com#TUIC");
  assertEquals(2,list.size());
  for(int i=0;i<2;i++)Files.write(dir.resolve("extended-"+i+".json"),Profiles.config(list,i).getBytes("UTF-8"));
  String json=Profiles.obj("outbounds",Profiles.array(Profiles.obj("type","shadowsocks","tag","test","server","127.0.0.1","server_port",19838,"method","aes-256-gcm","password","test"),Profiles.obj("type","direct","tag","direct"))).toString();
  ArrayList<Profiles.Profile> js=Profiles.parseAll(json);assertEquals(1,js.size());
  String yaml="proxies:\n  - {name: test, type: ss, server: 127.0.0.1, port: 19838, cipher: aes-256-gcm, password: test}\n";
  assertEquals("shadowsocks",Profiles.parseAll(yaml).get(0).type);
  try{Profiles.parseAll("proxies:\n  - {name: bad, type: trojan, server: example.com, port: 443, password: test, skip-cert-verify: true}");fail();}catch(IllegalArgumentException expected){}
  JSONObject ir=new JSONObject(Profiles.config(js,0,false,false,1400,5,true));
  assertEquals(".ir",ir.getJSONObject("route").getJSONArray("rules").getJSONObject(2).getJSONArray("domain_suffix").getString(0));
  Files.write(dir.resolve("extended-region.json"),ir.toString().getBytes("UTF-8"));
  System.out.println("PASS structured import, two additional protocol parsers, opt-in domain route");
 }

 @Test public void diagnostics()throws Exception{
  Path dir=Paths.get("build/fixture");Files.createDirectories(dir);
  ArrayList<Profiles.Profile> ps=Profiles.parseAll("ss://YWVzLTI1Ni1nY206dGVzdA@127.0.0.1:19838#Alpha\nss://YWVzLTI1Ni1nY206dGVzdA@127.0.0.1:19840#Beta");
  Diagnostics.Session sess=new Diagnostics.Session(19841,2,"fixture-secret",1);
  for(int mode:new int[]{-1,0,1}){
   JSONObject cfg=new JSONObject(Diagnostics.config(Profiles.config(ps,mode),ps,mode,sess));
   assertEquals("socks",cfg.getJSONArray("inbounds").getJSONObject(1).getString("type"));
   JSONArray rules=cfg.getJSONObject("route").getJSONArray("rules");
   assertEquals("node-0",rules.getJSONObject(0).getJSONArray("auth_user").getString(0));
   assertEquals("reject",rules.getJSONObject(2).getString("action"));
   Files.write(dir.resolve("diagnostics-"+mode+".json"),cfg.toString().getBytes("UTF-8"));
  }
  assertEquals(8,Diagnostics.mbps(1000000,1),.01);
 }
 @Test public void livePingAndVisualState(){
  LivePingBudget.resetForTest();
  assertTrue(LivePingBudget.acquire(0));assertFalse(LivePingBudget.acquire(20000));
  LivePingBudget.release();assertFalse(LivePingBudget.acquire(19999));
  assertTrue(LivePingBudget.acquire(20000));LivePingBudget.release();
  assertFalse(LivePingBudget.acquire(39999));assertTrue(LivePingBudget.acquire(40000));LivePingBudget.release();
  assertEquals(0,LivePingBudget.next(4,4));assertEquals(-1,LivePingBudget.next(0,0));LivePingBudget.resetForTest();
  assertTrue(ConnectionOrb.verified("connected"));for(String state:new String[]{"idle","starting","tunnel","stopping","error"})assertFalse(ConnectionOrb.verified(state));
  assertNotEquals(ConnectionOrb.color("idle"),ConnectionOrb.color("connected"));
  assertNotEquals(ConnectionOrb.color("error"),ConnectionOrb.color("connected"));
  try(org.robolectric.android.controller.ActivityController<MainActivity> ctl=Robolectric.buildActivity(MainActivity.class).setup()){
   MainActivity a=ctl.get();ConnectionOrb view=new ConnectionOrb(a);
   view.measure(View.MeasureSpec.makeMeasureSpec(300,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(260,View.MeasureSpec.EXACTLY));view.layout(0,0,300,260);
   android.graphics.Bitmap bitmap=android.graphics.Bitmap.createBitmap(300,260,android.graphics.Bitmap.Config.ARGB_8888);
   for(String state:new String[]{"idle","starting","tunnel","connected","stopping","error"}){view.state(state);view.draw(new android.graphics.Canvas(bitmap));}
   assertNotEquals(0,bitmap.getPixel(150,130));bitmap.recycle();
  }
  System.out.println("PASS live ping request gate, visual states and canvas rendering");
 }
}



