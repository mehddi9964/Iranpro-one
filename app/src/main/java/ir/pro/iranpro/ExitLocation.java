package ir.pro.iranpro;
import android.net.Network;
import java.net.URL;
import java.io.*;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

/** Approximate public VPN egress geolocation, never device GPS or subscription data. */
final class ExitLocation {
 final double lat,lon;final String country;
 ExitLocation(double lat,double lon,String country){this.lat=lat;this.lon=lon;this.country=country;}
 static ExitLocation parse(String raw)throws Exception{
  JSONObject o=new JSONObject(raw);if(!o.optBoolean("success",false))throw new IOException("location unavailable");
  double lat=o.getDouble("latitude"),lon=o.getDouble("longitude");String cc=o.optString("country_code","");
  if(!Double.isFinite(lat)||!Double.isFinite(lon)||Math.abs(lat)>90||Math.abs(lon)>180||!cc.matches("[A-Z]{2}"))throw new IOException("invalid location");
  return new ExitLocation(lat,lon,cc);
 }
 static ExitLocation lookup(Network vpn)throws Exception{
  if(vpn==null)throw new IOException("VPN network unavailable");
  HttpsURLConnection c=(HttpsURLConnection)vpn.openConnection(new URL("https://ipwho.is/?fields=success,country_code,latitude,longitude"));
  c.setConnectTimeout(5000);c.setReadTimeout(5000);c.setInstanceFollowRedirects(false);c.setUseCaches(false);
  try{if(c.getResponseCode()!=200)throw new IOException("location unavailable");try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
   byte[] b=new byte[512];int n;while((n=in.read(b))!=-1){if(out.size()+n>4096)throw new IOException("location response");out.write(b,0,n);}return parse(out.toString("UTF-8"));
  }}finally{c.disconnect();}
 }
}
