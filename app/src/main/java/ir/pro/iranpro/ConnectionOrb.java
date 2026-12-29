package ir.pro.iranpro;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.view.View;
import java.util.ArrayList;

/** Animated globe. The great-circle arc is geographic, not a measured network hop trace. */
final class ConnectionOrb extends View {
 static final int BLUE=0xff287dff,CYAN=0xffa0e9c3,DEEP=0xff051228,GREY=0xff55759d;
 private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
 private final Paint flagPaint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.SUBPIXEL_TEXT_FLAG);
 private final DestinationBadge destinationBadge=new DestinationBadge();
 private final Path flagClip=new Path();
 private final Rect flagBounds=new Rect();
 private final RectF rect=new RectF();
 private final Path shield=new Path(),symbol=new Path(),route=new Path();
 private final PathMeasure measure=new PathMeasure();
 private final float[] pos=new float[2];
 // Coarse original, deliberately stylized continent outlines; sampled once, never fetched.
 private static final double[][][] LAND={
  {{-168,68},{-140,72},{-126,55},{-123,40},{-115,26},{-98,19},{-83,24},{-79,42},{-60,48},{-54,59},{-82,72},{-110,78}},
  {{-82,12},{-72,11},{-61,6},{-49,1},{-35,-9},{-42,-23},{-55,-38},{-67,-55},{-75,-41},{-71,-20},{-81,-4}},
  {{-52,82},{-20,79},{-18,65},{-45,59},{-61,67}},
  {{-10,36},{-9,43},{-5,48},{-2,49},{3,51},{8,54},{8,58},{15,57},{20,60},{16,66},{25,72},{35,69},{43,60},{40,48},{29,42},{23,36},{17,40},{12,44},{9,43},{3,43},{-1,39}},{{-10,50},{-7,59},{-3,58},{1,52}},{{-25,63},{-13,66},{-15,63}},
  {{-18,34},{8,38},{32,31},{43,12},{49,-9},{34,-27},{19,-35},{7,-29},{-2,-7},{-15,9}},
  {{26,41},{45,66},{77,76},{116,75},{158,67},{178,58},{163,48},{142,44},{126,33},{121,21},{106,10},{99,15},{90,22},{78,9},{65,23},{55,25},{47,40}},
  {{113,-13},{132,-11},{145,-19},{154,-28},{143,-40},{123,-35},{113,-23}},
  {{96,6},{113,2},{126,-8},{141,-7},{148,-2},{132,8},{120,10}},
  {{-180,-70},{180,-70},{180,-88},{-180,-88}}
 };
 private static final float[][] DOTS=points();
 private static boolean inside(double x,double y,double[][] poly){boolean in=false;for(int i=0,j=poly.length-1;i<poly.length;j=i++){double[] a=poly[i],b=poly[j];if((a[1]>y)!=(b[1]>y)&&x<(b[0]-a[0])*(y-a[1])/(b[1]-a[1])+a[0])in=!in;}return in;}
 private static float[][] points(){ArrayList<float[]> list=new ArrayList<>();for(int lat=-84;lat<=84;lat+=2)for(int lon=-180;lon<180;lon+=2){
  boolean land=false;for(double[][] polygon:LAND)if(inside(lon,lat,polygon)){land=true;break;}
  if(!land)continue;double a=Math.toRadians(lat),b=Math.toRadians(lon);list.add(new float[]{(float)(Math.cos(a)*Math.sin(b)),(float)Math.sin(a),(float)(Math.cos(a)*Math.cos(b))});
 }return list.toArray(new float[0][]);}
 private String state="idle";private boolean atlas=true;private long changed=SystemClock.uptimeMillis();private float press=1f;private ValueAnimator tapAnimator;
 ConnectionOrb(Context c){super(c);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);}
 void atlas(boolean value){atlas=value;invalidate();}
 static int color(String s){return "connected".equals(s)?CYAN:"error".equals(s)?0xffff6d87:"idle".equals(s)?GREY:BLUE;}
 static boolean verified(String s){return "connected".equals(s);}
 void state(String value){if(!state.equals(value)){state=value;changed=SystemClock.uptimeMillis();syncDestination();invalidate();}}
 void tap(){if(!ValueAnimator.areAnimatorsEnabled())return;if(tapAnimator!=null)tapAnimator.cancel();tapAnimator=ValueAnimator.ofFloat(.93f,1.035f,1f);tapAnimator.setDuration(300);tapAnimator.addUpdateListener(v->{press=(float)v.getAnimatedValue();invalidate();});tapAnimator.start();}
 @Override protected void onDetachedFromWindow(){if(tapAnimator!=null)tapAnimator.cancel();super.onDetachedFromWindow();}
 private void stroke(int color,float width){p.setShader(null);p.setColor(color);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(width);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);}
 private void fill(int color){p.setShader(null);p.setColor(color);p.setStyle(Paint.Style.FILL);}
 private static int alpha(int c,int a){return (c&0xffffff)|(Math.max(0,Math.min(255,a))<<24);}
 private void ring(Canvas c,float x,float y,float r,int color,float width){stroke(color,width);c.drawCircle(x,y,r,p);}
 @Override protected void onWindowVisibilityChanged(int visibility){super.onWindowVisibilityChanged(visibility);if(visibility==VISIBLE)invalidate();}
 private ExitLocation location;
 private boolean wall;private float wallX,wallY,wallRadius;private Bitmap texture,previousTexture;private long lightCheck=-30000,blendStart;private int lightStep;private String textureKey="",requestedKey="",textureCamera="";private final RectF textureRect=new RectF();
 private static final float[][] STARS=stars();
 private static float[][] stars(){java.util.Random r=new java.util.Random(9147);float[][] a=new float[140][3];for(float[] v:a){v[0]=r.nextFloat();v[1]=r.nextFloat();v[2]=r.nextFloat();}return a;}
 void wallpaper(float x,float y,float radius){wall=true;wallX=x;wallY=y;wallRadius=radius;invalidate();}
 String currentState(){return state;}
 boolean hasRoute(){return location!=null;}
 private void prepareTexture(float[] center,float[] right,float[] north,String key,String camera,float sun){
  if(key.equals(requestedKey))return;requestedKey=key;
  final Context context=getContext().getApplicationContext();
  EarthTexture.WORK.execute(()->{try{Bitmap b=EarthTexture.project(context,center,right,north,sun);post(()->{if(!key.equals(requestedKey)){b.recycle();return;}Bitmap old=texture;if(previousTexture!=null){previousTexture.recycle();previousTexture=null;}if(old!=null&&camera.equals(textureCamera)&&ValueAnimator.areAnimatorsEnabled()){previousTexture=old;blendStart=SystemClock.uptimeMillis();}else if(old!=null)old.recycle();texture=b;textureKey=key;textureCamera=camera;invalidate();});}catch(Exception ignored){}});
 }
 private static final float[] IRAN=vector(32.4,53.7);
 void location(ExitLocation value){if(location!=value){location=value;syncDestination();invalidate();}}
 private void syncDestination(){destinationBadge.target(verified(state)?location:null,SystemClock.uptimeMillis());}
 static float[] vector(double lat,double lon){double a=Math.toRadians(lat),b=Math.toRadians(lon);return new float[]{(float)(Math.cos(a)*Math.sin(b)),(float)Math.sin(a),(float)(Math.cos(a)*Math.cos(b))};}
 static float dot(float[] a,float[] b){return a[0]*b[0]+a[1]*b[1]+a[2]*b[2];}
 static float[] norm(float[] a){float n=(float)Math.sqrt(dot(a,a));if(n<.00001f)return new float[]{0,0,1};return new float[]{a[0]/n,a[1]/n,a[2]/n};}
 static float[] cross(float[] a,float[] b){return new float[]{a[1]*b[2]-a[2]*b[1],a[2]*b[0]-a[0]*b[2],a[0]*b[1]-a[1]*b[0]};}
 static float[] greatCircle(float[] a,float[] b,double t){
  double angle=Math.acos(Math.max(-1,Math.min(1,dot(a,b)))),sin=Math.sin(angle);
  if(angle<.00001)return a;
  if(Math.abs(sin)<.00001){float[] tangent=norm(cross(a,Math.abs(a[1])<.9f?new float[]{0,1,0}:new float[]{1,0,0}));return norm(new float[]{(float)(Math.cos(Math.PI*t)*a[0]+Math.sin(Math.PI*t)*tangent[0]),(float)(Math.cos(Math.PI*t)*a[1]+Math.sin(Math.PI*t)*tangent[1]),(float)(Math.cos(Math.PI*t)*a[2]+Math.sin(Math.PI*t)*tangent[2])});}
  double x=Math.sin((1-t)*angle)/sin,y=Math.sin(t*angle)/sin;return norm(new float[]{(float)(x*a[0]+y*b[0]),(float)(x*a[1]+y*b[1]),(float)(x*a[2]+y*b[2])});
 }
 private static final float[][][] GRID=grid();
 private static float[][][] grid(){ArrayList<float[][]> rows=new ArrayList<>();for(int lon=-180;lon<180;lon+=30){ArrayList<float[]> row=new ArrayList<>();for(int lat=-90;lat<=90;lat+=4)row.add(vector(lat,lon));rows.add(row.toArray(new float[0][]));}for(int lat=-60;lat<=60;lat+=30){ArrayList<float[]> row=new ArrayList<>();for(int lon=-180;lon<=180;lon+=4)row.add(vector(lat,lon));rows.add(row.toArray(new float[0][]));}return rows.toArray(new float[0][][]);}
 private void marker(Canvas c,float x,float y,int tint,float pulse){
  fill(alpha(tint,32));c.drawCircle(x,y,10+pulse*5,p);ring(c,x,y,8,alpha(tint,120),1.2f);fill(tint);c.drawCircle(x,y,4.2f,p);fill(0xffeffaff);c.drawCircle(x,y,2,p);
 }
 private void drawDestination(Canvas c,float x,float y,float globeR,float globeY,ExitLocation exit,float opacity){
  if(opacity<=0||exit==null)return;
  String glyph=DestinationBadge.flag(exit.country);if(glyph.isEmpty())return;
  float density=getResources().getDisplayMetrics().density,rr=Math.max(9*density,Math.min(15*density,globeR*.086f));
  float bx=Math.max(rr+3*density,Math.min(getWidth()-rr-3*density,x));
  float above=y-rr-9*density,by=above-rr<globeY-globeR+2*density?y+rr+9*density:above;
  int opacityByte=(int)(255*opacity);
  // Draw in an isolated layer so the colored flag, stem, and glow fade together.
  int layer=opacityByte==255?c.save():c.saveLayerAlpha(Math.min(x,bx)-rr-8*density,Math.min(y,by)-rr-8*density,Math.max(x,bx)+rr+8*density,Math.max(y,by)+rr+8*density,opacityByte);
  stroke(0xffa0e9c3,Math.max(1.4f,1.3f*density));c.drawLine(x,y,bx,by,p);
  fill(0x309fe9c3);c.drawCircle(bx,by,rr+4*density,p);
  fill(0xff081d2b);c.drawCircle(bx,by,rr,p);
  c.save();flagClip.reset();flagClip.addCircle(bx,by,rr-.8f*density,Path.Direction.CW);c.clipPath(flagClip);
  // Full-color country glyph from Android's system emoji font: entirely offline.
  flagPaint.setTypeface(Typeface.DEFAULT);flagPaint.setTextAlign(Paint.Align.CENTER);flagPaint.setColor(Color.WHITE);
  flagPaint.setTextSize(rr*2.3f);
  if(flagPaint.hasGlyph(glyph)){
   flagPaint.getTextBounds(glyph,0,glyph.length(),flagBounds);
   float baseline=by-(flagBounds.top+flagBounds.bottom)*.5f;
   c.drawText(glyph,bx,baseline,flagPaint);
  }else {
   // Older fonts may not include a particular flag; never substitute a wrong flag.
   flagPaint.setTextSize(rr*.88f);flagPaint.setTypeface(Typeface.DEFAULT_BOLD);Paint.FontMetrics fm=flagPaint.getFontMetrics();
   c.drawText(exit.country,bx,by-(fm.ascent+fm.descent)*.5f,flagPaint);
  }
  c.restore();ring(c,bx,by,rr,0xffa0e9c3,Math.max(1.2f,1.35f*density));c.restoreToCount(layer);
 }
 @Override protected void onDraw(Canvas c){
  super.onDraw(c);if(getWidth()<1||getHeight()<1)return;
  boolean animate=ValueAnimator.areAnimatorsEnabled(),up=verified(state),waiting="starting".equals(state)||"tunnel".equals(state)||"stopping".equals(state);
  long now=SystemClock.uptimeMillis();float t=animate?(now%3500)/3500f:.3f,breath=animate?(float)Math.sin(now/1700d):0;
  int edge=up?0xff83e8bc:waiting?0xff61dfff:state.equals("error")?0xffff7494:0xff468fff;
  float cx=wall?wallX:getWidth()/2f,cy=wall?wallY:getHeight()/2f,r=(wall?wallRadius:Math.min(getWidth(),getHeight())*.43f)*press;
  if(r<=0)return;
  if(wall){fill(0xff020815);c.drawRect(0,0,getWidth(),getHeight(),p);for(float[] star:STARS){fill(alpha(0xff88caff,(int)(25+star[2]*110)));c.drawCircle(star[0]*getWidth(),star[1]*getHeight(),Math.max(.5f,star[2]*1.3f),p);}}
  c.save();
  fill(0xff000000);p.setShader(new RadialGradient(cx,cy,r*1.24f,new int[]{0x001d6aff,0x001d6aff,alpha(edge,58),0x001d6aff},new float[]{0,.73f,.84f,1},Shader.TileMode.CLAMP));c.drawCircle(cx,cy,r*1.24f,p);
  fill(DEEP);p.setShader(new RadialGradient(cx-r*.35f,cy-r*.4f,r*1.65f,new int[]{0xff153e68,0xff0a2347,0xff020b1a},null,Shader.TileMode.CLAMP));c.drawCircle(cx,cy,r,p);
  float[] end=location==null?null:vector(location.lat,location.lon);
  ExitLocation badge=destinationBadge.position(now,animate);
  ExitLocation camera=location!=null?location:badge;float[] cameraEnd=camera==null?null:vector(camera.lat,camera.lon);
  float[] center=cameraEnd==null?vector(28,38):greatCircle(IRAN,cameraEnd,.5);
  float[] right=norm(new float[]{center[2],0,-center[0]}),north=norm(cross(center,right));
  String key=camera==null?"idle":String.format(java.util.Locale.US,"%.3f,%.3f",camera.lat,camera.lon);
  if(now-lightCheck>=30000){lightStep=TehranLighting.step(System.currentTimeMillis());lightCheck=now;}
  prepareTexture(center,right,north,key+":"+lightStep,key,lightStep/16f);
  c.save();c.rotate(animate?breath*.8f:0,cx,cy);
  if(texture!=null&&key.equals(textureCamera)){textureRect.set(cx-r,cy-r,cx+r,cy+r);fill(Color.WHITE);p.setFilterBitmap(true);if(previousTexture!=null){float f=animate?Math.min(1,(now-blendStart)/600f):1;if(f<1){c.drawBitmap(previousTexture,null,textureRect,p);p.setAlpha((int)(255*f));}else{previousTexture.recycle();previousTexture=null;}}c.drawBitmap(texture,null,textureRect,p);p.setAlpha(255);}
  else for(float[] d:DOTS){float depth=dot(d,center);if(depth<=.015f)continue;fill(alpha(up?0xff4bceaa:0xff4dafff,(int)(65+155*depth)));c.drawCircle(cx+dot(d,right)*r,cy-dot(d,north)*r,Math.max(.7f,r*(.003f+.004f*depth)),p);}
  // Precomputed geodesic graticules; no trigonometry/allocation per grid point per frame.
  stroke(alpha(edge,35),Math.max(.6f,r*.003f));
  for(float[][] line:GRID){route.reset();boolean start=false;for(float[] q:line){if(dot(q,center)<=0){start=false;continue;}float x=cx+dot(q,right)*r,y=cy-dot(q,north)*r;if(!start)route.moveTo(x,y);else route.lineTo(x,y);start=true;}c.drawPath(route,p);}
  ring(c,cx,cy,r,alpha(up?0xff4398ff:edge,185),Math.max(1.3f,r*.013f));ring(c,cx,cy,r*1.07f,alpha(edge,waiting?130:55+(int)(25*breath)),Math.max(1f,r*.006f));
  if(end!=null){
   route.reset();for(int i=0;i<=64;i++){float[] q=greatCircle(IRAN,end,i/64d);float x=cx+dot(q,right)*r,y=cy-dot(q,north)*r;if(i==0)route.moveTo(x,y);else route.lineTo(x,y);}
   stroke(alpha(edge,55),r*.065f);c.drawPath(route,p);stroke(alpha(edge,140),r*.032f);c.drawPath(route,p);stroke(edge,r*.014f);c.drawPath(route,p);
   measure.setPath(route,false);if(measure.getLength()>0&&(up||waiting))for(int i=0;i<3;i++){measure.getPosTan(measure.getLength()*((t+i/3f)%1),pos,null);fill(0xffe6fff6);c.drawCircle(pos[0],pos[1],Math.max(2.4f,r*.017f),p);}
   marker(c,cx+dot(end,right)*r,cy-dot(end,north)*r,edge,t);
  }
  marker(c,cx+dot(IRAN,right)*r,cy-dot(IRAN,north)*r,edge,t);
  if(waiting){rect.set(cx-r*1.1f,cy-r*1.1f,cx+r*1.1f,cy+r*1.1f);stroke(edge,Math.max(2f,r*.014f));c.drawArc(rect,t*360,74,false,p);}
  else if(up&&animate&&now-changed<1300){float f=(now-changed)/1300f;ring(c,cx,cy,r*(1.04f+.13f*f),alpha(edge,(int)(155*(1-f))),2.5f);}
  if(badge!=null){float[] point=vector(badge.lat,badge.lon);drawDestination(c,cx+dot(point,right)*r,cy-dot(point,north)*r,r,cy,badge,destinationBadge.opacity(now,animate));}
  c.restore();c.restore();
  if(isShown()&&getWindowVisibility()==VISIBLE)postInvalidateDelayed(animate?(waiting?33:up?40:90):30000);
 }
}
