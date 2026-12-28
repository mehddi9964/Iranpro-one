package ir.pro.iranpro;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import javax.net.ssl.SSLSocket;

/** RFC 6455 binary stream over the already authenticated and hostname-verified TLS socket. */
final class BondWebSocket {
 static final String PATH="/iranpro-bonding/v2";
 static final int LIMIT=65536;
 final SSLSocket tls;final InputStream rawIn;final OutputStream rawOut;
 final InputStream in;final OutputStream out;boolean fragmented;
 byte[] current=new byte[0];int offset;
 BondWebSocket(SSLSocket tls,String host,int port)throws IOException{
  this.tls=tls;rawIn=new BufferedInputStream(tls.getInputStream());rawOut=new BufferedOutputStream(tls.getOutputStream());
  byte[] nonce=new byte[16];BondClient.RANDOM.nextBytes(nonce);String key=Base64.getEncoder().encodeToString(nonce);
  String headers="GET "+PATH+" HTTP/1.1\r\nHost: "+host+(port==443?"":":"+port)+"\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: "+key+"\r\nSec-WebSocket-Version: 13\r\n\r\n";
  rawOut.write(headers.getBytes(StandardCharsets.US_ASCII));rawOut.flush();
  String status=line(rawIn);String[] parts=status.split(" ",3);
  if(parts.length<2||!parts[0].startsWith("HTTP/1.")||!parts[1].equals("101"))throw new IOException("HTTP "+(parts.length>1&&parts[1].matches("[0-9]{3}")?parts[1]:"invalid"));
  Map<String,String> h=new HashMap<>();int total=status.length();
  for(int n=0;n<64;n++){String l=line(rawIn);total+=l.length();if(total>16384)throw new IOException("HTTP headers");if(l.isEmpty())break;int at=l.indexOf(':');if(at<1)throw new IOException("HTTP header");String name=l.substring(0,at).trim().toLowerCase(Locale.ROOT),value=l.substring(at+1).trim();h.put(name,h.containsKey(name)?h.get(name)+","+value:value);if(n==63)throw new IOException("HTTP headers");}
  String accept;try{accept=Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest((key+"258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.US_ASCII)));}catch(GeneralSecurityException ex){throw new IOException(ex);}
  if(!"websocket".equalsIgnoreCase(h.get("upgrade"))||!token(h.get("connection"),"upgrade")||!accept.equals(h.get("sec-websocket-accept"))||h.containsKey("sec-websocket-extensions")||h.containsKey("sec-websocket-protocol"))throw new IOException("WebSocket handshake");
  in=new InputStream(){
   @Override public int read()throws IOException{byte[] b=new byte[1];return read(b,0,1)<0?-1:b[0]&255;}
   @Override public int read(byte[] b,int at,int len)throws IOException{
    if(len==0)return 0;while(offset==current.length){if(!receive())return -1;}int n=Math.min(len,current.length-offset);System.arraycopy(current,offset,b,at,n);offset+=n;return n;
   }
  };
  out=new OutputStream(){
   @Override public void write(int v)throws IOException{write(new byte[]{(byte)v});}
   @Override public void write(byte[] b,int at,int n)throws IOException{if(n>0)send(2,b,at,n);}
   @Override public void flush(){} // Every frame is flushed in send().
  };
 }
 static boolean token(String value,String token){if(value==null)return false;for(String s:value.split(","))if(s.trim().equalsIgnoreCase(token))return true;return false;}
 static String line(InputStream in)throws IOException{ByteArrayOutputStream b=new ByteArrayOutputStream();while(b.size()<4096){int x=in.read();if(x<0)throw new EOFException("HTTP upgrade closed");if(x=='\n'){byte[] v=b.toByteArray();if(v.length==0||v[v.length-1]!='\r')throw new IOException("HTTP line");return new String(v,0,v.length-1,StandardCharsets.US_ASCII);}b.write(x);}throw new IOException("HTTP line too long");}
 synchronized void send(int op,byte[] buf,int off,int len)throws IOException{
  if(len>LIMIT||(op>=8&&len>125))throw new IOException("WebSocket send size");
  DataOutputStream d=new DataOutputStream(rawOut);d.writeByte(0x80|op);
  if(len<126)d.writeByte(0x80|len);else if(len<=65535){d.writeByte(0x80|126);d.writeShort(len);}else{d.writeByte(0x80|127);d.writeLong(len);}
  byte[] mask=new byte[4];BondClient.RANDOM.nextBytes(mask);d.write(mask);byte[] body=new byte[len];for(int i=0;i<len;i++)body[i]=(byte)(buf[off+i]^mask[i&3]);d.write(body);d.flush();
 }
 boolean receive()throws IOException{
  DataInputStream d=new DataInputStream(rawIn);
  for(;;){int first=d.read();if(first<0)return false;int second=d.readUnsignedByte(),op=first&15;boolean fin=(first&128)!=0;
   if((first&112)!=0||(second&128)!=0)throw new IOException("WebSocket flags");
   long n=second&127;if(n==126)n=d.readUnsignedShort();else if(n==127)n=d.readLong();
   if(n<0||n>LIMIT||(op>=8&&(!fin||n>125)))throw new IOException("WebSocket frame size");
   byte[] b=new byte[(int)n];d.readFully(b);
   if(op==8){try{send(8,b,0,b.length);}catch(IOException ignored){}return false;}
   if(op==9){send(10,b,0,b.length);continue;}if(op==10)continue;
   if(op==2){if(fragmented)throw new IOException("WebSocket continuation");fragmented=!fin;}
   else if(op==0){if(!fragmented)throw new IOException("WebSocket continuation");fragmented=!fin;}
   else throw new IOException("WebSocket binary required");
   if(b.length==0)continue;current=b;offset=0;return true;
  }
 }
}
