package ir.pro.iranpro;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Keeps the country marker tied to verified egress coordinates, including its fade-out. */
final class DestinationBadge {
 static final long SHOW_MS=360,HIDE_MS=240;
 private static final Set<String> COUNTRIES=new HashSet<>(Arrays.asList(Locale.getISOCountries()));
 static String flag(String code){
  if(code==null||!(COUNTRIES.contains(code)||"XK".equals(code)))return "";
  return new String(Character.toChars(0x1f1e6+code.charAt(0)-'A'))+new String(Character.toChars(0x1f1e6+code.charAt(1)-'A'));
 }
 private ExitLocation position;
 private boolean visible;
 private long since;
 private float fadeFrom;
 void target(ExitLocation next,long now){
  if(next!=null&&flag(next.country).isEmpty())next=null;
  if(next!=null){
   if(visible&&same(position,next))return;
   position=next;visible=true;since=now;fadeFrom=0;
  }else if(visible){fadeFrom=opacity(now,true);visible=false;since=now;}
 }
 static boolean same(ExitLocation a,ExitLocation b){
  return a!=null&&b!=null&&a.country.equals(b.country)&&a.lat==b.lat&&a.lon==b.lon;
 }
 float opacity(long now,boolean animate){
  if(position==null)return 0;
  if(!animate)return visible?1:0;
  float t=Math.max(0,Math.min(1,(now-since)/(float)(visible?SHOW_MS:HIDE_MS)));
  return visible?1-(1-t)*(1-t):fadeFrom*(1-t);
 }
 ExitLocation position(long now,boolean animate){
  if(position==null)return null;
  if(!visible&&(!animate||now-since>=HIDE_MS)){position=null;return null;}
  return position;
 }
}
