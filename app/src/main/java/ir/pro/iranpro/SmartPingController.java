package ir.pro.iranpro;
import io.nekohasekai.libbox.Libbox;
/** Per-VPN-session Rust decision state; consumes already collected measurements only. */
final class SmartPingController {
 private final BondClient b;
 private long[] state=new long[6];
 private long lastTime=-1,lastBytes,lastFailures,lastReported=-1;
 SmartPingController(BondClient b){this.b=b;}
 void sample(long latency,long now){
  if(b==null||b.smartPingMode==3||!RustEngine.AVAILABLE)return;
  try{
   b.refresh();long bytes=0;
   for(int i=0;i<5;i++){long up=Math.max(0,b.up.get(i)),down=Math.max(0,b.down.get(i));bytes=add(bytes,add(up,down));}
   long fails=b.failures.get();
   long elapsed=lastTime<0?0:now-lastTime;
   long delta=bytes>=lastBytes?bytes-lastBytes:0;
   long rate=elapsed>0?(long)Math.min(Long.MAX_VALUE,1000d*delta/elapsed):0;
   long freshFailures=lastTime<0||fails<lastFailures?0:fails-lastFailures;
   lastTime=now;lastBytes=bytes;lastFailures=fails;
   long[] next=RustEngine.smartNative(state,b.smartPingMode,now,latency,rate,freshFailures,(int)b.healthy.get(),b.config.paths);
   if(next==null||next.length!=6||next[0]<2||next[0]>b.config.paths)return;
   state=next;
   if(lastReported!=next[0]){Libbox.iranProBondSetPaths((int)next[0]);lastReported=next[0];IranVpnService.logEvent("Smart Ping • سقف مسیر جدید: "+lastReported);}
  }catch(Exception|LinkageError ignored){}
 }
 private static long add(long a,long b){return Long.MAX_VALUE-a<b?Long.MAX_VALUE:a+b;}
 void rescan(){if(b!=null)try{Libbox.iranProBondRefresh();}catch(Exception|LinkageError ignored){}}
}
