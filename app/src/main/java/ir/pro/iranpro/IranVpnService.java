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
 static volatile SubscriptionMonitor.Target pendingSubscription;
 static volatile ExitLocation exitLocation;
 private final ScheduledExecutorService subscriptionWorker=Executors.newSingleThreadScheduledExecutor();
 private ScheduledFuture<?> subscriptionTask;
 private static final ArrayDeque<String> connectionLog=new ArrayDeque<>();
 static synchronized void logEvent(String event){if(connectionLog.size()>=100)connectionLog.removeFirst();connectionLog.addLast(new java.text.SimpleDateFormat("HH:mm:ss",Locale.US).format(new Date())+"  "+event);}
 static synchronized String logs(){return android.text.TextUtils.join("\n",connectionLog);}
 static synchronized void clearLogs(){connectionLog.clear();}
 private volatile SubscriptionMonitor.Target subscription;
 static volatile BondClient pendingBond,bond;
 static volatile AdaptiveNetwork.Tuning pendingTuning,appliedTuning;
 static volatile boolean pendingSmart,appliedSmart;
 private final Object networkWake=new Object();private long networkEpoch;
 static volatile Diagnostics.Session pendingDiagnostics, diagnostics;
 static volatile Set<String> pendingExcluded=Collections.emptySet();
 static volatile long latencyMs=-1,requestAt,verifiedMs=-1;
 private Set<String> excluded=Collections.emptySet();
 static final String STOP="ir.pro.iranpro.STOP";
 private final ExecutorService worker=Executors.newSingleThreadExecutor();
 private final ExecutorService verifier=Executors.newSingleThreadExecutor();
 private volatile CommandServer server; private volatile ParcelFileDescriptor tun;
 private volatile boolean stopping; private volatile long generation;
 private static boolean setupDone;private static final AtomicBoolean warming=new AtomicBoolean();
 static void prewarm(Context context){
  if(!warming.compareAndSet(false,true))return;Context app=context.getApplicationContext();
  Thread thread=new Thread(()->{try{setupCore(app);}catch(Throwable ignored){warming.set(false);}},"iranpro-core-warm");thread.setDaemon(true);thread.start();
 }
 private static synchronized void setupCore(Context context)throws Exception{
  if(setupDone)return;File base=new File(context.getFilesDir(),"core");File work=new File(base,"work");File temp=new File(context.getCacheDir(),"core");if(!work.mkdirs()&&!work.isDirectory())throw new IOException();if(!temp.mkdirs()&&!temp.isDirectory())throw new IOException();
  go.Seq.setContext(context.getApplicationContext());
  SetupOptions o=new SetupOptions();o.setBasePath(base.getAbsolutePath());o.setWorkingPath(work.getAbsolutePath());o.setTempPath(temp.getAbsolutePath());o.setFixAndroidStack(true);o.setLogMaxLines(20);o.setDebug(false);o.setAppVersion("1.0.0-beta.31");o.setAppMarketingVersion("IranPro One");Libbox.setup(o);setupDone=true;
 }
 private ConnectivityManager cm;
 private BroadcastReceiver screenReceiver;
 private ConnectivityManager.NetworkCallback netCallback,verificationCallback;
 private volatile Network underlying;
 private volatile InterfaceUpdateListener netListener;
 public void onCreate(){super.onCreate();cm=(ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);
  try{verificationCallback=new ConnectivityManager.NetworkCallback(){@Override public void onAvailable(Network n){wakeVerification();}@Override public void onLost(Network n){wakeVerification();}};
   cm.registerNetworkCallback(new NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_VPN).removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build(),verificationCallback);
  }catch(RuntimeException ignored){verificationCallback=null;}
  screenReceiver=new BroadcastReceiver(){@Override public void onReceive(Context c,Intent i){wakeVerification();}};
  try{IntentFilter f=new IntentFilter();f.addAction(Intent.ACTION_SCREEN_ON);f.addAction(Intent.ACTION_SCREEN_OFF);if(Build.VERSION.SDK_INT>=33)registerReceiver(screenReceiver,f,Context.RECEIVER_NOT_EXPORTED);else registerReceiver(screenReceiver,f);}catch(RuntimeException ignored){screenReceiver=null;}
 }
 private void wakeVerification(){synchronized(networkWake){networkEpoch++;networkWake.notifyAll();}}
 private void status(String s,String d){if(!s.equals(state)||!d.equals(detail))logEvent(d);state=s;detail=d;try{((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).notify(17,notification(d));}catch(Exception ignored){}}
 private android.app.Notification notification(String d){
  NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
  nm.createNotificationChannel(new NotificationChannel("vpn","IranPro One VPN",NotificationManager.IMPORTANCE_LOW));
  PendingIntent show=PendingIntent.getActivity(this,1,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
  Intent stop=new Intent(this,IranVpnService.class).setAction(STOP);
  PendingIntent end=PendingIntent.getService(this,2,stop,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
  SubscriptionMonitor.Result q=SubscriptionMonitor.latest;
  if(subscription!=null&&q!=null&&subscription.id.equals(q.id)&&q.quota!=null&&SubscriptionMonitor.exhausted(q.quota,System.currentTimeMillis()/1000))d="حجم یا اعتبار اشتراک تمام شده است";
  return new android.app.Notification.Builder(this,"vpn").setSmallIcon(R.drawable.ic_notify).setContentTitle("IranPro One").setContentText(d).setContentIntent(show).setOngoing(true).addAction(0,"قطع اتصال",end).build();
 }
 @Override public int onStartCommand(Intent intent,int flags,int id){
  if(intent!=null&&STOP.equals(intent.getAction())){end();return START_NOT_STICKY;}
  if("starting".equals(state)||"tunnel".equals(state)||"connected".equals(state))return START_NOT_STICKY;
  final String config=pendingConfig;pendingConfig=null;final Diagnostics.Session session=pendingDiagnostics;pendingDiagnostics=null;excluded=new HashSet<>(pendingExcluded);pendingExcluded=Collections.emptySet();
  if(config==null){BondClient pending=pendingBond;pendingBond=null;if(pending!=null)pending.close();state="idle";detail="اشتراک را انتخاب کنید";stopSelf();return START_NOT_STICKY;}
  bond=pendingBond;pendingBond=null;appliedTuning=pendingTuning;pendingTuning=null;appliedSmart=pendingSmart;pendingSmart=false;
  subscription=pendingSubscription;pendingSubscription=null;exitLocation=null;
  stopping=false;verifiedMs=-1;if(requestAt<=0)requestAt=SystemClock.elapsedRealtime();long g=++generation;state="starting";detail="در حال راه‌اندازی هسته";logEvent(detail);
  startForeground(17,notification(detail));
  worker.execute(()->{
   try{
    if(stopping||g!=generation)return;
    setupCore(getApplicationContext());
    Libbox.checkConfig(config);
    if(stopping||g!=generation)return;
    server=Libbox.newCommandServer(this,this);server.start();server.startOrReloadService(config,new OverrideOptions());
    if(stopping||g!=generation)return;
    if(tun==null)throw new IOException("TUN unavailable");
    diagnostics=session;started=SystemClock.elapsedRealtime();status("tunnel","تونل برقرار؛ بررسی اینترنت…");
    verifier.execute(()->verifyLoop(g));
    if(subscription!=null&&!subscription.url.isEmpty()){
     final SubscriptionMonitor.Target target=subscription;
     subscriptionTask=subscriptionWorker.scheduleWithFixedDelay(()->{
      if(stopping||g!=generation)return;
      SubscriptionMonitor.Result r=SubscriptionMonitor.check(this,target);
      if(stopping||g!=generation||r==null)return;
      logEvent(r.message);
      if(r.quota!=null&&SubscriptionMonitor.exhausted(r.quota,System.currentTimeMillis()/1000)){logEvent("حجم یا اعتبار اشتراک تمام شده");status(state,detail);}
     },SubscriptionMonitor.INTERVAL_MS,SubscriptionMonitor.INTERVAL_MS,TimeUnit.MILLISECONDS);
    }
   }catch(Throwable e){if(!stopping&&g==generation){state="error";detail="راه‌اندازی ناموفق؛ کانفیگ یا شبکه را بررسی کنید";logEvent(detail);closeCore();stopForeground(true);stopSelf();}}
  });
  return START_NOT_STICKY;
 }
 static String verifiedState(int code){return code==204?"connected":"tunnel";}
 private Network vpnNetwork(){
  try{Network active=cm.getActiveNetwork();NetworkCapabilities cap=active==null?null:cm.getNetworkCapabilities(active);if(cap!=null&&cap.hasTransport(NetworkCapabilities.TRANSPORT_VPN))return active;
   for(Network n:cm.getAllNetworks()){cap=cm.getNetworkCapabilities(n);if(cap!=null&&cap.hasTransport(NetworkCapabilities.TRANSPORT_VPN))return n;}
  }catch(RuntimeException ignored){}return null;
 }
 private Network awaitVpn(long g,boolean first)throws InterruptedException{
  long until=SystemClock.elapsedRealtime()+(first?StartupPolicy.NETWORK_DISCOVERY_MS:0);Network n=vpnNetwork();
  while(n==null&&!stopping&&g==generation&&SystemClock.elapsedRealtime()<until){Thread.sleep(StartupPolicy.NETWORK_POLL_MS);n=vpnNetwork();}
  return n;
 }
 private void verifyLoop(long g){
  int misses=0;boolean everVerified=false;final TunnelWatchdog policy=new TunnelWatchdog();final SmartPingController smartPing=new SmartPingController(bond);
  while(!stopping&&g==generation){
   long epoch; synchronized(networkWake){epoch=networkEpoch;}
   int code=-1;long before=0,probeStart=SystemClock.elapsedRealtime();Network vpn=null;
   try{
    vpn=awaitVpn(g,!everVerified&&misses==0);if(stopping||g!=generation)return;
    if(vpn!=null){before=SystemClock.elapsedRealtime();HttpURLConnection c=(HttpURLConnection)vpn.openConnection(new URL("https://www.gstatic.com/generate_204"));try{
     int timeout=everVerified?TunnelWatchdog.PROBE_TIMEOUT_MS:StartupPolicy.timeoutMs(false);c.setConnectTimeout(timeout);c.setReadTimeout(timeout);c.setInstanceFollowRedirects(false);c.setUseCaches(false);code=c.getResponseCode();
    }finally{c.disconnect();}}
   }catch(InterruptedException e){Thread.currentThread().interrupt();return;}catch(Exception ignored){}
   if(g!=generation||stopping)return;
   if(code==204&&!everVerified){everVerified=true;verifiedMs=Math.max(0,SystemClock.elapsedRealtime()-requestAt);
    final Network verifiedVpn=vpn;subscriptionWorker.execute(()->{
     if(stopping||g!=generation)return;
     try{ExitLocation loc=ExitLocation.lookup(verifiedVpn);if(!stopping&&g==generation){exitLocation=loc;logEvent("موقعیت تقریبی خروجی: "+loc.country);}}catch(Exception ignored){if(!stopping&&g==generation)logEvent("موقعیت خروجی در دسترس نیست");}
    });
   }
   latencyMs=code==204?SystemClock.elapsedRealtime()-before:-1;misses=code==204?0:Math.min(4,misses+1);
   status(verifiedState(code),code==204?"متصل • اینترنت تأیید شد":"تونل فعال • بررسی مجدد اینترنت…");
   // Service-owned watchdog continues when the UI is paused or another app is open.
   boolean interactive=true;try{PowerManager pm=(PowerManager)getSystemService(POWER_SERVICE);if(pm!=null)interactive=pm.isInteractive();}catch(RuntimeException ignored){}
   long now=SystemClock.elapsedRealtime();if(!stopping&&g==generation)smartPing.sample(latencyMs,now);boolean refresh=policy.record(code==204,everVerified,physical()!=null,now);
   if(refresh&&!stopping&&g==generation){logEvent("بررسی مجدد مسیر شبکه پس از دو خطای متوالی");announce();smartPing.rescan();}
   long delay=everVerified?TunnelWatchdog.delayMs(code==204,interactive,misses,now-probeStart):StartupPolicy.retryMs(false,misses,vpn!=null);
   try{synchronized(networkWake){if(!stopping&&g==generation&&epoch==networkEpoch)networkWake.wait(delay);}}catch(InterruptedException e){return;}
  }
 }
 private void end(){
  if(stopping)return;stopping=true;generation++;pendingConfig=null;pendingTuning=null;pendingSmart=false;BondClient pending=pendingBond;pendingBond=null;if(pending!=null)pending.close();synchronized(networkWake){networkWake.notifyAll();}state="stopping";detail="در حال قطع اتصال";logEvent(detail);
  worker.execute(()->{closeCore();state="idle";detail="متصل نیست";logEvent(detail);stopForeground(true);stopSelf();});
 }
 private void closeCore(){ScheduledFuture<?> task=subscriptionTask;subscriptionTask=null;if(task!=null)task.cancel(true);subscription=null;exitLocation=null;BondClient b=bond;bond=null;if(b!=null)b.close();appliedTuning=null;appliedSmart=false;diagnostics=null;started=0;requestAt=0;verifiedMs=-1;latencyMs=-1;
  CommandServer s=server;server=null;if(s!=null){try{s.closeService();}catch(Throwable ignored){}try{s.close();}catch(Throwable ignored){}}
  ParcelFileDescriptor p=tun;tun=null;if(p!=null)try{p.close();}catch(IOException ignored){}
  closeMonitor();
 }
 @Override public void onRevoke(){end();}
 @Override public void onDestroy(){stopping=true;generation++;if(screenReceiver!=null){try{unregisterReceiver(screenReceiver);}catch(RuntimeException ignored){}screenReceiver=null;}if(verificationCallback!=null){try{cm.unregisterNetworkCallback(verificationCallback);}catch(Exception ignored){}verificationCallback=null;}verifier.shutdownNow();subscriptionWorker.shutdownNow();worker.execute(()->{closeCore();if(!"error".equals(state)){state="idle";detail="متصل نیست";}});worker.shutdown();super.onDestroy();}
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


