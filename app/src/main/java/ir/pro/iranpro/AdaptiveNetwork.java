package ir.pro.iranpro;

import android.content.Context;
import android.net.*;
import android.os.Build;

/** Local network observations only: no probes, credentials or background traffic. */
final class AdaptiveNetwork {
 enum Kind { WIFI, CELLULAR, ETHERNET, OTHER, NONE }
 static final class Snapshot {
  final Kind kind;final boolean metered,validated;final int linkMtu,downKbps,signal;
  Snapshot(Kind kind,boolean metered,boolean validated,int linkMtu,int downKbps,int signal){
   this.kind=kind;this.metered=metered;this.validated=validated;this.linkMtu=linkMtu;this.downKbps=downKbps;this.signal=signal;
  }
  String label(){switch(kind){case WIFI:return "Wi-Fi";case CELLULAR:return "اینترنت همراه";case ETHERNET:return "اترنت";case OTHER:return "شبکه دیگر";default:return "شبکه شناسایی نشد";}}
 }
 static final class Tuning {
  final int mtu,minutes,verifySeconds;final String reason;
  Tuning(int mtu,int minutes,int verifySeconds,String reason){this.mtu=mtu;this.minutes=minutes;this.verifySeconds=verifySeconds;this.reason=reason;}
 }
 static Tuning recommend(Snapshot s){
  boolean weak=s.kind==Kind.NONE||!s.validated||(s.downKbps>0&&s.downKbps<1500)||
    (s.signal!=Integer.MIN_VALUE&&((s.kind==Kind.WIFI&&s.signal<-75)||(s.kind==Kind.CELLULAR&&s.signal<-110)));
  int mtu=s.kind==Kind.CELLULAR||weak||(s.linkMtu>0&&s.linkMtu<1400)?1280:s.kind==Kind.ETHERNET&&s.linkMtu>=1500?1500:1400;
  int interval=s.metered&&!weak?10:5;
  return new Tuning(mtu,interval,s.metered?120:60,
   weak?"حالت پایداری؛ اندازه بسته محافظه‌کارانه":s.metered?"بهینه برای شبکه حجمی و مصرف کمتر":s.kind==Kind.ETHERNET?"بهینه برای اتصال کابلی":s.kind==Kind.CELLULAR?"بهینه برای اینترنت همراه":"متعادل برای اتصال فعلی");
 }
 static Tuning manual(int mtu,int minutes){return new Tuning(mtu==1280||mtu==1500?mtu:1400,minutes==1||minutes==10?minutes:5,60,"تنظیمات دستی");}
 static Network physical(ConnectivityManager cm){
  if(cm==null)return null;
  try{
   Network active=cm.getActiveNetwork();NetworkCapabilities cap=active==null?null:cm.getNetworkCapabilities(active);
   if(cap!=null&&cap.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)&&!cap.hasTransport(NetworkCapabilities.TRANSPORT_VPN))return active;
   Network any=null;for(Network n:cm.getAllNetworks()){NetworkCapabilities c=cm.getNetworkCapabilities(n);if(c!=null&&c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)&&!c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)){if(c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))return n;if(any==null)any=n;}}
   return any;
  }catch(SecurityException e){return null;}
 }
 static Snapshot read(Context context){
  ConnectivityManager cm=(ConnectivityManager)context.getSystemService(Context.CONNECTIVITY_SERVICE);
  try{
   Network n=physical(cm);NetworkCapabilities c=n==null?null:cm.getNetworkCapabilities(n);
   if(c!=null){Kind kind=c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)?Kind.WIFI:c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)?Kind.CELLULAR:c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)?Kind.ETHERNET:Kind.OTHER;
    LinkProperties lp=cm.getLinkProperties(n);int mtu=0;
    if(lp!=null&&Build.VERSION.SDK_INT>=29)mtu=lp.getMtu();
    int signal=Build.VERSION.SDK_INT>=29?c.getSignalStrength():Integer.MIN_VALUE;
    return new Snapshot(kind,!c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED),c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),mtu,c.getLinkDownstreamBandwidthKbps(),signal);
   }
  }catch(RuntimeException ignored){}
  return new Snapshot(Kind.NONE,true,false,0,0,Integer.MIN_VALUE);
 }
}
