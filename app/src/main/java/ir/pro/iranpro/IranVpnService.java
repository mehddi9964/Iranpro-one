package ir.pro.iranpro;

import android.app.*;
import android.content.*;
import android.net.*;
import android.os.*;
import io.nekohasekai.libbox.*;
import java.net.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

public final class IranVpnService extends VpnService implements PlatformInterface, CommandServerHandler {
 static volatile long started; public static volatile String state="idle";
 public static volatile String detail="متصل نیست";
 static volatile String pendingConfig;
 static volatile AdaptiveNetwork.Tuning pendingTuning,appliedTuning;
 static volatile boolean pendingSmart,appliedSmart;
 private final Object networkWake=new Object();private long networkEpoch;
 static volatile Diagnostics.Session pendingDiagnostics, diagnostics;
 static volatile Set<String> pendingExcluded=Collections.emptySet();
 static volatile long latencyMs=-1;
 private Set<String> excluded=Collections.emptySet();
 static final String STOP="ir.pro.iranpro.STOP";
 private final ExecutorService worker=Executors.newSingleThreadExecutor();
 private final ExecutorService verifier=Executors.newSingleThreadExecutor();
 private volatile CommandServer server; private volatile ParcelFileDescriptor tun;
 private volatile boolean stopping; private volatile long generation;
 private static boolean setupDone;
 private ConnectivityManager cm;
 private ConnectivityManager.NetworkCallback netCallback;
 private volatile Network underlying;
 private volatile InterfaceUpdateListener netListener;
 public void onCreate(){super.onCreate();cm=(ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);}
 private void status(String s,String d){state=s;detail=d;try{((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).notify(17,notification(d));}catch(Exception ignored){}}
 private android.app.Notification notification(String d){
  NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
  nm.createNotificationChannel(new NotificationChannel("vpn","IranPro One VPN",NotificationManager.IMPORTANCE_LOW));
  PendingIntent show=PendingIntent.getActivity(this,1,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
  Intent stop=new Intent(this,IranVpnService.class).setAction(STOP);
  PendingIntent end=PendingIntent.getService(this,2,stop,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
  return new android.app.Notification.Builder(this,"vpn").setSmallIcon(R.drawable.ic_brand).setContentTitle("IranPro One").setContentText(d).setContentIntent(show).setOngoing(true).addAction(0,"قطع اتصال",end).build();
 }
 @Override public int onStartCommand(Intent intent,int flags,int id){
  if(intent!=null&&STOP.equals(intent.getAction())){end();return START_NOT_STICKY;}
  if("starting".equals(state)||"tunnel".equals(state)||"connected".equals(state))return START_NOT_STICKY;
  final String config=pendingConfig;pendingConfig=null;final Diagnostics.Session session=pendingDiagnostics;pendingDiagnostics=null;excluded=new HashSet<>(pendingExcluded);pendingExcluded=Collections.emptySet();
  if(config==null){state="idle";detail="اشتراک را انتخاب کنید";stopSelf();return START_NOT_STICKY;}
  appliedTuning=pendingTuning;pendingTuning=null;appliedSmart=pendingSmart;pendingSmart=false;
  stopping=false;long g=++generation;state="starting";detail="در حال راه‌اندازی هسته";
  startForeground(17,notification(detail));
  worker.execute(()->{
   try{
    if(stopping||g!=generation)return;
    synchronized(IranVpnService.class){
     if(!setupDone){
      File base=new File(getFilesDir(),"core");File work=new File(base,"work");File temp=new File(getCacheDir(),"core");if(!work.mkdirs()&&!work.isDirectory())throw new IOException();if(!temp.mkdirs()&&!temp.isDirectory())throw new IOException();
      go.Seq.setContext(getApplicationContext());
      SetupOptions o=new SetupOptions();o.setBasePath(base.getAbsolutePath());o.setWorkingPath(work.getAbsolutePath());o.setTempPath(temp.getAbsolutePath());o.setFixAndroidStack(true);o.setLogMaxLines(20);o.setDebug(false);o.setAppVersion("1.0.0-beta.19");o.setAppMarketingVersion("IranPro One");Libbox.setup(o);setupDone=true;
     }
    }
    Libbox.checkConfig(config);
    if(stopping||g!=generation)return;
    server=Libbox.newCommandServer(this,this);server.start();server.startOrReloadService(config,new OverrideOptions());
    if(stopping||g!=generation)return;
    if(tun==null)throw new IOException("TUN unavailable");
    diagnostics=session;started=SystemClock.elapsedRealtime();status("tunnel","تونل برقرار؛ بررسی اینترنت…");
    verifier.execute(()->verifyLoop(g));
   }catch(Throwable e){if(!stopping&&g==generation){state="error";detail="راه‌اندازی ناموفق؛ کانفیگ یا شبکه را بررسی کنید";closeCore();stopForeground(true);stopSelf();}}
  });
  return START_NOT_STICKY;
 }
 static String verifiedState(int code){return code==204?"connected":"tunnel";}
 private void verifyLoop(long g){
  int misses=0;
  while(!stopping&&g==generation){
   long epoch; synchronized(networkWake){epoch=networkEpoch;}
   int code=-1;long before=SystemClock.elapsedRealtime();
   try{
    Network vpn=null;for(Network n:cm.getAllNetworks()){NetworkCapabilities cap=cm.getNetworkCapabilities(n);if(cap!=null&&cap.hasTransport(NetworkCapabilities.TRANSPORT_VPN)){vpn=n;break;}}
    if(vpn!=null){HttpURLConnection c=(HttpURLConnection)vpn.openConnection(new URL("https://www.gstatic.com/generate_204"));try{c.setConnectTimeout(8000);c.setReadTimeout(8000);c.setInstanceFollowRedirects(false);code=c.getResponseCode();}finally{c.disconnect();}}
   }catch(Exception ignored){}
   if(g!=generation||stopping)return;
   latencyMs=code==204?SystemClock.elapsedRealtime()-before:-1;misses=code==204?0:Math.min(3,misses+1);
   status(verifiedState(code),code==204?"متصل • اینترنت تأیید شد":"تونل فعال • بررسی مجدد اینترنت…");
   int seconds=code==204?(appliedSmart?AdaptiveNetwork.recommend(AdaptiveNetwork.read(this)).verifySeconds:60):misses==1?5:misses==2?10:30;
   try{synchronized(networkWake){if(!stopping&&g==generation&&epoch==networkEpoch)networkWake.wait(seconds*1000L);}}catch(InterruptedException e){return;}
  }
 }
 private void end(){
  if(stopping)return;stopping=true;generation++;pendingConfig=null;pendingTuning=null;pendingSmart=false;synchronized(networkWake){networkWake.notifyAll();}state="stopping";detail="در حال قطع اتصال";
  worker.execute(()->{closeCore();state="idle";detail="متصل نیست";stopForeground(true);stopSelf();});
 }
 private void closeCore(){appliedTuning=null;appliedSmart=false;diagnostics=null;started=0;latencyMs=-1;
  CommandServer s=server;server=null;if(s!=null){try{s.closeService();}catch(Throwable ignored){}try{s.close();}catch(Throwable ignored){}}
  ParcelFileDescriptor p=tun;tun=null;if(p!=null)try{p.close();}catch(IOException ignored){}
  closeMonitor();
 }
 @Override public void onRevoke(){end();}
 @Override public void onDestroy(){stopping=true;generation++;verifier.shutdownNow();worker.execute(()->{closeCore();if(!"error".equals(state)){state="idle";detail="متصل نیست";}});worker.shutdown();super.onDestroy();}
 private static StringIterator strings(List<String> list){return new StringIterator(){int i=0;public boolean hasNext(){return i<list.size();}public String next(){return list.get(i++);}public int len(){return list.size()-i;}};}
 private static void addresses(Builder b,RoutePrefixIterator it){while(it!=null&&it.hasNext()){RoutePrefix r=it.next();b.addAddress(r.address(),r.prefix());}}
 @Override public int openTun(TunOptions opt)throws Exception{
  if(stopping)throw new IOException("Stopping");
  Builder builder=new Builder().setSession("IranPro One").setMtu(opt.getMTU()).setBlocking(false);
  for(String app:excluded)if(!app.equals(getPackageName()))try{builder.addDisallowedApplication(app);}catch(android.content.pm.PackageManager.NameNotFoundException ignored){}
  addresses(builder,opt.getInet4Address());addresses(builder,opt.getInet6Address());
  if(opt.getAutoRoute()){builder.addRoute("0.0.0.0",0);builder.addRoute("::",0);}
  StringIterator dns=opt.getDNSServerAddress();while(dns!=null&&dns.hasNext())builder.addDnsServer(dns.next());
  if(Build.VERSION.SDK_INT>=29){builder.setMetered(false);}
  Network n=physical();if(n!=null)builder.setUnderlyingNetworks(new Network[]{n});
  ParcelFileDescriptor p=builder.establish();if(p==null)throw new IOException("VPN permission missing");
  ParcelFileDescriptor old=tun;tun=p;if(old!=null)try{old.close();}catch(Exception ignored){}return p.getFd();
 }
 private Network physical(){return AdaptiveNetwork.physical(cm);}
 private synchronized void announce(){InterfaceUpdateListener l=netListener;if(l==null)return;Network n=physical();Network previous=underlying;underlying=n;if(!Objects.equals(previous,n)){synchronized(networkWake){networkEpoch++;networkWake.notifyAll();}}try{setUnderlyingNetworks(n==null?null:new Network[]{n});}catch(Exception ignored){}
  try{LinkProperties p=n==null?null:cm.getLinkProperties(n);java.net.NetworkInterface iface=p==null?null:java.net.NetworkInterface.getByName(p.getInterfaceName());
   if(iface==null){l.updateDefaultInterface("",-1,false,false);return;}
   NetworkCapabilities caps=cm.getNetworkCapabilities(n);l.updateDefaultInterface(iface.getName(),iface.getIndex(),caps!=null&&!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED),false);
  }catch(Exception ignored){}
 }
 @Override public synchronized void startDefaultInterfaceMonitor(InterfaceUpdateListener l){
  closeMonitor();netListener=l;netCallback=new ConnectivityManager.NetworkCallback(){@Override public void onAvailable(Network n){announce();}@Override public void onLost(Network n){announce();}@Override public void onLinkPropertiesChanged(Network n,LinkProperties p){announce();}@Override public void onCapabilitiesChanged(Network n,NetworkCapabilities c){announce();}};
  cm.registerNetworkCallback(new NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build(),netCallback);announce();
 }
 private synchronized void closeMonitor(){if(netCallback!=null){try{cm.unregisterNetworkCallback(netCallback);}catch(Exception ignored){}netCallback=null;}netListener=null;}
 @Override public void closeDefaultInterfaceMonitor(InterfaceUpdateListener l){closeMonitor();}
 @Override public NetworkInterfaceIterator getInterfaces()throws Exception{
  ArrayList<io.nekohasekai.libbox.NetworkInterface> result=new ArrayList<>();HashSet<String> seen=new HashSet<>();
  for(Network n:cm.getAllNetworks()){LinkProperties p=cm.getLinkProperties(n);NetworkCapabilities c=cm.getNetworkCapabilities(n);
   if(p==null||c==null||c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)||p.getInterfaceName()==null||!seen.add(p.getInterfaceName()))continue;
   java.net.NetworkInterface ni=java.net.NetworkInterface.getByName(p.getInterfaceName());if(ni==null)continue;
   io.nekohasekai.libbox.NetworkInterface i=new io.nekohasekai.libbox.NetworkInterface();i.setName(ni.getName());i.setIndex(ni.getIndex());i.setMTU(ni.getMTU());i.setFlags((ni.isUp()?1:0)|(ni.isLoopback()?4:0)|(ni.isPointToPoint()?8:0)|(ni.supportsMulticast()?16:0));
   i.setType(c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)?Libbox.InterfaceTypeWIFI:c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)?Libbox.InterfaceTypeCellular:c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)?Libbox.InterfaceTypeEthernet:Libbox.InterfaceTypeOther);i.setMetered(!c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED));
   ArrayList<String> addr=new ArrayList<>(),dns=new ArrayList<>(),gw=new ArrayList<>();for(LinkAddress a:p.getLinkAddresses())addr.add(a.getAddress().getHostAddress().split("%")[0]+"/"+a.getPrefixLength());for(InetAddress d:p.getDnsServers())dns.add(d.getHostAddress().split("%")[0]);for(RouteInfo r:p.getRoutes())if(r.isDefaultRoute()&&r.getGateway()!=null)gw.add(r.getGateway().getHostAddress().split("%")[0]);i.setAddresses(strings(addr));i.setDNSServer(strings(dns));i.setGateway(strings(gw));result.add(i);
  }
  return new NetworkInterfaceIterator(){int index=0;public boolean hasNext(){return index<result.size();}public io.nekohasekai.libbox.NetworkInterface next(){return result.get(index++);}};
 }
 @Override public LocalDNSTransport localDNSTransport(){return new LocalDNSTransport(){
  public boolean raw(){return false;}
  public void exchange(ExchangeContext c,byte[] b)throws Exception{throw new IOException("Raw DNS unsupported");}
  public void lookup(ExchangeContext ctx,String network,String domain)throws Exception{Network n=physical();if(n==null)throw new IOException("No underlying network");ArrayList<String> a=new ArrayList<>();for(InetAddress ip:n.getAllByName(domain)){if(network.endsWith("4")&&!(ip instanceof Inet4Address))continue;if(network.endsWith("6")&&!(ip instanceof Inet6Address))continue;a.add(ip.getHostAddress());}if(a.isEmpty())ctx.errorCode(3);else ctx.success(String.join("\n",a));}
 };}
 public boolean usePlatformAutoDetectInterfaceControl(){return true;}
 public void autoDetectInterfaceControl(int fd)throws Exception{if(!protect(fd))throw new IOException("Socket protection failed");}
 public boolean underNetworkExtension(){return false;}public boolean includeAllNetworks(){return false;}public boolean underAppStore(){return false;}
 public boolean usePlatformBridge(){return false;}public boolean usePlatformShell(){return false;}
 public void clearDNSCache(){}public void registerMyInterface(String n){}
 public void cancelNotification(String id,int type){}public void sendNotification(io.nekohasekai.libbox.Notification n){}
 public void startNeighborMonitor(NeighborUpdateListener l){}public void closeNeighborMonitor(NeighborUpdateListener l){}
 public WIFIState readWIFIState(){return Libbox.newWIFIState("","");}
 public ConnectionOwner findConnectionOwner(int p,String s,int sp,String d,int dp)throws Exception{throw new IOException("Process lookup not enabled");}
 public BridgeSession createBridge(BridgeOptions o)throws Exception{throw new IOException("Bridge not enabled");}
 public String tailscaleHostname(){return "";}public void checkPlatformShell()throws Exception{throw new IOException("Shell disabled");}
 public String lookupSFTPServer()throws Exception{throw new IOException("Shell disabled");}
 public PlatformUser lookupUser(String u)throws Exception{throw new IOException("Shell disabled");}
 public ShellSession openShellSession(PlatformUser u,String s,StringIterator argv,String c,int w,int h)throws Exception{throw new IOException("Shell disabled");}
 public String readSystemSSHHostKey()throws Exception{throw new IOException("SSH disabled");}
 public int connectSSHAgent()throws Exception{throw new IOException("SSH disabled");}
 public SystemProxyStatus getSystemProxyStatus(){SystemProxyStatus s=new SystemProxyStatus();s.setAvailable(false);s.setEnabled(false);return s;}
 public void setSystemProxyEnabled(boolean b){}public void serviceReload(){}public void serviceStop(){end();}
 public void triggerNativeCrash()throws Exception{throw new IOException("Disabled");}public void writeDebugMessage(String s){}
}

