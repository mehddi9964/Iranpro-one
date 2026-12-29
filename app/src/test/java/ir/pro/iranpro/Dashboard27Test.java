package ir.pro.iranpro;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;
public class Dashboard27Test {
 @Test public void livePingAndLighting(){
  Calendar c=Calendar.getInstance(TimeZone.getTimeZone("Asia/Tehran"));
  for(int month:new int[]{Calendar.JANUARY,Calendar.JULY}){
   c.clear();c.set(2026,month,15,12,0);assertEquals(16,TehranLighting.step(c.getTimeInMillis()));
   c.set(Calendar.HOUR_OF_DAY,0);assertEquals(0,TehranLighting.step(c.getTimeInMillis()));
  }
  assertEquals(5000,HomePingProbe.INTERVAL_MS);
  assertTrue(HomePingProbe.eligible(true,0,"connected"));
  assertFalse(HomePingProbe.eligible(true,0,"idle"));
  assertFalse(HomePingProbe.eligible(true,7,"connected"));
  assertFalse(HomePingProbe.eligible(false,0,"connected"));
  System.out.println("PASS Tehran daylight and five-second VPN-only live ping");
 }
}
