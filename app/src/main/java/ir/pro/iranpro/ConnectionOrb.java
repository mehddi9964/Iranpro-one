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
 void state(String value){if(!state.equals(value)){state=value;changed=SystemClock.uptimeMillis();invalidate();}}
 void tap(){if(!ValueAnimator.areAnimatorsEnabled())return;if(tapAnimator!=null)tapAnimator.cancel();tapAnimator=ValueAnimator.ofFloat(.93f,1.035f,1f);tapAnimator.setDuration(300);tapAnimator.addUpdateListener(v->{press=(float)v.getAnimatedValue();invalidate();});tapAnimator.start();}
 @Override protected void onDetachedFromWindow(){if(tapAnimator!=null)tapAnimator.cancel();super.onDetachedFromWindow();}
 private void stroke(int color,float width){p.setShader(null);p.setColor(color);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(width);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);}
 private void fill(int color){p.setShader(null);p.setColor(color);p.setStyle(Paint.Style.FILL);}
 private static int alpha(int c,int a){return (c&0xffffff)|(Math.max(0,Math.min(255,a))<<24);}
 private void ring(Canvas c,float x,float y,float r,int color,float width){stroke(color,width);c.drawCircle(x,y,r,p);}
 @Override protected void onWindowVisibilityChanged(int visibility){super.onWindowVisibilityChanged(visibility);if(visibility==VISIBLE)invalidate();}
 @Override protected void onDraw(Canvas c){
  super.onDraw(c);if(getWidth()<1||getHeight()<1)return;
  boolean animate=ValueAnimator.areAnimatorsEnabled(),up=verified(state),waiting="starting".equals(state)||"tunnel".equals(state)||"stopping".equals(state),welcome="welcome".equals(state);
  long now=SystemClock.uptimeMillis();float t=animate?((now%6000)/6000f):.22f,breath=animate?(float)Math.sin(now/1700d):0;
  int edge=up?0xff83f4d0:waiting?0xff61dfff:state.equals("error")?0xffff7494:0xff468fff;
  c.save();
  // Fixed atlas proportions, globe cropping and foreground shield match the approved reference.
  float scale=Math.min(getWidth()/468f,getHeight()/330f);
  c.translate((getWidth()-468*scale)/2f,(getHeight()-330*scale)/2f);c.scale(scale,scale);
  c.clipRect(0,0,468,330);
  fill(0xff061327);p.setShader(new RadialGradient(234,138,260,new int[]{0xff081a3a,0xff051127,0xff030a15},null,Shader.TileMode.CLAMP));c.drawRect(0,0,468,330,p);
  final float cx=234,cy=232,r=232;
  // Horizon glow. The earth is deliberately larger than the card and fades below the shield.
  fill(0xff000000);p.setShader(new RadialGradient(cx,cy,r+18,new int[]{0x000b4eff,0x000b4eff,0x66216fff,0x000b4eff},new float[]{0,.86f,.94f,1},Shader.TileMode.CLAMP));c.drawCircle(cx,cy,r+18,p);
  fill(0xff061329);p.setShader(new RadialGradient(cx,cy-50,r*1.25f,new int[]{0xff051027,0xff071b40,0xff051020},new float[]{0,.74f,1},Shader.TileMode.CLAMP));c.drawCircle(cx,cy,r,p);
  ring(c,cx,cy,r,0x902e80ff,6);ring(c,cx,cy,r,0xff368bff,1.8f);
  // Fine, gently moving geographical dots. The route is illustrative only.
  double angle=Math.toRadians(-42+2.6*breath);float cs=(float)Math.cos(angle),sn=(float)Math.sin(angle);
  for(float[] d:DOTS){float x=d[0]*cs+d[2]*sn,z=d[2]*cs-d[0]*sn;float y=d[1]*.92f-z*.39f;float depth=z*.92f+d[1]*.39f;if(depth<=.015f)continue;
   float dy=cy-y*(r-4);float fade=Math.max(0,Math.min(1,(313-dy)/75f));if(fade<=0)continue;
   fill(alpha(0xff279dff,(int)((75+165*depth)*fade)));c.drawCircle(cx+x*(r-4),dy,.52f+1.05f*depth,p);
  }
  fill(0xff040a15);p.setShader(new LinearGradient(0,220,0,330,new int[]{0x00040a15,0x9b040a15,0xff040a15},new float[]{0,.7f,1},Shader.TileMode.CLAMP));c.drawRect(0,220,468,330,p);
  route.reset();route.moveTo(132,104);route.cubicTo(191,63,254,71,349,173);measure.setPath(route,false);
  stroke(alpha(0xff126aff,up?80:waiting?60:26),15);c.drawPath(route,p);stroke(alpha(0xff2aafff,up?155:waiting?110:48),7);c.drawPath(route,p);stroke(alpha(0xff80efff,up?245:waiting?185:80),2.6f);c.drawPath(route,p);
  if(up||waiting||welcome){for(int i=0;i<2;i++){float phase=(t*(waiting?2:1)+i*.5f)%1;measure.getPosTan(measure.getLength()*phase,pos,null);fill(0x443bc9ff);c.drawCircle(pos[0],pos[1],10,p);fill(0xffd0ffff);c.drawCircle(pos[0],pos[1],3.5f,p);}}
  for(int i=0;i<2;i++){float x=i==0?132:349,y=i==0?104:173;fill(alpha(0xff35c5ff,up?68:35));c.drawCircle(x,y,15,p);fill(alpha(0xff6ce9ff,up?135:70));c.drawCircle(x,y,8,p);fill(alpha(0xffc7ffff,up?255:125));c.drawCircle(x,y,4.0f,p);}
  c.translate(234,242);c.scale(press,press);
  shield.reset();shield.moveTo(0,-80);shield.cubicTo(25,-67,50,-59,73,-53);shield.quadTo(77,-9,63,25);shield.cubicTo(49,51,25,68,0,81);shield.cubicTo(-25,68,-49,51,-63,25);shield.quadTo(-77,-9,-73,-53);shield.cubicTo(-50,-59,-25,-67,0,-80);shield.close();
  if(up&&animate&&now-changed<1200){float f=(now-changed)/1200f;ring(c,0,0,70+65*f,alpha(edge,(int)(130*(1-f))),2.5f);}
  stroke(alpha(edge,12),28);c.drawPath(shield,p);stroke(alpha(edge,28),16);c.drawPath(shield,p);stroke(alpha(edge,80+(int)(15*breath)),8);c.drawPath(shield,p);
  fill(DEEP);p.setShader(new LinearGradient(-60,-65,60,78,new int[]{up?0xff144b4f:0xff113c79,0xff082132,0xff061522},null,Shader.TileMode.CLAMP));c.drawPath(shield,p);
  stroke(edge,5);p.setShader(new LinearGradient(0,-80,0,81,new int[]{up?0xffc7ffed:0xff8adfff,edge,up?0xff45c9aa:0xff1a68e7},null,Shader.TileMode.CLAMP));c.drawPath(shield,p);
  stroke(up?0xffb7ffe6:0xffb8e4ff,5.4f);
  if(waiting){rect.set(-23,-48,23,-2);c.drawArc(rect,t*1440,260,false,p);}
  else if(state.equals("error")){c.drawLine(0,-45,0,-21,p);fill(0xffffa7b6);c.drawCircle(0,-10,3,p);}
  else{rect.set(-22,-47,22,-3);c.drawArc(rect,-48,276,false,p);c.drawLine(0,-53,0,-28,p);}
  c.restore();
  if(animate&&isShown()&&getWindowVisibility()==VISIBLE)postInvalidateDelayed(waiting?24:up?42:welcome?55:85);
 }
}
