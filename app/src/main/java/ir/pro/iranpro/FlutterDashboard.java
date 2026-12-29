package ir.pro.iranpro;
import android.content.Context;
import android.graphics.Color;
import android.os.Build;
import android.view.View;
import android.widget.FrameLayout;
import io.flutter.embedding.android.FlutterTextureView;
import io.flutter.embedding.android.FlutterView;
import io.flutter.embedding.engine.FlutterEngine;
import io.flutter.embedding.engine.dart.DartExecutor;
import io.flutter.plugin.common.MethodChannel;
import java.util.HashMap;
import java.util.Map;

/** Embeds only the new home UI; all VPN actions remain owned by the existing Activity/service. */
final class FlutterDashboard extends FrameLayout {
 final MainActivity host; final FlutterEngine engine; final FlutterView view; final ConnectionOrb globe;
 final MethodChannel channel; boolean ready,closed; private Map<String,Object> previous;
 static boolean supported(){return !Build.FINGERPRINT.toLowerCase(java.util.Locale.ROOT).contains("robolectric")&&!Build.MODEL.toLowerCase(java.util.Locale.ROOT).contains("robolectric");}
 FlutterDashboard(MainActivity a){
  super(a);host=a;setBackgroundColor(0xff020815);
  globe=new ConnectionOrb(a);globe.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);addView(globe,new LayoutParams(-1,-1));
  engine=new FlutterEngine(a);FlutterTextureView surface=new FlutterTextureView(a);surface.setOpaque(false);
  view=new FlutterView(a,surface);view.setBackgroundColor(Color.TRANSPARENT);addView(view,new LayoutParams(-1,-1));
  channel=new MethodChannel(engine.getDartExecutor().getBinaryMessenger(),"iranpro/dashboard");
  channel.setMethodCallHandler((call,result)->{
   if(closed){result.error("CLOSED","Dashboard closed",null);return;}
   switch(call.method){
    case "ready":ready=true;result.success(null);update();break;
    case "toggle":result.success(null);globe.tap();host.toggleConnect();break;
    case "refresh":result.success(null);host.refresh();break;
    case "nav":Object k=call.arguments;if(!(k instanceof Number)){result.error("TAB","Invalid tab",null);break;}int n=((Number)k).intValue();
     if(n==0||n==1||n==3||n==5||n==7){result.success(null);if(n!=0)host.go(n);}else result.error("TAB","Invalid tab",null);break;
    case "position":
     try{Map<?,?> m=(Map<?,?>)call.arguments;float d=getResources().getDisplayMetrics().density;
      float x=((Number)m.get("x")).floatValue()*d,y=((Number)m.get("y")).floatValue()*d,w=((Number)m.get("w")).floatValue()*d,h=((Number)m.get("h")).floatValue()*d;
      if(Float.isFinite(x)&&Float.isFinite(y)&&w>0&&h>0){float r=Math.min(w*.54f,Math.max(1,(h-36*d)*.5f));globe.wallpaper(x+w*.5f,y+h*.5f-6*d,r);}
      result.success(null);
     }catch(Exception e){result.error("POSITION","Invalid position",null);}break;
    default:result.notImplemented();
   }
  });
  view.attachToFlutterEngine(engine);engine.getDartExecutor().executeDartEntrypoint(DartExecutor.DartEntrypoint.createDefault());
  if(a.resumed)resume();
 }
 void update(){
  if(closed)return;
  String s=IranVpnService.pendingConfig!=null&&!host.active()?"starting":IranVpnService.state;
  if(host.checkingQuota&&!host.active())s="starting";
  globe.state(s);globe.location(host.active()?IranVpnService.exitLocation:null);
  if(!ready)return;
  Profiles.Quota q=host.quota;long now=System.currentTimeMillis()/1000;
  Map<String,Object> d=new HashMap<>();d.put("state",s);d.put("busy",host.checkingQuota||"stopping".equals(s));
  d.put("days",q.expire==0?"∞":q.expire<0?"—":host.fa(""+((Math.max(0,q.expire-now)+86399)/86400)));
  d.put("volume",q.total==0?"بدون سقف":host.bytes(q.remaining()));
  d.put("percent",Math.max(0,SubscriptionMonitor.percentage(q.remaining(),q.total))/100.0);
  d.put("ping","connected".equals(s)&&IranVpnService.latencyMs>=0?host.fa(IranVpnService.latencyMs+" ms"):"—");
  boolean ended=SubscriptionMonitor.exhausted(q,now);
  d.put("notice",ended?"حجم یا اعتبار اشتراک تمام شده":host.checkingQuota?"در حال بررسی اشتراک…":host.profiles.isEmpty()?"بدون اشتراک":"");
  if(!d.equals(previous)){previous=d;channel.invokeMethod("state",d);}
 }
 void resume(){if(!closed)engine.getLifecycleChannel().appIsResumed();}
 void pause(){if(!closed)engine.getLifecycleChannel().appIsPaused();}
 void close(){if(closed)return;closed=true;channel.setMethodCallHandler(null);view.detachFromFlutterEngine();engine.destroy();}
}
