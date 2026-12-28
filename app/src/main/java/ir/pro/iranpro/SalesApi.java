package ir.pro.iranpro;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.security.MessageDigest;
import android.util.Base64;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import org.json.*;
import okhttp3.*;
import java.util.List;
import java.util.Collections;
import java.util.concurrent.TimeUnit;

final class SalesApi {
 static final String PANEL_HOST="bot1.iranpro1.site";
 static final String BASE="https://"+PANEL_HOST+"/api/v1";
 static final byte[] PANEL_IPV4={(byte)185,(byte)179,(byte)154,(byte)166};
 static final int MAX_RECEIPT=8*1024*1024;
 // Only the confirmed sales endpoint uses this DNS recovery. The URL, SNI,
 // hostname verification and platform trust store remain unchanged.
 static List<InetAddress> resolve(String host,Dns upstream)throws UnknownHostException{
  try{List<InetAddress> found=upstream.lookup(host);if(found!=null&&!found.isEmpty())return found;throw new UnknownHostException(host);}
  catch(UnknownHostException failure){if(!PANEL_HOST.equalsIgnoreCase(host))throw failure;return Collections.singletonList(InetAddress.getByAddress(PANEL_HOST,PANEL_IPV4));}
 }
 static OkHttpClient client(){
  return new OkHttpClient.Builder().dns(host->resolve(host,Dns.SYSTEM))
   .connectTimeout(12,TimeUnit.SECONDS).readTimeout(35,TimeUnit.SECONDS).writeTimeout(35,TimeUnit.SECONDS)
   .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build();
 }
 static final OkHttpClient HTTP=client();
 static Request.Builder request(String path){
  return new Request.Builder().url(BASE+path).header("Accept","application/json");
 }
 static byte[] read(InputStream raw,int limit)throws IOException{
  try(InputStream in=raw;ByteArrayOutputStream out=new ByteArrayOutputStream()){
   byte[] buf=new byte[16384];int n;while((n=in.read(buf))!=-1){if(out.size()+n>limit)throw new IOException("Too large");out.write(buf,0,n);}return out.toByteArray();
  }
 }
 static final class HttpFailure extends IOException {
  final int status;HttpFailure(int status,String message){super(message);this.status=status;}
 }
 static JSONObject result(Response c)throws Exception{
  int status=c.code();if(status<200||status>=300){
   if(status==408)throw new HttpFailure(status,"HTTP 408 — مهلت ارسال تمام شد؛ اتصال اینترنت را بررسی کنید.");
   if(status==400)throw new HttpFailure(status,"HTTP 400 — فایل یا اطلاعات پلن نامعتبر است؛ پلن را تازه‌سازی کنید.");
   if(status==413)throw new HttpFailure(status,"HTTP 413 — حجم درخواست زیاد است.");
   if(status==404)throw new HttpFailure(status,"HTTP 404 — پنل را به نسخه ۳.۲.۴ به‌روزرسانی کنید.");
   throw new HttpFailure(status,"HTTP "+status);
  }
  if(c.body()==null)throw new IOException("پاسخ خالی از سرور");
  return new JSONObject(new String(read(c.body().byteStream(),1024*1024),StandardCharsets.UTF_8));
 }
 static JSONArray plans()throws Exception{
  try(Response c=HTTP.newCall(request("/plans").get().build()).execute()){return result(c).getJSONArray("plans");}
 }
 static JSONObject status(String id,String token)throws Exception{
  UUID.fromString(id);UUID.fromString(token);
  try(Response c=HTTP.newCall(request("/orders/"+id).header("Authorization","Bearer "+token).get().build()).execute()){return result(c);}
 }
 static final int CHUNK=8*1024, MAX_PARTS=128, MAX_CHUNK=64*1024;
 static int chunkSize(int length,int target){return Math.max(target,(length+MAX_PARTS-1)/MAX_PARTS);}
 static boolean retryable(IOException e){
  if(e instanceof javax.net.ssl.SSLException)return false;
  if(e instanceof HttpFailure){int code=((HttpFailure)e).status;return code==408||code==429||code==502||code==503||code==504;}
  return true;
 }
 interface PartSender{JSONObject send(byte[] body)throws Exception;}
 static JSONObject postPart(byte[] body)throws Exception{
  RequestBody payload=RequestBody.create(MediaType.parse("application/json; charset=utf-8"),body);
  try(Response c=HTTP.newCall(request("/orders/upload").post(payload).build()).execute()){return result(c);}
 }
 static JSONObject retryPart(byte[] body,PartSender sender)throws Exception{
  for(int attempt=0;;attempt++){
   try{return sender.send(body);}
   catch(IOException e){if(!retryable(e)||attempt>=1)throw e;Thread.sleep(350);}
  }
 }

 static byte[] optimize(byte[] source)throws Exception{
  BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(source,0,source.length,bounds);
  if(bounds.outWidth<=0||bounds.outHeight<=0)throw new IOException("تصویر رسید خوانده نشد");
  BitmapFactory.Options opts=new BitmapFactory.Options();opts.inSampleSize=1;while(Math.max(bounds.outWidth,bounds.outHeight)/opts.inSampleSize>2200)opts.inSampleSize*=2;
  Bitmap b=BitmapFactory.decodeByteArray(source,0,source.length,opts);if(b==null)throw new IOException("تصویر رسید خوانده نشد");
  try{
   int max=Math.max(b.getWidth(),b.getHeight());if(max>1600){Bitmap scaled=Bitmap.createScaledBitmap(b,Math.max(1,b.getWidth()*1600/max),Math.max(1,b.getHeight()*1600/max),true);if(scaled!=b){b.recycle();b=scaled;}}
   ByteArrayOutputStream out=new ByteArrayOutputStream();for(int q:new int[]{85,75,65}){out.reset();if(!b.compress(Bitmap.CompressFormat.JPEG,q,out))throw new IOException("فشرده‌سازی ناموفق");if(out.size()<=320*1024||q==65)return out.toByteArray();}
   throw new IOException("فشرده‌سازی ناموفق");
  }finally{b.recycle();}
 }
 static String digest(byte[] raw)throws Exception{
  StringBuilder s=new StringBuilder();for(byte b:MessageDigest.getInstance("SHA-256").digest(raw))s.append(String.format(java.util.Locale.US,"%02x",b&255));return s.toString();
 }
 static JSONObject submit(String id,String token,JSONObject plan,byte[] receipt,String mime)throws Exception{
  if(receipt.length==0||receipt.length>MAX_RECEIPT)throw new IOException("رسید خالی یا بیش از ۸ مگابایت است");
  if(receipt.length>=5&&receipt[0]==37&&receipt[1]==80&&receipt[2]==68&&receipt[3]==70&&receipt[4]==45){mime="application/pdf";}else{receipt=optimize(receipt);mime="image/jpeg";}
  return uploadPrepared(id,token,plan,receipt,mime,SalesApi::postPart);
 }
 static JSONObject uploadPrepared(String id,String token,JSONObject plan,byte[] receipt,String mime,PartSender sender)throws Exception{
  String hash=digest(receipt);int previousCount=-1;IOException last=null;
  for(int target:new int[]{CHUNK,2048}){
   int size=chunkSize(receipt.length,target),count=(receipt.length+size-1)/size;
   if(size>MAX_CHUNK||count>MAX_PARTS||count==previousCount)continue;
   previousCount=count;
   try{
    for(int i=0;i<count;i++){
     JSONObject p=new JSONObject();p.put("id",id);p.put("token",token);p.put("plan_id",plan.getInt("id"));p.put("price",plan.getLong("price"));p.put("mime",mime);p.put("index",i);p.put("count",count);p.put("sha256",hash);
     p.put("data",Base64.encodeToString(receipt,i*size,Math.min(size,receipt.length-i*size),Base64.NO_WRAP));
     byte[] body=p.toString().getBytes(StandardCharsets.UTF_8);JSONObject response=retryPart(body,sender);
     if("submitted".equals(response.optString("status")))return response;
     if(!"receiving".equals(response.optString("status")))throw new HttpFailure(400,"پاسخ ارسال نامعتبر است");
    }
    throw new IOException("تأیید نهایی دریافت نشد؛ وضعیت سفارش را بررسی کنید");
   }catch(IOException e){if(!retryable(e))throw e;last=e;}
  }
  // The same order UUID and token are retained on subsequent retries.
  if(last instanceof UnknownHostException)throw new IOException("ارتباط با دامنه و مسیر جایگزین پنل برقرار نشد؛ اینترنت را بررسی کنید. سفارش تکراری ثبت نمی‌شود.");
  if(last instanceof HttpFailure&&((HttpFailure)last).status==408)throw new IOException("سرور دریافت رسید را کامل نکرد (HTTP 408). اینترنت را عوض کنید یا دوباره تلاش کنید. سفارش تکراری ثبت نمی‌شود.");
  throw new IOException("ارسال رسید کامل نشد. اینترنت را بررسی کنید و دوباره تلاش کنید؛ شناسه سفارش حفظ شده است.",last);
 }
}
