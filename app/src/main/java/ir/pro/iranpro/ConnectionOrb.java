package ir.pro.iranpro;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.view.View;

/** Independent, resolution-independent motion artwork. No bitmap or network dependencies. */
final class ConnectionOrb extends View {
 static final int BLUE=0xff287dff, CYAN=0xffa0e9c3, DEEP=0xff051228, GREY=0xff55759d;
 private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
 private final RectF rect=new RectF();
 private final Path shield=new Path(),symbol=new Path();
 private String state="idle";private long changed=SystemClock.uptimeMillis();
 private float press=1f;
 ConnectionOrb(Context c){super(c);setLayerType(View.LAYER_TYPE_HARDWARE,null);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);}
 static int color(String s){return "connected".equals(s)?CYAN:"error".equals(s)?0xffff6d87:"idle".equals(s)?GREY:BLUE;}
 static boolean verified(String s){return "connected".equals(s);}
 void state(String value){if(!state.equals(value)){state=value;changed=SystemClock.uptimeMillis();invalidate();}}
 void tap(){if(!ValueAnimator.areAnimatorsEnabled())return;ValueAnimator a=ValueAnimator.ofFloat(.90f,1.04f,1f);a.setDuration(360);a.addUpdateListener(v->{press=(float)v.getAnimatedValue();invalidate();});a.start();}
 private void stroke(int color,float width){p.setShader(null);p.setColor(color);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(width);p.setStrokeCap(Paint.Cap.ROUND);}
 private void fill(int color){p.setShader(null);p.setColor(color);p.setStyle(Paint.Style.FILL);}
 private static int alpha(int c,int a){return (c&0xffffff)|(Math.max(0,Math.min(255,a))<<24);}
 private void ring(Canvas c,float r,int color,float width){stroke(color,width);c.drawCircle(0,0,r,p);}
 private void arc(Canvas c,float r,float a,float sweep,int color,float width){stroke(color,width);rect.set(-r,-r,r,r);c.drawArc(rect,a,sweep,false,p);}
 @Override protected void onWindowVisibilityChanged(int visibility){super.onWindowVisibilityChanged(visibility);if(visibility==VISIBLE)invalidate();}
 @Override protected void onDraw(Canvas c){
  super.onDraw(c);float size=Math.min(getWidth(),getHeight())*.5f;if(size<=1)return;
  boolean animate=ValueAnimator.areAnimatorsEnabled();long now=SystemClock.uptimeMillis();float t=animate?(now%24000)/24000f:0;
  boolean welcome="welcome".equals(state),up=verified(state),waiting="starting".equals(state)||"tunnel".equals(state)||"stopping".equals(state);
  int accent=color(state);float elapsed=animate?Math.min(1,(now-changed)/450f):1f;
  c.save();c.translate(getWidth()/2f,getHeight()/2f);c.scale(size/145f,size/145f);
  // Wide diffuse light and faint instrument grid, no fake traffic measurements.
  fill(0xff000000);p.setShader(new RadialGradient(0,0,142,new int[]{alpha(accent,up?105:waiting?72:welcome?55:14),0x07142960,0x00000000},new float[]{0,.48f,1},Shader.TileMode.CLAMP));c.drawCircle(0,0,142,p);p.setShader(null);
  ring(c,126,0x26366caa,1);ring(c,113,0x1d7ec5ff,1);ring(c,94,0x284488c4,1);
  // Three traveling wavefronts; very restrained motion when disconnected.
  if(up||waiting||welcome){for(int i=0;i<3;i++){float phase=(t*(waiting?7:4)+i/3f)%1;ring(c,76+phase*60,alpha(accent,(int)((1-phase)*(up?110:74))),1.8f);}}
  for(int i=0;i<60;i++){double angle=i*Math.PI/30;float inner=i%5==0?118:122;stroke(alpha(accent,i%5==0?110:38),i%5==0?1.5f:.65f);c.drawLine((float)Math.cos(angle)*inner,(float)Math.sin(angle)*inner,(float)Math.cos(angle)*128,(float)Math.sin(angle)*128,p);}
  float sweep=(waiting?2880:up?1440:720)*t;
  // A short expanding confirmation wave after the verified connection changes state.
  if(up&&animate&&now-changed<1200){float f=(now-changed)/1200f;ring(c,78+65*f,alpha(accent,(int)(220*(1-f))),5*(1-f)+1);ring(c,78+52*f,alpha(accent,(int)(100*(1-f))),2);}
  if(up||waiting||welcome){arc(c,135,sweep-110,100,alpha(accent,45),8);arc(c,135,sweep-110,100,alpha(accent,180),2.6f);}

  arc(c,112,sweep-95,up?148:waiting?165:welcome?80:34,alpha(accent,up?255:180),up?4:3);
  arc(c,112,sweep+95,34,alpha(accent,110),1.6f);arc(c,97,-sweep-30,up?80:38,alpha(accent,143),2.1f);
  // Orbit paths and luminous particles, decoratively animated only.
  c.save();c.rotate(-24);rect.set(-132,-49,132,49);stroke(alpha(accent,45),1.2f);c.drawOval(rect,p);for(int i=0;i<3;i++){double angle=2*Math.PI*(t*(up?4:waiting?5:1)+i/3f);float x=132*(float)Math.cos(angle),y=49*(float)Math.sin(angle);fill(alpha(accent,42));c.drawCircle(x,y,7,p);fill(alpha(accent,up?255:155));c.drawCircle(x,y,2.7f,p);}c.restore();
  // Layered shield with a polished edge and active-state halo.
  c.scale(press*(.94f+.06f*elapsed),press*(.94f+.06f*elapsed));
  shield.reset();shield.moveTo(0,-77);shield.cubicTo(18,-62,43,-55,62,-50);shield.lineTo(59,7);shield.cubicTo(56,42,30,62,0,77);shield.cubicTo(-30,62,-56,42,-59,7);shield.lineTo(-62,-50);shield.cubicTo(-43,-55,-18,-62,0,-77);shield.close();
  stroke(alpha(accent,27),11);c.drawPath(shield,p);stroke(alpha(accent,72),5);c.drawPath(shield,p);
  fill(DEEP);p.setShader(new LinearGradient(-58,-75,55,80,new int[]{up?0xff22665c:0xff142c4d,0xff07182e,0xff020916},null,Shader.TileMode.CLAMP));c.drawPath(shield,p);
  stroke(alpha(accent,up?255:165),2.6f);c.drawPath(shield,p);
  c.save();c.scale(.88f,.88f);stroke(0x72549eff,1);c.drawPath(shield,p);c.restore();
  c.save();c.clipPath(shield);fill(0xff142b55);p.setShader(new LinearGradient(-62,-80,15,66,new int[]{0x663fa8ff,0x00153050},null,Shader.TileMode.CLAMP));c.drawRect(-65,-80,0,78,p);p.setShader(null);c.restore();
  // Power, connecting arc, verified lock-check, or error glyph.
  stroke(up?0xffdafffF:waiting?0xff9edbff:state.equals("error")?0xffffa7b6:0xff91b7e5,5.4f);
  if(up){
   rect.set(-17,-28,17,5);c.drawArc(rect,185,170,false,p);
   rect.set(-25,-8,25,30);c.drawRoundRect(rect,8,8,p);
   symbol.reset();symbol.moveTo(-12,10);symbol.lineTo(-3,19);symbol.lineTo(13,2);c.drawPath(symbol,p);
  }else if(waiting){arc(c,24,sweep*1.6f,260,0xffb0e9ff,4.6f);}
  else if(state.equals("error")){c.drawLine(0,-20,0,8,p);fill(0xffffa7b6);c.drawCircle(0,19,3.8f,p);}
  else{rect.set(-24,-24,24,24);c.drawArc(rect,-49,278,false,p);c.drawLine(0,-30,0,-1,p);}
  c.restore();
  if(animate&&isShown()&&getWindowVisibility()==VISIBLE)postInvalidateDelayed(up||waiting?25:welcome?40:85);
 }
}


