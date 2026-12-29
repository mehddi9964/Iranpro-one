package ir.pro.iranpro;
import java.util.Calendar;
import java.util.TimeZone;

/** Local solar elevation approximation; independent of device time zone. */
final class TehranLighting {
 static int step(long epoch) {
  Calendar c=Calendar.getInstance(TimeZone.getTimeZone("Asia/Tehran"));c.setTimeInMillis(epoch);
  if(RustEngine.AVAILABLE)try{return RustEngine.solarNative(c.get(Calendar.DAY_OF_YEAR),60*c.get(Calendar.HOUR_OF_DAY)+c.get(Calendar.MINUTE),c.getTimeZone().getOffset(epoch)/60000);}catch(LinkageError ignored){}
  double hour=c.get(Calendar.HOUR_OF_DAY)+c.get(Calendar.MINUTE)/60.0;
  double g=2*Math.PI/365*(c.get(Calendar.DAY_OF_YEAR)-1+(hour-12)/24);
  double eq=229.18*(.000075+.001868*Math.cos(g)-.032077*Math.sin(g)-.014615*Math.cos(2*g)-.040849*Math.sin(2*g));
  double dec=.006918-.399912*Math.cos(g)+.070257*Math.sin(g)-.006758*Math.cos(2*g)+.000907*Math.sin(2*g)-.002697*Math.cos(3*g)+.00148*Math.sin(3*g);
  double ha=Math.toRadians((hour*60+eq+4*51.389-c.getTimeZone().getOffset(epoch)/60000.0)/4-180);
  double lat=Math.toRadians(35.6892);
  double el=Math.toDegrees(Math.asin(Math.sin(lat)*Math.sin(dec)+Math.cos(lat)*Math.cos(dec)*Math.cos(ha)));
  double f=Math.max(0,Math.min(1,(el+6)/12));
  return (int)Math.round(16*f*f*(3-2*f));
 }
}
