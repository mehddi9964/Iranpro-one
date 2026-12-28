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
  static Config from(JSONObject o){return new Config(o.optString("host"),o.optInt("port",8443),o.optString("token"));}
  JSONObject json()throws Exception{return Profiles.obj("host",host,"port",port,"token",token);}
 }
 static int[] nodes(ArrayList<Profiles.Profile> profiles,int selected){
  if(profiles.size()<2)return null;int first=selected>=0&&selected<profiles.size()?selected:0;
  for(int i=0;i<profiles.size();i++)if(i!=first&&!profiles.get(i).host.equalsIgnoreCase(profiles.get(first).host))return new int[]{first,i};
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
 final AtomicInteger active=new AtomicInteger(),paired=new AtomicInteger(),failures=new AtomicInteger();
 final ExecutorService pool=Executors.newCachedThreadPool(r->{Thread t=new Thread(r,"iranpro-bond");t.setDaemon(true);return t;});
 final Set<Flow> flows=ConcurrentHashMap.newKeySet();final Semaphore permits=new Semaphore(12);
 volatile boolean closed;
 BondClient(Config c,Diagnostics.Session s,int[] n)throws IOException{
  this(c,s,n,(SSLSocketFactory)SSLSocketFactory.getDefault());
 }
 BondClient(Config c,Diagnostics.Session s,int[] n,SSLSocketFactory factory)throws IOException{
  config=c;tlsFactory=factory;session=s;nodes=n.clone();byte[] pass=new byte[24];RANDOM.nextBytes(pass);
  StringBuilder b=new StringBuilder();for(byte x:pass)b.append(String.format(Locale.US,"%02x",x&255));password=b.toString();
  listener=new ServerSocket(0,12,InetAddress.getByName("127.0.0.1"));
 }
 String routeConfig(String base)throws Exception{
  JSONObject root=new JSONObject(base);root.getJSONArray("outbounds").put(Profiles.obj("type","socks","tag","eco-bond","server","127.0.0.1","server_port",listener.getLocalPort(),"version","5","username","bond","password",password,"network","tcp"));
  root.getJSONObject("route").getJSONArray("rules").put(Profiles.obj("network","tcp","port",Profiles.array(80,443),"action","route","outbound","eco-bond"));return root.toString();
 }
 void start(){pool.execute(()->{while(!closed){try{
  Socket sock=listener.accept();if(!permits.tryAcquire()){sock.close();continue;}Flow f=new Flow(sock);flows.add(f);
  try{pool.execute(()->{try{f.run();}finally{f.close();flows.remove(f);permits.release();}});}catch(RejectedExecutionException e){f.close();flows.remove(f);permits.release();}
 }catch(IOException e){if(!closed)failures.incrementAndGet();break;}}});}
 @Override public void close(){closed=true;try{listener.close();}catch(IOException ignored){}for(Flow flow:flows)flow.close();pool.shutdownNow();}
 static void closeSocket(Socket s){if(s!=null)try{s.close();}catch(IOException ignored){}}
 static void reply(OutputStream out,int code)throws IOException{out.write(new byte[]{5,(byte)code,0,1,0,0,0,0,0,0});out.flush();}
 final class Flow implements Closeable {
  final Socket local;final Set<Socket> sockets=ConcurrentHashMap.newKeySet();final AtomicBoolean ended=new AtomicBoolean();boolean success;
  Flow(Socket s){local=s;sockets.add(s);}
  void track(Socket s)throws IOException{sockets.add(s);if(ended.get()){closeSocket(s);throw new IOException("Closed");}}
  @Override public void close(){ended.set(true);for(Socket s:sockets)closeSocket(s);}
  String address(DataInputStream in,int type)throws IOException{
   if(type==3){int n=in.readUnsignedByte();if(n<1||n>253)throw new IOException("domain");byte[] b=new byte[n];in.readFully(b);return new String(b,"US-ASCII");}
   if(type==1||type==4){byte[] b=new byte[type==1?4:16];in.readFully(b);return InetAddress.getByAddress(b).getHostAddress();}
   throw new IOException("address");
  }
  Socket lane(int idx,byte[] sid,String host,int port)throws IOException{
   Socket raw=Diagnostics.socks(session,nodes[idx],config.host,config.port);track(raw);
   SSLSocket tls=(SSLSocket)tlsFactory.createSocket(raw,config.host,config.port,true);track(tls);
   SSLParameters params=tls.getSSLParameters();params.setEndpointIdentificationAlgorithm("HTTPS");tls.setSSLParameters(params);tls.setSoTimeout(18000);tls.startHandshake();
   DataOutputStream out=new DataOutputStream(tls.getOutputStream());byte[] domain=host.getBytes("US-ASCII");
   out.writeBytes("IPB1");out.write(config.secret);out.write(sid);out.writeByte(idx);out.writeByte(domain.length);out.write(domain);out.writeShort(port);out.flush();
   if(tls.getInputStream().read()!=0)throw new IOException("Relay rejected");
   tls.setSoTimeout(IDLE);return tls;
  }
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
    byte[] sid=new byte[16];RANDOM.nextBytes(sid);
    CompletionService<Socket> connects=new ExecutorCompletionService<>(pool);
    Future<Socket> aa=connects.submit(()->lane(0,sid,host,port)),bb=connects.submit(()->lane(1,sid,host,port));work.add(aa);work.add(bb);
    // Keep lane order for byte counters.
    Socket[] lanes={aa.get(28,TimeUnit.SECONDS),bb.get(28,TimeUnit.SECONDS)};
    paired.incrementAndGet();success=true;reply(out,0);local.setSoTimeout(IDLE);
    List<BlockingQueue<Frame>> queues=Arrays.asList(new ArrayBlockingQueue<Frame>(12),new ArrayBlockingQueue<Frame>(12));Reorder reorder=new Reorder(local);
    CompletionService<Void> transfers=new ExecutorCompletionService<>(pool);
    work.add(transfers.submit(()->{long seq=0;int index=0;byte[] b=new byte[CHUNK];while(true){int count=in.read(b);if(count<0){for(BlockingQueue<Frame> q:queues)q.put(new Frame(seq,new byte[0]));return null;}if(count==0)continue;queues.get(index++&1).put(new Frame(seq,Arrays.copyOf(b,count)));seq+=count;}}));
    for(int k=0;k<2;k++){final int index=k;Socket lane=lanes[k];
     work.add(transfers.submit(()->{DataOutputStream d=new DataOutputStream(lane.getOutputStream());while(true){Frame frame=queues.get(index).take();d.writeLong(frame.offset);d.writeInt(frame.data.length);d.write(frame.data);d.flush();if(frame.data.length==0)return null;up.addAndGet(index,frame.data.length);}}));
     work.add(transfers.submit(()->{DataInputStream d=new DataInputStream(lane.getInputStream());while(true){long seq=d.readLong();int len=d.readInt();if(len<0||len>CHUNK)throw new IOException("frame");byte[] data=new byte[len];d.readFully(data);reorder.accept(seq,data);if(len==0)return null;down.addAndGet(index,len);}}));
    }
    for(int i=0;i<5;i++)transfers.take().get();
   }catch(Exception e){if(!closed){failures.incrementAndGet();if(!success)try{reply(local.getOutputStream(),1);}catch(IOException ignored){}}}
   finally{close();for(Future<?> f:work)f.cancel(true);active.decrementAndGet();if(success)paired.decrementAndGet();}
  }
 }
}
