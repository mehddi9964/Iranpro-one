package ir.pro.iranpro;
import static org.junit.Assert.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.security.*;
import java.security.cert.CertificateFactory;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.*;
import org.json.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34)
public class BondTest {
 @Test public void actualTwoLaneRelay()throws Exception{runRelay(false);}
 @Test public void fallbackAfterRejectedToken()throws Exception{runRelay(true);}
 void runRelay(boolean rejected)throws Exception{
  String path=System.getenv("IRANPRO_BOND_FIXTURE");if(path==null){System.out.println("SKIP bond fixture: not configured");return;}
  Path dir=Paths.get(path);String[] ports=new String(Files.readAllBytes(dir.resolve("ports"))).trim().split(" ");
  StringBuilder token=new StringBuilder();for(int i=0;i<32;i++)token.append(rejected?"99":"01");
  KeyStore ks=KeyStore.getInstance(KeyStore.getDefaultType());ks.load(null,null);
  try(InputStream in=Files.newInputStream(dir.resolve("cert.pem"))){ks.setCertificateEntry("relay",CertificateFactory.getInstance("X.509").generateCertificate(in));}
  TrustManagerFactory tm=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());tm.init(ks);
  SSLContext ssl=SSLContext.getInstance("TLS");ssl.init(null,tm.getTrustManagers(),new SecureRandom());
  Diagnostics.Session sess=new Diagnostics.Session(Integer.parseInt(ports[1]),2,"fixture-secret",0);
  BondClient.Config cfg=new BondClient.Config("relay.test",Integer.parseInt(ports[0]),token.toString());
  try(BondClient b=new BondClient(cfg,sess,new int[]{0,1},ssl.getSocketFactory());Socket client=new Socket("127.0.0.1",b.listener.getLocalPort())){
   Process core=null;
   String corePath=System.getenv("IRANPRO_BOND_CORE");
   if(corePath!=null){
    ArrayList<Profiles.Profile> profiles=new ArrayList<>();
    for(int i=0;i<2;i++)profiles.add(new Profiles.Profile("Test "+i,"socks","127.0.0.1",sess.port,Profiles.obj("type","socks","version","5","server","127.0.0.1","server_port",sess.port,"username","node-"+i,"password",sess.password)));
    Diagnostics.Session local=Diagnostics.Session.create(2,0);
    // Construct a dedicated BondClient with a distinct central diagnostics port.
    String base=Diagnostics.config(Profiles.config(profiles,-1),profiles,-1,local);
    // routeConfig uses b.session which points to the fixture upstream. Drop that original
    // diagnostic listener (the fixture owns its port); bind only the dedicated lanes.
    JSONObject runtime=new JSONObject(b.routeConfig(base));
    JSONArray old=runtime.getJSONArray("inbounds"),lanes=new JSONArray();
    for(int j=0;j<old.length();j++)if(old.getJSONObject(j).optString("tag").startsWith("bond-lane-"))lanes.put(old.get(j));
    runtime.put("inbounds",lanes);runtime.remove("dns");JSONObject route=runtime.getJSONObject("route");route.remove("default_domain_resolver");route.remove("auto_detect_interface");
    // No urltest probes are needed in this fixture; both lanes already route by tag.
    JSONArray outs=runtime.getJSONArray("outbounds");JSONArray safeOuts=new JSONArray();
    for(int j=0;j<outs.length();j++)if(!outs.getJSONObject(j).optString("tag").equals("proxy"))safeOuts.put(outs.get(j));
    runtime.put("outbounds",safeOuts);route.put("final","node-0");
    JSONArray allRules=route.getJSONArray("rules");JSONArray laneRules=new JSONArray();laneRules.put(allRules.get(0));laneRules.put(allRules.get(1));route.put("rules",laneRules);
    Path config=dir.resolve("real-core-"+rejected+".json");Files.write(config,runtime.toString().getBytes("UTF-8"));
    core=new ProcessBuilder(corePath,"run","-c",config.toString()).redirectErrorStream(true).redirectOutput(dir.resolve("core-"+rejected+".log").toFile()).start();
    boolean ready=false;for(int tries=0;tries<50;tries++){try(Socket check=new Socket("127.0.0.1",b.laneSession(0).port)){ready=true;break;}catch(IOException wait){Thread.sleep(100);}}
    if(!ready){core.destroy();throw new IOException("Real core did not start: "+new String(Files.readAllBytes(dir.resolve("core-"+rejected+".log"))));}
   }
   try{
   b.start();client.setSoTimeout(20000);DataInputStream in=new DataInputStream(client.getInputStream());DataOutputStream out=new DataOutputStream(client.getOutputStream());
   out.write(new byte[]{5,1,2});out.flush();assertEquals(5,in.readUnsignedByte());assertEquals(2,in.readUnsignedByte());
   byte[] pwd=b.password.getBytes("US-ASCII");out.write(new byte[]{1,4,98,111,110,100});out.writeByte(pwd.length);out.write(pwd);out.flush();assertEquals(1,in.readUnsignedByte());assertEquals(0,in.readUnsignedByte());
   byte[] host="example.test".getBytes("US-ASCII");out.write(new byte[]{5,1,0,3});out.writeByte(host.length);out.write(host);out.writeShort(443);out.flush();
   byte[] response=new byte[10];in.readFully(response);assertEquals(0,response[1]);
   byte[] payload=new byte[2*1024*1024];new Random(7).nextBytes(payload);
   ExecutorService send=Executors.newSingleThreadExecutor();
   try{
    Future<?> writer=send.submit(()->{try{out.write(payload);out.flush();client.shutdownOutput();}catch(IOException e){throw new UncheckedIOException(e);}});
    ByteArrayOutputStream got=new ByteArrayOutputStream();byte[] buf=new byte[16384];int n;while((n=in.read(buf))!=-1)got.write(buf,0,n);
    writer.get(20,TimeUnit.SECONDS);assertArrayEquals(payload,got.toByteArray());
    if(rejected){assertTrue(b.failures.get()>0);assertEquals(0,b.up.get(0)+b.up.get(1));assertEquals(0,b.down.get(0)+b.down.get(1));System.out.println("PASS invalid WSS token: new flow falls back through authenticated Eco SOCKS, same bytes");}
    else{assertTrue(b.up.get(0)>0&&b.up.get(1)>0&&b.down.get(0)>0&&b.down.get(1)>0);
    assertEquals(payload.length,b.up.get(0)+b.up.get(1));assertEquals(payload.length,b.down.get(0)+b.down.get(1));
    System.out.println("PASS Android Java BondClient + Python WSS reverse proxy: 2 MiB same TCP flow, byte-for-byte, both directions both lanes");}
   }finally{send.shutdownNow();}
   if(core!=null)System.out.println("PASS real sing-box authenticated dedicated SOCKS lane routing + WSS");
   }finally{if(core!=null){core.destroy();if(!core.waitFor(5,TimeUnit.SECONDS))core.destroyForcibly();}}
  }
 }
 @Test public void routesAndEligibility()throws Exception{
  ArrayList<Profiles.Profile> p=Profiles.parseAll("ss://YWVzLTI1Ni1nY206dGVzdA@one.example:443#One\nss://YWVzLTI1Ni1nY206dGVzdA@two.example:443#Two");
  assertArrayEquals(new int[]{0,1},BondClient.nodes(p,-1));assertArrayEquals(new int[]{1,0},BondClient.nodes(p,1));
  assertNull(BondClient.nodes(new ArrayList<>(p.subList(0,1)),-1));
  ArrayList<Profiles.Profile> same=Profiles.parseAll("ss://YWVzLTI1Ni1nY206dGVzdA@one.example:443#One\nss://YWVzLTI1Ni1nY206b3RoZXI@one.example:443#Other");assertArrayEquals(new int[]{0,1},BondClient.nodes(same,-1));
  StringBuilder token=new StringBuilder();for(int i=0;i<64;i++)token.append("a");
  assertEquals(443,BondClient.Config.from(Profiles.obj("host","relay.test","port",8443,"token",token.toString())).port);
  try(BondClient b=new BondClient(new BondClient.Config("relay.test",443,token.toString()),new Diagnostics.Session(19997,2,"fixture",0),new int[]{0,1})){
   String base=Diagnostics.config(Profiles.config(p,-1,false,false,1400,5),p,-1,b.session);
   String config=b.routeConfig(base);JSONObject root=new JSONObject(config);
   JSONArray rules=root.getJSONObject("route").getJSONArray("rules");
   assertEquals("bond-lane-0",rules.getJSONObject(0).getJSONArray("inbound").getString(0));
   assertEquals("node-0",rules.getJSONObject(0).getString("outbound"));assertEquals("node-1",rules.getJSONObject(1).getString("outbound"));
   assertEquals("diagnostics",rules.getJSONObject(2).getJSONArray("inbound").getString(0));
   assertNotEquals(b.laneSession(0).port,b.laneSession(1).port);
   JSONObject rule=rules.getJSONObject(rules.length()-1);assertEquals("tcp",rule.getString("network"));assertEquals("eco-bond",rule.getString("outbound"));assertEquals("proxy",root.getJSONObject("route").getString("final"));
   assertEquals("proxy",root.getJSONObject("dns").getJSONArray("servers").getJSONObject(1).getString("detour"));
   Path path=Paths.get("build/fixture/bond-config.json");Files.createDirectories(path.getParent());Files.write(path,config.getBytes("UTF-8"));
   System.out.println("PASS distinct profiles including shared CDN host, migrated port 443, authenticated local SOCKS route, existing DNS and other TCP/UDP routing preserved");
  }
 }
}
