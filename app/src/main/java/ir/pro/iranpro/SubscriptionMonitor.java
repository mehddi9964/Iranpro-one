package ir.pro.iranpro;

import android.content.Context;
import java.net.*;
import javax.net.ssl.HttpsURLConnection;
import java.util.*;
import org.json.*;

/** Header-only quota requests. Credentials are never recorded in logs. */
final class SubscriptionMonitor {
 static final long INTERVAL_MS=600_000L;
 static final class Target {
  final String id,url;
  Target(String id,String url){this.id=id;this.url=url;}
 }
 static final class Result {
  final String id; final Profiles.Quota quota; final long baseline; final String message; final long checkedAt=System.currentTimeMillis();
  Result(String id,Profiles.Quota quota,long baseline,String message){this.id=id;this.quota=quota;this.baseline=baseline;this.message=message;}
 }
 static volatile Result latest;
 static boolean exhausted(Profiles.Quota q,long nowSeconds){
  return q!=null&&(q.expire>0&&q.expire<=nowSeconds||q.total>0&&q.used()>=q.total);
 }
 static boolean known(Profiles.Quota q){return q!=null&&(q.expire>=0||q.total==0||(q.total>0&&q.used()>=0));}
 static int percentage(long remaining,long total){return total<=0||remaining<0?-1:(int)Math.round(100d*Math.max(0,Math.min(remaining,total))/total);}
 static long baseline(long oldStart,long oldExpire,long newExpire,long now){return newExpire>0&&(oldStart<=0||oldExpire!=newExpire)?now:oldStart;}
 static int daysPercent(Profiles.Quota q,long start,long now){return q.expire<=0||start<=0||q.expire<=start?-1:percentage(Math.max(0,q.expire-now),q.expire-start);}
 static Profiles.Quota fetch(String raw)throws Exception{
  URL u=new URL(raw);
  for(int redirects=0;redirects<4;redirects++){
   if(!"https".equals(u.getProtocol())||u.getUserInfo()!=null)throw new java.io.IOException("HTTPS required");
   HttpsURLConnection c=(HttpsURLConnection)u.openConnection();
   c.setConnectTimeout(5000);c.setReadTimeout(5000);c.setInstanceFollowRedirects(false);c.setUseCaches(false);
   c.setRequestProperty("User-Agent","IranPro-One/1.0");c.setRequestProperty("Cache-Control","no-cache");
   try{
    int code=c.getResponseCode();
    if(code>=300&&code<400){String loc=c.getHeaderField("Location");if(loc==null)throw new java.io.IOException("redirect");u=new URL(u,loc);continue;}
    if(code!=200)throw new java.io.IOException("HTTP");
    Profiles.Quota q=new Profiles.Quota();q.parse(c.getHeaderField("Subscription-Userinfo"));
    if(!known(q))throw new java.io.IOException("quota unavailable");q.updated=System.currentTimeMillis();return q;
   }finally{c.disconnect();}
  }
  throw new java.io.IOException("redirect limit");
 }
 static Result check(Context context,Target target){
  if(target==null||target.url.isEmpty())return null;
  try{
   Profiles.Quota q=fetch(target.url);
   synchronized(ProfileStore.class){
    AccountBook b=new AccountBook(ProfileStore.load(context));JSONObject a=b.find(target.id);
    if(a==null||!target.url.equals(a.optString("source")))return null;
    long base=baseline(a.optLong("validityStart",0),a.optLong("expire",-1),q.expire,q.updated/1000);
    // Persist only this account's quota, never replace nodes from a running session.
    a.put("upload",q.upload).put("download",q.download).put("total",q.total).put("expire",q.expire).put("updated",q.updated).put("validityStart",base);
    ProfileStore.saveBook(context,b.root);
    Result r=new Result(target.id,q,base,"اطلاعات اشتراک به‌روز شد");latest=r;return r;
   }
  }catch(Exception e){Result r=new Result(target.id,null,0,"بررسی حجم و اعتبار ناموفق؛ اطلاعات قبلی");latest=r;return r;}
 }
}
