package ir.pro.iranpro;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import android.view.*;
import android.widget.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34)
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
 @Test public void homeLabelsDoNotOverlapAndLogsAreSeparate() throws Exception{
  for(int[] size:new int[][]{{320,568,100},{393,852,100},{320,568,180},{800,360,100}}){
   RuntimeEnvironment.setQualifiers("w"+size[0]+"dp-h"+size[1]+"dp-"+(size[0]>size[1]?"land":"port")+"-mdpi");RuntimeEnvironment.setFontScale(size[2]/100f);
   try(org.robolectric.android.controller.ActivityController<MainActivity> ctl=Robolectric.buildActivity(MainActivity.class).setup()){
    MainActivity a=ctl.get();a.resumed=false;
    a.profiles=Profiles.parseAll("ss://YWVzLTI1Ni1nY206dGVzdA@127.0.0.1:19838#Alpha");
    a.quota.total=1000;a.quota.upload=100;a.quota.download=200;a.quota.expire=System.currentTimeMillis()/1000+86400;
    a.validityStart=System.currentTimeMillis()/1000-86400;
    a.go(0);
    for(String state:new String[]{"idle","starting","tunnel","connected","stopping","error"}){
     IranVpnService.state=state;IranVpnService.exitLocation="connected".equals(state)?new ExitLocation(52.5,13.4,"DE"):null;a.updateStatus();
     View root=((ViewGroup)a.findViewById(android.R.id.content)).getChildAt(0);
     root.measure(View.MeasureSpec.makeMeasureSpec(size[0],View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(size[1]-64,View.MeasureSpec.EXACTLY));root.layout(0,0,size[0],size[1]-64);
     assertNull(a.signal);assertNull(a.exitLabel);assertNull(a.caption);assertNull(a.orbLabel);assertNull(a.daysBar);assertNotNull(a.volumeBar);
     assertTrue(a.globeTouch.isClickable());assertTrue(a.globeTouch.getHeight()>0);assertTrue(a.orb.getWidth()>0);assertTrue(a.orb.getHeight()>=a.globeTouch.getHeight());
     View ping=(View)a.homePing.getParent();assertTrue(a.globeTouch.getBottom()<=ping.getTop());
     assertEquals(state,a.orb.currentState());assertEquals(state.equals("connected"),a.orb.hasRoute());
    }
    IranVpnService.state="idle";IranVpnService.exitLocation=null;a.go(11);assertNotNull(a.logsText);assertNotNull(a.logBond);assertNotNull(a.logSession);
   }
  }
  System.out.println("PASS globe-only connection controls and separate logs at four screen sizes and six states");
 }
}
