package ir.pro.iranpro;

/** Process-wide gate prevents concurrent auto probes, even across Activity recreation. */
final class LivePingBudget {
 static final long INTERVAL_MS=20000;
 private static long last=-INTERVAL_MS;
 private static boolean running;
 static synchronized boolean acquire(long now){if(running||now-last<INTERVAL_MS)return false;last=now;running=true;return true;}
 static synchronized void release(){running=false;}
 static synchronized void resetForTest(){last=-INTERVAL_MS;running=false;}
 static int next(int cursor,int count){return count<=0?-1:Math.floorMod(cursor,count);}
}
