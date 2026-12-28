package ir.pro.iranpro;

import java.io.*;
import java.net.*;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.*;
import org.json.*;

/** Authenticated localhost SOCKS routes; every sample is explicitly routed to its own profile. */
final class Diagnostics {
 static final ScheduledExecutorService deadline=Executors.newSingleThreadScheduledExecutor(r->{Thread t=new Thread(r,"diagnostic-deadline");t.setDaemon(true);return t;});
 static final int DOWN=4*1024*1024, UP=1024*1024;
 static final class Session {
  final int port, count; final String password; final long epoch;
  Session(int port,int count,String password,long epoch){this.port=port;this.count=count;this.password=password;this.epoch=epoch;}
  static Session create(int count,long epoch)throws IOException{
   byte[] secret=new byte[24];new SecureRandom().nextBytes(secret);
   StringBuilder b=new StringBuilder();for(byte x:secret)b.append(String.format(Locale.US,"%02x",x&255));
   try(ServerSocket s=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"))){return new Session(s.getLocalPort(),count,b.toString(),epoch);}
  }
 }
 static final class Result {
  long ping=-1; double down=-1,up=-1; String status=""; long measured;
 }
 static String config(String base,ArrayList<Profiles.Profile> profiles,int selected,Session session)throws Exception{
  JSONObject root=new JSONObject(base);JSONArray outs=root.getJSONArray("outbounds"),users=new JSONArray(),rules=new JSONArray();
  for(int i=0;i<profiles.size();i++){
   String tag=selected==i?"proxy":"node-"+i;
   if(selected>=0&&selected!=i){JSONObject o=new JSONObject(profiles.get(i).outbound.toString());o.put("tag",tag);outs.put(o);}
   String user="node-"+i;users.put(Profiles.obj("username",user,"password",session.password));
   rules.put(Profiles.obj("inbound",Profiles.array("diagnostics"),"auth_user",Profiles.array(user),"action","route","outbound",tag));
  }
  rules.put(Profiles.obj("inbound",Profiles.array("diagnostics"),"action","reject"));
  JSONObject route=root.getJSONObject("route");JSONArray previous=route.getJSONArray("rules");
  for(int i=0;i<previous.length();i++)rules.put(previous.get(i));route.put("rules",rules);
  root.getJSONArray("inbounds").put(Profiles.obj("type","socks","tag","diagnostics","listen","127.0.0.1","listen_port",session.port,"users",users));
  return root.toString();
 }
 static void exact(InputStream in,byte[] b)throws IOException{int p=0;while(p<b.length){int n=in.read(b,p,b.length-p);if(n<0)throw new EOFException();p+=n;}}
 static int octet(InputStream in)throws IOException{int n=in.read();if(n<0)throw new EOFException();return n;}
 static void skip(InputStream in,int n)throws IOException{exact(in,new byte[n]);}
 static Socket socks(Session s,int index,String host)throws IOException{return socks(s,index,host,443);}
 interface SocketPreparation {void prepare(Socket socket)throws IOException;}
 static final class SocksFailure extends IOException {
  final String phase;final int code;
  SocksFailure(String phase,int code,Throwable cause){super(phase,cause);this.phase=phase;this.code=code;}
  String label(){return phase+(code>=0?" ("+code+")":"")+(getCause() instanceof SocketTimeoutException?" • زمان‌بر":"");}
 }
 static Socket socks(Session s,int index,String host,int port)throws IOException{return socks(s,index,host,port,null,null);}
 static Socket socks(Session s,int index,String host,int port,InetAddress address,SocketPreparation preparation)throws IOException{
  if(index<0||index>=s.count)throw new SocksFailure("شماره مسیر", -1,null);
  String phase="اتصال محلی";Socket sock=new Socket();try{
   if(preparation!=null)preparation.prepare(sock);
   sock.connect(new InetSocketAddress("127.0.0.1",s.port),4000);sock.setSoTimeout(12000);
   InputStream in=sock.getInputStream();OutputStream out=sock.getOutputStream();
   phase="روش احراز هویت";out.write(new byte[]{5,1,2});out.flush();if(octet(in)!=5||octet(in)!=2)throw new SocksFailure(phase,-1,null);
   phase="احراز هویت";byte[] user=("node-"+index).getBytes("US-ASCII"),pass=s.password.getBytes("US-ASCII"),domain=host.getBytes("US-ASCII");if(domain.length<1||domain.length>253||port<1||port>65535)throw new IOException("Destination");
   out.write(1);out.write(user.length);out.write(user);out.write(pass.length);out.write(pass);out.flush();
   if(octet(in)!=1||octet(in)!=0)throw new SocksFailure(phase,-1,null);
   phase="مسیر مقصد";
   if(address==null){out.write(new byte[]{5,1,0,3});out.write(domain.length);out.write(domain);}
   else{byte[] ip=address.getAddress();out.write(new byte[]{5,1,0,(byte)(ip.length==4?1:4)});out.write(ip);}
   out.write(new byte[]{(byte)(port>>>8),(byte)port});out.flush();
   int ver=octet(in),status=octet(in),reserved=octet(in);if(ver!=5||status!=0||reserved!=0)throw new SocksFailure(phase,status,null);
   int type=octet(in);if(type==1)skip(in,4);else if(type==4)skip(in,16);else if(type==3)skip(in,octet(in));else throw new IOException("SOCKS address");skip(in,2);
   return sock;
  }catch(IOException|RuntimeException e){try{sock.close();}catch(IOException ignored){}if(e instanceof SocksFailure)throw (SocksFailure)e;throw new SocksFailure(phase,-1,e);}
 }
 static String line(InputStream in)throws IOException{
  ByteArrayOutputStream b=new ByteArrayOutputStream();for(int i=0;i<8192;i++){int c=octet(in);if(c=='\n')return b.toString("US-ASCII").trim();b.write(c);}throw new IOException("Header too long");
 }
 static final class Sample {int code,bytes;double seconds;long millis;}
 static Sample request(Session s,int index,String host,String path,int upload,int limit)throws IOException{
  long start=System.nanoTime();try(Socket raw=socks(s,index,host);
    SSLSocket tls=(SSLSocket)((SSLSocketFactory)SSLSocketFactory.getDefault()).createSocket(raw,host,443,true)){
   ScheduledFuture<?> timeout=deadline.schedule(()->{try{raw.close();}catch(IOException ignored){}},35,TimeUnit.SECONDS);
   try{SSLParameters params=tls.getSSLParameters();params.setEndpointIdentificationAlgorithm("HTTPS");tls.setSSLParameters(params);tls.setSoTimeout(8000);tls.startHandshake();
   OutputStream out=tls.getOutputStream();InputStream in=new BufferedInputStream(tls.getInputStream());
   String headers=(upload>0?"POST ":"GET ")+path+" HTTP/1.1\r\nHost: "+host+"\r\nConnection: close\r\nAccept-Encoding: identity\r\nCache-Control: no-cache\r\n"+(upload>0?"Content-Type: application/octet-stream\r\nContent-Length: "+upload+"\r\n":"")+"\r\n";
   out.write(headers.getBytes("US-ASCII"));out.flush();
   byte[] buf=new byte[16384];long transfer=System.nanoTime();
   if(upload>0){for(int left=upload;left>0;){int n=Math.min(left,buf.length);out.write(buf,0,n);left-=n;}out.flush();}
   String[] status=line(in).split(" ");if(status.length<2)throw new IOException("HTTP status");Sample result=new Sample();result.code=Integer.parseInt(status[1]);
   boolean chunked=false;int length=-1;for(int i=0;;i++){if(i>100)throw new IOException("Too many headers");String h=line(in);if(h.isEmpty())break;String lower=h.toLowerCase(Locale.US);if(lower.startsWith("transfer-encoding:")&&lower.contains("chunked"))chunked=true;if(lower.startsWith("content-length:"))length=Integer.parseInt(h.substring(15).trim());}
   result.millis=Math.max(1,(System.nanoTime()-start)/1000000);
   if(upload>0){result.bytes=upload;result.seconds=(System.nanoTime()-transfer)/1e9;return result;}
   if(limit==0)return result;
   transfer=System.nanoTime();int read=0;
   if(chunked){while(read<limit){int chunk=Integer.parseInt(line(in).split(";")[0].trim(),16);if(chunk==0)break;if(chunk<0||chunk>limit-read)throw new IOException("Response too large");for(int remain=chunk;remain>0;){int n=in.read(buf,0,Math.min(remain,buf.length));if(n<0)throw new EOFException();remain-=n;read+=n;if(System.nanoTime()-start>30000000000L)throw new IOException("Timeout");}line(in);}}
   else {int target=length>=0?Math.min(limit,length):limit;while(read<target){int n=in.read(buf,0,Math.min(target-read,buf.length));if(n<0)break;read+=n;if(System.nanoTime()-start>30000000000L)throw new IOException("Timeout");}}
   result.bytes=read;result.seconds=(System.nanoTime()-transfer)/1e9;return result;
   }finally{timeout.cancel(false);}
  }catch(NumberFormatException e){throw new IOException("Invalid response",e);}
 }
 static double mbps(int bytes,double seconds){return bytes*8d/Math.max(.001,seconds)/1000000d;}
 static Result measure(Session s,int index,boolean speed){
  Result r=new Result();r.measured=System.currentTimeMillis();
  try{Sample p=request(s,index,"www.gstatic.com","/generate_204",0,0);if(p.code!=204)throw new IOException("Unexpected status");r.ping=p.millis;}catch(Exception e){r.status="پاسخ نداد";}
  if(speed){
   try{Sample d=request(s,index,"speed.cloudflare.com","/__down?bytes="+DOWN,0,DOWN);if(d.code==200&&d.bytes==DOWN)r.down=mbps(d.bytes,d.seconds);}catch(Exception ignored){}
   try{Sample u=request(s,index,"speed.cloudflare.com","/__up",UP,0);if(u.code>=200&&u.code<300)r.up=mbps(u.bytes,u.seconds);}catch(Exception ignored){}
   if(r.down<0||r.up<0)r.status="تست سرعت کامل نشد";
  }
  return r;
 }
}
