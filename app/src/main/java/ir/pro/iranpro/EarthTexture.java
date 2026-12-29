package ir.pro.iranpro;
import android.content.Context;
import android.graphics.*;
import java.util.concurrent.*;
import java.io.*;

/** Orthographic projection of NASA Blue Marble + Black Marble (static imagery).
 * Uses the same camera basis as ConnectionOrb's geodesic route. */
final class EarthTexture {
 static final ExecutorService WORK=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"iranpro-earth");t.setDaemon(true);return t;});
 private static int[] day,night; private static int w,h,nw,nh;
 private static void load(Context c)throws IOException{
  if(day!=null&&night!=null)return;
  BitmapFactory.Options opts=new BitmapFactory.Options();opts.inSampleSize=2;opts.inPreferredConfig=Bitmap.Config.ARGB_8888;
  Bitmap a,b;try(InputStream in=c.getAssets().open("earth-day.jpg")){a=BitmapFactory.decodeStream(in,null,opts);}
  try(InputStream in=c.getAssets().open("earth-night.jpg")){b=BitmapFactory.decodeStream(in,null,opts);}
  if(a==null||b==null)throw new IOException("Earth imagery");
  w=a.getWidth();h=a.getHeight();nw=b.getWidth();nh=b.getHeight();day=new int[w*h];night=new int[nw*nh];a.getPixels(day,0,w,0,0,w,h);b.getPixels(night,0,nw,0,0,nw,nh);a.recycle();b.recycle();
 }
 private static int sample(int[] tex,int width,int height,double u,double v){
  int x=Math.max(0,Math.min(width-1,(int)(u*width))),y=Math.max(0,Math.min(height-1,(int)(v*height)));return tex[y*width+x];
 }
 private static int clamp(double n){return Math.max(0,Math.min(255,(int)n));}
 static Bitmap project(Context c,float[] center,float[] right,float[] north,float sunlight)throws IOException{
  load(c);final int size=640;
  if(RustEngine.AVAILABLE)try{int[] pixels=RustEngine.projectNative(day,w,h,night,nw,nh,new float[]{center[0],center[1],center[2],right[0],right[1],right[2],north[0],north[1],north[2]},sunlight);if(pixels!=null&&pixels.length==size*size)return Bitmap.createBitmap(pixels,size,size,Bitmap.Config.ARGB_8888);}catch(LinkageError|RuntimeException ignored){}
  int[] out=new int[size*size];
  for(int yy=0;yy<size;yy++)for(int xx=0;xx<size;xx++){
   double x=(xx+.5)*2/size-1,y=1-(yy+.5)*2/size,rr=x*x+y*y;if(rr>1)continue;
   double z=Math.sqrt(1-rr),vx=x*right[0]+y*north[0]+z*center[0],vy=x*right[1]+y*north[1]+z*center[1],vz=x*right[2]+y*north[2]+z*center[2];
   double u=.5+Math.atan2(vx,vz)/(2*Math.PI),v=.5-Math.asin(Math.max(-1,Math.min(1,vy)))/Math.PI;
   int d=sample(day,w,h,u,v),n=sample(night,nw,nh,u,v);
   double red=Color.red(d),green=Color.green(d),blue=Color.blue(d),light=Math.max(Color.red(n),Math.max(Color.green(n),Color.blue(n)))/255.0;
   double intensity=.27+.73*Math.pow(Math.max(0,z),.4),luma=(red*.28+green*.48+blue*.24);
   double glow=Math.pow(light,1.3)*195, rim=Math.pow(1-z,3)*35;
   int cr=clamp((luma*.44+red*.12+glow*.92+rim*.16)*intensity),cg=clamp((luma*.75+green*.18+glow*.72+rim*.7)*intensity),cb=clamp((luma*.98+blue*.40+glow*.38+rim+17)*intensity);
   double dayR=(red*.88+luma*.12+rim*.16)*intensity,dayG=(green*.90+luma*.10+rim*.6)*intensity,dayB=(blue*.96+rim+12)*intensity;
   out[yy*size+xx]=Color.argb(255,clamp(cr*(1-sunlight)+dayR*sunlight),clamp(cg*(1-sunlight)+dayG*sunlight),clamp(cb*(1-sunlight)+dayB*sunlight));
  }
  return Bitmap.createBitmap(out,size,size,Bitmap.Config.ARGB_8888);
 }
}
