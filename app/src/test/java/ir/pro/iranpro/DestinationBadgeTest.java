package ir.pro.iranpro;
import org.junit.Test;
import static org.junit.Assert.*;
public class DestinationBadgeTest {
 @Test public void countryAndAnimation(){
  assertEquals("\ud83c\udde9\ud83c\uddea",DestinationBadge.flag("DE"));
  assertEquals("\ud83c\uddfa\ud83c\uddf8",DestinationBadge.flag("US"));
  assertEquals("\ud83c\uddee\ud83c\uddf7",DestinationBadge.flag("IR"));
  assertEquals("",DestinationBadge.flag("XX"));assertEquals("",DestinationBadge.flag(null));
  DestinationBadge badge=new DestinationBadge();ExitLocation de=new ExitLocation(52.52,13.405,"DE"),nl=new ExitLocation(52.37,4.89,"NL");
  assertNull(badge.position(1000,true));badge.target(de,1000);assertSame(de,badge.position(1000,true));
  assertEquals(0,badge.opacity(1000,true),.001);assertTrue(badge.opacity(1180,true)>.5);assertEquals(1,badge.opacity(1360,true),.001);
  badge.target(new ExitLocation(52.52,13.405,"DE"),1500);assertEquals(1,badge.opacity(1500,true),.001);
  badge.target(nl,1600);assertSame(nl,badge.position(1600,true));assertEquals(0,badge.opacity(1600,true),.001);assertEquals(1,badge.opacity(1960,true),.001);
  badge.target(null,2000);assertSame(nl,badge.position(2100,true));assertTrue(badge.opacity(2100,true)<1);assertNull(badge.position(2240,true));
  badge.target(de,2500);assertEquals(1,badge.opacity(2500,false),.001);badge.target(null,2700);assertNull(badge.position(2700,false));
  badge.target(new ExitLocation(0,0,"XX"),3000);assertNull(badge.position(3000,true));
  System.out.println("PASS verified destination flag mapping, destination change, fade and reduced motion");
 }
}
