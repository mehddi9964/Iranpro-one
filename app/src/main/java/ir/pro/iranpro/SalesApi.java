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
 static JSONObject result(HttpURLConnection c)throws Exception{
  int status=c.getResponseCode();if(status<200||status>=300){
   if(status==408)throw new IOException("HTTP 408 — مهلت ارسال تمام شد؛ اتصال اینترنت را بررسی کنید.");
   if(status==400)throw new IOException("HTTP 400 — فایل یا اطلاعات پلن نامعتبر است؛ پلن را تازه‌سازی کنید.");
   if(status==413)throw new IOException("HTTP 413 — حجم درخواست زیاد است.");
   if(status==404)throw new IOException("HTTP 404 — پنل را به نسخه ۳.۲.۱ به‌روزرسانی کنید.");
   throw new IOException("HTTP "+status);
  }
  return new JSONObject(new String(read(c.getInputStream(),1024*1024),StandardCharsets.UTF_8));
 }
 static JSONArray plans()throws Exception{
  HttpURLConnection c=connection("/plans","GET");try{return result(c).getJSONArray("plans");}finally{c.disconnect();}
 }
 static JSONObject status(String id,String token)throws Exception{
  UUID.fromString(id);UUID.fromString(token);
  HttpURLConnection c=connection("/orders/"+id,"GET");c.setRequestProperty("Authorization","Bearer "+token);
  try{return result(c);}finally{c.disconnect();}
 }
 static final int CHUNK=64*1024;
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
 static JSONObject submit(String id,String token,JSONObject plan,String customer,byte[] receipt,String mime)throws Exception{
  if(receipt.length==0||receipt.length>MAX_RECEIPT)throw new IOException("رسید خالی یا بیش از ۸ مگابایت است");
  if(receipt.length>=5&&receipt[0]==37&&receipt[1]==80&&receipt[2]==68&&receipt[3]==70&&receipt[4]==45){mime="application/pdf";}else{receipt=optimize(receipt);mime="image/jpeg";}
  String hash=digest(receipt);int count=(receipt.length+CHUNK-1)/CHUNK;
  for(int i=0;i<count;i++){
   JSONObject p=new JSONObject();p.put("id",id);p.put("token",token);p.put("plan_id",plan.getInt("id"));p.put("price",plan.getLong("price"));p.put("customer",customer);p.put("mime",mime);p.put("index",i);p.put("count",count);p.put("sha256",hash);
   p.put("data",Base64.encodeToString(receipt,i*CHUNK,Math.min(CHUNK,receipt.length-i*CHUNK),Base64.NO_WRAP));
   byte[] body=p.toString().getBytes(StandardCharsets.UTF_8);JSONObject response=null;
   for(int attempt=0;attempt<2;attempt++){
    HttpURLConnection c=connection("/orders/upload","POST");c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json; charset=utf-8");c.setRequestProperty("Connection","close");
    try{try(OutputStream out=c.getOutputStream()){out.write(body);out.flush();}response=result(c);break;}
    catch(java.net.SocketTimeoutException e){if(attempt==1)throw new IOException("اتصال در هنگام ارسال بخش "+(i+1)+" قطع شد",e);}
    finally{c.disconnect();}
   }
   if(response!=null&&"submitted".equals(response.optString("status")))return response;
   if(response==null||!"receiving".equals(response.optString("status")))throw new IOException("پاسخ ارسال نامعتبر است");
  }
  throw new IOException("تأیید نهایی دریافت نشد؛ وضعیت سفارش را بررسی کنید");
 }
}
