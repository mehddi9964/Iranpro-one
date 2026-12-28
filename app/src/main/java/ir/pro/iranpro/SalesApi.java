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

final class SalesApi {
 static final String BASE="https://bot1.iranpro1.site/api/v1";
 static final int MAX_RECEIPT=8*1024*1024;
 static HttpURLConnection connection(String path,String verb)throws IOException{
  HttpURLConnection c=(HttpURLConnection)new URL(BASE+path).openConnection();
  c.setConnectTimeout(12000);c.setReadTimeout(120000);c.setInstanceFollowRedirects(false);
  c.setRequestMethod(verb);c.setRequestProperty("Accept","application/json");return c;
 }
 static byte[] read(InputStream raw,int limit)throws IOException{
  try(InputStream in=raw;ByteArrayOutputStream out=new ByteArrayOutputStream()){
   byte[] buf=new byte[16384];int n;while((n=in.read(buf))!=-1){if(out.size()+n>limit)throw new IOException("Too large");out.write(buf,0,n);}return out.toByteArray();
  }
 }
 static final class HttpFailure extends IOException {
  final int status;HttpFailure(int status,String message){super(message);this.status=status;}
 }
 static JSONObject result(HttpURLConnection c)throws Exception{
  int status=c.getResponseCode();if(status<200||status>=300){
   if(status==408)throw new HttpFailure(status,"HTTP 408 — مهلت ارسال تمام شد؛ اتصال اینترنت را بررسی کنید.");
   if(status==400)throw new HttpFailure(status,"HTTP 400 — فایل یا اطلاعات پلن نامعتبر است؛ پلن را تازه‌سازی کنید.");
   if(status==413)throw new HttpFailure(status,"HTTP 413 — حجم درخواست زیاد است.");
   if(status==404)throw new HttpFailure(status,"HTTP 404 — پنل را به نسخه ۳.۲.۴ به‌روزرسانی کنید.");
   throw new HttpFailure(status,"HTTP "+status);
  }
  return new JSONObject(new String(read(c.getInputStream(),1024*1024),StandardCharsets.UTF_8));
 }
 static JSONArray plans()throws Exception{
  HttpURLConnection c=connection("/plans","GET");try{return result(c).getJSONArray("plans");}finally{c.disconnect();}
 }
 static JSONObject status(String id,String token)throws Exception{
  UUID.fromString(id);UUID.fromString(token);
  HttpURLConnection c=connection("/orders/"+id,"GET");c.setRequestProperty("Authorization","Bearer "+token);c.setReadTimeout(15000);
  try{return result(c);}finally{c.disconnect();}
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
  HttpURLConnection c=connection("/orders/upload","POST");
  try{
   c.setReadTimeout(35000);c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json; charset=utf-8");
   c.setFixedLengthStreamingMode(body.length);
   try(OutputStream out=c.getOutputStream()){out.write(body);out.flush();}
   return result(c);
  }finally{c.disconnect();}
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
  if(last instanceof UnknownHostException)throw new IOException("نام دامنه پنل در این شبکه پیدا نشد؛ DNS یا اینترنت را بررسی کنید. سفارش تکراری ثبت نمی‌شود.");
  if(last instanceof HttpFailure&&((HttpFailure)last).status==408)throw new IOException("سرور دریافت رسید را کامل نکرد (HTTP 408). اینترنت را عوض کنید یا دوباره تلاش کنید. سفارش تکراری ثبت نمی‌شود.");
  throw new IOException("ارسال رسید کامل نشد. اینترنت را بررسی کنید و دوباره تلاش کنید؛ شناسه سفارش حفظ شده است.",last);
 }
}
