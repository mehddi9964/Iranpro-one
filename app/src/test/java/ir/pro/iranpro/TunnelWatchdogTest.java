package ir.pro.iranpro;
import org.junit.Test;
import static org.junit.Assert.*;
public class TunnelWatchdogTest {
 @Test public void backgroundAndRecovery(){
  assertEquals(4750,TunnelWatchdog.delayMs(true,true,0,250));
  assertEquals(29750,TunnelWatchdog.delayMs(true,false,0,250));
  assertEquals(250,TunnelWatchdog.delayMs(false,true,1,7000));
  TunnelWatchdog p=new TunnelWatchdog();
  assertFalse(p.record(false,false,true,0));
  assertFalse(p.record(false,false,true,1000));
  assertFalse(p.record(true,true,true,2000));
  assertFalse(p.record(false,true,true,3000));
  assertFalse(p.record(false,true,false,4000));
  assertTrue(p.record(false,true,true,5000));
  assertFalse(p.record(false,true,true,6000));
  assertTrue(p.record(false,true,true,35000));
  assertFalse(p.record(true,true,true,36000));
  assertFalse(p.record(false,true,true,37000));
  System.out.println("PASS background VPN watchdog schedule, failure threshold and refresh cooldown");
 }
}
