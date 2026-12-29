package ir.pro.iranpro;
/** Safe optional native compute bridge; the Java test/fallback path remains available. */
final class RustEngine {
 static final boolean AVAILABLE;
 static{boolean ok=false;try{System.loadLibrary("iranpro_mobile");ok=true;}catch(LinkageError|SecurityException ignored){}AVAILABLE=ok;}
 static native long[] smartNative(long[] state,int mode,long now,long latency,long bps,long failures,int healthy,int limit);
 static native int[] projectNative(int[] day,int w,int h,int[] night,int nw,int nh,float[] basis,float sunlight);
 static native int solarNative(int day,int minute,int offset);
 static native long delayNative(boolean ok,boolean interactive,int misses,long elapsed);
}
