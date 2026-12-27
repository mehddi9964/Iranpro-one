package ir.pro.iranpro;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.json.*;

final class SalesApi {
 static final String BASE="https://bot1.iranpro1.site/api/v1";
 static final int MAX_RECEIPT=8*1024*1024;
 static HttpURLConnection connection(String path,String verb)throws IOException{
  HttpURLConnection c=(HttpURLConnection)new URL(BASE+path).openConnection();
  c.setConnectTimeout(12000);c.setReadTimeout(25000);c.setInstanceFollowRedirects(false);
  c.setRequestMethod(verb);c.setRequestProperty("Accept","application/json");return c;
 }
 static byte[] read(InputStream raw,int limit)throws IOException{
  try(InputStream in=raw;ByteArrayOutputStream out=new ByteArrayOutputStream()){
   byte[] buf=new byte[16384];int n;while((n=in.read(buf))!=-1){if(out.size()+n>limit)throw new IOException("Too large");out.write(buf,0,n);}return out.toByteArray();
  }
 }
 static JSONObject result(HttpURLConnection c)throws Exception{
  int status=c.getResponseCode();if(status<200||status>=300)throw new IOException("HTTP "+status);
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
 static void write(OutputStream out,String value)throws IOException{out.write(value.getBytes(StandardCharsets.UTF_8));}
 static void field(OutputStream out,String boundary,String name,String value)throws IOException{
  write(out,"--"+boundary+"\r\nContent-Disposition: form-data; name=\""+name+"\"\r\n\r\n"+value+"\r\n");
 }
 static JSONObject submit(String id,String token,JSONObject plan,String customer,byte[] receipt,String mime)throws Exception{
  if(receipt.length==0||receipt.length>MAX_RECEIPT||!(mime.equals("image/jpeg")||mime.equals("image/png")||mime.equals("application/pdf")))throw new IOException("Invalid receipt");
  String boundary="IranPro"+UUID.randomUUID().toString().replace("-","");
  HttpURLConnection c=connection("/orders","POST");c.setDoOutput(true);c.setRequestProperty("Content-Type","multipart/form-data; boundary="+boundary);
  try{
   ByteArrayOutputStream data=new ByteArrayOutputStream();
   field(data,boundary,"id",id);field(data,boundary,"token",token);field(data,boundary,"plan_id",String.valueOf(plan.getInt("id")));field(data,boundary,"price",String.valueOf(plan.getLong("price")));field(data,boundary,"customer",customer);
   write(data,"--"+boundary+"\r\nContent-Disposition: form-data; name=\"receipt\"; filename=\"receipt\"\r\nContent-Type: "+mime+"\r\n\r\n");
   data.write(receipt);write(data,"\r\n--"+boundary+"--\r\n");c.setFixedLengthStreamingMode(data.size());
   try(OutputStream out=c.getOutputStream()){data.writeTo(out);}return result(c);
  }finally{c.disconnect();}
 }
}
