package ir.pro.iranpro;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

final class ExitCountry {
 private ExitCountry(){}
 static String parse(String trace){
  String found=null;
  for(String line:trace.split("\\r?\\n")){
   if(!line.startsWith("loc="))continue;
   String code=line.substring(4);
   if(found!=null||!Arrays.asList(java.util.Locale.getISOCountries()).contains(code))return null;
   found=code;
  }
  return found;
 }
 static String probe(Context context)throws IOException{
  ConnectivityManager cm=(ConnectivityManager)context.getSystemService(Context.CONNECTIVITY_SERVICE);
  Network vpn=cm.getActiveNetwork();
  NetworkCapabilities caps=vpn==null?null:cm.getNetworkCapabilities(vpn);
  // Never query the physical network or fall back outside the tunnel.
  if(caps==null||!caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN))throw new IOException("VPN unavailable");
  HttpURLConnection c=(HttpURLConnection)vpn.openConnection(new URL("https://www.cloudflare.com/cdn-cgi/trace"),Proxy.NO_PROXY);
  try{
   c.setConnectTimeout(5000);c.setReadTimeout(5000);c.setInstanceFollowRedirects(false);c.setUseCaches(false);
   if(c.getResponseCode()!=200)return null;
   ByteArrayOutputStream body=new ByteArrayOutputStream();
   try(InputStream in=c.getInputStream()){
    byte[] buf=new byte[512];int n;
    while((n=in.read(buf))!=-1){if(body.size()+n>4096)return null;body.write(buf,0,n);}
   }
   if(!vpn.equals(cm.getActiveNetwork()))return null;
   return parse(new String(body.toByteArray(),StandardCharsets.US_ASCII));
  }finally{c.disconnect();}
 }
}
