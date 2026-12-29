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
 static final int NAVY=0xff030712, PANEL=0xff0a1529, PANEL2=0xff102547, MINT=0xff6edaff, WHITE=0xfff1f7ff, MUTED=0xff9aaecb, BORDER=0xff203d65, BLUE=0xff2178f4, CYAN=0xff56e6ff, CONNECTED=0xffa0e9c3;
 final Handler ui=new Handler(Looper.getMainLooper());
 final ExecutorService worker=Executors.newSingleThreadExecutor();
 final ExecutorService tests=Executors.newSingleThreadExecutor();
 final Map<Integer,Diagnostics.Result> results=new HashMap<>();
 int sort=0,lastTab=-1,liveCursor=0,visibleCursor=0,liveRound=0; boolean testing=false,resumed=false,liveEnabled=true,liveInFlight=false; ScrollView scroll;
 final ExecutorService liveWorker=Executors.newSingleThreadExecutor();
 final Map<Integer,TextView> pingLabels=new HashMap<>(),pingTimes=new HashMap<>();
 TextView liveLabel,homePing,quotaVolume,quotaDays,quotaStatus,quotaFresh,exitLabel,logsText,logBond,refreshMain,logSession; View globeTouch;
 ProgressBar volumeBar,daysBar; long validityStart; boolean checkingQuota; SubscriptionMonitor.Result shownQuota;
 ConnectionOrb orb;
 final Runnable liveTicker=new Runnable(){public void run(){if(destroyed||!resumed)return;liveProbe();ui.postDelayed(this,2000);}};
 ArrayList<Profiles.Profile> profiles=new ArrayList<>();String source="";int selected=-1,tab=0;
 LinearLayout content; TextView status,caption,connectButton,powerButton,serverLabel,subLabel;
 boolean busy=false,destroyed=false; String oldState="";
 final Runnable ticker=new Runnable(){public void run(){if(destroyed)return;updateStatus();ui.postDelayed(this,("starting".equals(IranVpnService.state)||"tunnel".equals(IranVpnService.state)||IranVpnService.pendingConfig!=null)?250:800);}};
 @Override public void onCreate(Bundle b){super.onCreate(b);getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);getWindow().setStatusBarColor(NAVY);getWindow().setNavigationBarColor(NAVY);liveEnabled=getPreferences(0).getBoolean("livePing",true);load();tab=profiles.isEmpty()&&!active()?4:0;if(b!=null){tab=b.getInt("tab",tab);sort=b.getInt("sort",0);plan=b.getInt("plan",3);elite=b.getBoolean("elite");receipt=b.getParcelable("receipt");draft=b.getString("draft","");String chosen=b.getString("salesPlan","");try{if(!chosen.isEmpty())salePlan=new JSONObject(chosen);}catch(Exception ignored){}}render();if(tab==5)refreshCatalog();}
 String draft="",importDraft=""; EditText supportField,importField;
 final ExecutorService orderWorker=Executors.newSingleThreadExecutor();
 final Map<String,String> orderLinks=new HashMap<>();boolean orderChecking=false;int orderCursor=0;
 final Runnable orderTicker=new Runnable(){public void run(){if(destroyed||!resumed)return;pollOrders(null);ui.postDelayed(this,25000);}};
 @Override protected void onSaveInstanceState(Bundle b){super.onSaveInstanceState(b);b.putInt("tab",tab);b.putInt("sort",sort);b.putInt("plan",plan);b.putBoolean("elite",elite);b.putParcelable("receipt",receipt);b.putString("draft",supportField==null?draft:supportField.getText().toString());b.putString("salesPlan",salePlan==null?"":salePlan.toString());}
 int width(){return getResources().getConfiguration().screenWidthDp;}
 boolean compact(){return width()<360||getResources().getConfiguration().fontScale>1.18f;}
 LinearLayout adaptive(){return compact()?col():row();}
 @Override protected void onResume(){super.onResume();resumed=true;if(!profiles.isEmpty())IranVpnService.prewarm(this);ui.removeCallbacks(ticker);ticker.run();ui.removeCallbacks(liveTicker);liveTicker.run();ui.removeCallbacks(orderTicker);orderTicker.run();}
 @Override protected void onPause(){resumed=false;ui.removeCallbacks(ticker);ui.removeCallbacks(liveTicker);ui.removeCallbacks(orderTicker);super.onPause();}
 @Override protected void onDestroy(){destroyed=true;ui.removeCallbacks(ticker);ui.removeCallbacks(liveTicker);worker.shutdownNow();tests.shutdownNow();liveWorker.shutdown();ui.removeCallbacks(orderTicker);orderWorker.shutdownNow();super.onDestroy();}
 AccountBook book;boolean storageLocked;String importTier="unknown";
 private void load(){try{book=new AccountBook(ProfileStore.load(this));applyAccount();}catch(Exception e){storageLocked=true;toast("بازیابی اشتراک ناموفق بود؛ برای حفظ اطلاعات، ذخیره جدید متوقف شد");}}
 void applyAccount()throws Exception{
  JSONObject a=book==null?null:book.active();profiles=AccountBook.nodes(a);source=a==null?"":a.optString("source");quota=AccountBook.quota(a);validityStart=a==null?0:a.optLong("validityStart",quota.updated/1000);shownQuota=null;selected=a==null?-1:a.optInt("selected",-1);
  if(selected< -1||selected>=profiles.size())selected=-1;results.clear();liveCursor=visibleCursor=liveRound=0;
 }
 String muxPreference(){return "muxMode:"+ (book==null?"":book.activeId());}
 String currentTier(){JSONObject a=book==null?null:book.active();return a==null?"unknown":a.optString("tier","unknown");}
 boolean accountReady(){if(storageLocked||book==null){toast("دسترسی به ذخیره امن ممکن نیست");return false;}if(active()||busy||testing||liveInFlight){toast("ابتدا اتصال و تست را متوقف کنید");return false;}return true;}
 void commitBook(AccountBook next)throws Exception{ProfileStore.saveBook(this,next.root);book=next;applyAccount();}
 void switchAccount(String id){if(!accountReady())return;try{AccountBook next=new AccountBook(book.root);next.select(id);commitBook(next);go(0);}catch(Exception e){toast("جابه‌جایی اشتراک ناموفق بود");}}
 void setAccountTier(String id,String tier){if(!accountReady())return;try{AccountBook next=new AccountBook(book.root);JSONObject a=next.find(id);if(a==null)return;a.put("tier",AccountBook.tier(tier));commitBook(next);render();}catch(Exception e){toast("ذخیره ناموفق بود");}}
 void deleteAccount(String id){if(!accountReady())return;new AlertDialog.Builder(this).setTitle("حذف این اشتراک؟").setMessage("فقط همین اشتراک از گوشی حذف می‌شود و سایر اشتراک‌ها باقی می‌مانند.").setNegativeButton("انصراف",null).setPositiveButton("حذف",(d,w)->{if(!accountReady())return;try{AccountBook next=new AccountBook(book.root);next.remove(id);commitBook(next);go(profiles.isEmpty()?4:3);}catch(Exception e){toast("حذف ناموفق بود");}}).show();}

 int dp(float v){return (int)(v*getResources().getDisplayMetrics().density+.5f);}
 GradientDrawable bg(int color,int radius,int border){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));if(border!=0)d.setStroke(dp(1),border);return d;}
 GradientDrawable gradient(int start,int end,int radius,int border){GradientDrawable d=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{start,end});d.setCornerRadius(dp(radius));if(border!=0)d.setStroke(dp(1),border);return d;}
 TextView brand(){TextView v=mid("IranPro ONE",18,WHITE,true);android.text.SpannableString ss=new android.text.SpannableString("IranPro ONE");ss.setSpan(new android.text.style.ForegroundColorSpan(CYAN),8,11,0);v.setText(ss);v.setTextDirection(View.TEXT_DIRECTION_LTR);v.setLetterSpacing(.025f);android.graphics.drawable.Drawable mark=getDrawable(R.drawable.ic_brand);if(mark!=null){int z=dp(tab==0?38:30);mark.setBounds(0,0,z,z);v.setCompoundDrawables(mark,null,null,null);v.setCompoundDrawablePadding(dp(4));}return v;}

 LinearLayout col(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
 LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);l.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
 TextView t(String s,int size,int color,boolean bold){TextView v=new TextView(this);v.setText(s);v.setTextSize(size);v.setTextColor(color);if(bold)v.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));v.setLineSpacing(dp(2),1f);v.setGravity(Gravity.RIGHT);v.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);v.setIncludeFontPadding(true);return v;}
 void add(LinearLayout p,View v){p.addView(v,new LinearLayout.LayoutParams(-1,-2));}
 void space(LinearLayout p,int h){View v=new View(this);p.addView(v,new LinearLayout.LayoutParams(1,dp(h)));}
 TextView button(String s,boolean strong,Runnable fn){TextView v=t(s,15,strong?WHITE:MINT,true);v.setGravity(Gravity.CENTER);v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x336edaff),strong?gradient(0xff176ef4,0xff1649b6,18,0xff559eff):gradient(0xff162b48,0xff0a162b,18,BORDER),null));v.setPadding(dp(13),dp(13),dp(13),dp(13));v.setMinHeight(dp(52));v.setFocusable(true);v.setOnClickListener(x->{press(v);fn.run();});return v;}
 boolean motion(){return android.animation.ValueAnimator.areAnimatorsEnabled();}
 void press(View v){if(motion()){v.animate().cancel();v.setScaleX(.96f);v.setScaleY(.96f);v.animate().scaleX(1).scaleY(1).setDuration(180).start();}}
 LinearLayout card(LinearLayout p,int color,int radius){LinearLayout c=col();c.setBackground(gradient(color==PANEL?0xff101f36:color,color==PANEL?0xff081224:0xff0a1831,radius,BORDER));c.setPadding(dp(16),dp(16),dp(16),dp(16));add(p,c);return c;}
 void heading(LinearLayout p,String title,String description){
  add(p,t(title,18,WHITE,true));if(!description.isEmpty()){space(p,3);add(p,t(description,13,MUTED,false));}space(p,11);
 }
 void field(EditText f){f.setBackground(bg(0xff070e1c,14,BORDER));f.setPadding(dp(14),dp(12),dp(14),dp(12));f.setMinHeight(dp(54));}
 void accent(LinearLayout parent,int icon,String title,String detail,int color){
  LinearLayout r=row();LinearLayout info=col();add(info,t(title,16,WHITE,true));space(info,3);if(!detail.isEmpty())add(info,t(detail,13,MUTED,false));weighted(r,info);gap(r,12);
  ImageView g=glyph(icon,color);g.setBackground(bg(0xff142e4d,15,0));g.setPadding(dp(12),dp(12),dp(12),dp(12));g.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);r.addView(g,dp(48),dp(48));add(parent,r);
 }
 void openChannel(){try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://t.me/iranpro_vpn")));}catch(Exception e){toast("باز کردن تلگرام ممکن نیست");}}
 boolean active(){String s=IranVpnService.state;return s.equals("starting")||s.equals("tunnel")||s.equals("connected")||s.equals("stopping");}
 void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
 void importDialog(){
  if(!accountReady())return;importTier="unknown";go(8);
 }
 void importPage(){
  LinearLayout p=page("افزودن اشتراک");LinearLayout c=card(p,PANEL,24);
  accent(c,R.drawable.link,"لینک اختصاصی شما","لینک اشتراک یا کانفیگ را وارد کنید.",CYAN);space(c,14);
  importField=new EditText(this);EditText e=importField;field(e);e.setTextColor(WHITE);e.setHintTextColor(MUTED);e.setHint("https://…\nvless://…");e.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);e.setTextDirection(View.TEXT_DIRECTION_LTR);e.setGravity(Gravity.TOP|Gravity.LEFT);e.setMinLines(3);e.setMaxLines(6);e.setText(importDraft);e.setContentDescription("لینک اشتراک");add(c,e);space(c,10);
  LinearLayout actions=adaptive();weighted(actions,button("چسباندن لینک",false,()->{android.content.ClipboardManager clip=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);if(clip!=null&&clip.hasPrimaryClip()&&clip.getPrimaryClip()!=null){CharSequence v=clip.getPrimaryClip().getItemAt(0).coerceToText(this);if(v!=null)e.setText(v);}else toast("حافظه موقت خالی است");}));gap(actions,8);weighted(actions,button("پاک کردن",false,()->e.setText("")));add(c,actions);space(c,12);
  Spinner tierPicker=options(c,"نوع اشتراک (برای تنظیم خودکار)",new String[]{"شخصی / نامشخص","IranPro Eco","IranPro Elite"},"eco".equals(importTier)?1:"elite".equals(importTier)?2:0);
  add(c,button("بررسی و افزودن اشتراک",true,()->{String raw=e.getText().toString().trim();if(raw.isEmpty()){e.setError("ابتدا لینک را وارد کنید");return;}importTier=new String[]{"unknown","eco","elite"}[Math.max(0,tierPicker.getSelectedItemPosition())];importData(raw,false);}));

  space(p,12);LinearLayout help=card(p,PANEL,22);accent(help,R.drawable.shieldline,"فرمت‌های قابل استفاده","HTTPS • VLESS • VMess • Trojan • Shadowsocks • Hysteria2 • TUIC • JSON/YAML",CYAN);space(help,8);add(help,t("لینک فقط روی دستگاه شما ذخیره می‌شود. اشتراک خریداری‌شده را نیز از سفارش‌های من پیگیری کنید.",13,MUTED,false));space(p,10);add(p,button("سفارش‌های من",false,this::showOrders));
 }
 void importData(String raw,boolean refresh){importData(raw,refresh,null,false);}
 void importData(String raw,boolean refresh,JSONObject order,boolean automatic){
  if(!accountReady())return;if(raw.isEmpty()){toast("لینک را وارد کنید");return;}
  final Profiles.Profile previous=refresh&&selected>=0?profiles.get(selected):null;
  final String oldId=refresh?book.activeId():"",tier=refresh?currentTier():order==null?importTier:AccountBook.tier(order.optString("tier"));
  final String name=order==null?"":order.optString("order_code",""),orderId=order==null?"":order.optString("id");
  final AccountBook original=book;
  busy=true;ProgressDialog progress=automatic?null:ProgressDialog.show(this,"اشتراک","در حال دریافت و اعتبارسنجی…",true,false);
  worker.execute(()->{try{
    Profiles.Quota fresh=new Profiles.Quota();ArrayList<Profiles.Profile> parsed=Profiles.parseAll(raw,fresh);fresh.updated=System.currentTimeMillis();
    String src=raw.startsWith("https://")&&!raw.contains("\n")?raw:"";
    AccountBook next=new AccountBook(original.root);JSONObject snapshot=AccountBook.snapshot(parsed,src,-1,fresh);
    JSONObject existing=refresh?next.find(oldId):next.match(src,orderId,snapshot.getJSONArray("profiles"));
    Profiles.Profile restore=previous;if(!refresh&&existing!=null){ArrayList<Profiles.Profile> old=AccountBook.nodes(existing);int pos=existing.optInt("selected",-1);if(pos>=0&&pos<old.size())restore=old.get(pos);}
    int index=Profiles.restoredIndex(restore,parsed);snapshot.put("selected",index);
    next.put(snapshot,oldId,name,tier,orderId,!automatic||next.active()==null);ProfileStore.saveBook(this,next.root);
    ui.post(()->{if(destroyed)return;if(progress!=null)progress.dismiss();busy=false;try{book=next;applyAccount();shownQuota=null;if(!profiles.isEmpty())IranVpnService.prewarm(this);}catch(Exception e){storageLocked=true;toast("بازیابی ناموفق بود");return;}importDraft="";if(importField!=null)importField.setText("");if(order!=null){try{JSONObject current=findOrder(order.optString("id"));if(current!=null){current.put("imported",true);saveOrder(current);}}catch(Exception ignored){}}
     if(!automatic||tab==4||tab==9||tab==0)go(0);else render();toast(order!=null?"اشتراک تأیید شد و به حساب‌ها اضافه شد":parsed.size()+" کانفیگ به اشتراک اضافه شد");});
   }catch(Throwable e){ui.post(()->{if(destroyed)return;if(progress!=null)progress.dismiss();busy=false;if(refresh)checkQuota(false);else if(!automatic)toast("دریافت یا ذخیره اشتراک ناموفق بود؛ ظرفیت حساب‌ها و لینک را بررسی کنید.");});}
  });
 }

 void serverDialog(){go(7);}
 void chooseServer(int index){
  if(active()||testing||busy||liveInFlight){toast("برای تغییر سرور ابتدا اتصال را قطع کنید");return;}
  if(!accountReady())return;try{AccountBook next=new AccountBook(book.root);JSONObject a=next.active();if(a==null)return;a.put("selected",index);commitBook(next);}catch(Exception e){toast("ذخیره انتخاب ناموفق بود");}render();
 }
 boolean currentSession(Diagnostics.Session session){return session!=null&&IranVpnService.diagnostics==session&&(IranVpnService.state.equals("connected")||IranVpnService.state.equals("tunnel"));}
 void runTests(int index,boolean speed){
  if(testing||busy||liveInFlight){toast("یک تست در حال انجام است؛ چند لحظه صبر کنید");return;}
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
     ui.post(()->{if(destroyed||!currentSession(session))return;Diagnostics.Result old=results.get(id);if(!speed&&old!=null){measured.down=old.down;measured.up=old.up;}results.put(id,measured);updatePingRow(id);});
    }));
    for(Future<?> f:work)try{f.get();}catch(ExecutionException ignored){}
   }catch(InterruptedException ignored){Thread.currentThread().interrupt();}
   finally{pool.shutdownNow();ui.post(()->{if(destroyed)return;testing=false;if(tab==7)render();});}
  });
 }
 void liveProbe(){
  if(!resumed||tab!=7||!liveEnabled||testing||busy||liveInFlight||profiles.isEmpty())return;
  Diagnostics.Session session=IranVpnService.diagnostics;
  if(!currentSession(session)||!LivePingBudget.acquire(SystemClock.elapsedRealtime()))return;
  int count=Math.min(profiles.size(),session.count);
  int candidate=-1;
  if((liveRound++%3)!=2){
   ArrayList<Integer> visible=new ArrayList<>();android.graphics.Rect rect=new android.graphics.Rect();
   for(int index:pingLabels.keySet()){TextView v=pingLabels.get(index);if(index<count&&v.getGlobalVisibleRect(rect))visible.add(index);}
   Collections.sort(visible);if(!visible.isEmpty())candidate=visible.get(LivePingBudget.next(visibleCursor++,visible.size()));
  }
  final int i=candidate>=0?candidate:LivePingBudget.next(liveCursor++,count);
  if(i<0){LivePingBudget.release();return;}
  liveInFlight=true;if(liveLabel!=null)liveLabel.setText("●  در حال بررسی پینگ");
  liveWorker.execute(()->{
   Diagnostics.Result sample;
   try{sample=Diagnostics.measure(session,i,false);}
   catch(RuntimeException e){sample=new Diagnostics.Result();sample.measured=System.currentTimeMillis();sample.status="پاسخ نداد";}
   finally{LivePingBudget.release();}
   final Diagnostics.Result r=sample;
   ui.post(()->{liveInFlight=false;if(destroyed)return;if(currentSession(session)){Diagnostics.Result old=results.get(i);if(old!=null){r.down=old.down;r.up=old.up;}results.put(i,r);updatePingRow(i);}updateLiveLabel();});
  });
 }
 void updateLiveLabel(){if(liveLabel==null)return;liveLabel.setText(!liveEnabled?"○  پینگ زنده خاموش":liveInFlight?"●  بررسی پینگ…":currentSession(IranVpnService.diagnostics)?"●  پینگ زنده کم‌مصرف":"○  برای پینگ زنده متصل شوید");liveLabel.setTextColor(liveEnabled&&currentSession(IranVpnService.diagnostics)?CYAN:MUTED);}
 void updatePingRow(int i){Diagnostics.Result r=results.get(i);TextView value=pingLabels.get(i),time=pingTimes.get(i);
  if(value!=null){value.setText(latency(r));value.setTextColor(r==null||r.ping<0?MUTED:r.ping<350?CYAN:GOLD);if(motion()&&value.isShown()){value.setAlpha(.38f);value.animate().alpha(1).setDuration(450).start();}}
  if(time!=null)time.setText(r==null?"هنوز تست نشده":(r.status.isEmpty()?"آخرین تست":r.status)+" • "+android.text.format.DateUtils.getRelativeTimeSpanString(r.measured));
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
  LinearLayout p=page("کانفیگ‌ها");add(p,t(fa(profiles.size()+" کانفیگ")+" قابل مدیریت",14,MUTED,false));space(p,10);
  LinearLayout liveCard=card(p,PANEL,20);accent(liveCard,R.drawable.stats,"مانیتور تأخیر","اندازه‌گیری واقعی و کم‌مصرف",CYAN);space(liveCard,9);liveLabel=t("",15,CYAN,true);add(liveCard,liveLabel);updateLiveLabel();
  Switch toggle=new Switch(this);toggle.setText("پینگ زنده");toggle.setTextColor(WHITE);toggle.setChecked(liveEnabled);toggle.setMinHeight(dp(48));toggle.setOnCheckedChangeListener((b,on)->{liveEnabled=on;getPreferences(0).edit().putBoolean("livePing",on).apply();updateLiveLabel();});add(liveCard,toggle);
  add(liveCard,t("حداکثر یک کانفیگ هر ۲۰ ثانیه • اولویت موارد روی صفحه • بدون تست خودکار سرعت",12,MUTED,false));space(p,10);
  if(profiles.isEmpty()){add(p,button("افزودن اشتراک",true,this::importDialog));return;}
  add(p,button(selected<0?"✓ انتخاب خودکار":"انتخاب خودکار",selected<0,()->chooseServer(-1)));space(p,8);
  add(p,button(testing?"در حال اندازه‌گیری…":"تست پینگ همه کانفیگ‌ها",true,()->runTests(-1,false)));space(p,7);
  add(p,t(currentSession(IranVpnService.diagnostics)?"پینگ = زمان پاسخ HTTPS؛ برای سرعت، تست هر کانفیگ را بزنید.":"ابتدا VPN را متصل کنید؛ سپس بدون تغییر مسیر اصلی، همه سرورها قابل تست هستند.",12,MUTED,false));
  space(p,10);add(p,button("مرتب‌سازی: "+new String[]{"نام","کمترین پینگ","بیشترین دانلود","بیشترین آپلود"}[sort],false,()->new AlertDialog.Builder(this).setTitle("مرتب‌سازی کانفیگ‌ها").setSingleChoiceItems(new String[]{"نام","کمترین پینگ","بیشترین دانلود","بیشترین آپلود"},sort,(d,w)->{sort=w;d.dismiss();render();}).show()));space(p,10);
  ArrayList<Integer> order=new ArrayList<>();for(int i=0;i<profiles.size();i++)order.add(i);order.sort(this::compareResults);
  for(int i:order){
   Profiles.Profile node=profiles.get(i);Diagnostics.Result r=results.get(i);LinearLayout c=card(p,selected==i?0xff123867:PANEL,18);
   accent(c,R.drawable.link,(selected==i?"✓  ":"")+node.label,node.type.toUpperCase(Locale.ROOT),selected==i?CONNECTED:CYAN);space(c,9);
   LinearLayout m=adaptive();pingLabels.put(i,metric(m,"پینگ",latency(r),r==null||r.ping<0?MUTED:r.ping<350?CYAN:GOLD));metric(m,"دانلود",rate(r==null?-1:r.down),MINT);metric(m,"آپلود",rate(r==null?-1:r.up),MINT);add(c,m);
   space(c,4);TextView last=t("",11,MUTED,false);pingTimes.put(i,last);add(c,last);updatePingRow(i);
   space(c,8);LinearLayout actions=adaptive();weighted(actions,button(selected==i?"انتخاب‌شده":"انتخاب",selected==i,()->chooseServer(i)));gap(actions,6);weighted(actions,button("پینگ",false,()->runTests(i,false)));gap(actions,6);weighted(actions,button("تست سرعت",false,()->speedTest(i)));add(c,actions);space(p,8);
  }
 }
 void toggleConnect(){
  if(active()){if(!IranVpnService.state.equals("stopping")){Intent stop=new Intent(this,IranVpnService.class).setAction(IranVpnService.STOP);startService(stop);}return;}
  if(IranVpnService.pendingConfig!=null)return;if(profiles.isEmpty()){importDialog();return;}if(busy||testing||liveInFlight)return;
  if(source.isEmpty()){if(SubscriptionMonitor.exhausted(quota,System.currentTimeMillis()/1000)){showExhausted();return;}requestConnectionPermission();return;}
  checkQuota(true);
 }
 void requestConnectionPermission(){Intent permission=VpnService.prepare(this);if(permission!=null)startActivityForResult(permission,42);else startVPN();}
 void showExhausted(){new AlertDialog.Builder(this).setTitle("اشتراک پایان یافته").setMessage(quota.total>0&&quota.remaining()==0?"حجم اشتراک تمام شده است.":"مدت اعتبار اشتراک تمام شده است.").setNegativeButton("بستن",null).setPositiveButton("خرید اشتراک",(d,w)->go(5)).show();}
 SubscriptionMonitor.Target subscriptionTarget(){return book==null||book.active()==null||source.isEmpty()?null:new SubscriptionMonitor.Target(book.activeId(),source);}
 void checkQuota(boolean connect){
  SubscriptionMonitor.Target target=subscriptionTarget();if(target==null){if(connect)requestConnectionPermission();else toast("این کانفیگ لینک اشتراک ندارد");return;}
  if(busy||checkingQuota)return;checkingQuota=true;busy=true;updateStatus();
  worker.execute(()->{SubscriptionMonitor.Result r=SubscriptionMonitor.check(this,target);
   ui.post(()->{if(destroyed)return;checkingQuota=false;busy=false;syncQuota();updateStatus();
    if(r==null||book==null||!target.id.equals(book.activeId()))return;
    if(r.quota==null){IranVpnService.logEvent(r.message);toast(r.message);if(connect&&!active())requestConnectionPermission();return;}
    IranVpnService.logEvent(r.message);
    if(SubscriptionMonitor.exhausted(r.quota,System.currentTimeMillis()/1000)){if(connect)showExhausted();else toast("حجم یا اعتبار اشتراک تمام شده است");return;}
    if(connect&&!active())requestConnectionPermission();else if(!connect){toast("حجم و اعتبار به‌روز شد");if(tab==1)render();}
   });
  });
 }
 void syncQuota(){
  SubscriptionMonitor.Result r=SubscriptionMonitor.latest;
  if(r==null||r==shownQuota||book==null||!r.id.equals(book.activeId())||busy)return;
  shownQuota=r;
  if(r.quota!=null&&r.quota.updated>=quota.updated){try{JSONObject raw=ProfileStore.load(this);if(raw!=null){AccountBook fresh=new AccountBook(raw);if(fresh.activeId().equals(r.id))book=fresh;}}catch(Exception ignored){}quota=r.quota;validityStart=r.baseline;}
  if(tab==1&&!checkingQuota)render();
 }
 @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(request==70&&result==RESULT_OK&&data!=null&&data.getData()!=null){receipt=data.getData();render();return;}if(request==42){if(result==RESULT_OK)startVPN();else toast("اجازه VPN داده نشد");}}
 private void startVPN(){
  IranVpnService.requestAt=SystemClock.elapsedRealtime();BondClient candidate=null;
  try{
   if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED&&!getPreferences(0).getBoolean("asked",false)){getPreferences(0).edit().putBoolean("asked",true).apply();requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},2);}
   SharedPreferences pref=getPreferences(0);boolean smart=pref.getBoolean("smartConnection",true);AdaptiveNetwork.Tuning tuning=smart?AdaptiveNetwork.recommend(AdaptiveNetwork.read(this)):AdaptiveNetwork.manual(pref.getInt("mtu",1400),pref.getInt("minutes",5));String base=Profiles.config(profiles,selected,pref.getBoolean("lan",false),pref.getBoolean("google",false),tuning.mtu,tuning.minutes,pref.getBoolean("iran",false));
   Diagnostics.Session session=Diagnostics.Session.create(profiles.size(),SystemClock.elapsedRealtime());
   String config=TransportTuning.apply(Diagnostics.config(base,profiles,selected,session),pref.getInt(muxPreference(),TransportTuning.AUTO),pref.getBoolean("ecoFragment",true),currentTier(),AdaptiveNetwork.read(this));
   if("eco".equals(currentTier())&&book!=null){
    JSONObject bondSettings=ProfileStore.loadBond(this,book.activeId());
    if(bondSettings!=null){
     int[] pair=BondClient.nodes(profiles,selected);
     if(pair==null){toast("کانفیگ Eco برای Bonding پیدا نشد");return;}
     BondClient.Config bc=BondClient.Config.from(bondSettings);candidate=new BondClient(bc,pair,selected);config=candidate.routeConfig(config);
    }
   }
   IranVpnService.pendingSubscription=subscriptionTarget();IranVpnService.pendingTuning=tuning;IranVpnService.pendingSmart=smart;IranVpnService.pendingDiagnostics=session;IranVpnService.pendingExcluded=new HashSet<>(pref.getStringSet("excluded",Collections.emptySet()));IranVpnService.pendingBond=candidate;IranVpnService.pendingConfig=config;
   startForegroundService(new Intent(this,IranVpnService.class));updateStatus();
  }catch(Exception e){if(candidate!=null)candidate.close();IranVpnService.pendingSubscription=null;IranVpnService.pendingBond=null;IranVpnService.pendingConfig=null;IranVpnService.pendingDiagnostics=null;IranVpnService.pendingTuning=null;toast("ساخت تنظیمات اتصال ناموفق بود؛ تنظیمات Bonding را بررسی کنید");}
 }
 Profiles.Quota quota=new Profiles.Quota();
 int plan=3; boolean elite=false;
 Uri receipt;
 TextView timer,signal,mode,orbLabel; LinearLayout connectionCard;
 int GOLD=0xffffd681;
 String[] tabs={"خانه","کانفیگ‌ها","مصرف","پشتیبانی","حساب"};
 int[] destinations={0,7,1,2,3};
 int[] icons={R.drawable.house,R.drawable.link,R.drawable.stats,R.drawable.chat,R.drawable.user};
 void go(int n){tab=n;render();if(n==5)refreshCatalog();if(n==9)pollOrders(null);}
 @Override public void onBackPressed(){if(tab==6){go(5);return;}if(tab==8){importDraft="";if(importField!=null)importField.setText("");go(profiles.isEmpty()?4:0);return;}if(tab!=0&&tab!=4){go(profiles.isEmpty()&&!active()?4:0);return;}super.onBackPressed();}
 TextView mid(String text,int size,int tint,boolean bold){TextView v=t(text,size,tint,bold);v.setGravity(Gravity.CENTER);return v;}
 void weighted(LinearLayout l,View v){if(l.getOrientation()==LinearLayout.VERTICAL){add(l,v);return;}l.addView(v,new LinearLayout.LayoutParams(0,-2,1));}
 void gap(LinearLayout l,int n){if(l.getOrientation()==LinearLayout.VERTICAL){space(l,n);return;}l.addView(new View(this),new LinearLayout.LayoutParams(dp(n),1));}
 LinearLayout pad(LinearLayout l,int x){LinearLayout c=col();c.setPadding(dp(x),0,dp(x),0);add(l,c);return c;}
 ImageView image(int id){ImageView i=new ImageView(this);i.setImageResource(id);i.setAdjustViewBounds(true);i.setScaleType(ImageView.ScaleType.FIT_CENTER);return i;}
 ImageView glyph(int id,int color){ImageView i=image(id);i.setColorFilter(color);return i;}
 void tile(LinearLayout l,int id,int color,String text,Runnable action){
  LinearLayout c=col();c.setGravity(Gravity.CENTER);c.setPadding(0,dp(6),0,dp(6));
  c.addView(glyph(id,color),new LinearLayout.LayoutParams(dp(23),dp(23)));space(c,4);if((getResources().getConfiguration().fontScale>1.35f||width()<340)&&tab!=4){c.setContentDescription(text);c.setMinimumHeight(dp(48));}else add(c,mid(text,12,color,true));
  c.setContentDescription(text);c.setFocusable(true);c.setSelected(color==MINT);c.setMinimumHeight(dp(52));if(color==MINT)c.setBackground(gradient(0xff0564bc,0xff07234f,13,0xff145ba8));c.setOnClickListener(v->{press(c);action.run();});weighted(l,c);
 }
 void bar(){
  LinearLayout h=row();h.setPadding(dp(13),dp(4),dp(13),dp(4));
  if(tab==0){TextView word=brand();word.setGravity(Gravity.LEFT|Gravity.CENTER_VERTICAL);word.setTextSize(22);word.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));weighted(h,word);ImageView menu=glyph(R.drawable.menu,WHITE);menu.setPadding(dp(11),dp(11),dp(11),dp(11));menu.setFocusable(true);menu.setContentDescription("منو");menu.setOnClickListener(v->showNavigation());h.addView(menu,dp(48),dp(48));add(content,h);return;}
  ImageView left=glyph(tab==0?R.drawable.cart:R.drawable.arrow,MINT);left.setPadding(dp(11),dp(11),dp(11),dp(11));
  left.setFocusable(true);left.setContentDescription(tab==0?"خرید اشتراک":"بازگشت");left.setOnClickListener(v->{if(tab==0)go(5);else onBackPressed();});
  h.addView(left,dp(48),dp(48));weighted(h,new View(this));h.addView(brand(),new LinearLayout.LayoutParams(dp(Math.min(180,Math.max(76,width()-132))),-2));weighted(h,new View(this));
  ImageView right=glyph(R.drawable.menu,WHITE);right.setFocusable(true);right.setContentDescription("منو");right.setPadding(dp(11),dp(11),dp(11),dp(11));
  right.setOnClickListener(v->showNavigation());h.addView(right,dp(48),dp(48));add(content,h);space(content,10);
 }
 void menuItem(LinearLayout parent,int icon,String title,String desc,boolean selected,Runnable action){
  LinearLayout c=col();c.setPadding(dp(10),dp(10),dp(10),dp(10));c.setBackground(new RippleDrawable(ColorStateList.valueOf(0x336edaff),bg(selected?0xff173b64:0xff0a172b,16,selected?BLUE:BORDER),null));accent(c,icon,title,desc,selected?CYAN:MUTED);c.setMinimumHeight(dp(60));c.setFocusable(true);c.setSelected(selected);c.setContentDescription(title+"، "+desc);c.setOnClickListener(v->{press(c);action.run();});add(parent,c);space(parent,7);
 }
 LinearLayout drawerContent(Runnable close){
  LinearLayout p=col();p.setPadding(dp(14),dp(18),dp(14),dp(18));p.setBackground(gradient(0xff102545,NAVY,0,0));
  add(p,brand());space(p,10);LinearLayout hero=card(p,PANEL,22);accent(hero,R.drawable.shieldline,"IranPro One",IranVpnService.state.equals("connected")?"اتصال برقرار است":"مدیریت اشتراک و اتصال",IranVpnService.state.equals("connected")?CONNECTED:CYAN);space(hero,10);add(hero,button("بستن منو",false,close));space(p,15);
  heading(p,"اتصال","");
  menuItem(p,R.drawable.house,"خانه","وضعیت اتصال و سرور",tab==0,()->{close.run();go(0);});
  menuItem(p,R.drawable.stats,"تنظیمات هوشمند اتصال","تشخیص خودکار شبکه و تنظیم دستی",tab==10,()->{close.run();connectionOptions();});
  menuItem(p,R.drawable.shieldline,"مسیریابی برنامه‌ها","انتخاب برنامه‌های خارج از تونل",false,()->{close.run();appRouting();});
  space(p,7);heading(p,"اشتراک و خرید","");
  menuItem(p,R.drawable.link,"ورود لینک اشتراک","افزودن اشتراک اختصاصی",tab==8,()->{close.run();importDialog();});
  menuItem(p,R.drawable.cart,"خرید اشتراک","Eco و Elite",tab==5,()->{close.run();go(5);});
  menuItem(p,R.drawable.cart,"سفارش‌های من","رسید و فعال‌سازی",tab==9,()->{close.run();showOrders();});
  menuItem(p,R.drawable.stats,"مصرف اشتراک","حجم و اعتبار",tab==1,()->{close.run();go(1);});
  space(p,7);heading(p,"حساب و پشتیبانی","");
  menuItem(p,R.drawable.user,"مدیریت حساب‌ها","انتخاب بین اشتراک‌ها",tab==3,()->{close.run();go(3);});
  menuItem(p,R.drawable.chat,"پشتیبانی","راهنمایی و ارتباط",tab==2,()->{close.run();go(2);});
  return p;
 }
 void showNavigation(){
  Dialog drawer=new Dialog(this);drawer.requestWindowFeature(Window.FEATURE_NO_TITLE);
  ScrollView sc=new ScrollView(this);sc.setFillViewport(true);LinearLayout p=drawerContent(drawer::dismiss);sc.addView(p,new ScrollView.LayoutParams(-1,-2));drawer.setContentView(sc);drawer.setCanceledOnTouchOutside(true);
  drawer.show();Window w=drawer.getWindow();if(w!=null){w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));w.setGravity(Gravity.RIGHT|Gravity.TOP);w.setLayout(dp(Math.min(420,(int)(width()*.88f))),-1);w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);w.setDimAmount(.6f);}
  if(motion()){p.setTranslationX(dp(65));p.setAlpha(.5f);p.animate().translationX(0).alpha(1).setDuration(280).setInterpolator(new android.view.animation.DecelerateInterpolator()).start();}
 }
 void render(){
  if(supportField!=null){draft=supportField.getText().toString();supportField=null;}if(importField!=null){importDraft=importField.getText().toString();importField=null;}
  timer=signal=mode=orbLabel=caption=homePing=liveLabel=quotaVolume=quotaDays=quotaStatus=quotaFresh=exitLabel=logsText=logBond=refreshMain=logSession=null;globeTouch=null;volumeBar=daysBar=null;smartNetwork=smartMtu=smartInterval=smartReason=smartApplied=null;orb=null;pingLabels.clear();pingTimes.clear();
  boolean changed=lastTab!=tab;int oldScroll=changed||scroll==null?0:scroll.getScrollY();lastTab=tab;
  LinearLayout root=col();root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);root.setBackground(tab==0?bg(0xff020711,0,0):gradient(0xff0c1a31,NAVY,0,0));setContentView(root);
  ScrollView sc=new ScrollView(this);scroll=sc;sc.setVerticalScrollBarEnabled(tab!=0);sc.setFillViewport(tab==4||tab==0);root.addView(sc,new LinearLayout.LayoutParams(-1,0,1));
  content=col();
  if(tab==0){FrameLayout backdrop=new FrameLayout(this);sc.addView(backdrop,new ScrollView.LayoutParams(-1,-2));orb=new ConnectionOrb(this);orb.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);backdrop.addView(orb,new FrameLayout.LayoutParams(-1,-1));backdrop.addView(content,new FrameLayout.LayoutParams(-1,-1));}
  else sc.addView(content,new FrameLayout.LayoutParams(-1,-2));
  int edge=dp(Math.max(0,(width()-540)/2));content.setPadding(edge,0,edge,0);space(content,tab==0?3:10);
  if(tab==0)oldState="";if(tab!=4)bar();
  switch(tab){case 0:home();break;case 1:usage();break;case 2:support();break;case 3:account();break;case 4:welcome();break;case 5:buy();break;case 6:checkout();break;case 7:servers();break;case 8:importPage();break;case 9:ordersPage();break;case 10:settingsPage();break;case 11:logsPage();break;}
  space(content,tab==0?7:12);
  if(tab!=4&&tab!=5&&tab!=6&&tab!=8&&tab!=9&&tab!=10&&tab!=11){LinearLayout outer=pad(root,Math.max(6,(width()-540)/2));LinearLayout n=row();n.setPadding(dp(4),dp(4),dp(4),dp(4));n.setBackground(gradient(0xff0b1528,0xff040a15,12,0xff203d65));for(int i:new int[]{4,2,1,0}){final int k=destinations[i];tile(n,i==1?R.drawable.atlas_sliders:icons[i],tab==k?MINT:MUTED,i==1?"کانفیگ‌ها":tabs[i],()->go(k));}add(outer,n);space(root,7);}
  if(oldScroll>0)sc.post(()->sc.scrollTo(0,oldScroll));
  if(changed&&motion()){content.setAlpha(.0f);content.setTranslationY(dp(8));content.animate().alpha(1).translationY(0).setDuration(360).setInterpolator(new android.view.animation.DecelerateInterpolator()).start();}
  updateStatus();
 }
 void welcome(){
  LinearLayout box=pad(content,18);box.setGravity(Gravity.CENTER_HORIZONTAL);int h=getResources().getConfiguration().screenHeightDp;boolean shortScreen=h<680||compact();space(box,shortScreen?2:16);add(box,brand());
  ConnectionOrb welcome=new ConnectionOrb(this);welcome.state("welcome");welcome.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);box.addView(welcome,new LinearLayout.LayoutParams(-1,dp(shortScreen?Math.max(76,Math.min(126,h/4)):Math.min(210,h/4))));
  add(box,mid("به ایران‌پرو خوش آمدید",shortScreen?22:27,WHITE,true));space(box,4);add(box,mid("اتصال امن، در یک لمس",14,MUTED,false));space(box,shortScreen?10:20);
  add(box,button("ورود لینک اشتراک",true,this::importDialog));space(box,8);add(box,button("خرید اشتراک جدید",false,()->go(5)));space(box,8);
  add(box,button("سفارش‌ها و فعال‌سازی خودکار",false,this::showOrders));space(box,shortScreen?3:12);
  LinearLayout shortcuts=row();tile(shortcuts,R.drawable.chat,MUTED,"پشتیبانی",()->go(2));tile(shortcuts,R.drawable.shieldline,MUTED,"حریم خصوصی",this::privacy);add(box,shortcuts);
 }
 String fa(String s){for(int i=0;i<10;i++)s=s.replace((char)('0'+i),(char)('۰'+i));return s;}
 String bytes(long n){if(n<0)return "—";if(n==0)return "۰";return fa(String.format(Locale.US,"%.1f %s",n>=1073741824?n/1073741824d:n/1048576d,n>=1073741824?"GB":"MB"));}
 String days(){long exp=quota.expire;if(exp<=0)return "—";long diff=exp-System.currentTimeMillis()/1000;return diff<=0?"پایان یافته":fa(""+(1+(diff-1)/86400))+" روز";}
 TextView metric(LinearLayout l,String text,String val,int color){LinearLayout c=col();c.setBackground(bg(0xff09182c,13,0xff1a3454));c.setPadding(dp(6),dp(9),dp(6),dp(9));if(l.getChildCount()>0)gap(l,5);add(c,mid(text,12,MUTED,false));space(c,5);TextView value=mid(val,16,color,true);add(c,value);weighted(l,c);return value;}
 void balance(LinearLayout parent){
  LinearLayout card=card(parent,PANEL,20),r=adaptive();heading(card,"وضعیت اشتراک","");
  metric(r,"مصرف‌شده",bytes(quota.used()),WHITE);metric(r,"باقی‌مانده",bytes(quota.remaining()),MINT);metric(r,"اعتبار",days(),MINT);add(card,r);space(card,12);
  if(quota.total>0&&quota.used()>=0){
   int percent=(int)Math.min(100,quota.used()*100.0/quota.total);
   ProgressBar bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);bar.setMax(100);bar.setProgress(percent);bar.setProgressTintList(android.content.res.ColorStateList.valueOf(MINT));card.addView(bar,-1,dp(10));add(card,mid(fa(percent+"٪")+" مصرف شده",11,MUTED,false));
  }else add(card,mid(profiles.isEmpty()?"برای شروع، اشتراک وارد کنید":"سقف مصرف از پنل دریافت نشده",12,MUTED,false));
 }
 GradientDrawable atlasGlass(int radius,int border){return gradient(0xff10213e,0xff091326,radius,border);}
 void atlasTap(View v,Runnable fn,String desc){v.setFocusable(true);v.setContentDescription(desc);v.setOnClickListener(x->{press(v);fn.run();});}
 void atlasChip(LinearLayout box){
  LinearLayout chip=row();chip.setGravity(Gravity.CENTER);chip.setPadding(dp(12),dp(4),dp(12),dp(4));chip.setBackground(atlasGlass(28,0xff305582));chip.setMinimumHeight(dp(43));chip.setMinimumWidth(dp(Math.min(190,width()-30)));
  ImageView arrow=glyph(R.drawable.atlas_down,WHITE);chip.addView(arrow,dp(16),dp(16));gap(chip,9);
  String name=book!=null&&book.active()!=null?book.active().optString("name"):"حساب اصلی";TextView label=mid(name,14,WHITE,true);label.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));label.setMaxLines(1);label.setEllipsize(android.text.TextUtils.TruncateAt.END);label.setMaxWidth(dp(Math.min(190,width()/2)));chip.addView(label,new LinearLayout.LayoutParams(-2,-2));gap(chip,8);
  chip.addView(glyph(R.drawable.user,WHITE),dp(19),dp(19));gap(chip,4);
  View dot=new View(this);dot.setBackground(bg(profiles.isEmpty()?MUTED:0xff37de9f,8,0));chip.addView(dot,dp(7),dp(7));
  LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);lp.gravity=Gravity.CENTER_HORIZONTAL;box.addView(chip,lp);atlasTap(chip,()->go(3),"حساب‌ها؛ "+name);
 }
 LinearLayout atlasPanel(){LinearLayout p=col();p.setBackground(atlasGlass(15,0xff213d63));p.setPadding(dp(9),dp(7),dp(9),dp(7));p.setMinimumHeight(dp(!compact()&&getResources().getConfiguration().screenHeightDp>=760?76:60));p.setGravity(Gravity.CENTER);return p;}
 TextView atlasStat(LinearLayout r,String label,String value,int icon){
  LinearLayout tile=atlasPanel(),line=row();LinearLayout txt=col();TextView heading=mid(label,12,0xffd9e7fa,false);add(txt,heading);TextView data=mid(value,20,WHITE,true);data.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));add(txt,data);weighted(line,txt);gap(line,4);line.addView(glyph(icon,0xff62ccff),dp(30),dp(30));add(tile,line);weighted(r,tile);return data;
 }
 ProgressBar quotaBar(LinearLayout p){
  ProgressBar bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);bar.setMax(100);bar.setProgress(0);bar.setProgressTintList(ColorStateList.valueOf(CYAN));bar.setProgressBackgroundTintList(ColorStateList.valueOf(0xff18314d));p.addView(bar,new LinearLayout.LayoutParams(-1,dp(9)));return bar;
 }
 TextView quotaRow(LinearLayout p,String label){
  LinearLayout r=row();TextView val=t("—",15,WHITE,true);val.setGravity(Gravity.LEFT|Gravity.CENTER_VERTICAL);weighted(r,val);TextView title=t(label,13,MUTED,true);weighted(r,title);add(p,r);space(p,4);return val;
 }
 void progressTo(ProgressBar bar,int percent,int color){if(bar==null)return;bar.setProgressTintList(ColorStateList.valueOf(color));int value=Math.max(0,percent);if(bar.getProgress()!=value)bar.setProgress(value,motion());}
 void updateHomeQuota(){
  if(quotaVolume==null)return;
  long now=System.currentTimeMillis()/1000;
  boolean ended=SubscriptionMonitor.exhausted(quota,now);
  quotaVolume.setText(quota.total==0?"بدون سقف":bytes(quota.remaining()));
  long remaining=quota.expire>0?Math.max(0,quota.expire-now):-1;
  quotaDays.setText(quota.expire==0?"∞":remaining<0?"—":fa(""+((remaining+86399)/86400)));
  int volume=SubscriptionMonitor.percentage(quota.remaining(),quota.total);
  progressTo(volumeBar,volume,volume==0?0xffff8494:CYAN);
  boolean failed=shownQuota!=null&&shownQuota.quota==null&&shownQuota.checkedAt>=quota.updated&&book!=null&&shownQuota.id.equals(book.activeId());
  String notice=ended?(quota.total>0&&quota.remaining()==0?"حجم اشتراک تمام شده":"اعتبار اشتراک تمام شده"):checkingQuota?"در حال بررسی اشتراک…":failed?shownQuota.message:profiles.isEmpty()?"بدون اشتراک":"";
  quotaStatus.setText(notice);quotaStatus.setVisibility(notice.isEmpty()?View.GONE:View.VISIBLE);quotaStatus.setTextColor(ended?0xffff8494:MUTED);
  refreshMain.setText(checkingQuota?"در حال به‌روزرسانی…":"↻  به‌روزرسانی اشتراک");refreshMain.setEnabled(!busy&&!checkingQuota);
 }
 void home(){
  LinearLayout box=col();box.setPadding(dp(13),0,dp(13),0);content.addView(box,new LinearLayout.LayoutParams(-1,0,1));space(box,6);
  LinearLayout q=col();q.setPadding(dp(13),dp(10),dp(13),dp(8));q.setBackground(gradient(0xf012253d,0xe7081325,20,0xff47709b));add(box,q);
  LinearLayout measures=adaptive();
  LinearLayout day=col();day.setGravity(Gravity.CENTER);quotaDays=mid("—",28,WHITE,true);add(day,quotaDays);add(day,mid("روز باقی‌مانده",12,MUTED,false));weighted(measures,day);
  if(measures.getOrientation()==LinearLayout.HORIZONTAL){View separator=new View(this);separator.setBackgroundColor(0xff345779);measures.addView(separator,new LinearLayout.LayoutParams(dp(1),dp(52)));gap(measures,10);}else space(measures,6);
  LinearLayout volume=col();add(volume,t("حجم باقی‌مانده",13,MUTED,false));quotaVolume=t("—",23,WHITE,true);add(volume,quotaVolume);space(volume,5);volumeBar=quotaBar(volume);weighted(measures,volume);add(q,measures);
  space(q,8);View divider=new View(this);divider.setBackgroundColor(0xff315172);q.addView(divider,new LinearLayout.LayoutParams(-1,dp(1)));
  refreshMain=button("↻  به‌روزرسانی اشتراک",false,this::refresh);refreshMain.setBackground(new RippleDrawable(ColorStateList.valueOf(0x336edaff),bg(Color.TRANSPARENT,12,0),null));refreshMain.setTextColor(WHITE);refreshMain.setMinHeight(dp(38));refreshMain.setPadding(dp(4),dp(7),dp(4),dp(5));add(q,refreshMain);
  quotaStatus=mid("",11,MUTED,false);add(q,quotaStatus);updateHomeQuota();
  View area=new View(this);globeTouch=area;int height=getResources().getConfiguration().screenHeightDp;area.setMinimumHeight(dp(height<500?180:Math.min(290,Math.max(205,width()-110))));area.setFocusable(true);area.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);area.setOnClickListener(v->{if(orb!=null)orb.tap();toggleConnect();});box.addView(area,new LinearLayout.LayoutParams(-1,0,1));
  Runnable position=()->{if(orb==null||globeTouch!=area||area.getHeight()<=0)return;int[] a=new int[2],b=new int[2];area.getLocationOnScreen(a);orb.getLocationOnScreen(b);float radius=Math.min(orb.getWidth()*.54f,area.getHeight()*.59f);orb.wallpaper(a[0]-b[0]+area.getWidth()/2f,a[1]-b[1]+area.getHeight()/2f,radius);};
  area.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->position.run());orb.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->position.run());area.post(position);
  LinearLayout ping=row();ping.setGravity(Gravity.CENTER);ping.setPadding(dp(16),dp(10),dp(16),dp(10));ping.setBackground(gradient(0xf010233c,0xf0061325,17,0xff46729c));homePing=mid("—",20,WHITE,true);weighted(ping,homePing);View sep=new View(this);sep.setBackgroundColor(0xff345779);ping.addView(sep,new LinearLayout.LayoutParams(dp(1),dp(26)));gap(ping,12);weighted(ping,mid("پینگ",15,WHITE,true));
  LinearLayout.LayoutParams pl=new LinearLayout.LayoutParams(dp(Math.min(260,Math.max(160,width()-55))),-2);pl.gravity=Gravity.CENTER_HORIZONTAL;box.addView(ping,pl);space(box,12);
 }
 String bondDetails(){
  BondClient b=IranVpnService.bond;if(b==null)return "Bonding فعال نیست";
  b.refresh();StringBuilder text=new StringBuilder("Bonding Eco • "+fa(""+b.config.paths)+" مسیر انتخابی");
  text.append("\n"+fa("سالم: "+b.healthy.get()+" • سریع: "+b.fastHealthy.get()+" • مسیر واقعی: "+b.activeMax.get()));
  text.append("\n"+fa("جریان سریع: "+b.fastActive.get()+" • جریان فعال: "+b.paired.get()+" • بررسی: "+b.tested.get()+"/"+b.total.get()));
  for(int i=0;i<5;i++){if(b.laneTags.get(i).isEmpty())continue;text.append("\n"+bondLaneLabel(b,i)+" • "+fa("↑ "+bytes(b.up.get(i))+" ↓ "+bytes(b.down.get(i))));}return text.toString();
 }
 String sessionDetails(){
  String state=IranVpnService.state;boolean up="connected".equals(state);long start=IranVpnService.started,sec=Math.max(0,(SystemClock.elapsedRealtime()-start)/1000);
  ExitLocation l=IranVpnService.exitLocation;
  String place=l==null?"نامشخص":new Locale("",l.country).getDisplayCountry(new Locale("fa"))+" (تقریبی)";
  return IranVpnService.detail+"\nمقصد خروجی: "+place+"\n"+(up&&IranVpnService.verifiedMs>=0?"زمان برقراری: "+fa(String.format(Locale.US,"%.1f",IranVpnService.verifiedMs/1000d))+" ثانیه\n":"")+(start>0?"مدت اتصال: "+fa(String.format(Locale.US,"%02d:%02d:%02d",sec/3600,sec/60%60,sec%60))+"\n":"")+"آخرین بررسی اشتراک: "+(quota.updated>0?android.text.format.DateUtils.formatDateTime(this,quota.updated,android.text.format.DateUtils.FORMAT_SHOW_DATE|android.text.format.DateUtils.FORMAT_SHOW_TIME):"—");
 }
 void logsPage(){
  LinearLayout p=page("لاگ اتصال");LinearLayout session=card(p,PANEL,20);heading(session,"وضعیت اتصال","");logSession=t(sessionDetails(),13,WHITE,false);add(session,logSession);space(p,10);
  LinearLayout b=card(p,PANEL,20);heading(b,"وضعیت مسیرها","اطلاعات زنده و شمارنده‌های واقعی");logBond=t(bondDetails(),13,MUTED,false);logBond.setTextIsSelectable(true);add(b,logBond);space(p,10);
  LinearLayout l=card(p,PANEL,20);heading(l,"رویدادهای اتصال","بدون نمایش لینک، توکن یا اطلاعات احراز هویت");logsText=t("",13,WHITE,false);logsText.setTextIsSelectable(true);add(l,logsText);space(l,10);add(l,button("پاک کردن لاگ",false,()->{IranVpnService.clearLogs();updateStatus();}));
 }
 void updateStatus(){
  syncQuota();updateLiveLabel();updateHomeQuota();
  if(tab==10)updateSmartPreview();
  if(logsText!=null){String log=IranVpnService.logs();String value=log.isEmpty()?"هنوز رویدادی ثبت نشده":log;if(!value.contentEquals(logsText.getText()))logsText.setText(value);String bond=bondDetails();if(!bond.contentEquals(logBond.getText()))logBond.setText(bond);String session=sessionDetails();if(logSession!=null&&!session.contentEquals(logSession.getText()))logSession.setText(session);}
  if(orb==null||globeTouch==null)return;
  String s=IranVpnService.pendingConfig!=null&&!active()?"starting":IranVpnService.state;boolean up=s.equals("connected");boolean live=active()||IranVpnService.pendingConfig!=null;
  orb.state(checkingQuota&&!live?"starting":s);orb.location(up||live?IranVpnService.exitLocation:null);
  globeTouch.setEnabled(!checkingQuota&&!s.equals("stopping"));globeTouch.setContentDescription(up?"متصل؛ برای قطع اتصال لمس کنید":live?"در حال اتصال؛ برای لغو لمس کنید":"برای اتصال VPN کره زمین را لمس کنید");
  if(up&&resumed&&!oldState.isEmpty()&&!s.equals(oldState))globeTouch.performHapticFeedback(HapticFeedbackConstants.CONFIRM);oldState=s;
  if(homePing!=null){homePing.setText(up&&IranVpnService.latencyMs>=0?fa(IranVpnService.latencyMs+" ms"):"—");homePing.setTextColor(up?CONNECTED:WHITE);}
 }
 LinearLayout page(String heading){LinearLayout p=pad(content,16);add(p,t(heading,27,WHITE,true));space(p,7);View line=new View(this);line.setBackground(gradient(0xff0b1528,0xff378af8,4,0));add(p,line);line.getLayoutParams().height=dp(3);space(p,18);return p;}
 void refresh(){if(active()){checkQuota(false);return;}if(!source.isEmpty())importData(source,true);else importDialog();}
 void usage(){
  LinearLayout p=page("آمار مصرف");balance(p);space(p,14);
  LinearLayout c=card(p,PANEL,19),r=adaptive();heading(c,"جزئیات ترافیک","مقادیر اعلام‌شده از پنل اشتراک");metric(r,"دانلود",bytes(quota.download),WHITE);metric(r,"آپلود",bytes(quota.upload),WHITE);metric(r,"حجم کل",bytes(quota.total),MINT);add(c,r);
  space(c,16);add(c,t("آخرین دریافت اطلاعات",13,MUTED,false));add(c,t(quota.updated>0?android.text.format.DateUtils.formatDateTime(this,quota.updated,android.text.format.DateUtils.FORMAT_SHOW_DATE|android.text.format.DateUtils.FORMAT_SHOW_TIME):"—",15,WHITE,true));
  space(p,14);add(p,button(source.isEmpty()?"ورود لینک اشتراک":"به‌روزرسانی اشتراک",true,this::refresh));space(p,14);
  add(p,t("حجم قبل از اتصال و هر ۱۰ دقیقه در سرویس VPN بررسی می‌شود؛ خط تیره یعنی پنل مقدار را اعلام نکرده. هنگام اتصال به‌روزرسانی فقط حجم و اعتبار را تغییر می‌دهد.",13,MUTED,false));
 }
 Spinner options(LinearLayout box,String title,String[] names,int current){
  add(box,t(title,14,WHITE,true));Spinner sp=new Spinner(this);
  ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,names);
  adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);sp.setAdapter(adapter);
  sp.setSelection(current);sp.setMinimumHeight(dp(48));add(box,sp);space(box,10);return sp;
 }
 TextView smartNetwork,smartMtu,smartInterval,smartReason,smartApplied;Switch smartSwitch;Spinner manualMtu,manualMinutes;
 long lastSmartPreview;
 void connectionOptions(){go(10);}
 void updateSmartPreview(){
  if(smartNetwork==null||smartSwitch==null)return;
  long now=SystemClock.elapsedRealtime();if(lastSmartPreview!=0&&now-lastSmartPreview<1800)return;lastSmartPreview=now;
  AdaptiveNetwork.Snapshot snapshot=AdaptiveNetwork.read(this);AdaptiveNetwork.Tuning recommended=AdaptiveNetwork.recommend(snapshot);
  boolean smart=smartSwitch.isChecked();AdaptiveNetwork.Tuning tune=smart?recommended:AdaptiveNetwork.manual(new int[]{1280,1400,1500}[Math.max(0,manualMtu.getSelectedItemPosition())],new int[]{1,5,10}[Math.max(0,manualMinutes.getSelectedItemPosition())]);
  smartNetwork.setText(snapshot.label()+" • "+(snapshot.kind==AdaptiveNetwork.Kind.NONE?"نامشخص":snapshot.metered?"حجمی":"بدون محدودیت حجمی گزارش‌شده"));
  smartNetwork.setTextColor(snapshot.kind==AdaptiveNetwork.Kind.NONE?GOLD:CYAN);
  smartMtu.setText(fa(""+tune.mtu));smartInterval.setText(fa(tune.minutes+" دقیقه"));
  smartReason.setText(tune.reason+"\n"+(snapshot.validated?"شبکه توسط اندروید تأیید شده":"اعتبار اینترنت توسط اندروید تأیید نشده؛ حالت محافظه‌کارانه"));
  AdaptiveNetwork.Tuning current=IranVpnService.appliedTuning;
  smartApplied.setText(active()&&current!=null?"اتصال فعلی: MTU "+fa(""+current.mtu)+" • "+fa(current.minutes+" دقیقه")+"\nمقادیر جدید هنگام اتصال بعدی اعمال می‌شوند.":"تنظیمات در اتصال بعدی اعمال می‌شوند.");
 }
 String bondLaneLabel(BondClient b,int i){String tag=b.laneTags.get(i);int index=-1;try{if(tag.equals("proxy"))index=b.selected;else if(tag.startsWith("node-"))index=Integer.parseInt(tag.substring(5));}catch(Exception ignored){}String name=index>=0&&index<profiles.size()?profiles.get(index).label:"مسیر "+fa(""+(i+1));long ping=b.pings.get(i);return name+(ping>0?" • "+fa(""+ping)+" ms":"")+" • "+b.laneStatus.get(i);}
 void bondSettings(LinearLayout p){
  if(!"eco".equals(currentTier())||book==null)return;
  LinearLayout c=card(p,PANEL,22);accent(c,R.drawable.atlas_signal,"IranPro Bonding • آزمایشی","تجمیع ۲ تا ۵ مسیر TCP • Cloudflare WSS",CYAN);space(c,8);
  final String id=book.activeId();JSONObject saved=null;try{saved=ProfileStore.loadBond(this,id);}catch(Exception e){add(c,t("خواندن تنظیمات امن ناموفق بود",12,GOLD,false));return;}
  EditText host=new EditText(this);field(host);host.setTextColor(WHITE);host.setHintTextColor(MUTED);host.setText(saved==null?"bot1.iranpro1.site":saved.optString("host"));host.setSingleLine(true);host.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);host.setTextDirection(View.TEXT_DIRECTION_LTR);add(c,t("دامنه سرور",13,WHITE,false));add(c,host);space(c,6);
  EditText port=new EditText(this);field(port);port.setTextColor(WHITE);port.setText(""+(saved==null?443:"wss".equals(saved.optString("transport"))?saved.optInt("port",443):443));port.setSingleLine(true);port.setInputType(InputType.TYPE_CLASS_NUMBER);add(c,t("پورت WSS",13,WHITE,false));add(c,port);space(c,6);
  EditText token=new EditText(this);field(token);token.setTextColor(WHITE);token.setHintTextColor(MUTED);token.setHint(saved==null?"کلید ۶۴ کاراکتری":"کلید ذخیره شده؛ برای تغییر وارد کنید");token.setSingleLine(true);token.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);add(c,t("کلید دسترسی آزمایشی",13,WHITE,false));add(c,token);space(c,6);
  add(c,t("تعداد مسیرهای Bonding (دستی)",14,WHITE,true));space(c,4);
  RadioGroup countGroup=new RadioGroup(this);countGroup.setOrientation(RadioGroup.HORIZONTAL);countGroup.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);int savedCount=saved==null?5:Math.max(2,Math.min(5,saved.optInt("paths",saved.optBoolean("speed",false)?5:2)));final int[] wanted={savedCount};
  for(int n=2;n<=5;n++){RadioButton choice=new RadioButton(this);choice.setId(View.generateViewId());choice.setText(fa(""+n));choice.setTextColor(WHITE);choice.setTextSize(15);choice.setMinHeight(dp(48));choice.setTag(n);countGroup.addView(choice,new RadioGroup.LayoutParams(0,dp(52),1));if(n==savedCount)countGroup.check(choice.getId());}countGroup.setOnCheckedChangeListener((g,checked)->{View v=g.findViewById(checked);if(v!=null)wanted[0]=(Integer)v.getTag();});add(c,countGroup);add(c,t("حالت حداکثر سرعت با Relay ۰.۴ فعال می‌شود؛ Relay ۰.۲ و ۰.۳ نیز پشتیبانی می‌شوند. انتخاب دستی حتی با ذخیره باتری حفظ می‌شود؛ مصرف بیشتر ممکن است. در صورت محدودیت شبکه یا ظرفیت، مسیرهای کمتری استفاده می‌شوند.",12,MUTED,false));space(c,6);
  final JSONObject existing=saved;int[] pair=BondClient.nodes(profiles,selected);
  add(c,t(pair==null?"کانفیگ Eco پیدا نشد":"انتخاب خودکار از "+fa(""+pair.length)+" کانفیگ؛ تست دسترسی WSS قبل از انتخاب",12,MUTED,false));space(c,6);
  add(c,t("فقط TCP پورت ۸۰ و ۴۴۳؛ UDP و سایر ارتباط‌ها با روش معمول. در صورت شکست راه‌اندازی، ارتباط جدید از مسیر معمول Eco عبور می‌کند و IP خروجی ممکن است تغییر کند. قطع مسیر وسط انتقال ممکن است ارتباط را قطع کند. کلید فقط برای آزمون خصوصی است.",12,MUTED,false));space(c,8);
  add(c,button(saved==null?"فعال‌سازی Bonding":"ذخیره تنظیمات Bonding",true,()->{
   if(!accountReady())return;if(BondClient.nodes(profiles,selected)==null){toast("کانفیگ Eco پیدا نشد");return;}
   try{String key=token.getText().toString().trim();if(key.isEmpty()&&existing!=null)key=existing.optString("token");BondClient.Config cfg=new BondClient.Config(host.getText().toString(),Integer.parseInt(port.getText().toString()),key,wanted[0]);
    ProfileStore.saveBond(this,id,cfg.json());token.setText("");toast("برای اتصال بعدی فعال شد");go(0);
   }catch(Exception e){toast("دامنه، پورت و کلید ۶۴ کاراکتری را بررسی کنید");}
  }));
  if(saved!=null){space(c,6);add(c,button("خاموش کردن Bonding",false,()->{if(!accountReady())return;try{ProfileStore.saveBond(this,id,null);go(0);toast("Bonding خاموش شد");}catch(Exception e){toast("ذخیره ناموفق بود");}}));}
  space(p,12);
 }
 void settingsPage(){
  LinearLayout p=page("تنظیمات اتصال");SharedPreferences pref=getPreferences(0);
  LinearLayout hero=card(p,PANEL,24);accent(hero,R.drawable.shieldline,"بهینه‌سازی هوشمند","بر اساس شبکه، MTU و شرایط گزارش‌شده توسط گوشی",CYAN);space(hero,12);
  smartSwitch=new Switch(this);smartSwitch.setText("تنظیم خودکار اتصال");smartSwitch.setTextColor(WHITE);smartSwitch.setTextSize(15);smartSwitch.setChecked(pref.getBoolean("smartConnection",true));smartSwitch.setMinHeight(dp(52));add(hero,smartSwitch);space(hero,10);
  smartNetwork=t("در حال تشخیص شبکه…",16,CYAN,true);add(hero,smartNetwork);space(hero,10);
  LinearLayout stats=adaptive();smartMtu=metric(stats,"اندازه بسته (MTU)","—",CYAN);smartInterval=metric(stats,"تست خودکار سرور","—",CONNECTED);add(hero,stats);space(hero,10);
  smartReason=t("",13,MUTED,false);add(hero,smartReason);space(hero,10);smartApplied=t("",13,GOLD,false);add(hero,smartApplied);space(p,12);
  LinearLayout manual=card(p,PANEL,22);heading(manual,"تنظیمات پیشرفته","با خاموش کردن حالت هوشمند، کنترل دستی MTU و فاصله تست فعال می‌شود.");
  Spinner dns=options(manual,"DNS رمزگذاری‌شده داخل تونل",new String[]{"Cloudflare 1.1.1.1","Google 8.8.8.8"},pref.getBoolean("google",false)?1:0);
  int mtu=pref.getInt("mtu",1400),mins=pref.getInt("minutes",5);
  manualMtu=options(manual,"اندازه بسته (MTU)",new String[]{"1280","1400","1500"},mtu==1280?0:mtu==1500?2:1);
  manualMinutes=options(manual,"فاصله تست سرور در حالت خودکار",new String[]{"۱ دقیقه","۵ دقیقه","۱۰ دقیقه"},mins==1?0:mins==10?2:1);
  manualMtu.setEnabled(!smartSwitch.isChecked());manualMinutes.setEnabled(!smartSwitch.isChecked());
  smartSwitch.setOnCheckedChangeListener((b,on)->{manualMtu.setEnabled(!on);manualMinutes.setEnabled(!on);lastSmartPreview=0;updateSmartPreview();});
  AdapterView.OnItemSelectedListener update=new AdapterView.OnItemSelectedListener(){public void onItemSelected(AdapterView<?> parent,View v,int pos,long id){lastSmartPreview=0;updateSmartPreview();}public void onNothingSelected(AdapterView<?> p){}};
  manualMtu.setOnItemSelectedListener(update);manualMinutes.setOnItemSelectedListener(update);
  space(p,12);LinearLayout tuning=card(p,PANEL,22);accent(tuning,R.drawable.stats,"بهینه‌سازی انتقال","MUX و فرگمنت",CYAN);space(tuning,10);
  Spinner mux=options(tuning,"MUX حساب فعال",new String[]{"خودکار (اعلام سرور)","خاموش","فعال برای سرور سازگار"},Math.min(2,Math.max(0,pref.getInt(muxPreference(),0))));
  add(tuning,t("فعال‌سازی دستی فقط وقتی مناسب است که سرور از sing-box MUX پشتیبانی کند.",12,MUTED,false));
  CheckBox fragment=new CheckBox(this);fragment.setText("فرگمنت خودکار TLS برای Eco");fragment.setTextColor(WHITE);fragment.setMinHeight(dp(48));fragment.setChecked(pref.getBoolean("ecoFragment",true));add(tuning,fragment);
  add(tuning,t("برای اشتراک Eco و TLS سازگار؛ تغییرات در اتصال بعدی اعمال می‌شوند.",12,MUTED,false));
  space(p,12);bondSettings(p);LinearLayout routing=card(p,PANEL,22);accent(routing,R.drawable.link,"قوانین مسیریابی","فقط با انتخاب خودتان تغییر می‌کنند.",MINT);space(routing,8);
  CheckBox local=new CheckBox(this);local.setText("دسترسی مستقیم به شبکه محلی");local.setTextColor(WHITE);local.setMinHeight(dp(48));local.setChecked(pref.getBoolean("lan",false));add(routing,local);
  add(routing,t("مقصدهای خصوصی مثل مودم و چاپگر خارج از تونل می‌روند.",13,MUTED,false));
  CheckBox region=new CheckBox(this);region.setText("ارسال مستقیم دامنه‌های .ir");region.setTextColor(WHITE);region.setMinHeight(dp(48));region.setChecked(pref.getBoolean("iran",false));add(routing,region);
  add(routing,t("فقط دامنه‌های .ir، نه تمام IPهای ایران. این ترافیک خارج از تونل است.",13,MUTED,false));space(p,12);
  add(p,button("ذخیره تنظیمات",true,()->{pref.edit().putInt(muxPreference(),Math.max(0,mux.getSelectedItemPosition())).putBoolean("ecoFragment",fragment.isChecked()).putBoolean("smartConnection",smartSwitch.isChecked()).putBoolean("iran",region.isChecked()).putBoolean("lan",local.isChecked()).putBoolean("google",dns.getSelectedItemPosition()==1).putInt("mtu",new int[]{1280,1400,1500}[Math.max(0,manualMtu.getSelectedItemPosition())]).putInt("minutes",new int[]{1,5,10}[Math.max(0,manualMinutes.getSelectedItemPosition())]).apply();toast("تنظیمات برای اتصال بعدی ذخیره شد");go(0);}));
  space(p,8);add(p,t("تشخیص شبکه از اطلاعات محلی اندروید انجام می‌شود و تست سرعت خودکار ندارد.",12,MUTED,false));lastSmartPreview=0;updateSmartPreview();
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
 void privacy(){new AlertDialog.Builder(this).setTitle("حریم خصوصی").setMessage("اشتراک روی دستگاه رمزگذاری می‌شود. برای ترسیم مسیر، پس از اتصال IP خروجی VPN از سرویس موقعیت‌یابی ipwho.is بررسی می‌شود؛ موقعیت تقریبی است و GPS گوشی ارسال نمی‌شود. در حالت خودکار، هسته برای انتخاب سرور به www.gstatic.com درخواست می‌فرستد. بررسی اینترنت و تست پینگ از همین نشانی استفاده می‌کند. تست سرعت اختیاری حدود ۵ مگابایت به speed.cloudflare.com منتقل می‌کند و از کانفیگ انتخاب‌شده عبور می‌کند. رسید فقط پس از انتخاب و ثبت شما برای پنل فروش ارسال می‌شود.").setPositiveButton("بستن",null).show();}
 void account(){
  LinearLayout p=page("حساب");LinearLayout c=card(p,PANEL,20);heading(c,"اشتراک‌های من","");
  if(book==null||book.accounts().length()==0){add(c,t("هنوز اشتراکی ثبت نشده",14,MUTED,false));}
  else for(int i=0;i<book.accounts().length();i++){
   JSONObject a=book.accounts().optJSONObject(i);if(a==null)continue;String id=a.optString("id"),tier=a.optString("tier","unknown");boolean chosen=id.equals(book.activeId());
   LinearLayout line=row();line.setPadding(dp(6),dp(9),dp(6),dp(9));TextView mark=mid(chosen?"●":"○",20,chosen?CYAN:MUTED,true);line.addView(mark,dp(32),-2);gap(line,7);
   LinearLayout info=col();add(info,t(a.optString("name"),16,WHITE,true));add(info,t(AccountBook.tierLabel(tier)+(chosen?" • فعال":""),12,MUTED,false));weighted(line,info);add(c,line);atlasTap(line,()->{if(!chosen)switchAccount(id);else manageAccount(id,tier);},"اشتراک "+a.optString("name")+(chosen?"، فعال":""));space(c,4);
  }
  space(c,8);add(c,button("افزودن اشتراک",false,this::importDialog));space(p,12);
  menuItem(p,R.drawable.stats,"لاگ اتصال","وضعیت اتصال، زمان و مسیرهای Bonding",false,()->go(11));
  menuItem(p,R.drawable.chat,"پشتیبانی","راهنمایی و ارتباط",false,()->go(2));
  menuItem(p,R.drawable.atlas_sliders,"تنظیمات اتصال","تنظیمات هوشمند، مسیر و Bonding",false,this::connectionOptions);
  menuItem(p,R.drawable.shieldline,"مسیریابی برنامه‌ها","انتخاب برنامه‌ها",false,this::appRouting);
  menuItem(p,R.drawable.cart,"خرید اشتراک","Eco و Elite",false,()->go(5));
  menuItem(p,R.drawable.cart,"سفارش‌های من","پیگیری رسید",false,this::showOrders);
  menuItem(p,R.drawable.shieldline,"حریم خصوصی","اطلاعات و مجوزها",false,this::privacy);
  space(p,10);add(p,mid("IranPro One • Beta 26 • Native Core\nsing-box 1.14.11  /  GPL-3.0-or-later\nEarth imagery: NASA Earth Observatory",12,MUTED,false));
 }
 void manageAccount(String id,String tier){
  new AlertDialog.Builder(this).setTitle("مدیریت اشتراک").setItems(new String[]{"کانفیگ‌های حساب","به‌روزرسانی حساب","نوع اشتراک: "+AccountBook.tierLabel(tier),"حذف اشتراک"},(d,w)->{
   if(w==0)serverDialog();else if(w==1)refresh();else if(w==2){if(!accountReady())return;new AlertDialog.Builder(this).setTitle("نوع اشتراک").setItems(new String[]{"شخصی / نامشخص","IranPro Eco","IranPro Elite"},(a,b)->setAccountTier(id,new String[]{"unknown","eco","elite"}[b])).show();}else deleteAccount(id);
  }).show();
 }

 void share(String text,Uri file){
  Intent send=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,text);
  if(file!=null){String mime=getContentResolver().getType(file);if(mime==null||!Arrays.asList("image/jpeg","image/png","image/webp","application/pdf").contains(mime)){toast("نوع فایل پشتیبانی نمی‌شود");return;}send.setType(mime).putExtra(Intent.EXTRA_STREAM,file).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);send.setClipData(ClipData.newUri(getContentResolver(),"receipt",file));}
  try{startActivity(Intent.createChooser(send,"انتخاب گیرنده"));}catch(Exception e){toast("برنامه‌ای برای اشتراک‌گذاری پیدا نشد");}
 }
 void support(){
  LinearLayout p=page("پشتیبانی");LinearLayout c=card(p,PANEL,20);accent(c,R.drawable.chat,"پیام به پشتیبانی","برای راهنمایی درباره اتصال یا اشتراک",CYAN);space(c,9);
  EditText f=new EditText(this);supportField=f;f.setText(draft);f.setGravity(Gravity.RIGHT|Gravity.TOP);f.setTextDirection(View.TEXT_DIRECTION_RTL);f.setHint("مشکل اتصال یا سؤال درباره اشتراک");f.setTextSize(15);f.setMinLines(4);f.setMaxLines(8);f.setHintTextColor(MUTED);f.setTextColor(WHITE);field(f);add(c,f);space(c,10);
  add(c,button("انتخاب گیرنده و ارسال پیام",true,()->{String msg=f.getText().toString().trim();if(msg.length()<2){toast("پیام را وارد کنید");return;}share("IranPro One • پشتیبانی\n"+msg,null);}));
  space(c,10);add(c,t("لینک خصوصی اشتراک یا رمزتان را در پیام ننویسید. این پیام به‌صورت تیکت در پنل ثبت نمی‌شود.",12,MUTED,false));space(p,14);add(p,button("کانال رسمی ایران‌پرو",false,this::openChannel));
 }
 String product(){return elite?"IranPro Elite":"IranPro Eco";}
 String term(){return fa(""+plan)+" ماهه";}
 void choice(LinearLayout row,boolean vip){
  boolean chosen=elite==vip;int color=vip?GOLD:MINT;
  LinearLayout c=col();c.setPadding(dp(6),dp(17),dp(6),dp(14));c.setGravity(Gravity.CENTER);c.setBackground(bg(chosen?0xff14345c:PANEL,20,chosen?color:BORDER));
  c.addView(glyph(vip?R.drawable.crown:R.drawable.leaf,color),dp(38),dp(38));space(c,9);add(c,mid(vip?"IranPro Elite":"IranPro Eco",17,WHITE,true));space(c,9);
  add(c,mid(vip?"سرویس ویژه":"سرویس اقتصادی",13,color,true));space(c,9);add(c,mid(vip?"مسیر اختصاصی":"استفاده روزمره",12,WHITE,false));space(c,15);
  TextView mark=mid(chosen?"✓  انتخاب شده":"انتخاب",12,chosen?NAVY:MUTED,true);mark.setBackground(bg(chosen?color:PANEL2,14,0));mark.setPadding(0,dp(7),0,dp(7));add(c,mark);
  c.setFocusable(true);c.setSelected(chosen);c.setContentDescription((vip?"IranPro Elite":"IranPro Eco")+(chosen?"، انتخاب شده":"، انتخاب سرویس"));c.setOnClickListener(v->{press(c);elite=vip;receipt=null;render();});weighted(row,c);
 }
 JSONArray catalog=new JSONArray();JSONObject salePlan;boolean catalogBusy=false,salesBusy=false;String catalogError="";
 void refreshCatalog(){
  if(catalogBusy)return;catalogBusy=true;catalogError="";if(tab==5)render();
  worker.execute(()->{try{JSONArray fresh=SalesApi.plans();ui.post(()->{if(destroyed)return;catalog=fresh;catalogBusy=false;if(tab==5)render();});}
  catch(Exception e){ui.post(()->{if(destroyed)return;catalogBusy=false;catalogError="دریافت پلن‌ها ناموفق بود. اینترنت و نسخه پنل را بررسی کنید.";catalog=new JSONArray();if(tab==5)render();});}});
 }
 String planDetails(JSONObject p){return fa(p.optString("gb")+" GB  •  "+p.optInt("days")+" روز  •  "+p.optLong("price")+" تومان");}
 void buy(){
  LinearLayout p=page("خرید اشتراک");heading(p,"سرویس خود را انتخاب کنید","پلن‌های فعال ایران‌پرو");LinearLayout r=adaptive();choice(r,false);gap(r,10);choice(r,true);add(p,r);
  space(p,14);add(p,button(catalogBusy?"در حال دریافت پلن‌ها…":"تازه‌سازی پلن‌ها",false,this::refreshCatalog));space(p,10);
  if(!catalogError.isEmpty())add(p,t(catalogError,14,GOLD,false));
  int found=0;
  for(int i=0;i<catalog.length();i++){JSONObject item=catalog.optJSONObject(i);if(item==null||!item.optString("tier").equals(elite?"Elite":"Eco"))continue;found++;
   LinearLayout c=card(p,PANEL,20);accent(c,elite?R.drawable.crown:R.drawable.leaf,item.optString("name"),elite?"IranPro Elite":"IranPro Eco",elite?GOLD:CYAN);space(c,12);
   LinearLayout details=adaptive();metric(details,"حجم",fa(item.optString("gb")+" GB"),CYAN);metric(details,"اعتبار",fa(item.optInt("days")+" روز"),WHITE);add(c,details);space(c,10);
   add(c,t(fa(String.format(Locale.US,"%,d",item.optLong("price")))+" تومان",21,WHITE,true));space(c,12);
   add(c,button("انتخاب و ثبت سفارش",true,()->{salePlan=item;receipt=null;go(6);}));
   space(p,10);
  }
  if(found==0&&!catalogBusy&&catalogError.isEmpty())add(p,t("پلنی برای این سرویس ثبت نشده است.",14,MUTED,false));
  space(p,10);add(p,button("پیگیری سفارش‌های من",false,this::showOrders));space(p,10);add(p,button("کانال رسمی ایران‌پرو",false,this::openChannel));
 }
 JSONArray savedOrders(){try{return new JSONArray(getPreferences(0).getString("salesOrders","[]"));}catch(Exception e){return new JSONArray();}}
 void saveOrder(JSONObject order)throws Exception{
  JSONArray arr=savedOrders();JSONArray next=new JSONArray();next.put(order);for(int i=0;i<arr.length()&&next.length()<50;i++){JSONObject x=arr.optJSONObject(i);if(x!=null&&!x.optString("id").equals(order.optString("id")))next.put(x);}
  if(!getPreferences(0).edit().putString("salesOrders",next.toString()).commit())throw new IOException("Order storage");
 }
 String shortId(String id){return id.substring(0,Math.min(id.length(),8));}
 void showOrders(){go(9);}
 JSONObject findOrder(String id){JSONArray a=savedOrders();for(int i=0;i<a.length();i++){JSONObject x=a.optJSONObject(i);if(x!=null&&id.equals(x.optString("id")))return x;}return null;}
 static boolean needsStatus(JSONObject x){String s=x.optString("status","unknown");return s.equals("pending")||s.equals("processing")||s.equals("unknown")||(s.equals("fulfilled")&&!x.optBoolean("imported"));}
 static boolean canAutoImport(JSONObject x,boolean empty,boolean idle){return idle&&"fulfilled".equals(x.optString("status"))&&!x.optBoolean("imported");}
 String statusLabel(String s){switch(s){case "fulfilled":return "اشتراک صادر شد";case "pending":return "در انتظار تأیید رسید";case "processing":return "در حال صدور اشتراک";case "rejected":return "رسید رد شد";case "failed":return "خطای صدور";case "uncertain":return "نیازمند بررسی مدیر";default:return "در انتظار دریافت وضعیت";}}
 int statusColor(String s){return s.equals("fulfilled")?CONNECTED:s.equals("rejected")||s.equals("failed")?0xffff929f:GOLD;}
 void ordersPage(){
  LinearLayout p=page("سفارش‌های من");LinearLayout head=card(p,PANEL,22);accent(head,R.drawable.cart,"پیگیری خرید","تأیید مدیر به‌صورت خودکار بررسی می‌شود؛ اگر اشتراکی ندارید، پس از صدور اضافه خواهد شد.",CYAN);space(head,10);add(head,button(orderChecking?"در حال بررسی…":"به‌روزرسانی وضعیت",false,()->pollOrders(null)));space(p,12);
  JSONArray a=savedOrders();if(a.length()==0){LinearLayout empty=card(p,PANEL,22);accent(empty,R.drawable.cart,"هنوز سفارشی ندارید","با خرید اشتراک Eco یا Elite شروع کنید.",MINT);space(empty,10);add(empty,button("خرید اشتراک",true,()->go(5)));return;}
  for(int i=0;i<a.length();i++){JSONObject x=a.optJSONObject(i);if(x==null)continue;String state=x.optString("status","unknown"),code=x.optString("order_code","");if(code.isEmpty()||code.equals("null"))code=shortId(x.optString("id"));LinearLayout c=card(p,PANEL,22);accent(c,R.drawable.cart,code,x.optString("name","اشتراک ایران‌پرو"),statusColor(state));space(c,10);
   TextView chip=mid(statusLabel(state),15,statusColor(state),true);chip.setBackground(bg(0xff081221,12,statusColor(state)));chip.setPadding(dp(6),dp(10),dp(6),dp(10));add(c,chip);space(c,10);
   if(x.has("gb")){LinearLayout m=adaptive();metric(m,"حجم",fa(x.optString("gb")+" GB"),CYAN);metric(m,"اعتبار",fa(x.optString("days")+" روز"),WHITE);add(c,m);space(c,8);}
   if(x.has("price"))add(c,t(fa(String.format(Locale.US,"%,d",x.optLong("price")))+" تومان",15,WHITE,true));
   LinearLayout steps=adaptive();metric(steps,"۱. رسید",state.equals("unknown")?"در انتظار":"ثبت شد",state.equals("unknown")?MUTED:CYAN);metric(steps,"۲. تأیید",state.equals("fulfilled")||state.equals("processing")?"تأیید شد":state.equals("rejected")?"رد شد":"در انتظار",statusColor(state));metric(steps,"۳. اشتراک",x.optBoolean("imported")?"اضافه شد":state.equals("fulfilled")?"آماده":"—",x.optBoolean("imported")?CONNECTED:MUTED);space(c,10);add(c,steps);space(c,10);
   if(state.equals("fulfilled"))add(c,button(x.optBoolean("imported")?"دریافت دوباره اشتراک":"فعال‌سازی اشتراک",true,()->pollOrders(x)));
   else add(c,button("بررسی وضعیت سفارش",false,()->pollOrders(x)));space(p,10);
  }
  add(p,button("خرید اشتراک جدید",false,()->go(5)));
 }
 void pollOrders(JSONObject manual){
  if(destroyed||!resumed||orderChecking||salesBusy||busy)return;
  JSONArray arr=savedOrders();ArrayList<JSONObject> eligible=new ArrayList<>();for(int i=0;i<arr.length();i++){JSONObject x=arr.optJSONObject(i);if(x!=null&&needsStatus(x)&&(!"fulfilled".equals(x.optString("status"))||!orderLinks.containsKey(x.optString("id"))||(!active()&&!busy&&!testing&&!liveInFlight)))eligible.add(x);}
  ArrayList<JSONObject> batch=new ArrayList<>();if(manual!=null)batch.add(manual);else if(!eligible.isEmpty()){int n=Math.min(3,eligible.size());for(int i=0;i<n;i++)batch.add(eligible.get((orderCursor+i)%eligible.size()));orderCursor=(orderCursor+n)%eligible.size();}
  if(batch.isEmpty())return;orderChecking=true;if(tab==9)render();
  orderWorker.execute(()->{ArrayList<JSONObject> answers=new ArrayList<>();for(JSONObject x:batch){try{answers.add(SalesApi.status(x.getString("id"),x.getString("token")));}catch(Exception ignored){}}
   ui.post(()->{if(destroyed)return;orderChecking=false;JSONObject requested=null,auto=null;String autoLink="";
    for(JSONObject answer:answers){JSONObject x=findOrder(answer.optString("id"));if(x==null)continue;try{for(String k:new String[]{"status","order_code","tier","price","gb","days","created"})if(answer.has(k)&&!answer.isNull(k))x.put(k,answer.get(k));if(answer.has("plan_name"))x.put("name",answer.optString("plan_name"));String link=answer.optString("subscription","");if("fulfilled".equals(x.optString("status"))&&!link.isEmpty()){orderLinks.put(x.optString("id"),link);if(book!=null&&book.hasSource(link))x.put("imported",true);if(manual==null&&auto==null&&canAutoImport(x,profiles.isEmpty(),!active()&&!busy&&!testing&&!liveInFlight&&resumed&&tab!=8&&tab!=6)){auto=x;autoLink=link;}}saveOrder(x);if(!salesBusy&&x.optString("id").equals(getPreferences(0).getString("salesDraftId",""))){String recoveredPlan=getPreferences(0).getString("salesDraftPlan","");getPreferences(0).edit().remove("salesDraftId").remove("salesDraftToken").remove("salesDraftPlan").commit();if(tab==6&&salePlan!=null&&recoveredPlan.equals(salePlan.optString("id"))){receipt=null;go(9);toast("سفارش قبلی ثبت شده است؛ وضعیت آن را در سفارش‌ها بررسی کنید.");}}if(manual!=null&&x.optString("id").equals(manual.optString("id")))requested=x;}catch(Exception ignored){}}
    if(tab==9)render();if(!resumed)return;if(auto!=null){importData(autoLink,false,auto,true);return;}
    if(manual!=null){if(requested==null){toast("وضعیت دریافت نشد؛ اینترنت را بررسی کنید");return;}String link=orderLinks.get(requested.optString("id"));if(link!=null&&"fulfilled".equals(requested.optString("status"))){JSONObject selectedOrder=requested;if(active()||busy||testing||liveInFlight){toast("برای افزودن اشتراک ابتدا اتصال و تست را متوقف کنید");return;}importData(link,false,selectedOrder,false);}else toast(statusLabel(requested.optString("status")));}}
   );});
 }
 void submitOrder(){
  if(salesBusy||salePlan==null||receipt==null)return;
  final JSONObject chosen=salePlan;final Uri file=receipt;final JSONObject order=new JSONObject();
  try{
   // Preserve the request identifier across retries, even after an uncertain network response.
   String draftId=getPreferences(0).getString("salesDraftId",""),draftToken=getPreferences(0).getString("salesDraftToken",""),draftPlan=getPreferences(0).getString("salesDraftPlan","");
   JSONObject prior=findOrder(draftId);if(prior!=null&&draftPlan.equals(chosen.optString("id"))&&!"unknown".equals(prior.optString("status","unknown"))){getPreferences(0).edit().remove("salesDraftId").remove("salesDraftToken").remove("salesDraftPlan").commit();receipt=null;go(9);toast("سفارش قبلی ثبت شده است؛ برای خرید جدید دوباره پلن را انتخاب کنید.");return;}
   if(!draftPlan.equals(chosen.optString("id"))||draftId.isEmpty()||draftToken.isEmpty()){draftId=UUID.randomUUID().toString();draftToken=UUID.randomUUID().toString();}
   order.put("id",draftId);order.put("token",draftToken);order.put("name",chosen.optString("name"));order.put("tier",chosen.optString("tier"));order.put("gb",chosen.opt("gb"));order.put("days",chosen.opt("days"));order.put("price",chosen.opt("price"));order.put("status","unknown");saveOrder(order);
   if(!getPreferences(0).edit().putString("salesDraftId",draftId).putString("salesDraftToken",draftToken).putString("salesDraftPlan",chosen.optString("id")).commit())throw new IOException("Draft storage");
  }catch(Exception e){toast("ذخیره شماره سفارش ممکن نشد");return;}
  salesBusy=true;render();
  worker.execute(()->{try{
   String mime=getContentResolver().getType(file);if(mime==null)mime="application/octet-stream";
   InputStream input=getContentResolver().openInputStream(file);if(input==null)throw new IOException("File");
   byte[] data=SalesApi.read(input,SalesApi.MAX_RECEIPT);JSONObject response=SalesApi.submit(order.getString("id"),order.getString("token"),chosen,data,mime);
   getPreferences(0).edit().remove("salesDraftId").remove("salesDraftToken").remove("salesDraftPlan").commit();
   ui.post(()->{if(destroyed)return;salesBusy=false;receipt=null;try{order.put("status","pending");if(!response.isNull("order_code"))order.put("order_code",response.optString("order_code"));saveOrder(order);}catch(Exception ignored){}go(9);toast("سفارش ثبت شد؛ منتظر تأیید مدیر باشید.");});
  }catch(Exception e){ui.post(()->{if(destroyed)return;salesBusy=false;if(tab==6)render();new AlertDialog.Builder(this).setTitle("ارسال رسید ناموفق").setMessage(e instanceof java.net.SocketTimeoutException?"زمان ارتباط تمام شد؛ اینترنت را بررسی کنید.":e.getMessage()==null?"ارتباط با سرور برقرار نشد.":e.getMessage()).setPositiveButton("باشه",null).show();});}});
 }
 void checkout(){
  LinearLayout p=page("سفارش و پرداخت");if(salePlan==null){add(p,button("انتخاب پلن",true,()->go(5)));return;}
  LinearLayout bill=card(p,PANEL,19);accent(bill,R.drawable.cart,"۱. خلاصه سفارش",salePlan.optString("name"),CYAN);space(bill,7);add(bill,t(planDetails(salePlan),15,WHITE,true));space(bill,12);
  add(bill,t("پرداخت آنلاین فعال نیست. شماره کارت و مبلغ را از فروشنده رسمی دریافت کنید و پس از پرداخت رسید را ثبت کنید.",14,MUTED,false));space(bill,10);add(bill,button("کانال رسمی ایران‌پرو",false,this::openChannel));
  space(p,12);LinearLayout c=card(p,PANEL,19);accent(c,R.drawable.shieldline,"۲. ثبت رسید","پس از واریز مبلغ",CYAN);space(c,12);add(c,t("کد اشتراک به‌صورت خودکار بعد از ثبت رسید تعیین می‌شود. نیازی به وارد کردن نام نیست.",14,CONNECTED,true));space(c,9);
  add(c,t("تصویر یا PDF تا ۸ مگابایت؛ تصاویر خودکار فشرده و رسید در بخش‌های کوچک ارسال می‌شود.",13,MUTED,false));space(c,10);
  add(c,button(receipt==null?"انتخاب رسید":"تغییر رسید",false,()->{Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"image/*","application/pdf"});try{startActivityForResult(pick,70);}catch(Exception e){toast("انتخاب فایل ممکن نیست");}}));
  if(receipt!=null){space(c,10);add(c,t("✓ فایل رسید انتخاب شد",14,CONNECTED,true));}
  space(c,10);TextView send=button(salesBusy?"در حال ارسال…":"۳. ثبت سفارش و ارسال رسید",true,this::submitOrder);send.setEnabled(receipt!=null&&!salesBusy);send.setAlpha(send.isEnabled()?1f:.55f);add(c,send);
  space(c,10);add(c,button("پیگیری سفارش‌های من",false,this::showOrders));
 }
}




