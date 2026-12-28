package ir.pro.iranpro;

import java.io.*;
import java.net.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.net.ssl.*;
import org.json.*;

/** Experimental two-lane TCP striping. Each lane is separately TLS authenticated via its own profile. */
final class BondClient implements Closeable {
 static final int CHUNK=16384, WINDOW=2*1024*1024, IDLE=120000;
 static final SecureRandom RANDOM=new SecureRandom();
 static final class Config {
  final String host; final int port; final String token; final byte[] secret;
  Config(String host,int port,String token){
   this.host=host.trim().toLowerCase(Locale.ROOT);this.port=port;this.token=token.trim();
   if(!this.host.matches("[a-z0-9][a-z0-9.-]{0,251}[a-z0-9]")||!this.host.contains(".")||port<1||port>65535||!this.token.matches("[0-9a-fA-F]{64}"))throw new IllegalArgumentException("Bond settings");
   secret=new byte[32];for(int i=0;i<32;i++)secret[i]=(byte)Integer.parseInt(this.token.substring(i*2,i*2+2),16);
  }
  static Config from(JSONObject o){return new Config(o.optString("host"),"wss".equals(o.optString("transport"))?o.optInt("port",443):443,o.optString("token"));}
  JSONObject json()throws Exception{return Profiles.obj("host",host,"port",port,"token",token,"transport","wss");}
 }
 static int[] nodes(ArrayList<Profiles.Profile> profiles,int selected){
  if(profiles.size()<2)return null;int first=selected>=0&&selected<profiles.size()?selected:0;
  for(int i=0;i<profiles.size();i++)if(i!=first&&!profiles.get(i).host.equalsIgnoreCase(profiles.get(first).host))return new int[]{first,i};
  for(int i=0;i<profiles.size();i++)if(i!=first&&!profiles.get(i).outbound.toString().equals(profiles.get(first).outbound.toString()))return new int[]{first,i};
  return null;
 }
 static final class Frame {final long offset;final byte[] data;Frame(long offset,byte[] data){this.offset=offset;this.data=data;}}
 static final class Reorder {
  long next=0,end=-1;int bytes=0,ends=0;final TreeMap<Long,byte[]> pending=new TreeMap<>();final Socket dest;final OutputStream out;
  Reorder(Socket dest)throws IOException{this.dest=dest;out=dest.getOutputStream();}
  synchronized void accept(long seq,byte[] data)throws IOException{
   if(seq<next||seq-next>WINDOW)throw new IOException("Bond receive window");
   if(data.length==0){if(end>=0&&end!=seq)throw new IOException("End mismatch");end=seq;ends++;}
   else{
    if(pending.containsKey(seq)||bytes+data.length>WINDOW||end>=0&&seq+data.length>end)throw new IOException("Invalid frame");
    pending.put(seq,data);bytes+=data.length;
    while(pending.containsKey(next)){byte[] p=pending.remove(next);next+=p.length;bytes-=p.length;out.write(p);}
    out.flush();
   }
   if(ends==2){if(next!=end||!pending.isEmpty())throw new IOException("Missing data");dest.shutdownOutput();}
  }
 }
 final Config config;final SSLSocketFactory tlsFactory;final Diagnostics.Session session;final int[] nodes;final ServerSocket listener;final String password;
 final AtomicLongArray up=new AtomicLongArray(2),down=new AtomicLongArray(2);
 final AtomicInteger active=new AtomicInteger(),paired=new AtomicInteger(),failures=new AtomicInteger(),fallback=new AtomicInteger();
 final AtomicReferenceArray<String> laneStatus=new AtomicReferenceArray<>(new String[]{"آماده","آماده"});final AtomicLong retryAfter=new AtomicLong();
 final ExecutorService pool=Executors.newCachedThreadPool(r->{Thread t=new Thread(r,"iranpro-bond");t.setDaemon(true);return t;});
 final Set<Flow> flows=ConcurrentHashMap.newKeySet();final Semaphore permits=new Semaphore(12);
 volatile boolean closed;
 volatile Diagnostics.SocketPreparation protectSocket;
 interface Resolver {InetAddress[] resolve(String host)throws IOException;}
 volatile Resolver resolver;
 Diagnostics.Session[] laneSessions;

 BondClient(Config c,Diagnostics.Session s,int[] n)throws IOException{
  this(c,s,n,(SSLSocketFactory)SSLSocketFactory.getDefault());
 }
 BondClient(Config c,Diagnostics.Session s,int[] n,SSLSocketFactory factory)throws IOException{
  config=c;tlsFactory=factory;session=s;nodes=n.clone();byte[] pass=new byte[24];RANDOM.nextBytes(pass);
  StringBuilder b=new StringBuilder();for(byte x:pass)b.append(String.format(Locale.US,"%02x",x&255));password=b.toString();
  listener=new ServerSocket(0,12,InetAddress.getByName("127.0.0.1"));
 }
 String routeConfig(String base)throws Exception{
  JSONObject root=new JSONObject(base);
  // Dedicated authenticated loopback listener per lane: route by inbound tag, not auth metadata.
  // Reserve all three ports simultaneously so lane ports cannot collide.
  try(ServerSocket a=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"));ServerSocket b=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"))){
   if(a.getLocalPort()==session.port||b.getLocalPort()==session.port)throw new IOException("Local port conflict");
   laneSessions=new Diagnostics.Session[]{new Diagnostics.Session(a.getLocalPort(),session.count,session.password,session.epoch),new Diagnostics.Session(b.getLocalPort(),session.count,session.password,session.epoch)};
  }
  JSONArray rules=new JSONArray();JSONArray previous=root.getJSONObject("route").getJSONArray("rules");
  for(int i=0;i<2;i++){
   String tag="bond-lane-"+i;int node=nodes[i];
   // Diagnostics.config maps a manually selected profile to proxy; find its actual tag.
   String outbound=null;for(int j=0;j<previous.length();j++){JSONObject r=previous.getJSONObject(j);JSONArray users=r.optJSONArray("auth_user");if(users!=null&&users.length()==1&&("node-"+node).equals(users.optString(0))){outbound=r.getString("outbound");break;}}
   if(outbound==null)throw new IOException("Lane route missing");
   root.getJSONArray("inbounds").put(Profiles.obj("type","socks","tag",tag,"listen","127.0.0.1","listen_port",laneSessions[i].port,"users",Profiles.array(Profiles.obj("username","node-"+node,"password",session.password))));
   rules.put(Profiles.obj("inbound",Profiles.array(tag),"action","route","outbound",outbound));
  }
  for(int i=0;i<previous.length();i++)rules.put(previous.get(i));root.getJSONObject("route").put("rules",rules);
  root.getJSONArray("outbounds").put(Profiles.obj("type","socks","tag","eco-bond","server","127.0.0.1","server_port",listener.getLocalPort(),"version","5","username","bond","password",password,"network","tcp"));
  root.getJSONObject("route").getJSONArray("rules").put(Profiles.obj("network","tcp","port",Profiles.array(80,443),"action","route","outbound","eco-bond"));return root.toString();
 }
 Diagnostics.Session laneSession(int idx){return laneSessions==null?session:laneSessions[idx];}
 Socket connectLane(int idx,String host,int port,boolean resolveRetry)throws IOException{
  Diagnostics.Session s=laneSession(idx);
  try{return Diagnostics.socks(s,nodes[idx],host,port,null,protectSocket);}
  catch(Diagnostics.SocksFailure e){
   Resolver r=resolver;if(!resolveRetry||r==null||!e.phase.equals("مسیر مقصد"))throw e;
   InetAddress[] addresses;try{addresses=r.resolve(host);}catch(IOException|RuntimeException dns){throw new Diagnostics.SocksFailure("DNS تونل",-1,dns);}
   if(addresses.length==0)throw new Diagnostics.SocksFailure("DNS تونل",-1,null);
   int attempts=0;Diagnostics.SocksFailure last=e;
   for(InetAddress ip:addresses){if(attempts++>=2)break;try{return Diagnostics.socks(s,nodes[idx],host,port,ip,protectSocket);}catch(Diagnostics.SocksFailure failure){last=failure;}}
   throw last;
  }
 }
 void start(){pool.execute(()->{while(!closed){try{
  Socket sock=listener.accept();if(!permits.tryAcquire()){sock.close();continue;}Flow f=new Flow(sock);flows.add(f);
  try{pool.execute(()->{try{f.run();}finally{f.close();flows.remove(f);permits.release();}});}catch(RejectedExecutionException e){f.close();flows.remove(f);permits.release();}
 }catch(IOException e){if(!closed)failures.incrementAndGet();break;}}});}
 @Override public void close(){closed=true;try{listener.close();}catch(IOException ignored){}for(Flow flow:flows)flow.close();pool.shutdownNow();}
 static void closeSocket(Socket s){if(s!=null)try{s.close();}catch(IOException ignored){}}
 static void reply(OutputStream out,int code)throws IOException{out.write(new byte[]{5,(byte)code,0,1,0,0,0,0,0,0});out.flush();}
 final class Flow implements Closeable {
  final Socket local;final Set<Socket> sockets=ConcurrentHashMap.newKeySet();final AtomicBoolean ended=new AtomicBoolean();boolean success,replied;volatile boolean abandoned;
  Flow(Socket s){local=s;sockets.add(s);}
  void track(Socket s)throws IOException{sockets.add(s);if(ended.get()||abandoned){closeSocket(s);throw new IOException("Closed");}}
  @Override public void close(){ended.set(true);for(Socket s:sockets)closeSocket(s);}
  String address(DataInputStream in,int type)throws IOException{
   if(type==3){int n=in.readUnsignedByte();if(n<1||n>253)throw new IOException("domain");byte[] b=new byte[n];in.readFully(b);return new String(b,"US-ASCII");}
   if(type==1||type==4){byte[] b=new byte[type==1?4:16];in.readFully(b);return InetAddress.getByAddress(b).getHostAddress();}
   throw new IOException("address");
  }
  BondWebSocket lane(int idx,byte[] sid,String host,int port)throws IOException{
   String stage="SOCKS";
   try{
    laneStatus.set(idx,"در حال اتصال");Socket raw=connectLane(idx,config.host,config.port,true);track(raw);
    stage="TLS";SSLSocket tls=(SSLSocket)tlsFactory.createSocket(raw,config.host,config.port,true);track(tls);
    SSLParameters params=tls.getSSLParameters();params.setEndpointIdentificationAlgorithm("HTTPS");tls.setSSLParameters(params);tls.setSoTimeout(18000);tls.startHandshake();
    stage="WSS";BondWebSocket ws=new BondWebSocket(tls,config.host,config.port);
    stage="relay";ByteArrayOutputStream message=new ByteArrayOutputStream();DataOutputStream out=new DataOutputStream(message);byte[] domain=host.getBytes("US-ASCII");
    out.writeBytes("IPB2");out.write(config.secret);out.write(sid);out.writeByte(idx);out.writeByte(domain.length);out.write(domain);out.writeShort(port);ws.out.write(message.toByteArray());
    int result=ws.in.read();if(result!=0){String[] reasons={"","کلید نامعتبر","ظرفیت تکمیل","مسیر دوم نرسید","مقصد ناموفق","نسخه پروتکل"};laneStatus.set(idx,result>0&&result<reasons.length?reasons[result]:"سرور پاسخ نداد");throw new IOException("Relay rejected");}
    tls.setSoTimeout(IDLE);laneStatus.set(idx,"WSS برقرار");return ws;
   }catch(IOException e){if(!abandoned){String current=laneStatus.get(idx);if(current.equals("در حال اتصال")){String reason=e instanceof Diagnostics.SocksFailure?((Diagnostics.SocksFailure)e).label():e instanceof SocketTimeoutException?"زمان‌بر":e instanceof SSLException?"گواهی/SSL":e.getMessage()!=null&&e.getMessage().matches("HTTP [0-9]{3}")?e.getMessage():"ناموفق";laneStatus.set(idx,stage+" "+reason);}}throw e;}
  }
  void normalFallback(String host,int port,DataInputStream localIn,OutputStream localOut)throws Exception{
   Socket raw=connectLane(0,host,port,false);sockets.add(raw);if(ended.get()){closeSocket(raw);throw new IOException("Closed");}
   raw.setSoTimeout(IDLE);local.setSoTimeout(IDLE);fallback.incrementAndGet();
   ArrayList<Future<?>> transfers=new ArrayList<>();
   try{
    reply(localOut,0);replied=true;CompletionService<Void> done=new ExecutorCompletionService<>(pool);
    transfers.add(done.submit(()->{copy(localIn,raw.getOutputStream());raw.shutdownOutput();return null;}));
    transfers.add(done.submit(()->{copy(raw.getInputStream(),localOut);local.shutdownOutput();return null;}));
    for(int i=0;i<2;i++)done.take().get();
   }finally{closeSocket(raw);for(Future<?> f:transfers)f.cancel(true);fallback.decrementAndGet();}
  }
  void copy(InputStream in,OutputStream out)throws IOException{byte[] buf=new byte[16384];int n;while((n=in.read(buf))!=-1){if(n==0)continue;out.write(buf,0,n);out.flush();}}
  void run(){active.incrementAndGet();ArrayList<Future<?>> work=new ArrayList<>();
   try{
    local.setSoTimeout(20000);DataInputStream in=new DataInputStream(local.getInputStream());OutputStream out=local.getOutputStream();
    if(in.readUnsignedByte()!=5)throw new IOException();int n=in.readUnsignedByte();boolean auth=false;while(n-->0)auth|=in.readUnsignedByte()==2;
    out.write(new byte[]{5,(byte)(auth?2:255)});out.flush();if(!auth)throw new IOException("auth method");
    if(in.readUnsignedByte()!=1)throw new IOException();byte[] u=new byte[in.readUnsignedByte()];in.readFully(u);byte[] p=new byte[in.readUnsignedByte()];in.readFully(p);
    boolean ok=MessageDigest.isEqual(p,password.getBytes("US-ASCII"))&&Arrays.equals(u,new byte[]{98,111,110,100});out.write(new byte[]{1,(byte)(ok?0:1)});out.flush();if(!ok)throw new IOException("auth");
    if(in.readUnsignedByte()!=5||in.readUnsignedByte()!=1||in.readUnsignedByte()!=0)throw new IOException("command");
    String host=address(in,in.readUnsignedByte());int port=in.readUnsignedShort();
    if((port!=80&&port!=443)||!host.matches("[A-Za-z0-9.:-]{1,253}"))throw new IOException("destination");
    if(System.nanoTime()<retryAfter.get()){normalFallback(host,port,in,out);return;}
    byte[] sid=new byte[16];RANDOM.nextBytes(sid);
    CompletionService<BondWebSocket> connects=new ExecutorCompletionService<>(pool);
    Future<BondWebSocket> aa=connects.submit(()->lane(0,sid,host,port)),bb=connects.submit(()->lane(1,sid,host,port));work.add(aa);work.add(bb);
    BondWebSocket[] lanes;
    try{connects.take().get();connects.take().get();lanes=new BondWebSocket[]{aa.get(),bb.get()};}
    catch(Exception failure){
     abandoned=true;aa.cancel(true);bb.cancel(true);for(Socket socket:sockets)if(socket!=local)closeSocket(socket);
     failures.incrementAndGet();retryAfter.set(System.nanoTime()+TimeUnit.SECONDS.toNanos(20));
     normalFallback(host,port,in,out);return;
    }
    paired.incrementAndGet();success=true;reply(out,0);replied=true;local.setSoTimeout(IDLE);
    List<BlockingQueue<Frame>> queues=Arrays.asList(new ArrayBlockingQueue<Frame>(12),new ArrayBlockingQueue<Frame>(12));Reorder reorder=new Reorder(local);
    CompletionService<Void> transfers=new ExecutorCompletionService<>(pool);
    work.add(transfers.submit(()->{long seq=0;int index=0;byte[] b=new byte[CHUNK];while(true){int count=in.read(b);if(count<0){for(BlockingQueue<Frame> q:queues)q.put(new Frame(seq,new byte[0]));return null;}if(count==0)continue;queues.get(index++&1).put(new Frame(seq,Arrays.copyOf(b,count)));seq+=count;}}));
    for(int k=0;k<2;k++){final int index=k;BondWebSocket lane=lanes[k];
     work.add(transfers.submit(()->{while(true){Frame frame=queues.get(index).take();ByteArrayOutputStream bytes=new ByteArrayOutputStream(12+frame.data.length);DataOutputStream d=new DataOutputStream(bytes);d.writeLong(frame.offset);d.writeInt(frame.data.length);d.write(frame.data);lane.out.write(bytes.toByteArray());if(frame.data.length==0)return null;up.addAndGet(index,frame.data.length);}}));
     work.add(transfers.submit(()->{DataInputStream d=new DataInputStream(lane.in);while(true){long seq=d.readLong();int len=d.readInt();if(len<0||len>CHUNK)throw new IOException("frame");byte[] data=new byte[len];d.readFully(data);reorder.accept(seq,data);if(len==0)return null;down.addAndGet(index,len);}}));
    }
    for(int i=0;i<5;i++)transfers.take().get();
   }catch(Exception e){if(!closed){failures.incrementAndGet();if(!replied)try{reply(local.getOutputStream(),1);}catch(IOException ignored){}}}
   finally{close();for(Future<?> f:work)f.cancel(true);active.decrementAndGet();if(success)paired.decrementAndGet();}
  }
 }
}
