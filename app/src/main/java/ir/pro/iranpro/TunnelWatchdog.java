package ir.pro.iranpro;
/** Service-level network health, independent of Activity lifecycle; never opens a direct fallback. */
final class TunnelWatchdog {
 static final int INTERACTIVE_INTERVAL_MS=5000,SCREEN_OFF_INTERVAL_MS=30000,PROBE_TIMEOUT_MS=3500;
 static final long REFRESH_COOLDOWN_MS=30000;
 private int consecutiveFailures;
 private long lastRefresh=Long.MIN_VALUE;
 boolean record(boolean success,boolean everVerified,boolean physicalAvailable,long now){
  if(success){consecutiveFailures=0;return false;}
  consecutiveFailures=Math.min(3,consecutiveFailures+1);
  if(!everVerified||!physicalAvailable||consecutiveFailures<2)return false;
  if(lastRefresh!=Long.MIN_VALUE&&now-lastRefresh<REFRESH_COOLDOWN_MS)return false;
  lastRefresh=now;return true;
 }
 static long delayMs(boolean success,boolean interactive,int misses,long elapsed){
  if(RustEngine.AVAILABLE)try{return RustEngine.delayNative(success,interactive,misses,elapsed);}catch(LinkageError ignored){}
  long interval=success?(interactive?INTERACTIVE_INTERVAL_MS:SCREEN_OFF_INTERVAL_MS)
      :(interactive?(misses<=2?2500:5000):(misses<=2?5000:15000));
  return Math.max(250,interval-Math.max(0,elapsed));
 }
}
