# IranPro One

کلاینت مستقل اندروید و سامانه خصوصی مدیریت فروش سرویس‌های **IranPro Eco** و **IranPro Elite**.

- اپلیکیشن: **1.0.0-beta.22** · Android 8 (API 26) به بالا
- وب‌پنل و ربات مدیریت: **V3.2.5** · Ubuntu 22.04 / 24.04
- هسته: sing-box/libbox 1.14.11 با outbound بومی IranPro Bonding

## Bonding آزمایشی فقط برای Eco
نسخه ۲۲ از outbound بومی Go برای Bonding استفاده می‌کند و واسط SOCKS را از مسیر انتقال داده حذف کرده است. پروتکل WSS و سرور ۰.۲ بدون تغییر باقی می‌مانند. [سورس و دستور ساخت هسته](native-bonding/README.md). راهنمای ارتقا و محدودیت‌ها در [bonding/README.md](bonding/README.md). کلید قبلی حفظ می‌شود، تنظیم خام TLS به WSS مهاجرت می‌کند. مسیرهای جدید در صورت شکست راه‌اندازی به Eco عادی برمی‌گردند (IP خروجی ممکن است تغییر کند). تست واقعی اینترنت کاربران بعد از نصب لازم است.

## دانلود مستقیم APK

برای گوشی‌های جدید اندروید معمولاً **ARM64** مناسب است. اگر معماری دستگاه را نمی‌دانید، Universal را نصب کنید.

| معماری پردازنده | مناسب برای | حجم (MB) | دانلود APK |
| --- | --- | ---: | --- |
| Universal | تمام معماری‌های زیر؛ حجم بیشتر | حدود 130 | [دانلود Universal](https://github.com/mehddi9964/Print/releases/download/iranpro-beta22/IranPro-One-Beta22-Universal.apk) |
| arm64-v8a | اکثر گوشی‌های جدید سامسونگ، شیائومی و دیگر برندها | حدود 30 | [دانلود ARM64](https://github.com/mehddi9964/Print/releases/download/iranpro-beta22/IranPro-One-Beta22-arm64-v8a.apk) |
| armeabi-v7a | پردازنده‌ها و سیستم اندروید ARM 32 بیتی قدیمی | حدود 30 | [دانلود ARM 32-bit](https://github.com/mehddi9964/Print/releases/download/iranpro-beta22/IranPro-One-Beta22-armeabi-v7a.apk) |
| x86_64 | بیشتر شبیه‌سازهای ۶۴ بیتی Intel/AMD | حدود 32 | [دانلود x86_64](https://github.com/mehddi9964/Print/releases/download/iranpro-beta22/IranPro-One-Beta22-x86_64.apk) |
| x86 | شبیه‌ساز یا دستگاه Intel 32 بیتی | حدود 33 | [دانلود x86](https://github.com/mehddi9964/Print/releases/download/iranpro-beta22/IranPro-One-Beta22-x86.apk) |

[صفحه انتشار APK و فایل‌های SHA-256](https://github.com/mehddi9964/Print/releases/tag/iranpro-beta22). انتشار در مخزن خصوصی امضا انجام شده است؛ برای دانلود باید با حساب دارای دسترسی به مخزن Print وارد GitHub شوید. همه خروجی‌ها یک شناسه برنامه، نسخه و گواهی امضا دارند. روی نسخه‌های هم‌امضا از Beta 14 به بعد نصب به‌صورت به‌روزرسانی انجام می‌شود. در صورت امضای متفاوت، ابتدا لینک‌های اشتراک را خارج از برنامه به‌صورت خصوصی نگه دارید.

برای بررسی معماری از ADB استفاده کنید:

```bash
adb shell getprop ro.product.cpu.abilist
```

## امکانات اپلیکیشن

- ورود و مدیریت حداکثر ۲۰ اشتراک با کانفیگ، حجم و سرور مستقل؛ تغییر حساب پس از قطع اتصال.
- VLESS، VMess، Trojan، Shadowsocks، Hysteria2 و TUIC؛ وارد کردن لینک HTTPS و زیرمجموعه ایمن JSON/YAML.
- Network Atlas: سپر IP اختصاصی، کره نقطه‌ای متحرک، مسیر نمادین نورانی و کارت‌های اشتراک؛ نمایش زمان واقعی تأیید اولیه اتصال.
- آماده‌سازی هسته بدون ترافیک قبل از اتصال، تلاش‌های اولیه کوتاه‌تر و واکنش به شبکه VPN؛ هیچ ادعای زمان ثابت برای همه سرورها وجود ندارد.
- بهینه‌سازی MTU و فاصله بررسی شبکه، انتخاب سرور دستی یا خودکار، پینگ واقعی HTTPS و تست سرعت اختیاری.
- MUX خودکار در صورت اعلام پشتیبانی سرور، حالت دستی و خاموش برای هر حساب؛ فرگمنت TLS سازگار فقط برای Eco.
- خرید پلن، ارسال خصوصی رسید به پنل، بررسی مدیر در ربات و وارد کردن خودکار اشتراک تأییدشده. هیچ پرداخت آنلاین خودکار وجود ندارد.

## وب‌پنل و ربات مدیریت

[دانلود بسته پنل V3.2.5](https://github.com/mehddi9964/Iranpro-one/releases/download/panel-v3.2.5/IranPro-One-Panel-v3.2.5.tar.gz) · [SHA-256](https://github.com/mehddi9964/Iranpro-one/releases/download/panel-v3.2.5/IranPro-One-Panel-v3.2.5.tar.gz.sha256) · [راهنمای کامل پنل](panel/README.md).

- تنظیم جداگانه Hiddify Manager API v2 برای Eco و 3x-ui برای Elite.
- پلن‌ها، سفارش‌ها، رسید، تأیید یا رد، صدور اشتراک، مشاهده مصرف، تمدید، افزایش حجم و حذف.
- ربات خصوصی مدیران؛ دریافت رسید با دکمه‌های تایید و رد؛ پنل مدیریت و SSL با Nginx.
- ثبت اتمیک تکه‌های رسید و جلوگیری از ثبت تکراری؛ تعیین وضعیت عملیات نیمه‌تمام پس از ری‌استارت بدون تکرار خودکار عملیات خارجی.

### نصب جدید (Ubuntu 22.04 / 24.04)

```bash
curl -fL https://raw.githubusercontent.com/mehddi9964/Iranpro-one/panel-v3.2.5/panel/install.sh -o install-iranpro.sh && sudo bash install-iranpro.sh
```

### به‌روزرسانی پنل موجود

```bash
curl -fL https://raw.githubusercontent.com/mehddi9964/Iranpro-one/panel-v3.2.5/panel/update.sh -o update-iranpro.sh && sudo bash update-iranpro.sh
```

اسکریپت ارتقا پشتیبان خصوصی تهیه و SHA-256 بسته را بررسی می‌کند. دامنه، SSL، رمز، توکن و دیتابیس حفظ می‌شوند. در صورت شکست بررسی سلامت، فایل‌های برنامه قبلی برمی‌گردند.

### دامنه و SSL

رکورد A دامنه باید به IPv4 سرور اشاره کند. سپس `panel/setup-domain.sh` را طبق [راهنمای پنل](panel/README.md) اجرا کنید. پورت داخلی پنل فقط روی loopback باقی بماند.

## ساخت و تست توسعه‌دهندگان

نیازمند JDK 17، Gradle 8.9 و Android SDK 34:

```bash
bash fetch-libbox.sh
gradle :app:assembleDebug :app:testDebugUnitTest
python3 tests/loop.py /path/to/sing-box
```

تست پنل:

```bash
cd panel
python3 -m pip install -r requirements.txt
python3 -m unittest discover -s tests -v
python3 tests/installer_prompt.py
```

APK توسعه‌دهنده ممکن است با کلید متفاوت امضا شود؛ از آن برای جایگزینی نسخه توزیع‌شده استفاده نکنید. کلید امضا در مخزن عمومی موجود نیست.

## وضعیت آزمون و محدودیت‌ها

- تست‌های Android در Robolectric: ۷۷ چیدمان و ۷ چیدمان منو؛ مهاجرت حساب و ذخیره مستقل.
- تست محلی sing-box: اتصال، قطع و اتصال مجدد، MUX و فرگمنت TLS با بررسی گواهی.
- ۲۰ تست موفق پنل با SQLite و APIهای شبیه‌سازی‌شده و آزمون نصب‌کننده؛ سازگاری زنده با پنل‌ها و Telegram و تست روی گوشی واقعی هنوز نیازمند بررسی است.
- MUX نیازمند پشتیبانی سرور است؛ فرگمنت روی Reality/uTLS/Vision/QUIC اعمال نمی‌شود. تست سرعت دستی حدود ۵ مگابایت مصرف می‌کند. مقادیر سهمیه از اشتراک خوانده می‌شوند و الزاماً لحظه‌ای نیستند.

## مجوز

[GPL-3.0-or-later](LICENSE) · اطلاعات هسته و سورس دقیق در [third_party](third_party/). این کلاینت رابط مستقل دارد و از سورس رابط Hiddify استفاده نمی‌کند.

پشتیبانی: [کانال رسمی IranPro](https://t.me/iranpro_vpn)

## Beta 22.5 – خروجی پنل

- حالت پیش‌فرض Eco: خروجی تعیین‌شده توسط پنل؛ فعال‌سازی قدیمی Bonding به‌صورت خودکار رله مستقیم را مجاز نمی‌کند.
- Bonding مستقیم آزمایشی به انتخاب صریح کاربر وابسته است و ممکن است خروجی کشور پنل را رعایت نکند. احراز هویت و شمارش حجم همان نسخه 22.4 است.
- تنظیمات اتصال: بررسی اختیاری کشور خروجی از Cloudflare trace فقط روی شبکه VPN، بدون fallback به شبکه فیزیکی. نتیجه مربوط به همان درخواست است.
- شناسه و کلید امضا حفظ می‌شوند؛ آزمون روی سرور و گوشی واقعی لازم است.
