package ir.pro.iranpro;

/** Short retries only before the first verified HTTPS response; steady state stays low data. */
final class StartupPolicy {
 static final int NETWORK_DISCOVERY_MS=2200,NETWORK_POLL_MS=120;
 static int timeoutMs(boolean verified){return verified?8000:4500;}
 static long retryMs(boolean everVerified,int misses,boolean networkVisible){
  if(!everVerified&&misses<=3)return networkVisible?new long[]{250,750,1500}[Math.max(0,misses-1)]:250;
  return misses<=1?5000:misses==2?10000:30000;
 }
}
