package ir.pro.iranpro;
import org.junit.Test;
import static org.junit.Assert.*;

public class SubscriptionMonitorTest {
 @Test public void quotaExhaustionAndUnknown(){
  Profiles.Quota q=new Profiles.Quota();assertFalse(SubscriptionMonitor.known(q));assertFalse(SubscriptionMonitor.exhausted(q,100));
  q.parse("upload=20; download=80; total=100; expire=300");
  assertTrue(SubscriptionMonitor.known(q));assertTrue(SubscriptionMonitor.exhausted(q,100));assertEquals(0,SubscriptionMonitor.percentage(q.remaining(),q.total));
  q.parse("total=200");assertFalse(SubscriptionMonitor.exhausted(q,100));assertEquals(50,SubscriptionMonitor.percentage(q.remaining(),q.total));
  assertTrue(SubscriptionMonitor.exhausted(q,300));
  q.parse("total=0; expire=0");assertFalse(SubscriptionMonitor.exhausted(q,100));assertEquals(-1,SubscriptionMonitor.percentage(q.remaining(),q.total));
 }
 @Test public void validityObservationAndInterval(){
  assertEquals(600000L,SubscriptionMonitor.INTERVAL_MS);
  assertEquals(100L,SubscriptionMonitor.baseline(0,-1,300,100));
  assertEquals(100L,SubscriptionMonitor.baseline(100,300,300,150));
  assertEquals(150L,SubscriptionMonitor.baseline(100,300,500,150));
  Profiles.Quota q=new Profiles.Quota();q.expire=300;
  assertEquals(50,SubscriptionMonitor.daysPercent(q,100,200));assertEquals(0,SubscriptionMonitor.daysPercent(q,100,300));
 }
 @Test public void locationIsValidated() throws Exception{
  ExitLocation l=ExitLocation.parse("{\"success\":true,\"country_code\":\"DE\",\"latitude\":52.5,\"longitude\":13.4}");
  assertEquals("DE",l.country);assertEquals(52.5,l.lat,.0001d);
  try{ExitLocation.parse("{\"success\":true,\"country_code\":\"XX\",\"latitude\":999,\"longitude\":13}");fail();}catch(Exception expected){}
  try{ExitLocation.parse("{\"success\":false}");fail();}catch(Exception expected){}
 }
 @Test public void greatCircleHasRealEndpoints(){
  float[] a=ConnectionOrb.vector(32.4,53.7),b=ConnectionOrb.vector(52.5,13.4);
  assertArrayEquals(a,ConnectionOrb.greatCircle(a,b,0),.0001f);assertArrayEquals(b,ConnectionOrb.greatCircle(a,b,1),.0001f);
  float[] mid=ConnectionOrb.greatCircle(a,b,.5);assertEquals(1f,ConnectionOrb.dot(mid,mid),.0001f);
  assertEquals(ConnectionOrb.dot(a,mid),ConnectionOrb.dot(b,mid),.0001f);
  System.out.println("PASS subscription quota, 10-minute schedule policy, validated exit location and geographic arc");
 }
}
