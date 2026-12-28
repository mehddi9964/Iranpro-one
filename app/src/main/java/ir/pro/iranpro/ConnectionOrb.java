package ir.pro.iranpro;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.view.View;
import java.util.ArrayList;

/** Network Atlas: symbolic dotted globe, animated link, and verified-state shield.
 * The illustrated route is decorative, not a geolocation or traffic measurement. */
final class ConnectionOrb extends View {
 static final int BLUE=0xff287dff,CYAN=0xffa0e9c3,DEEP=0xff051228,GREY=0xff55759d;
 private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
 private final RectF rect=new RectF();
 private final Path shield=new Path(),symbol=new Path(),route=new Path();
 private final PathMeasure measure=new PathMeasure();
 private final float[] pos=new float[2];
 // Coarse original, deliberately stylized continent outlines; sampled once, never fetched.
 private static final double[][][] LAND={
  {{-168,68},{-140,72},{-126,55},{-123,40},{-115,26},{-98,19},{-83,24},{-79,42},{-60,48},{-54,59},{-82,72},{-110,78}},
  {{-82,12},{-72,11},{-61,6},{-49,1},{-35,-9},{-42,-23},{-55,-38},{-67,-55},{-75,-41},{-71,-20},{-81,-4}},
  {{-52,82},{-20,79},{-18,65},{-45,59},{-61,67}},
  {{-12,36},{-9,44},{-1,50},{-12,58},{5,72},{35,70},{43,57},{28,39},{14,37},{5,43}},
  {{-18,34},{8,38},{32,31},{43,12},{49,-9},{34,-27},{19,-35},{7,-29},{-2,-7},{-15,9}},
  {{26,41},{45,66},{77,76},{116,75},{158,67},{178,58},{163,48},{142,44},{126,33},{121,21},{106,10},{99,15},{90,22},{78,9},{65,23},{55,25},{47,40}},
  {{113,-13},{132,-11},{145,-19},{154,-28},{143,-40},{123,-35},{113,-23}},
  {{96,6},{113,2},{126,-8},{141,-7},{148,-2},{132,8},{120,10}},
  {{-180,-70},{180,-70},{180,-88},{-180,-88}}
 };
 private static final float[][] DOTS=points();
 private static boolean inside(double x,double y,double[][] poly){boolean in=false;for(int i=0,j=poly.length-1;i<poly.length;j=i++){double[] a=poly[i],b=poly[j];if((a[1]>y)!=(b[1]>y)&&x<(b[0]-a[0])*(y-a[1])/(b[1]-a[1])+a[0])in=!in;}return in;}
 private static float[][] points(){ArrayList<float[]> list=new ArrayList<>();for(int lat=-84;lat<=84;lat+=4)for(int lon=-180;lon<180;lon+=4){
  boolean land=false;for(double[][] polygon:LAND)if(inside(lon,lat,polygon)){land=true;break;}
  if(!land)continue;double a=Math.toRadians(lat),b=Math.toRadians(lon);list.add(new float[]{(float)(Math.cos(a)*Math.sin(b)),(float)Math.sin(a),(float)(Math.cos(a)*Math.cos(b))});
 }return list.toArray(new float[0][]);}
 private String state="idle";private long changed=SystemClock.uptimeMillis();private float press=1f;private ValueAnimator tapAnimator;
 ConnectionOrb(Context c){super(c);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);}
 static int color(String s){return "connected".equals(s)?CYAN:"error".equals(s)?0xffff6d87:"idle".equals(s)?GREY:BLUE;}
 static boolean verified(String s){return "connected".equals(s);}
 void state(String value){if(!state.equals(value)){state=value;changed=SystemClock.uptimeMillis();invalidate();}}
 void tap(){if(!ValueAnimator.areAnimatorsEnabled())return;if(tapAnimator!=null)tapAnimator.cancel();tapAnimator=ValueAnimator.ofFloat(.93f,1.035f,1f);tapAnimator.setDuration(300);tapAnimator.addUpdateListener(v->{press=(float)v.getAnimatedValue();invalidate();});tapAnimator.start();}
 @Override protected void onDetachedFromWindow(){if(tapAnimator!=null)tapAnimator.cancel();super.onDetachedFromWindow();}
 private void stroke(int color,float width){p.setShader(null);p.setColor(color);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(width);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);}
 private void fill(int color){p.setShader(null);p.setColor(color);p.setStyle(Paint.Style.FILL);}
 private static int alpha(int c,int a){return (c&0xffffff)|(Math.max(0,Math.min(255,a))<<24);}
 private void ring(Canvas c,float x,float y,float r,int color,float width){stroke(color,width);c.drawCircle(x,y,r,p);}
 @Override protected void onWindowVisibilityChanged(int visibility){super.onWindowVisibilityChanged(visibility);if(visibility==VISIBLE)invalidate();}
 @Override protected void onDraw(Canvas c){
  super.onDraw(c);float size=Math.min(getWidth()/2f,getHeight()*.49f);if(size<1)return;
  boolean animate=ValueAnimator.areAnimatorsEnabled(),up=verified(state),waiting="starting".equals(state)||"tunnel".equals(state)||"stopping".equals(state),welcome="welcome".equals(state);
  long now=SystemClock.uptimeMillis();float t=animate?((now%36000)/36000f):.14f;int accent=color(state);
  c.save();c.translate(getWidth()/2f,getHeight()*.46f);c.scale(size/145f,size/145f);
  // Edge-lit sphere, subtle electric blue even when disconnected.
  fill(0xff06132a);p.setShader(new RadialGradient(0,-21,128,new int[]{0xff082451,0xff06162f,0xff020913},new float[]{0,.73f,1},Shader.TileMode.CLAMP));c.drawCircle(0,-10,124,p);
  fill(0xff000000);p.setShader(new RadialGradient(0,-10,145,new int[]{0x001d4fff,0x001d4fff,0x442178ff,0x001d4fff},new float[]{0,.76f,.86f,1},Shader.TileMode.CLAMP));c.drawCircle(0,-10,145,p);
  ring(c,0,-10,124,0x99428aff,1.25f);ring(c,0,-10,128,0x253a8fff,1);
  // Rotating orthographic projection; only the visible side of the globe is painted.
  double angle=2*Math.PI*t;float cs=(float)Math.cos(angle),sn=(float)Math.sin(angle);
  for(float[] d:DOTS){float x=d[0]*cs+d[2]*sn,z=d[2]*cs-d[0]*sn;float y=d[1]*.96f-z*.28f;float depth=z*.96f+d[1]*.28f;if(depth<=.035f)continue;
   fill(alpha(0xff3f9cff,(int)(40+150*depth)));c.drawCircle(x*122,-10-y*122,.58f+.73f*depth,p);
  }
  // Schematic connection arc and restrained packet pulses; never represents actual geography.
  route.reset();route.moveTo(-90,-40);route.cubicTo(-52,-120,53,-105,92,-21);measure.setPath(route,false);
  stroke(alpha(0xff2e80ff,up?64:waiting?48:19),6);c.drawPath(route,p);
  stroke(alpha(up?0xff61dfff:0xff4a95ff,up?221:waiting?145:43),1.9f);c.drawPath(route,p);
  if(up||waiting||welcome){for(int i=0;i<3;i++){float phase=(t*(waiting?14:7)+i/3f)%1;measure.getPosTan(measure.getLength()*phase,pos,null);fill(alpha(accent,40));c.drawCircle(pos[0],pos[1],6.5f,p);fill(up?0xffb4fff2:0xff8ad9ff);c.drawCircle(pos[0],pos[1],2.7f,p);}}
  for(int i=0;i<2;i++){float x=i==0?-90:92,y=i==0?-40:-21;ring(c,x,y,5,alpha(accent,up?160:60),1);fill(alpha(0xff72ceff,up?235:85));c.drawCircle(x,y,2.7f,p);}
  // Shield is the focal button, below globe center to preserve geographical imagery.
  c.translate(0,41);c.scale(press,press);int edge=up?CYAN:waiting?0xff65c9ff:state.equals("error")?0xffff6d87:0xff6297e3;
  if(up&&animate&&now-changed<1200){float f=(now-changed)/1200f;ring(c,0,0,54+71*f,alpha(CYAN,(int)(155*(1-f))),2.5f);}
  shield.reset();shield.moveTo(0,-58);shield.cubicTo(17,-48,32,-42,49,-38);shield.lineTo(46,8);shield.cubicTo(43,34,25,48,0,60);shield.cubicTo(-25,48,-43,34,-46,8);shield.lineTo(-49,-38);shield.cubicTo(-32,-42,-17,-48,0,-58);shield.close();
  stroke(alpha(edge,22),13);c.drawPath(shield,p);stroke(alpha(edge,65),6);c.drawPath(shield,p);
  fill(DEEP);p.setShader(new LinearGradient(-48,-58,45,58,new int[]{up?0xff1d574f:0xff194b8b,0xff0a1934,0xff040a17},null,Shader.TileMode.CLAMP));c.drawPath(shield,p);stroke(edge,2.8f);c.drawPath(shield,p);
  stroke(up?0xffd7fff1:0xffb5e3ff,4.7f);
  if(up){symbol.reset();symbol.moveTo(-18,1);symbol.lineTo(-5,14);symbol.lineTo(21,-16);c.drawPath(symbol,p);}
  else if(waiting){rect.set(-21,-21,21,21);c.drawArc(rect,t*3600,270,false,p);}
  else if(state.equals("error")){c.drawLine(0,-19,0,8,p);fill(0xffffa7b6);c.drawCircle(0,18,3,p);}
  else {rect.set(-21,-21,21,21);c.drawArc(rect,-49,278,false,p);c.drawLine(0,-27,0,-1,p);}
  c.restore();
  if(animate&&isShown()&&getWindowVisibility()==VISIBLE)postInvalidateDelayed(waiting?24:up?40:welcome?55:85);
 }
}
