## Beta 19
Independent encrypted subscription accounts, migration of the existing single account, source/order deduplication, safe switching while disconnected and automatic order imports without changing the selected account. Eco TLS record fragmentation on compatible TLS nodes (no Reality/uTLS/Vision/QUIC modification). Automatic MUX honors explicitly advertised sing-box multiplex, with an opt-in compatible-server mode and off mode. No blanket server compatibility assumption.

## Beta 18
Redesigned scrollable side navigation and connection settings. Smart mode uses local Android network capabilities to select MTU and automatic server-test interval at connection start; manual control remains available. Internet verification checks adapt to metered networks during the session and wake on a change of underlying network. No automatic bandwidth tests; DNS and route exclusions stay opt-in/manual. Existing tunnel MTU changes apply at next connection, not by interrupting an active tunnel. Beta 17 receipt transport and Panel 3.2.4 compatibility are retained.

## Beta 17
Panel DNS recovery: system DNS is attempted first; if the known panel hostname fails resolution, use its owner-confirmed IPv4 address (185.179.154.166) exclusively for the sales API. HTTPS hostname, SNI and certificate validation remain intact. Existing retry and order idempotency behavior retained. Panel 3.2.4 remains compatible. If the panel changes IP, update the fallback in a future release.

## Beta 16
Receipt upload reliability: fixed Content-Length streaming, 8 KiB chunks (bounded by the existing panel limits), retry for transient DNS/network errors and HTTP 408, and adaptive 2 KiB fallback. Existing HTTPS certificate validation and order UUID/token idempotency are retained. Compatible with Panel 3.2.4; no server upgrade required.

## Beta 15
Compact welcome layout, dedicated subscription import page, enhanced connection state animations and persistent order timeline. Panel 3.2.4 assigns independent Eco-N and Elite-N codes after valid receipt submission; no customer name is required. Authenticated order status is checked every 25 seconds while open, with up to 3 pending requests per cycle; issued subscriptions import automatically when the app has no existing profile and is idle. Existing subscriptions are never silently overwritten. A user can explicitly activate another order from order history after disconnecting. No changes to VPN core.

## Beta 14 — accessible visual refresh
All eight screens use the IranPro midnight-blue theme, responsive cards, readable metrics, accessible touch targets and clear purchase/receipt steps. Verified VPN connection has a distinct soft mint accent and shield animation; pending and error states remain distinct. The connection core, panel API and low-data 20-second live ping budget remain unchanged.

Signing: the intended Beta 14 distribution uses the existing Andishe Print certificate, verified SHA-256 `DD1EB1BBBC5FC78BEE31805AD741152A759DA032F4829DF8372ED457507E20B2`. The private key is not included in this repository. Existing IranPro builds signed with another certificate require a one-time backup and uninstall before installing Beta 14. Future updates must retain the same signing key. The public development workflow builds a test APK, not a signed Beta 14 release.

# IranPro One — Android beta 1.0.0-beta.4

نسخه مستقل Native Android بر مبنای طراحی اولیه خود IranPro One (سرمه‌ای و سبز نعنایی).
این نسخه از سورس Hiddify UI استفاده نمی‌کند. هسته sing-box/libbox 1.14.11 از انتشار جامعه کاربری با SHA-256 ثابت دریافت شده است و سورس دقیق هسته و دستور ساخت آن در third_party موجود است. مجوز GPL-3.0-or-later.

## امکانات
- وارد کردن لینک اشتراک HTTPS یا لینک‌های مستقیم VLESS، VMess، Trojan و Shadowsocks (علاوه بر فهرست متنی و Base64).
- ذخیره رمزگذاری‌شده با Android Keystore، عدم پشتیبان‌گیری و عدم نمایش محتوای حساس در لاگ برنامه.
- انتخاب دستی یا خودکار (urltest هسته)، VPNService، نوتیفیکیشن دائمی، کنترل ۳۰ ثانیه‌ای اینترنت از داخل تونل.
- وضعیت «تونل فعال» با «اینترنت تأیید شد» متفاوت است.
- Eco و Elite به کانال رسمی هدایت می‌شوند. API فروش، ورود حساب، پرداخت و ثبت خودکار تیکت هنوز متصل نیست.
- پشتیبانی از برخی تنظیمات TLS/Reality و WebSocket/gRPC/HTTP/HTTPUpgrade؛ XHTTP، پلاگین‌های Shadowsocks، YAML، JSON subscription، TLS ناامن و همه حالت‌های خاص کانفیگ پشتیبانی نمی‌شوند.
- این نسخه آزمایشی است؛ نصب و اتصال واقعی روی گوشی و سرور مشتری هنوز آزمون نشده‌اند. برای استفاده تولیدی، تست نشت DNS/IPv6، قطع و وصل شبکه، سازگاری پروتکل‌ها و کارایی انجام شود.
- دانلود اولیه اشتراک با HTTPS، بررسی گواهی سیستم و محدودیت حجم انجام می‌شود. در حالت فعال VPN، وارد یا به‌روزرسانی‌کردن اشتراک مجاز نیست.
- یونیورسال، هر چهار معماری؛ Android 8 (API 26) به بالا. برنامه برای اندروید 14 target شده.

## ساخت
نیازمند JDK 17، Gradle 8.9 و Android SDK Platform 34 است.
```bash
bash fetch-libbox.sh
gradle :app:assembleDebug
```
خروجی: app/build/outputs/apk/debug/app-debug.apk
GitHub Actions workflow در مخزن موجود است. برای انتشار واقعی باید keystore دائمی خودتان را تنظیم کنید؛ APK آزمایشی با کلید تست امضا شده و برای آپدیت نسخه دیگری با امضای متفاوت ممکن است حذف نسخه قبلی لازم باشد.

## منابع هسته
third_party/NOTICE.txt شناسه و هش بسته دقیق را دارد. بایگانی سورس sing-box و مخزن اسکریپت‌های تولید AAR در third_party قرار دارند. فایل libbox.aar باینری از طریق fetch-libbox.sh دانلود می‌شود.

## تغییرات نسخه ۳
- برنامه در بسته ir.pro.iranpro.beta نصب می‌شود و نام نمایشی IranPro One Beta است. در این خروجی چهار ABI قرار گرفته‌اند.
- صفحه شروع برای دستگاه‌های بدون اشتراک باز می‌شود. از منوی بالای صفحه نیز در دسترس است.
- آمار حجم از هدر Subscription-Userinfo پنل، هنگام ورود لینک یا به‌روزرسانی خوانده می‌شود. ارقام لحظه‌ای نیستند.
- در صفحه خرید، پیام استعلام پلن و ارسال اختیاری رسید از طریق اشتراک‌گذاری اندروید انجام می‌شود. هیچ اطلاعات بانکی از پیش تعیین نشده است. ارسال به پشتیبان باید به‌صورت دستی انجام شود.
- امضای تحویلی با نسخه یونیورسال قبلی بررسی شده است. کلید امضا در بسته سورس قرار ندارد. نسخه کامپایل شده از سورس با کلید متفاوت نمی‌تواند مستقیماً جایگزین فایل امضاشده قبلی شود.
- Gradle شناسه را از applicationId در app/build.gradle می‌گیرد. APK تحویلی مستقیماً با aapt2 و javac و D8 و apksig ساخته شده است.

## Beta 4
Universal APK with adaptive layouts, portrait and landscape, and larger touch targets.
Run gradle :app:testDebugUnitTest for Android 34 Robolectric tests. Then run python3 tests/loop.py /path/to/sing-box with sing-box 1.14.11 on Linux.
The local test uses an isolated SOCKS inbound and the application-generated Shadowsocks outbound. It does not exercise Android VPN permissions, TUN, public DNS or a customer server.
Debug certificates can differ between CI builds.

## 1.0.0-beta.9 (release candidate)
Independent Java/Android client with the pinned sing-box 1.14.11 binary; no Hiddify app or core code is incorporated. Universal APK supports four ABIs. Settings now include DNS-over-HTTPS selection, MTU, automatic test interval, optional private-LAN and .ir-domain direct routing, and exclusions for selected visible launcher apps. These exclusions deliberately bypass the VPN, and default off. DNS requests continue to use the configured encrypted upstream through the VPN (proxy endpoint bootstrap uses local DNS).
Connection status measures HTTPS request latency through the Android VPN, not ICMP ping. A failed check leaves the tunnel active and retries sooner; the core's existing URLTest selects a server in automatic mode. This is not a guarantee of reconnecting all transports or surviving Android process termination.
Share-link support adds basic Hysteria2 and TUIC and imports a strict subset of sing-box JSON and Clash YAML proxy nodes. Unrecognized or unsafe nodes are skipped. The app builds its own routes; supplied routes, executable extensions, arbitrary config options, and insecure TLS are not imported.
No Xray/XHTTP, WireGuard, complete Iran GeoIP, load balancing, or production performance claims. Physical-device permission, VPN routing, leak, battery and memory tests and live customer server tests remain required. Debug signing keys may vary by CI run. A public beta is not a production-signed release.

## Beta 10 Universal
Native responsive welcome and purchase layouts, scrollable content with an accessible server tab,
ripple and entrance animations respecting Android's animation setting. Test every server's HTTPS
response time (not ICMP). Connect first, then test individual profiles or all pings; speed tests are
individual and transfer about 5 MiB through that profile to Cloudflare. Results are session-local,
not estimates. The authenticated loopback SOCKS listener is available only in the running VPN,
uses a randomly generated credential, and has explicit per-user routes with reject fallback.
Sort by name, ping, download or upload; untested values are shown as dashes.
Installation: the beta application ID remains ir.pro.iranpro.beta. Set repository Actions secrets
IRANPRO_KEYSTORE_B64, IRANPRO_STORE_PASSWORD, IRANPRO_KEY_ALIAS, IRANPRO_KEY_PASSWORD for
stable signing; absent these, CI uses the runner debug signing key. An incompatible signature
requires exporting subscription links before uninstalling the previous build. Never publish a private signing key.

## Beta 11 — electric blue
Original Android Canvas animated shield: orbital lights, pulse waves, progress arc, distinct verified lock and explicit connection text; reduced motion follows system settings. Midnight blue / electric blue branding across the native screens. Home shows VPN verification RTT and duration. Live per-node HTTPS response-time probes run only on the visible configurations page while VPN is active, with a process-wide one-at-a-time gate and at most one start every 20 seconds (3/min). Visible rows are prioritized, other profiles are rotated gradually. No automatic download/upload speed tests. Disable live probes in the configurations page. No changes to the underlying sing-box configuration or proxy protocol implementation.



