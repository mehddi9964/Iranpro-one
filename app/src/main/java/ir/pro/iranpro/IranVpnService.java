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
 static final String STOP="ir.pro.iranpro.STOP";
 static final String ACTION_STATE="ir.pro.iranpro.CONNECTION_STATE";
 private final Object verifyLock=new Object();
 private final ExecutorService worker=Executors.newSingleThreadExecutor();
 private final ExecutorService verifier=Executors.newSingleThreadExecutor();
 private volatile CommandServer server; private volatile ParcelFileDescriptor tun;
 private volatile boolean stopping; private volatile long generation;
 private static final ConnectionStateMachine connection=new ConnectionStateMachine();
 private static boolean setupDone;
 private ConnectivityManager cm;
 private ConnectivityManager.NetworkCallback netCallback;
 private volatile Network underlying;
 private volatile InterfaceUpdateListener netListener;
 public void onCreate(){super.onCreate();cm=(ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);}
 private void status(long g,String s,String d){
  ConnectionStateMachine.State next="connected".equals(s)?ConnectionStateMachine.State.CONNECTED:ConnectionStateMachine.State.TUNNEL;
  if(!connection.transition(g,next))return;
  state=s;detail=d;emitState();try{((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).notify(17,notification(d));}catch(Exception ignored){}
 }
 private void emitState(){sendBroadcast(new Intent(ACTION_STATE).setPackage(getPackageName()).putExtra("state",state).putExtra("detail",detail));}
 private void wakeVerifier(){synchronized(verifyLock){verifyLock.notifyAll();}}
 private void awaitVerification(){synchronized(verifyLock){try{verifyLock.wait(30000L);}catch(InterruptedException e){Thread.currentThread().interrupt();}}}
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
  if(connection.isActive())return START_NOT_STICKY;
  final String config=pendingConfig;pendingConfig=null;
  if(config==null){state="idle";detail="اشتراک را انتخاب کنید";stopSelf();return START_NOT_STICKY;}
  final long g=connection.beginConnect();if(g<0)return START_NOT_STICKY;
  generation=g;stopping=false;state="starting";detail="در حال راه‌اندازی هسته";
  startForeground(17,notification(detail));emitState();
  worker.execute(()->{
   try{
    if(stopping||g!=generation)return;
    synchronized(IranVpnService.class){
     if(!setupDone){
      File base=new File(getFilesDir(),"core");File work=new File(base,"work");File temp=new File(getCacheDir(),"core");if(!work.mkdirs()&&!work.isDirectory())throw new IOException();if(!temp.mkdirs()&&!temp.isDirectory())throw new IOException();
      go.Seq.setContext(getApplicationContext());
      SetupOptions o=new SetupOptions();o.setBasePath(base.getAbsolutePath());o.setWorkingPath(work.getAbsolutePath());o.setTempPath(temp.getAbsolutePath());o.setFixAndroidStack(true);o.setLogMaxLines(20);o.setDebug(false);o.setAppVersion("1.0.0-beta.4");o.setAppMarketingVersion("IranPro One");Libbox.setup(o);setupDone=true;
     }
    }
    Libbox.checkConfig(config);
    if(stopping||g!=generation)return;
    server=Libbox.newCommandServer(this,this);server.start();server.startOrReloadService(config,new OverrideOptions());
    if(stopping||g!=generation)return;
    if(tun==null)throw new IOException("TUN unavailable");
    started=SystemClock.elapsedRealtime();status(g,"tunnel","تونل برقرار؛ بررسی اینترنت…");
    verifier.execute(()->verifyLoop(g));
   }catch(Throwable e){if(!stopping&&g==generation){connection.transition(g,ConnectionStateMachine.State.ERROR);state="error";detail="راه‌اندازی ناموفق؛ کانفیگ یا شبکه را بررسی کنید";emitState();closeCore();stopForeground(true);stopSelf();}}
  });
  return START_NOT_STICKY;
 }
 static String verifiedState(int code){return code==204?"connected":"tunnel";}
 private void verifyLoop(long g){
  while(!stopping&&g==generation){
   int code=-1;
   try{
    Network vpn=null;for(Network n:cm.getAllNetworks()){NetworkCapabilities cap=cm.getNetworkCapabilities(n);if(cap!=null&&cap.hasTransport(NetworkCapabilities.TRANSPORT_VPN)){vpn=n;break;}}
    if(vpn!=null){HttpURLConnection c=(HttpURLConnection)vpn.openConnection(new URL("https://www.gstatic.com/generate_204"));try{c.setConnectTimeout(8000);c.setReadTimeout(8000);c.setInstanceFollowRedirects(false);code=c.getResponseCode();}finally{c.disconnect();}}
   }catch(Exception ignored){}
   if(g!=generation||stopping)return;
   status(g,verifiedState(code),code==204?"متصل • اینترنت تأیید شد":"تونل فعال • اینترنت تأیید نشده");
   awaitVerification();if(Thread.currentThread().isInterrupted())return;
  }
 }
 private void end(){
  if(stopping)return;final long g=connection.beginStop();if(g<0)return;generation=g;stopping=true;pendingConfig=null;state="stopping";detail="در حال قطع اتصال";emitState();wakeVerifier();
  worker.execute(()->{closeCore();if(connection.transition(g,ConnectionStateMachine.State.IDLE)){state="idle";detail="متصل نیست";emitState();}stopForeground(true);stopSelf();});
 }
 private void closeCore(){started=0;
  CommandServer s=server;server=null;if(s!=null){try{s.closeService();}catch(Throwable ignored){}try{s.close();}catch(Throwable ignored){}}
  ParcelFileDescriptor p=tun;tun=null;if(p!=null)try{p.close();}catch(IOException ignored){}
  closeMonitor();
 }
 @Override public void onRevoke(){end();}
 @Override public void onDestroy(){stopping=true;generation++;connection.invalidate();verifier.shutdownNow();try{worker.execute(()->{closeCore();if(!"error".equals(state)){state="idle";detail="متصل نیست";}});}catch(RejectedExecutionException ignored){closeCore();}worker.shutdown();super.onDestroy();}
 private static StringIterator strings(List<String> list){return new StringIterator(){int i=0;public boolean hasNext(){return i<list.size();}public String next(){return list.get(i++);}public int len(){return list.size()-i;}};}
 private static void addresses(Builder b,RoutePrefixIterator it){while(it!=null&&it.hasNext()){RoutePrefix r=it.next();b.addAddress(r.address(),r.prefix());}}
 @Override public int openTun(TunOptions opt)throws Exception{
  if(stopping)throw new IOException("Stopping");
  Builder builder=new Builder().setSession("IranPro One").setMtu(opt.getMTU()).setBlocking(false);
  addresses(builder,opt.getInet4Address());addresses(builder,opt.getInet6Address());
  if(opt.getAutoRoute()){builder.addRoute("0.0.0.0",0);builder.addRoute("::",0);}
  StringIterator dns=opt.getDNSServerAddress();while(dns!=null&&dns.hasNext())builder.addDnsServer(dns.next());
  if(Build.VERSION.SDK_INT>=29){builder.setMetered(false);}
  Network n=physical();if(n!=null)builder.setUnderlyingNetworks(new Network[]{n});
  ParcelFileDescriptor p=builder.establish();if(p==null)throw new IOException("VPN permission missing");
  ParcelFileDescriptor old=tun;tun=p;if(old!=null)try{old.close();}catch(Exception ignored){}return p.getFd();
 }
 private Network physical(){
  Network active=cm.getActiveNetwork();NetworkCapabilities cap=active==null?null:cm.getNetworkCapabilities(active);
  if(cap!=null&&cap.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)&&!cap.hasTransport(NetworkCapabilities.TRANSPORT_VPN))return active;
  Network any=null;for(Network n:cm.getAllNetworks()){NetworkCapabilities c=cm.getNetworkCapabilities(n);if(c!=null&&c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)&&!c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)){if(c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))return n;if(any==null)any=n;}}
  return any;
 }
 private synchronized void announce(){InterfaceUpdateListener l=netListener;if(l==null)return;Network n=physical();underlying=n;try{setUnderlyingNetworks(n==null?null:new Network[]{n});}catch(Exception ignored){}
  try{LinkProperties p=n==null?null:cm.getLinkProperties(n);java.net.NetworkInterface iface=p==null?null:java.net.NetworkInterface.getByName(p.getInterfaceName());
   if(iface==null){l.updateDefaultInterface("",-1,false,false);return;}
   NetworkCapabilities caps=cm.getNetworkCapabilities(n);l.updateDefaultInterface(iface.getName(),iface.getIndex(),caps!=null&&!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED),false);
  }catch(Exception ignored){}
 }
 @Override public synchronized void startDefaultInterfaceMonitor(InterfaceUpdateListener l){
  closeMonitor();netListener=l;netCallback=new ConnectivityManager.NetworkCallback(){@Override public void onAvailable(Network n){announce();wakeVerifier();}@Override public void onLost(Network n){announce();wakeVerifier();}@Override public void onLinkPropertiesChanged(Network n,LinkProperties p){announce();wakeVerifier();}@Override public void onCapabilitiesChanged(Network n,NetworkCapabilities c){announce();wakeVerifier();}};
  cm.registerNetworkCallback(new NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build(),netCallback);announce();
 }
 private synchronized void closeMonitor(){if(netCallback!=null){try{cm.unregisterNetworkCallback(netCallback);}catch(Exception ignored){}netCallback=null;}netListener=null;}
 @Override public void closeDefaultInterfaceMonitor(InterfaceUpdateListener l){closeMonitor();wakeVerifier();}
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
