package ir.pro.iranpro;
import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.animation.ValueAnimator;
import android.content.res.ColorStateList;
import android.net.VpnService;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import android.text.InputType;
import org.json.*;
import java.util.*;
import java.util.concurrent.*;
import java.net.*;
import java.io.*;

public final class MainActivity extends Activity {
 static final int NAVY=0xff00151b, PANEL=0xff081e29, PANEL2=0xff11343c, MINT=0xff92dbbe, WHITE=0xfff4f7f8, MUTED=0xff9aaab7, BORDER=0xff234452;
 final Handler ui=new Handler(Looper.getMainLooper());
 final ExecutorService worker=Executors.newSingleThreadExecutor();
 final ExecutorService tests=Executors.newSingleThreadExecutor();
 final Map<Integer,Diagnostics.Result> results=new HashMap<>();
 int sort=0,lastTab=-1; boolean testing=false; ScrollView scroll;
 ArrayList<Profiles.Profile> profiles=new ArrayList<>();String source="";int selected=-1,tab=0;
 LinearLayout content; TextView status,caption,connectButton,powerButton,serverLabel,subLabel;
 boolean busy=false,destroyed=false; String oldState="";
 final Runnable ticker=new Runnable(){public void run(){if(destroyed)return;updateStatus();ui.postDelayed(this,800);}};
 @Override public void onCreate(Bundle b){super.onCreate(b);getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);getWindow().setStatusBarColor(NAVY);getWindow().setNavigationBarColor(0xff041d24);load();tab=profiles.isEmpty()&&!active()?4:0;if(b!=null){tab=b.getInt("tab",tab);plan=b.getInt("plan",3);elite=b.getBoolean("elite");receipt=b.getParcelable("receipt");draft=b.getString("draft","");}render();}
 String draft=""; EditText supportField;
 @Override protected void onSaveInstanceState(Bundle b){super.onSaveInstanceState(b);b.putInt("tab",tab);b.putInt("plan",plan);b.putBoolean("elite",elite);b.putParcelable("receipt",receipt);b.putString("draft",supportField==null?draft:supportField.getText().toString());}
 int width(){return getResources().getConfiguration().screenWidthDp;}
 boolean compact(){return width()<360||getResources().getConfiguration().fontScale>1.18f;}
 LinearLayout adaptive(){return compact()?col():row();}
 @Override protected void onResume(){super.onResume();ui.removeCallbacks(ticker);ticker.run();}
 @Override protected void onPause(){ui.removeCallbacks(ticker);super.onPause();}
 @Override protected void onDestroy(){destroyed=true;ui.removeCallbacks(ticker);worker.shutdownNow();tests.shutdownNow();super.onDestroy();}
 private void load(){try{JSONObject root=ProfileStore.load(this);if(root==null)return;quota.upload=root.optLong("upload",-1);quota.download=root.optLong("download",-1);quota.total=root.optLong("total",-1);quota.expire=root.optLong("expire",-1);quota.updated=root.optLong("updated",0);source=root.optString("source");selected=root.optInt("selected",-1);JSONArray a=root.getJSONArray("profiles");for(int i=0;i<a.length();i++){JSONObject p=a.getJSONObject(i);profiles.add(new Profiles.Profile(p.getString("label"),p.getString("type"),p.getString("host"),p.getInt("port"),p.getJSONObject("outbound")));}if(selected>=profiles.size())selected=-1;}catch(Exception e){toast("بازیابی اشتراک ناموفق بود؛ دوباره وارد کنید");}}
 int dp(float v){return (int)(v*getResources().getDisplayMetrics().density+.5f);}
 GradientDrawable bg(int color,int radius,int border){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));if(border!=0)d.setStroke(dp(1),border);return d;}
 LinearLayout col(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
 LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);l.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
 TextView t(String s,int size,int color,boolean bold){TextView v=new TextView(this);v.setText(s);v.setTextSize(size);v.setTextColor(color);if(bold)v.setTypeface(Typeface.DEFAULT,Typeface.BOLD);v.setGravity(Gravity.RIGHT);v.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);v.setIncludeFontPadding(true);return v;}
 void add(LinearLayout p,View v){p.addView(v,new LinearLayout.LayoutParams(-1,-2));}
 void space(LinearLayout p,int h){View v=new View(this);p.addView(v,new LinearLayout.LayoutParams(1,dp(h)));}
 TextView button(String s,boolean strong,Runnable fn){TextView v=t(s,15,strong?NAVY:MINT,true);v.setGravity(Gravity.CENTER);v.setBackground(new RippleDrawable(ColorStateList.valueOf(strong?0x3300151b:0x3392dbbe),bg(strong?MINT:PANEL2,16,strong?0:BORDER),null));v.setPadding(dp(13),dp(13),dp(13),dp(13));v.setMinHeight(dp(48));v.setOnClickListener(x->{press(v);fn.run();});return v;}
 boolean motion(){return android.animation.ValueAnimator.areAnimatorsEnabled();}
 void press(View v){if(motion()){v.animate().cancel();v.setScaleX(.96f);v.setScaleY(.96f);v.animate().scaleX(1).scaleY(1).setDuration(180).start();}}
 LinearLayout card(LinearLayout p,int color,int radius){LinearLayout c=col();c.setBackground(bg(color,radius,BORDER));c.setPadding(dp(16),dp(16),dp(16),dp(16));add(p,c);return c;}
 void openChannel(){try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://t.me/iranpro_vpn")));}catch(Exception e){toast("باز کردن تلگرام ممکن نیست");}}
 boolean active(){String s=IranVpnService.state;return s.equals("starting")||s.equals("tunnel")||s.equals("connected")||s.equals("stopping");}
 void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
 void importDialog(){
  if(active()||testing){toast("ابتدا اتصال را قطع کنید و منتظر پایان تست بمانید");return;}if(busy){toast("در حال دریافت اشتراک…");return;}
  LinearLayout wrap=col();wrap.setPadding(dp(19),dp(6),dp(19),dp(8));TextView help=t("با ورود لینک، فهرست قبلی جایگزین می‌شود. لینک HTTPS اشتراک یا کانفیگ VLESS، VMess، Trojan، Shadowsocks، Hysteria2، TUIC یا اشتراک JSON/YAML را وارد کنید.",13,MUTED,false);add(wrap,help);
  EditText e=new EditText(this);e.setTextColor(WHITE);e.setHintTextColor(MUTED);e.setHint("https://… یا vless://…");e.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);e.setTextDirection(View.TEXT_DIRECTION_LTR);e.setMinLines(3);e.setMaxLines(5);e.setSelectAllOnFocus(false);add(wrap,e);
  ScrollView form=new ScrollView(this);form.addView(wrap);new AlertDialog.Builder(this).setTitle("افزودن اشتراک").setView(form).setNegativeButton("انصراف",null).setPositiveButton("بررسی و افزودن",(d,w)->importData(e.getText().toString().trim(),false)).show();
 }
 void importData(String raw,boolean refresh){
  if(busy||active()||testing)return;if(raw.isEmpty()){toast("لینک را وارد کنید");return;}
  final Profiles.Profile previous=refresh&&selected>=0?profiles.get(selected):null;
  busy=true;ProgressDialog progress=ProgressDialog.show(this,"اشتراک","در حال دریافت و اعتبارسنجی…",true,false);
  worker.execute(()->{try{
    Profiles.Quota fresh=new Profiles.Quota();ArrayList<Profiles.Profile> parsed=Profiles.parseAll(raw,fresh);fresh.updated=System.currentTimeMillis();
    String src=raw.startsWith("https://")&&!raw.contains("\n")?raw:"";
    int index=Profiles.restoredIndex(previous,parsed);ProfileStore.save(this,parsed,src,index,fresh);
    ui.post(()->{if(destroyed)return;progress.dismiss();busy=false;results.clear();profiles=parsed;source=src;quota=fresh;selected=index;go(0);toast(previous!=null&&index<0?"سرور قبلی تغییر کرده؛ انتخاب خودکار فعال شد":parsed.size()+" کانفیگ شناسایی شد");});
   }catch(Throwable e){ui.post(()->{if(destroyed)return;progress.dismiss();busy=false;toast("هیچ کانفیگ پشتیبانی‌شده‌ای دریافت نشد؛ لینک و اینترنت را بررسی کنید.");});}
  });
 }
 void serverDialog(){go(7);}
 void chooseServer(int index){
  if(active()||testing||busy){toast("برای تغییر سرور ابتدا اتصال را قطع کنید");return;}
  int old=selected;selected=index;try{ProfileStore.save(this,profiles,source,selected,quota);}catch(Exception e){selected=old;toast("ذخیره انتخاب ناموفق بود");}render();
 }
 boolean currentSession(Diagnostics.Session session){return session!=null&&IranVpnService.diagnostics==session&&(IranVpnService.state.equals("connected")||IranVpnService.state.equals("tunnel"));}
 void runTests(int index,boolean speed){
  if(testing||busy)return;
  Diagnostics.Session session=IranVpnService.diagnostics;
  if(!currentSession(session)){toast("برای تست واقعی ابتدا VPN را متصل کنید");return;}
  ArrayList<Integer> ids=new ArrayList<>();if(index>=0)ids.add(index);else for(int i=0;i<profiles.size();i++)ids.add(i);
  testing=true;render();
  tests.execute(()->{
   ExecutorService pool=Executors.newFixedThreadPool(Math.min(4,Math.max(1,ids.size())));
   try{
    ArrayList<Future<?>> work=new ArrayList<>();
    for(int id:ids)work.add(pool.submit(()->{
     if(!currentSession(session)||Thread.currentThread().isInterrupted())return;
     Diagnostics.Result measured=Diagnostics.measure(session,id,speed);
     ui.post(()->{if(destroyed||!currentSession(session))return;Diagnostics.Result old=results.get(id);if(!speed&&old!=null){measured.down=old.down;measured.up=old.up;}results.put(id,measured);});
    }));
    for(Future<?> f:work)try{f.get();}catch(ExecutionException ignored){}
   }catch(InterruptedException ignored){Thread.currentThread().interrupt();}
   finally{pool.shutdownNow();ui.post(()->{if(destroyed)return;testing=false;if(tab==7)render();});}
  });
 }
 void speedTest(int index){
  new AlertDialog.Builder(this).setTitle("تست سرعت این کانفیگ").setMessage("حدود ۵ مگابایت از اینترنت مصرف می‌شود. دانلود و آپلود از طریق همین کانفیگ به Cloudflare انجام می‌شود.").setNegativeButton("لغو",null).setPositiveButton("شروع تست",(d,w)->runTests(index,true)).show();
 }
 String latency(Diagnostics.Result r){return r==null||r.ping<0?"—":fa(r.ping+" ms");}
 String rate(double n){return n<0?"—":fa(String.format(Locale.US,"%.2f Mbps",n));}
 int compareResults(int a,int b){
  Diagnostics.Result x=results.get(a),y=results.get(b);
  if(sort==1){long m=x==null||x.ping<0?Long.MAX_VALUE:x.ping,n=y==null||y.ping<0?Long.MAX_VALUE:y.ping;return Long.compare(m,n);}
  if(sort==2||sort==3){double m=x==null?-1:sort==2?x.down:x.up,n=y==null?-1:sort==2?y.down:y.up;return Double.compare(n,m);}
  return profiles.get(a).label.compareToIgnoreCase(profiles.get(b).label);
 }
 void servers(){
  LinearLayout p=page("کانفیگ‌ها");add(p,t(fa(profiles.size()+" کانفیگ")+" • تست HTTPS از مسیر هر سرور",13,MUTED,false));space(p,10);
  if(profiles.isEmpty()){add(p,button("افزودن اشتراک",true,this::importDialog));return;}
  add(p,button(selected<0?"✓ انتخاب خودکار":"انتخاب خودکار",selected<0,()->chooseServer(-1)));space(p,8);
  add(p,button(testing?"در حال اندازه‌گیری…":"تست پینگ همه کانفیگ‌ها",true,()->runTests(-1,false)));space(p,7);
  add(p,t(currentSession(IranVpnService.diagnostics)?"پینگ = زمان پاسخ HTTPS؛ برای سرعت، تست هر کانفیگ را بزنید.":"ابتدا VPN را متصل کنید؛ سپس بدون تغییر مسیر اصلی، همه سرورها قابل تست هستند.",12,MUTED,false));
  space(p,10);add(p,button("مرتب‌سازی: "+new String[]{"نام","کمترین پینگ","بیشترین دانلود","بیشترین آپلود"}[sort],false,()->new AlertDialog.Builder(this).setTitle("مرتب‌سازی کانفیگ‌ها").setSingleChoiceItems(new String[]{"نام","کمترین پینگ","بیشترین دانلود","بیشترین آپلود"},sort,(d,w)->{sort=w;d.dismiss();render();}).show()));space(p,10);
  ArrayList<Integer> order=new ArrayList<>();for(int i=0;i<profiles.size();i++)order.add(i);order.sort(this::compareResults);
  for(int i:order){
   Profiles.Profile node=profiles.get(i);Diagnostics.Result r=results.get(i);LinearLayout c=card(p,selected==i?0xff113830:PANEL,18);
   add(c,t((selected==i?"✓  ":"")+node.label,16,WHITE,true));add(c,t(node.type.toUpperCase(Locale.ROOT),12,MUTED,false));space(c,9);
   LinearLayout m=adaptive();metric(m,"پینگ",latency(r),r!=null&&r.ping>=0&&r.ping<350?MINT:GOLD);metric(m,"دانلود",rate(r==null?-1:r.down),MINT);metric(m,"آپلود",rate(r==null?-1:r.up),MINT);add(c,m);
   if(r!=null){space(c,4);add(c,t((r.status.isEmpty()?"آخرین تست":r.status)+" • "+android.text.format.DateUtils.getRelativeTimeSpanString(r.measured),11,MUTED,false));}
   space(c,8);LinearLayout actions=adaptive();weighted(actions,button(selected==i?"انتخاب‌شده":"انتخاب",selected==i,()->chooseServer(i)));gap(actions,6);weighted(actions,button("پینگ",false,()->runTests(i,false)));gap(actions,6);weighted(actions,button("تست سرعت",false,()->speedTest(i)));add(c,actions);space(p,8);
  }
 }
 void toggleConnect(){
  if(active()){if(!IranVpnService.state.equals("stopping")){Intent stop=new Intent(this,IranVpnService.class).setAction(IranVpnService.STOP);startService(stop);}return;}
  if(profiles.isEmpty()){importDialog();return;}if(busy||testing)return;
  Intent permission=VpnService.prepare(this);if(permission!=null)startActivityForResult(permission,42);else startVPN();
 }
 @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(request==70&&result==RESULT_OK&&data!=null&&data.getData()!=null){receipt=data.getData();render();return;}if(request==42){if(result==RESULT_OK)startVPN();else toast("اجازه VPN داده نشد");}}
 private void startVPN(){
  try{if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED&&!getPreferences(0).getBoolean("asked",false)){getPreferences(0).edit().putBoolean("asked",true).apply();requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},2);}SharedPreferences pref=getPreferences(0);String base=Profiles.config(profiles,selected,pref.getBoolean("lan",false),pref.getBoolean("google",false),pref.getInt("mtu",1400),pref.getInt("minutes",5),pref.getBoolean("iran",false));
  Diagnostics.Session session=Diagnostics.Session.create(profiles.size(),SystemClock.elapsedRealtime());IranVpnService.pendingConfig=Diagnostics.config(base,profiles,selected,session);IranVpnService.pendingDiagnostics=session;IranVpnService.pendingExcluded=new HashSet<>(pref.getStringSet("excluded",Collections.emptySet()));startForegroundService(new Intent(this,IranVpnService.class));toast("در حال راه‌اندازی هسته VPN…");}catch(Exception e){IranVpnService.pendingConfig=null;IranVpnService.pendingDiagnostics=null;toast("ساخت تنظیمات اتصال ناموفق بود");}
 }
 Profiles.Quota quota=new Profiles.Quota();
 int plan=3; boolean elite=false;
 Uri receipt;
 TextView timer,signal,mode,orbLabel;
 int GOLD=0xffffd681;
 String[] tabs={"خانه","کانفیگ‌ها","مصرف","پشتیبانی","حساب"};
 int[] destinations={0,7,1,2,3};
 int[] icons={R.drawable.house,R.drawable.link,R.drawable.stats,R.drawable.chat,R.drawable.user};
 void go(int n){tab=n;render();}
 @Override public void onBackPressed(){if(tab==6){go(5);return;}if(tab!=0&&tab!=4){go(profiles.isEmpty()&&!active()?4:0);return;}super.onBackPressed();}
 TextView mid(String text,int size,int tint,boolean bold){TextView v=t(text,size,tint,bold);v.setGravity(Gravity.CENTER);return v;}
 void weighted(LinearLayout l,View v){if(l.getOrientation()==LinearLayout.VERTICAL){add(l,v);return;}l.addView(v,new LinearLayout.LayoutParams(0,-2,1));}
 void gap(LinearLayout l,int n){if(l.getOrientation()==LinearLayout.VERTICAL){space(l,n);return;}l.addView(new View(this),new LinearLayout.LayoutParams(dp(n),1));}
 LinearLayout pad(LinearLayout l,int x){LinearLayout c=col();c.setPadding(dp(x),0,dp(x),0);add(l,c);return c;}
 ImageView image(int id){ImageView i=new ImageView(this);i.setImageResource(id);i.setAdjustViewBounds(true);i.setScaleType(ImageView.ScaleType.FIT_CENTER);return i;}
 ImageView glyph(int id,int color){ImageView i=image(id);i.setColorFilter(color);return i;}
 void tile(LinearLayout l,int id,int color,String text,Runnable action){
  LinearLayout c=col();c.setGravity(Gravity.CENTER);c.setPadding(0,dp(9),0,dp(9));
  c.addView(glyph(id,color),new LinearLayout.LayoutParams(dp(23),dp(23)));space(c,4);if((getResources().getConfiguration().fontScale>1.35f||width()<340)&&tab!=4){c.setContentDescription(text);c.setMinimumHeight(dp(48));}else add(c,mid(text,11,color,true));
  c.setOnClickListener(v->action.run());weighted(l,c);
 }
 void bar(){
  LinearLayout h=row();h.setPadding(dp(13),dp(4),dp(13),dp(4));
  ImageView left=glyph(tab==0?R.drawable.cart:R.drawable.arrow,MINT);left.setPadding(dp(11),dp(11),dp(11),dp(11));
  left.setContentDescription(tab==0?"خرید اشتراک":"بازگشت");left.setOnClickListener(v->{if(tab==0)go(5);else onBackPressed();});
  h.addView(left,dp(48),dp(48));weighted(h,new View(this));h.addView(image(R.drawable.wordmark),dp(Math.min(132,Math.max(52,width()-132))),dp(45));weighted(h,new View(this));
  ImageView right=glyph(R.drawable.menu,WHITE);right.setContentDescription("منو");right.setPadding(dp(11),dp(11),dp(11),dp(11));
  right.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("IranPro One").setItems(new String[]{"خانه","ورود لینک اشتراک","انتخاب سرور","خرید اشتراک","آمار مصرف","پشتیبانی","حساب من","صفحه شروع","تنظیمات اتصال"},(d,w)->{
    if(w==1)importDialog();else if(w==2)serverDialog();else if(w==8)connectionOptions();else go(new int[]{0,0,0,5,1,2,3,4}[w]);
  }).show());h.addView(right,dp(48),dp(48));add(content,h);space(content,10);
 }
 void render(){
  if(supportField!=null){draft=supportField.getText().toString();supportField=null;}
  timer=signal=mode=orbLabel=caption=null;
  boolean changed=lastTab!=tab;int oldScroll=changed||scroll==null?0:scroll.getScrollY();lastTab=tab;
  LinearLayout root=col();root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);root.setBackgroundColor(NAVY);setContentView(root);
  ScrollView sc=new ScrollView(this);scroll=sc;sc.setVerticalScrollBarEnabled(true);sc.setFillViewport(false);root.addView(sc,new LinearLayout.LayoutParams(-1,0,1));
  content=col();sc.addView(content,new FrameLayout.LayoutParams(-1,-2));int edge=dp(Math.max(0,(width()-540)/2));content.setPadding(edge,0,edge,0);space(content,6);
  if(tab!=4)bar();
  switch(tab){case 0:home();break;case 1:usage();break;case 2:support();break;case 3:account();break;case 4:welcome();break;case 5:buy();break;case 6:checkout();break;case 7:servers();break;}
  space(content,12);
  if(tab!=4&&tab!=5&&tab!=6){LinearLayout outer=pad(root,Math.max(6,(width()-540)/2));LinearLayout n=row();n.setBackground(bg(PANEL,19,BORDER));for(int i=0;i<destinations.length;i++){final int k=destinations[i];tile(n,icons[i],tab==k?MINT:MUTED,tabs[i],()->go(k));}add(outer,n);space(root,7);}
  if(oldScroll>0)sc.post(()->sc.scrollTo(0,oldScroll));
  if(changed&&motion()){content.setAlpha(.0f);content.setTranslationY(dp(8));content.animate().alpha(1).translationY(0).setDuration(240).start();}
  updateStatus();
 }
 void welcome(){
  LinearLayout box=pad(content,16);box.setGravity(Gravity.CENTER_HORIZONTAL);space(box,10);
  ImageView brand=image(R.drawable.wordmark);box.addView(brand,new LinearLayout.LayoutParams(dp(Math.min(180,width()-32)),dp(48)));
  space(box,10);ImageView hero=image(R.drawable.shield);int size=Math.min(116,Math.max(60,getResources().getConfiguration().screenHeightDp/5));box.addView(hero,new LinearLayout.LayoutParams(dp(size),dp(size)));
  if(motion()){hero.setScaleX(.86f);hero.setScaleY(.86f);hero.animate().scaleX(1).scaleY(1).setDuration(360).start();}
  space(box,8);add(box,mid("به ایران‌پرو خوش آمدید",24,WHITE,true));space(box,5);add(box,mid("اتصال امن با اشتراک شما",14,MUTED,false));space(box,16);
  add(box,button("ورود لینک اشتراک",true,this::importDialog));space(box,9);add(box,button("خرید اشتراک",false,()->go(5)));space(box,12);
  LinearLayout shortcuts=row();tile(shortcuts,R.drawable.chat,MINT,"پشتیبانی",()->go(2));tile(shortcuts,R.drawable.shieldline,MINT,"حریم خصوصی",this::privacy);tile(shortcuts,R.drawable.house,MINT,"خانه",()->go(0));add(box,shortcuts);
 }
 String fa(String s){for(int i=0;i<10;i++)s=s.replace((char)('0'+i),(char)('۰'+i));return s;}
 String bytes(long n){if(n<0)return "—";if(n==0)return "۰";return fa(String.format(Locale.US,"%.1f %s",n>=1073741824?n/1073741824d:n/1048576d,n>=1073741824?"GB":"MB"));}
 String days(){long exp=quota.expire;if(exp<=0)return "—";long diff=exp-System.currentTimeMillis()/1000;return diff<=0?"پایان یافته":fa(""+(1+(diff-1)/86400))+" روز";}
 TextView metric(LinearLayout l,String text,String val,int color){LinearLayout c=col();if(l.getOrientation()==LinearLayout.VERTICAL)space(c,6);add(c,mid(text,11,MUTED,false));space(c,4);TextView value=mid(val,15,color,true);add(c,value);weighted(l,c);return value;}
 void balance(LinearLayout parent){
  LinearLayout card=card(parent,PANEL,20),r=adaptive();
  metric(r,"مصرف‌شده",bytes(quota.used()),WHITE);metric(r,"باقی‌مانده",bytes(quota.remaining()),MINT);metric(r,"اعتبار",days(),MINT);add(card,r);space(card,12);
  if(quota.total>0&&quota.used()>=0){
   int percent=(int)Math.min(100,quota.used()*100.0/quota.total);
   ProgressBar bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);bar.setMax(100);bar.setProgress(percent);bar.setProgressTintList(android.content.res.ColorStateList.valueOf(MINT));card.addView(bar,-1,dp(10));add(card,mid(fa(percent+"٪")+" مصرف شده",11,MUTED,false));
  }else add(card,mid(profiles.isEmpty()?"برای شروع، اشتراک وارد کنید":"سقف مصرف از پنل دریافت نشده",12,MUTED,false));
 }
 void home(){
  balance(pad(content,12));
  FrameLayout orb=new FrameLayout(this);
  ImageView art=image(R.drawable.orbit);orb.addView(art,new FrameLayout.LayoutParams(-1,-2));
  orbLabel=mid("",14,WHITE,true);orbLabel.setBackground(bg(0xff09202b,22,0));orbLabel.setPadding(dp(3),dp(3),dp(3),dp(3));
  if(!compact())orb.addView(orbLabel,new FrameLayout.LayoutParams(dp(117),-2,Gravity.CENTER));
  final TextView label=orbLabel;if(!compact())orb.addOnLayoutChangeListener((v,a,b,c,d,e,f,g,h)->label.setTranslationY((d-b)*.139f));
  orb.setOnClickListener(v->{press(orb);toggleConnect();});orb.setContentDescription("اتصال یا قطع VPN");add(content,orb);if(compact()){label.setMinHeight(dp(48));label.setOnClickListener(v->toggleConnect());add(pad(content,12),label);space(content,8);}
  LinearLayout box=pad(content,12);LinearLayout info=card(box,PANEL,19);LinearLayout r=adaptive();
  signal=metric(r,"وضعیت اتصال","—",MINT);mode=metric(r,"انتخاب سرور",selected<0?"خودکار":"دستی",WHITE);timer=metric(r,"مدت اتصال","—",WHITE);add(info,r);
  space(info,8);caption=mid("",12,MUTED,false);add(info,caption);space(box,10);
  if(profiles.isEmpty()){add(box,button("ورود لینک اشتراک",true,this::importDialog));}
  else{
   TextView srv=button(selected<0?"انتخاب خودکار  •  "+fa(""+profiles.size())+" سرور":profiles.get(selected).label,false,this::serverDialog);
   srv.setMaxLines(2);srv.setEllipsize(android.text.TextUtils.TruncateAt.END);add(box,srv);
  }
  space(box,8);TextView more=mid("خرید یا تمدید اشتراک",14,MINT,true);more.setMinHeight(dp(48));more.setPadding(0,dp(10),0,dp(10));more.setOnClickListener(v->go(5));add(box,more);
 }
 void updateStatus(){
  if(signal==null)return;String s=IranVpnService.state;boolean up=s.equals("connected");boolean live=active();
  signal.setText(up?"متصل":s.equals("tunnel")?"تونل فعال":s.equals("starting")?"در حال اتصال":s.equals("stopping")?"در حال قطع":s.equals("error")?"خطا":"غیرمتصل");
  signal.setTextColor(up?MINT:live?GOLD:0xffffacac);
  if(!s.equals(oldState)&&motion()){signal.setAlpha(.5f);signal.animate().alpha(1).setDuration(240).start();}oldState=s;
  orbLabel.setText(live?"قطع اتصال":"اتصال به VPN");orbLabel.setTextColor(live?MINT:WHITE);
  caption.setText(live||s.equals("error")?IranVpnService.detail+(up&&IranVpnService.latencyMs>=0?" • "+fa(""+IranVpnService.latencyMs)+" ms":""):profiles.isEmpty()?"اشتراکی وارد نشده":"برای اتصال روی نشان بزنید");
  long start=IranVpnService.started,sec=Math.max(0,(SystemClock.elapsedRealtime()-start)/1000);
  timer.setText(live&&start>0?fa(String.format(Locale.US,"%02d:%02d:%02d",sec/3600,sec/60%60,sec%60)):"—");
 }
 LinearLayout page(String heading){LinearLayout p=pad(content,16);add(p,mid(heading,23,WHITE,true));space(p,18);return p;}
 void refresh(){if(active()){toast("برای به‌روزرسانی ابتدا اتصال را قطع کنید");return;}if(!source.isEmpty())importData(source,true);else importDialog();}
 void usage(){
  LinearLayout p=page("آمار مصرف");balance(p);space(p,14);
  LinearLayout c=card(p,PANEL,19),r=adaptive();metric(r,"دانلود",bytes(quota.download),WHITE);metric(r,"آپلود",bytes(quota.upload),WHITE);metric(r,"حجم کل",bytes(quota.total),MINT);add(c,r);
  space(c,16);add(c,t("آخرین دریافت اطلاعات",13,MUTED,false));add(c,t(quota.updated>0?android.text.format.DateUtils.formatDateTime(this,quota.updated,android.text.format.DateUtils.FORMAT_SHOW_DATE|android.text.format.DateUtils.FORMAT_SHOW_TIME):"—",15,WHITE,true));
  space(p,14);add(p,button(source.isEmpty()?"ورود لینک اشتراک":"به‌روزرسانی اشتراک",true,this::refresh));space(p,14);
  add(p,t("آمار مربوط به زمان دریافت اشتراک است. خط تیره یعنی پنل این مقدار را اعلام نکرده است.",13,MUTED,false));
 }
 Spinner options(LinearLayout box,String title,String[] names,int current){
  add(box,t(title,14,WHITE,true));Spinner sp=new Spinner(this);
  ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,names);
  adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);sp.setAdapter(adapter);
  sp.setSelection(current);sp.setMinimumHeight(dp(48));add(box,sp);space(box,10);return sp;
 }
 void connectionOptions(){
  if(active()||busy){toast("ابتدا اتصال را قطع کنید و منتظر پایان به‌روزرسانی بمانید");return;}
  SharedPreferences pref=getPreferences(0);LinearLayout box=col();box.setPadding(dp(18),dp(10),dp(18),dp(8));
  Spinner dns=options(box,"DNS رمزگذاری‌شده داخل تونل",new String[]{"Cloudflare 1.1.1.1","Google 8.8.8.8"},pref.getBoolean("google",false)?1:0);
  int mtu=pref.getInt("mtu",1400),mins=pref.getInt("minutes",5);
  Spinner size=options(box,"اندازه بسته (MTU)",new String[]{"1280","1400","1500"},mtu==1280?0:mtu==1500?2:1);
  Spinner interval=options(box,"فاصله تست سرور در حالت خودکار",new String[]{"۱ دقیقه","۵ دقیقه","۱۰ دقیقه"},mins==1?0:mins==10?2:1);
  CheckBox local=new CheckBox(this);local.setText("دسترسی مستقیم به شبکه محلی");local.setTextColor(WHITE);local.setMinHeight(dp(48));local.setChecked(pref.getBoolean("lan",false));add(box,local);
  add(box,t("اگر روشن باشد، ترافیک مقصدهای دارای IP خصوصی مثل مودم و چاپگر خارج از تونل ارسال می‌شود. در شبکه عمومی خاموش بگذارید.",13,MUTED,false));
  CheckBox region=new CheckBox(this);region.setText("ارسال مستقیم دامنه‌های .ir");region.setTextColor(WHITE);region.setChecked(pref.getBoolean("iran",false));add(box,region);
  add(box,t("اختیاری: فقط دامنه‌های .ir، نه تمام IPهای ایران. این ترافیک خارج از پروکسی است.",13,MUTED,false));
  ScrollView form=new ScrollView(this);form.addView(box);
  new AlertDialog.Builder(this).setTitle("تنظیمات اتصال").setView(form).setNegativeButton("انصراف",null).setPositiveButton("ذخیره",(d,w)->{
   pref.edit().putBoolean("iran",region.isChecked()).putBoolean("lan",local.isChecked()).putBoolean("google",dns.getSelectedItemPosition()==1)
    .putInt("mtu",new int[]{1280,1400,1500}[size.getSelectedItemPosition()]).putInt("minutes",new int[]{1,5,10}[interval.getSelectedItemPosition()]).apply();
   toast("تنظیمات برای اتصال بعدی ذخیره شد");
  }).show();
 }
 void appRouting(){
  if(active()||busy||testing){toast("ابتدا اتصال را قطع کنید و منتظر پایان تست بمانید");return;}
  SharedPreferences pref=getPreferences(0);
  ArrayList<android.content.pm.ResolveInfo> apps=new ArrayList<>(getPackageManager().queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),0));
  apps.sort(Comparator.comparing(a->a.loadLabel(getPackageManager()).toString()));
  ArrayList<String> ids=new ArrayList<>(),labels=new ArrayList<>();
  for(android.content.pm.ResolveInfo a:apps){String id=a.activityInfo.packageName;if(id.equals(getPackageName())||ids.contains(id))continue;ids.add(id);labels.add(a.loadLabel(getPackageManager())+" ("+id+")");}
  HashSet<String> chosen=new HashSet<>(pref.getStringSet("excluded",Collections.emptySet()));chosen.retainAll(ids);
  boolean[] checked=new boolean[ids.size()];for(int i=0;i<ids.size();i++)checked[i]=chosen.contains(ids.get(i));
  new AlertDialog.Builder(this).setTitle("برنامه‌های خارج از VPN (اختیاری)").setMultiChoiceItems(labels.toArray(new String[0]),checked,(d,i,on)->{if(on)chosen.add(ids.get(i));else chosen.remove(ids.get(i));})
   .setNegativeButton("انصراف",null).setNeutralButton("همه داخل VPN",(d,w)->pref.edit().remove("excluded").apply())
   .setPositiveButton("ذخیره",(d,w)->{pref.edit().putStringSet("excluded",chosen).apply();toast("برای اتصال بعدی ذخیره شد؛ برنامه‌های انتخابی مستقیم هستند");}).show();
 }
 void privacy(){new AlertDialog.Builder(this).setTitle("حریم خصوصی").setMessage("اشتراک روی دستگاه رمزگذاری می‌شود. در حالت خودکار، هسته برای انتخاب سرور به www.gstatic.com درخواست می‌فرستد. بررسی اینترنت و تست پینگ از همین نشانی استفاده می‌کند. تست سرعت اختیاری حدود ۵ مگابایت به speed.cloudflare.com منتقل می‌کند و از کانفیگ انتخاب‌شده عبور می‌کند. رسید فقط با انتخاب خودتان در برنامه دیگر به اشتراک گذاشته می‌شود.").setPositiveButton("بستن",null).show();}
 void account(){
  LinearLayout p=page("حساب من");LinearLayout c=card(p,PANEL,20);add(c,t("اشتراک این دستگاه",17,WHITE,true));space(c,7);add(c,t(fa(""+profiles.size())+" سرور  •  "+(source.isEmpty()?"محلی":"اشتراک آنلاین"),14,MINT,false));space(c,13);add(c,button("ورود لینک اشتراک",true,this::importDialog));space(c,9);add(c,button("انتخاب سرور",false,this::serverDialog));
  if(!source.isEmpty()){space(c,9);add(c,button("به‌روزرسانی",false,this::refresh));}
  space(p,12);add(p,button("تنظیمات اتصال",false,this::connectionOptions));space(p,9);add(p,button("مسیریابی برنامه‌ها",false,this::appRouting));space(p,9);add(p,button("خرید اشتراک",false,()->go(5)));space(p,9);add(p,button("حریم خصوصی",false,this::privacy));
  if(!profiles.isEmpty()){space(p,9);TextView del=button("حذف اشتراک از دستگاه",false,()->{if(active()||busy||testing){toast("ابتدا اتصال را قطع کنید و منتظر پایان تست بمانید");return;}new AlertDialog.Builder(this).setTitle("اشتراک محلی حذف شود؟").setMessage("برای بازیابی، لینک اشتراک لازم است.").setNegativeButton("انصراف",null).setPositiveButton("حذف",(d,w)->{ProfileStore.clear(this);results.clear();profiles.clear();source="";selected=-1;quota=new Profiles.Quota();go(4);}).show();});del.setTextColor(0xffffb0ac);add(p,del);}
  space(p,16);add(p,mid("IranPro One • Beta 10 • Universal\nsing-box 1.14.11  /  GPL-3.0-or-later",12,MUTED,false));
 }
 void share(String text,Uri file){
  Intent send=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,text);
  if(file!=null){String mime=getContentResolver().getType(file);if(mime==null||!Arrays.asList("image/jpeg","image/png","image/webp","application/pdf").contains(mime)){toast("نوع فایل پشتیبانی نمی‌شود");return;}send.setType(mime).putExtra(Intent.EXTRA_STREAM,file).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);send.setClipData(ClipData.newUri(getContentResolver(),"receipt",file));}
  try{startActivity(Intent.createChooser(send,"انتخاب گیرنده"));}catch(Exception e){toast("برنامه‌ای برای اشتراک‌گذاری پیدا نشد");}
 }
 void support(){
  LinearLayout p=page("پشتیبانی");LinearLayout c=card(p,PANEL,20);add(c,t("پیام به پشتیبانی",17,WHITE,true));space(c,9);
  EditText f=new EditText(this);supportField=f;f.setText(draft);f.setGravity(Gravity.RIGHT|Gravity.TOP);f.setTextDirection(View.TEXT_DIRECTION_RTL);f.setHint("مشکل اتصال یا سؤال درباره اشتراک");f.setTextSize(15);f.setMinLines(4);f.setMaxLines(8);f.setHintTextColor(MUTED);f.setTextColor(WHITE);add(c,f);space(c,10);
  add(c,button("انتخاب گیرنده و ارسال پیام",true,()->{String msg=f.getText().toString().trim();if(msg.length()<2){toast("پیام را وارد کنید");return;}share("IranPro One • پشتیبانی\n"+msg,null);}));
  space(c,10);add(c,t("لینک خصوصی اشتراک یا رمزتان را در پیام ننویسید. این پیام به‌صورت تیکت در پنل ثبت نمی‌شود.",12,MUTED,false));space(p,14);add(p,button("کانال رسمی ایران‌پرو",false,this::openChannel));
 }
 String product(){return elite?"IranPro Elite":"IranPro Eco";}
 String term(){return fa(""+plan)+" ماهه";}
 void choice(LinearLayout row,boolean vip){
  boolean chosen=elite==vip;int color=vip?GOLD:MINT;
  LinearLayout c=col();c.setPadding(dp(6),dp(17),dp(6),dp(14));c.setGravity(Gravity.CENTER);c.setBackground(bg(chosen?0xff113830:PANEL,20,chosen?color:BORDER));
  c.addView(glyph(vip?R.drawable.crown:R.drawable.leaf,color),dp(38),dp(38));space(c,9);add(c,mid(vip?"IranPro Elite":"IranPro Eco",17,WHITE,true));space(c,9);
  add(c,mid(vip?"سرویس ویژه":"سرویس اقتصادی",13,color,true));space(c,9);add(c,mid(vip?"مسیر اختصاصی":"استفاده روزمره",12,WHITE,false));space(c,15);
  TextView mark=mid(chosen?"✓  انتخاب شده":"انتخاب",12,chosen?NAVY:MUTED,true);mark.setBackground(bg(chosen?color:PANEL2,14,0));mark.setPadding(0,dp(7),0,dp(7));add(c,mark);
  c.setOnClickListener(v->{elite=vip;receipt=null;render();});weighted(row,c);
 }
 void buy(){
  LinearLayout p=page("خرید اشتراک");LinearLayout r=adaptive();choice(r,false);gap(r,10);choice(r,true);add(p,r);
  space(p,21);add(p,t("مدت زمان اشتراک",16,WHITE,true));space(p,12);LinearLayout times=row();
  for(int n:new int[]{12,6,3,1}){TextView b=button(fa(""+n)+" ماه",n==plan,()->{plan=n;receipt=null;render();});b.setPadding(dp(2),dp(9),dp(2),dp(9));b.setTextSize(13);if(n==3&&compact()){add(p,times);space(p,6);times=row();}if(times.getChildCount()>0)gap(times,6);weighted(times,b);}
  add(p,times);space(p,18);LinearLayout bill=card(p,PANEL,18);add(bill,t("قیمت نهایی",13,MUTED,false));add(bill,t("استعلام از فروش ایران‌پرو",16,MINT,true));space(p,15);add(p,button("ادامه و بررسی سفارش",true,()->go(6)));space(p,10);add(p,button("کانال رسمی ایران‌پرو",false,this::openChannel));
 }
 void checkout(){
  LinearLayout p=page("سفارش و پرداخت");LinearLayout bill=card(p,PANEL,19);
  add(bill,t("سرویس انتخابی",13,MUTED,false));add(bill,t(product()+"  •  "+term(),18,MINT,true));space(bill,15);
  add(bill,t("پرداخت آنلاین فعال نیست. مبلغ و شماره کارت را پیش از پرداخت از فروشنده رسمی بگیرید.",14,WHITE,false));space(bill,12);
  add(bill,button("ارسال درخواست قیمت",true,()->share("سلام، لطفاً قیمت و روش خرید اشتراک "+product()+" "+term()+" را اعلام کنید.",null)));space(bill,9);add(bill,button("کانال رسمی ایران‌پرو",false,this::openChannel));space(p,15);
  LinearLayout c=card(p,PANEL,19);add(c,t("رسید پرداخت",17,WHITE,true));space(c,9);
  add(c,t("اگر قبلاً پرداخت کرده‌اید، رسید را فقط برای پشتیبانی تأییدشده بفرستید. برنامه رسید را روی سرور ذخیره نمی‌کند.",13,MUTED,false));space(c,12);
  add(c,button(receipt==null?"انتخاب تصویر یا PDF":"تغییر فایل انتخاب‌شده",false,()->{
   Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"image/jpeg","image/png","image/webp","application/pdf"});
   try{startActivityForResult(pick,70);}catch(Exception e){toast("انتخاب فایل ممکن نیست");}
  }));
  if(receipt!=null){space(c,10);add(c,button("انتخاب گیرنده و ارسال رسید",true,()->share("رسید "+product()+" • "+term(),receipt)));space(c,9);add(c,button("حذف پیوست",false,()->{receipt=null;render();}));}
 }
}
