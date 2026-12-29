package ir.pro.iranpro;
import android.content.Context;
import android.net.*;
import android.os.SystemClock;
import java.net.*;
import javax.net.ssl.HttpsURLConnection;

/** HTTPS latency through the connected VPN; never falls back to the physical network. */
final class HomePingProbe {
 static final long INTERVAL_MS=5000;
 static boolean eligible(boolean resumed,int tab,String state){return resumed&&tab==0&&"connected".equals(state);}
 static long measure(Context c,Diagnostics.Session session){
  if(session==null||session!=IranVpnService.diagnostics||!"connected".equals(IranVpnService.state))return -1;
  HttpsURLConnection h=null;
  try{
   ConnectivityManager cm=(ConnectivityManager)c.getSystemService(Context.CONNECTIVITY_SERVICE);
   Network n=cm.getActiveNetwork();NetworkCapabilities cap=n==null?null:cm.getNetworkCapabilities(n);
   if(cap==null||!cap.hasTransport(NetworkCapabilities.TRANSPORT_VPN)){n=null;for(Network candidate:cm.getAllNetworks()){NetworkCapabilities cc=cm.getNetworkCapabilities(candidate);if(cc!=null&&cc.hasTransport(NetworkCapabilities.TRANSPORT_VPN)){n=candidate;break;}}}
   if(n==null)return -1;
   long start=SystemClock.elapsedRealtime();
   h=(HttpsURLConnection)n.openConnection(new URL("https://www.gstatic.com/generate_204"));
   h.setConnectTimeout(2200);h.setReadTimeout(2200);h.setInstanceFollowRedirects(false);h.setUseCaches(false);
   int status=h.getResponseCode();
   return status==204&&session==IranVpnService.diagnostics&&"connected".equals(IranVpnService.state)?SystemClock.elapsedRealtime()-start:-1;
  }catch(Exception e){return -1;}finally{if(h!=null)h.disconnect();}
 }
}
