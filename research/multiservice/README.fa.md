# تحقیق افزودن Pinterest، X، Threads، YouTube و TikTok به Aumakua

تاریخ بررسی: ۲۰۲۶-۱۲-۱۱ — صرفاً تحقیق و طراحی؛ هیچ وابستگی، رفتار برنامه، نسخه یا انتشار تغییر نکرده است.

## نتیجهٔ اجرایی

پیشنهاد مشروط: یک قرارداد مستقل برای هر سرویس، موتور yt-dlp برای چهار سرویس Pinterest/X/YouTube/TikTok، و استخراج‌کنندهٔ اختصاصی Threads. این پیشنهاد **تأیید ادغام نیست**: مجوز توزیع، runtime اندروید، YouTube EJS/PO و تست زنده باید پیش از انتخاب قطعی حل شوند. استفاده از wrapper موجود، در کنار اعلام فعلی MIT برنامه، تصمیم حقوقی مهمی است؛ نباید بی‌سروصدا انجام شود.

سطح شواهد:
- **تأیید از سورس:** قابلیت‌ها/محدودیت‌های استخراج‌کننده‌های pin‌شده و ساختار فعلی Aumakua بررسی شدند.
- **تأیید اجرایی آفلاین:** ۲۲ بررسی مصنوعی انتخاب فرمت و تشخیص URL با yt-dlp 2026.12.06 موفق بودند؛ فایل‌های همین پوشه شامل اسکریپت و خروجی‌اند.
- **تأییدنشده:** دانلود زنده از هر پنج سرویس، کیفیت‌های واقعی یک لینک مشخص، ادغام صدا/تصویر، runtime اندروید و کارکرد روی گوشی کاربر. محیط پژوهش فقط به میزبان‌های محدود توسعه دسترسی دارد؛ هیچ درخواست دانلود زنده‌ای به سرویس‌ها اجرا نشد. نصب موفق موتور معادل کارکرد آن نیست.

## ۱. بررسی هر سرویس

| سرویس | مسیر استخراج موجود در سورس | کیفیت و چندرسانه‌ای | ریسک و رفتار لازم |
|---|---|---|---|
| Pinterest | yt-dlp: PinResource یا دادهٔ صفحه؛ `videos.video_list` و بلوک‌های story؛ امکان ارجاع به سایت میزبان | MP4/HLS و ابعاد موجود، گاهی چند صفحه/آیتم؛ وجود چند کیفیت برای همهٔ پین‌ها تضمین نیست | `pin.it` نیاز به resolve ریدایرکت دارد؛ کاور تصویر را ویدیو حساب نکنیم؛ اگر پین صرفاً لینک خارجی است، میزبان مقصد باید با رضایت/سیاست مشخص پردازش شود |
| X/Twitter | yt-dlp: guest/GraphQL، cookie/CSRF و مسیر syndication | MP4/HLS، bitrate و ابعاد؛ یک پست ممکن است چند ویدیو/GIF داشته باشد | endpointها متغیرند؛ syndication می‌تواند رسانه/متادیتای ناقص بدهد؛ خصوصی/حساس/سن‌محدود ممکن است ورود بخواهد؛ محتوای quote و صاحب اصلی با پست ورودی اشتباه نشود |
| Threads | در snapshot بررسی‌شدهٔ yt-dlp استخراج‌کننده ندارد؛ PR مربوطه بسته و ادغام‌نشده است | سورس Swift مستقل `video_versions` و carousel را می‌خواند، اما اولین URL ویدیو را انتخاب می‌کند؛ **چند کیفیت از این کد اثبات نمی‌شود** | تطبیق دقیق کد پست و کاربر، ترتیب carousel، مرز quote و ویدیوی واقعی در برابر کاور ضروری است؛ HTML عمومی ممکن است کامل نباشد |
| YouTube | yt-dlp؛ watch / youtu.be / shorts | progressive یا تصویر/صدا جدا؛ فرمت‌های مختلف، fps، HDR، codec و audio track؛ کیفیت موجود وابسته به ویدیو/دسترسی است | EJS و JS runtime برای پشتیبانی کامل؛ PO Token مسئله‌ای جدا؛ محدودیت IP/حساب/منطقه/سن و 403؛ 1080 یا 4K همیشه فایل MP4 باصدای آماده نیست |
| TikTok | yt-dlp: دادهٔ rehydration صفحه و مسیرهای جایگزین app | bitrate/PlayAddr؛ بعضی مسیرها video-only؛ downloadAddr در سورس watermarked و کم‌اولویت‌تر است | وعدهٔ همیشگی «بدون واترمارک» ندهیم؛ bytevc1 ممکن است video-only/404 باشد، bytevc2 در سورس مشکل پخش دارد؛ خطاهای اجازه/ورود/IP باید از خرابی parser جدا شوند |

### Pinterest

ورودی اصلی `/pin/<id>/` و شکل عنوان‌دار آن است؛ pin.it در آزمون آفلاین توسط PinterestIE مستقیم پذیرفته نشد، بنابراین باید کوتاه‌لینک پیش از dispatch با محدودیت ریدایرکت بررسی شود. در پین چندبخشی، برای هر آیتم فهرست فرمت جدا لازم است. اطلاعات سورس را به «original تضمینی» ترجمه نکنیم. روش cobalt بررسی‌شده اولین MP4 یا تصویر را از صفحه می‌گیرد؛ برای معماری انتخاب کیفیت کافی نیست. API رسمی Get Pin به مالک/برد مشترک و مجوزهای حساب وابسته است؛ جایگزین عمومیِ بدون احراز هویت برای هر پین نیست. [S1، S8، S13]

### X

هر دو دامنهٔ x.com و twitter.com و مسیر status، از جمله `/video/2`، مهم‌اند. باید روشن باشد کاربر آیتم مشخص را خواسته یا تمام رسانه‌های پست را. فرمت‌ها با codec/ابعاد/bitrate و حالت HLS نگه داشته شوند، نه فقط اولین URL. fallback به syndication نباید به عنوان موفقیت کامل پنهان شود. protected content با URL عمومی قابل تضمین نیست. کوکی‌ها اختیاری، محلی و مخصوص سرویس‌اند؛ ورود Instagram مجوز X نیست. [S2، S8]

### Threads

مسیرهای `.net` و `.com` شامل `/@user/post/<code>` و `/t/<code>` باید در طراحی پوشش داشته باشند؛ پذیرش نهایی به fixture و لینک زنده نیاز دارد. دو نمونهٔ واقعی بررسی شد:
1. Swift: دادهٔ JSON صفحه، تطبیق `data.media.code` و کاربر، carousel مرتب، اولویت ویدیو بر cover، رد placeholderهای Giphy؛ برای تصویر تلاش برای ابعاد اصلی یا بیشترین مساحت بدون crop. مجوز مخزن AGPL-3.0 است؛ **کپی مستقیم پیشنهاد نمی‌شود**.
2. threads-dl: Python/Playwright، DOM و شبکهٔ مرورگر؛ مجوز Apache-2.0 و نیاز به حفظ attribution. وابستگی به DOM، زبان دکمه‌ها، انتخاب پست و مرز quote شکننده است؛ حمل مرورگر روی Android هزینهٔ حافظه/حجم/حریم خصوصی دارد.

پیشنهاد: parser مستقل public HTML/JSON با fixtureهای واقعیِ حذف‌شده از اطلاعات حساس؛ مرورگر رندرشده فقط اگر نیاز واقعی در آزمایش اثبات شد. این نتیجه نه تضمین وجود JSON در تمام صفحات است نه اثبات ضرورت همیشگی مرورگر. هیچ fork یا PR بسته‌ای را پشتیبانی رسمی upstream معرفی نکنیم. [S5، S6، S7]

### YouTube

انتخاب کیفیت باید از فرمت‌های **همان لینک** ساخته شود. صدا ممکن است جدا و چندزبانه باشد؛ `bv*+ba/b` در fixture بالاترین تصویر و صدای جدا را انتخاب کرد، نه صرفاً یک URL. mux/remux معمولاً بدون encode دوباره انجام می‌شود، اما container/codec سازگار لازم است. انتخاب MP4 به‌تنهایی تضمین H.264/AAC نیست؛ AV1 داخل MP4 هم ممکن است. «بهترین کیفیت» و «بیشترین سازگاری» دو سیاست متفاوت‌اند.

موتور فعلی upstream Python 3.11+ می‌خواهد. EJS به JS runtime نیاز دارد؛ wrapper بررسی‌شده QuickJS را به فرمان اضافه می‌کند، اما این به‌تنهایی سازگاری آخرین EJS/Python/نسخهٔ موتور را ثابت نمی‌کند. PO Token با حل signature/n یکی نیست؛ ممکن است به client، context، visitor/session و video وابسته باشد. راهنمای upstream provider plugin را پیشنهاد می‌کند؛ هیچ سرویس token یا backend در Aumakua موجود نیست. گرفتن یک token ثابت و قراردادن آن در APK راه‌حل پایدار نیست. ادعای «بدون کوکی/بدون سرور همیشه کار می‌کند» معتبر نیست. DRM، خرید/اشتراک یا مجوز دسترسی را با fallback دور نزنیم. [S3، S4، S9]

API رسمی YouTube مسیر مجاز عمومی برای دانلود نیست: Developer Policies بخش III.E.1 برای API Clients دانلود/ذخیره بدون اجازهٔ کتبی و ارائهٔ پخش آفلاین را منع می‌کند؛ III.E.6 نیز scraping را محدود می‌کند. این سیاست را نباید به حکم حقوقی کلی دربارهٔ همهٔ استفاده‌ها تعمیم داد، ولی API key راه‌حل رفع محدودیت دانلود نیست. حقوق محتوا، شرایط سرویس و شیوهٔ توزیع باید جدا بررسی شوند. [S14]

### TikTok

علاوه بر `/@user/video/<id>` باید vm.tiktok.com، vt.tiktok.com و کوتاه‌لینک‌های `/t/` resolve شوند. source URL و URL فایل امضاشده حفظ شوند؛ query امضا را برای «تمیز کردن» حذف نکنیم. Referer و headerهای استخراج‌کننده به دانلود منتقل شوند. watermark metadata صریح باشد؛ اگر تنها نسخهٔ watermarkدار موجود است، به کاربر گفته شود نه اینکه با نام بدون واترمارک ذخیره شود. خطاهای 10216/10222 در سورس به اجازه/ورود و 10204 به IP مربوط‌اند؛ retry بی‌پایان درمانشان نیست. [S4]

## ۲. انتخاب کیفیت درست

در Aumakua فعلی `QualitySelector` ارتفاع را پیش از عرض معیار قرار می‌دهد. برای 720×1280، برچسب کوتاه‌ضلع 720 با سقف height=720 یکی نیست. در yt-dlp، `res` کوتاه‌ترین ضلع است و `res:720` **ترجیح** است: اگر فرمت زیر سقف نباشد، کوچک‌ترین گزینهٔ بالاتر را برمی‌گزیند. این تفاوت باید در UI و تست روشن باشد؛ عبارت «حداکثر 720» نباید به دانلود 2160 منجر شود.

پیشنهاد UX:
- «بالاترین کیفیت موجود»، «تا ردهٔ 1080/720»، و «انتخاب دستی»؛ سیاست fallback قبل از شروع روشن باشد.
- فهرست واقعی با `1080×1920 · 30fps · H.264 · صدا دارد/صدای جدا · حدود حجم`؛ حجم نامعلوم را تخمین قطعی نشان ندهیم.
- نمایش مراحل دریافت تصویر، دریافت صدا، ترکیب و ذخیره؛ فایل video-only را دانلود کامل باصدا اعلام نکنیم.
- در نبود کیفیت انتخابی، پیشنهاد نزدیک‌ترین پایین‌تر یا تأیید صریح گزینهٔ بالاتر؛ upscale ساختگی نکنیم.
- silent واقعی با خطای گم‌شدن audio فرق دارد؛ دوبله/زبان، HDR و 60fps نباید پنهانی تغییر کنند.
- انتخاب یک آیتم و کیفیت آن نباید سایر آیتم‌های carousel را حذف کند.

### آزمون آفلاین اجراشده

`offline_format_probe.py` با deny کردن `urlopen` و URLهای `.invalid` روی snapshot مشخص اجرا شد. ۱۰ مورد انتخاب فرمت و ۱۲ مورد suitability URL، مجموعاً **۲۲ موفق**:
- ترکیب تصویر 2160 و AAC جدا؛ انتخاب landscape 1080 و 720؛ نبود 1080 و انتخاب 720.
- اشتباه معنایی height filter برای portrait و انتخاب درست کوتاه‌ضلع با res.
- `res:720` روی تنها فرمت 2160 همان 2160 را برمی‌گزیند؛ hard cap نیست.
- منبع بدون صدا silent باقی می‌ماند؛ fps و انتخاب codec سازگار نتیجه را تغییر می‌دهند.
- URLهای اصلی، کوتاه‌لینک TikTok، Shorts و رد دامنهٔ مشابه مهاجم؛ pin.it نیازمند normalize است.

این‌ها تست الگوریتم upstream با دادهٔ مصنوعی‌اند، نه parser HTML واقعی، نه تست Aumakua، نه دانلود/mux/device. فرمت‌های fixture به معنی وجود واقعی آن کیفیت در سایت نیستند.

بازتولید (فقط محیط تحقیق، بدون تغییر dependency برنامه):
```sh
python3 -m pip install --no-deps --target /tmp/aumakua-ytdlp-probe \
  https://codeload.github.com/yt-dlp/yt-dlp/zip/c404ebb1d95c121005dccef65b551abe3b785cca
PYTHONPATH=/tmp/aumakua-ytdlp-probe python3 research/multiservice/offline_format_probe.py
```

## ۳. موتورهای بررسی‌شده و مسیرهای ردشده

| گزینه | مزیت | هزینه/دلیل کافی نبودن |
|---|---|---|
| yt-dlp | استخراج‌کنندهٔ چهار سرویس، انتخاب فرمت و پروتکل‌های مختلف؛ core با Unlicense | Python/native/EJS/ffmpeg، به‌روزرسانی پرتکرار؛ Threads در snapshot نیست؛ مجوز dependencyها مستقل است |
| youtubedl-android | اجرای Python و ffmpeg در Android، cancellation و updater موجود؛ QuickJS | wrapper GPLv3؛ نسخهٔ 0.18.1 prerelease؛ سازگاری runtime جدید، ELF/16KB، اندازهٔ APK و lifecycle باید آزمایش شوند |
| NewPipeExtractor | الگوی Android/Java برای YouTube و چند سرویس دیگر | GPLv3-or-later؛ مجموعهٔ پنج‌گانه را پوشش نمی‌دهد؛ زیر API33 نیاز به core desugaring ذکر شده |
| Seal / YTDLnis | نمونهٔ واقعی الگوی Android + yt-dlp، قالب کیفیت/تبدیل | برنامه‌های مرجع، نه SDK تضمینی برای Aumakua؛ کپی کد/مجوز باید بررسی شود |
| cobalt | parserهای قابل مطالعه و جداسازی سرویس | backend مجزا/هزینه/حریم خصوصی؛ AGPLv3؛ Pinterest بررسی‌شده کیفیت کامل نمی‌دهد؛ Threads در tree بررسی‌شده نبود |
| gallery-dl | تخصص رسانه/گالری | موتور واحد این درخواست نیست؛ Threads در snapshot بررسی‌شده پیدا نشد؛ مجوز و runtime جدا |
| parser کاملاً اختصاصی برای همه | کنترل کامل و بدون وابستگی به wrapper مشخص | هزینهٔ نگهداری endpoint/امضا/manifest بسیار بالا؛ بازنویسی YouTube گزینهٔ اول نیست |
| سایت‌های دانلود ناشناس | ظاهراً ادغام سریع | وابستگی غیرقابل‌کنترل، حریم خصوصی URL/کوکی، تبلیغات و شکست کیفیت؛ توصیه نمی‌شود |

**مجوز:** README فعلی Aumakua برنامه را MIT معرفی می‌کند و در ریشه فایل LICENSE مشاهده نشد. افزودن wrapper GPL و توزیع محصول یکپارچه را نمی‌توان خودکار «همچنان تماماً MIT» دانست. تعیین تعهدات copyleft، ارائهٔ source/notice، وابستگی‌های FFmpeg و مجوز build آن لازم است. MIT code می‌تواند در یک محصول با تعهدات GPL حضور داشته باشد؛ این با MIT اعلام کردن کل محصول یکی نیست. خوداجرایی Python/ProcessBuilder به‌تنهایی اثبات استثنای حقوقی نیست. تغییر مجوز یا پیاده‌سازی runtime مستقل تصمیم جداگانه با تأیید صاحب پروژه است؛ این گزارش مشاورهٔ حقوقی نیست. [S9، S10، S11، S12]

## ۴. شکاف‌های معماری فعلی و طرح پیشنهادی

این طرح اجرا نشده است:

1. `ProviderId + canonicalContentId`، تشخیص دامنه و `resolve → media items → formats → transfer plan`. Instagram provider فعلی جدا بماند؛ fallbackهای آن تخریب نشوند.
2. مدل فرمت: protocol، URL، headers مخصوص همان origin، width/height، fps، bitrate، codecs/container، audio language/channels، DRM flag، اندازهٔ معلوم/تخمینی، expiry و نیاز به mux. مدل فعلی URL/ابعاد/bitrate برای adaptive کافی نیست.
3. `TransferPlan`: progressive یا چند stream/manifest + mux policy؛ استخراج و دانلود از یک session استفاده کنند. دانلودر فعلی Referer اینستاگرام را hardcode می‌کند و قابل تعمیم مستقیم نیست. راه کم‌ریسک اولیه برای خروجی yt-dlp استفاده از downloader خودش در یک staging خصوصی است؛ واگذاری فوری همهٔ HLS/DASH به OkHttp فعلی صحیح نیست.
4. playlist/multi-entry: wrapper `getInfo` یک VideoInfo از dump-json می‌خواند؛ برای چند نتیجه/playlist قرارداد و parsing جدا لازم است. یک لینک watch دارای پارامتر list نباید بی‌اجازه کل playlist را enqueue کند.
5. اطلاعات durable صف: URL canonical و انتخاب معنایی کاربر ذخیره شود، نه اتکای دائمی به CDN URL زودمنقضی. قبل از اجرا resolve مجدد، format_id/ویژگی‌ها دوباره بررسی و تغییر به کاربر اعلام شود.
6. حفظ ownership تلاش‌ها، retry/cancel و زنجیرهٔ durable موجود؛ concurrency کم و backoff **برای هر سرویس**. یک 429 از X نباید همهٔ Instagram را متوقف کند. خطاها: login، private، age/region، deleted، rate-limit، expired URL، extractor changed، no compatible format، disk-full و mux failure.
7. فایل‌های موقت در فضای خصوصی؛ کنترل فضای آزاد برای هر دو track + فایل نهایی؛ MediaStore pending تا پایان موفق، cleanup در cancel/crash. برای محتواهای بزرگ copy مجدد/حجم اوج سنجیده شود. موفقیت فقط بعد از نهایی‌شدن فایل و بررسی track/duration ثبت شود.
8. ذخیره‌سازی فعلی `Download/Aumakua/<username>/` حفظ شود مگر تغییر با تأیید کاربر. نام کاربری سرویس‌های مختلف ممکن است یکسان باشد؛ کلید داخلی باید service-scoped باشد. sanitizer فعلی ASCII و حداکثر۳۰ کاراکتر است و برای channel ID/نام‌های دیگر کافی نیست؛ از display name خام به عنوان مسیر استفاده نشود. نام فایل/metadata باید service و content id داشته باشد تا collision ندهد.
9. archive ID فعلی mediaId/shortcode/permalink است؛ برای سرویس‌های مختلف namespace لازم است. ZIP بدون سقف تعداد و شماره‌گذاری و TXTهای مطابق حفظ شوند؛ ساختار PostInfo/آرشیو با migration واقعی توسعه یابد.
10. ورودی share text، intentهای host و parser فعلی Instagram-only هستند؛ normalize shortlink، dedup canonical و تشخیص چند URL باید service-aware شوند، بدون پذیرش دامنه‌های شبیه.

### امنیت و حریم خصوصی

- ورود اختیاری و جدا برای هر سرویس؛ کوکی/توکن در log، Room عمومی، TXT/ZIP یا گزارش خطا ثبت نشود. امکان حذف session و consent روشن؛ هیچ credential از کاربر برای این تحقیق گرفته نشده است.
- ریدایرکت محدود با host validation؛ URL با userinfo، scheme نامعتبر، loopback/private/link-local و مقصد شبکهٔ محلی رد شود. اعتبارسنجی پس از هر redirect و در برابر DNS rebinding؛ URL رسانه را هم صرفاً به خاطر قرارگرفتن در HTML قابل‌اعتماد ندانیم.
- عدم استفاده از shell با URL/نام فایل ورودی؛ argument list، process ID داخلی. wrapper برای cancellation cleanup از shell/pstree استفاده می‌کند؛ child processها و عدم تزریق باید آزمایش شوند.
- allowlist providerها؛ اجرای generic extractor و plugin دلخواه بر URL ناشناس به‌صورت پیش‌فرض خاموش. در مسیر پیشنهادی هیچ proxy عمومی یا ارسال cookie به سرویس ثالث وجود ندارد؛ اگر backend لازم شد، تصمیم/رضایت جدا لازم است.
- دادهٔ public مساوی مجوز بازنشر نیست. دسترسی private/DRM یا محدودیت حق دسترسی به عنوان خطای واضح گزارش شود، نه feature جعلی یا موفقیت با کاور.

## ۵. Android، به‌روزرسانی و نگهداری

- wrapper pin‌شده شامل Python native و مسیر QuickJS/ffmpeg است؛ README قدیمی Python3.8 را ذکر می‌کند در حالی‌که yt-dlp بررسی‌شده Python3.11+ می‌خواهد. **این اختلاف نیاز به inspect runtime واقعی دارد**؛ نه می‌توان سازگار بودن را فرض کرد نه از README به‌تنهایی ناسازگاری binary را قطعی دانست.
- برای arm64-v8a و ABIهای منتخب، همهٔ ELFها، interpreter، crypto، JS، FFmpeg و کتابخانه‌های فشرده بررسی شوند؛ 16KB page-size در emulator/device واقعی تست شود. بسته‌شدن issue #331 به‌تنهایی تأیید binary انتخابی ما نیست.
- اندازهٔ APK/split، مصرف RAM، شروع سرد، فرمت‌های بلند و هزینهٔ باتری سنجیده شود؛ aria2 برای فاز اول الزامی نیست. Media3 Transformer ابزار تبدیل محدود مبتنی بر MediaCodec است، نه استخراج‌کنندهٔ سایت و نه جایگزین همهٔ حالات FFmpeg.
- WorkManager/foreground worker، notification/cancel و service type متناسب با target SDK بررسی شوند؛ long-running به معنی اجرای نامحدود یا ایمنی از kill/quota نیست. manifest فعلی foreground download service را آماده نکرده است.
- موتور، EJS، JS runtime و ffmpeg نسخه و سازگاری مشترک داشته باشند. updater موجود را کورکورانه فعال نکنیم: channel و artifact ثابت، بررسی اصالت/امضای manifest مورداعتماد، نصب اتمیک، rollback به last-known-good و گزارش نسخه بدون اطلاعات حساس. hash از همان منبعِ دستکاری‌شده به‌تنهایی اصالت نمی‌دهد.
- کد/باینری قابل‌دانلود و محدودیت‌های کانال توزیع نیازمند بازبینی جداست؛ Play و sideload سیاست یکسانی ندارند. هیچ PAT یا secret مشترک داخل APK قرار نگیرد.
- README yt-dlp بعد از ۹۰ روز هشدار قدیمی‌بودن را توضیح می‌دهد؛ این شاهد «قفل اجباری همهٔ دانلودها در روز۹۰» نیست. plugin PO Token وابستگی جدا و سطح حمله/مجوز/نگهداری جدا دارد.
- هر آپدیت ابتدا fixture regression، نمونه‌های زندهٔ مجاز و تست اندروید را بگذراند؛ telemetry فقط با رضایت، بدون URL امضاشده/کوکی. feature flag نباید جایگزین قابلیت وعده‌داده‌شده شود؛ وضعیت خرابی واقعی شفاف نمایش داده شود. [S3، S9، S15، S16، S17]

## ۶. دروازه‌های پذیرش قبل از ادغام

1. تصمیم مجوز و مسیر runtime؛ بررسی SBOM/license تمام artifacts؛ انتخاب version pin و rollback.
2. spike محدود جدا از UI اصلی: metadata واقعی هر پنج سرویس؛ YouTube EJS و نیاز PO در شبکهٔ گوشی؛ Threads exact-post parsing. شکست با شواهد گزارش شود، نه با placeholder.
3. تست live با رسانهٔ متعلق به کاربر/مجاز: لینک اصلی و کوتاه، portrait/landscape، صدادار/silent، چندآیتمی/quote، کیفیت گمشده، حذف/خصوصی/سن/منطقه و 429/403. چند نمونهٔ public موفق تضمین کل سرویس نیست.
4. دانلود واقعی 720/1080/highest موجود YouTube با تأیید audio track، codec/duration و پخش فایل؛ HLS و adaptive؛ TikTok watermark label؛ Pinterest story/external؛ Threads carousel و quote با fixtureهای دقیق.
5. Android API29/33 و target جدید، arm64 و 16KB؛ قطع شبکه، reboot/process death، cancel هنگام mux، disk-full، URL expiry و retry بدون duplicate. بررسی MediaStore، path/owner و پاک‌سازی temporaryها.
6. regression Instagram، صف۲۰۰+، شماره‌گذاری ZIP/TXT بدون سقف، پوشه‌های username، back/navigation و تنظیم کیفیت. CI build تنها یکی از شواهد است؛ تست startup و دانلود واقعی جدا هستند.

ترتیب مهندسی پیشنهادی بعد از تأیید: ابتدا رفع ابهام مجوز/runtime و YouTube challenge (ریسک سراسری)، سپس قرارداد و fixtureهای Threads، بعد ادغام مرحله‌ای سرویس‌ها با آزمون واقعی. هیچ قابلیت درخواستی حذف نشده؛ موارد باز بالا شرط صداقت در وعدهٔ کیفیت و پایداری‌اند.

## منابع pin‌شده و منابع رسمی

لینک‌های commit برای بازتولید بررسی‌اند؛ وضعیت سایت‌ها و راهنماهای زنده می‌تواند بعداً تغییر کند.

- **S1** Pinterest extractor: https://github.com/yt-dlp/yt-dlp/blob/c404ebb1d95c121005dccef65b551abe3b785cca/yt_dlp/extractor/pinterest.py
- **S2** Twitter extractor: https://github.com/yt-dlp/yt-dlp/blob/c404ebb1d95c121005dccef65b551abe3b785cca/yt_dlp/extractor/twitter.py
- **S3** README، dependency/format/license: https://github.com/yt-dlp/yt-dlp/blob/c404ebb1d95c121005dccef65b551abe3b785cca/README.md ؛ YouTube: https://github.com/yt-dlp/yt-dlp/blob/c404ebb1d95c121005dccef65b551abe3b785cca/yt_dlp/extractor/youtube/_video.py
- **S4** TikTok: https://github.com/yt-dlp/yt-dlp/blob/c404ebb1d95c121005dccef65b551abe3b785cca/yt_dlp/extractor/tiktok.py ؛ PO guide: https://github.com/yt-dlp/yt-dlp/wiki/PO-Token-Guide ؛ JS framework: https://github.com/yt-dlp/yt-dlp/tree/c404ebb1d95c121005dccef65b551abe3b785cca/yt_dlp/extractor/youtube/jsc
- **S5** فهرست سایت‌ها: https://github.com/yt-dlp/yt-dlp/blob/c404ebb1d95c121005dccef65b551abe3b785cca/supportedsites.md ؛ Threads PR: https://github.com/yt-dlp/yt-dlp/pull/13512 (closed، mergedAt=null در زمان بررسی)
- **S6** Threads Swift: https://github.com/gin419/my-downloader/blob/112f1b73dce75b5f3a9397012f5b483831481da5/Sources/XDownloader/Services/ThreadsService.swift ؛ PR: https://github.com/gin419/my-downloader/pull/67 ؛ مجوز مخزن AGPL-3.0، تست‌های آن اجرا نشدند.
- **S7** Threads browser: https://github.com/Quidyz/threads-dl/tree/6062be8b264a7a6624820bf1ed7d416d1e88f7ab (extractor.py، page_helpers.py و LICENSE بررسی شدند؛ Apache-2.0)
- **S8** cobalt: https://github.com/imputnet/cobalt/tree/a636575b09de1fc55d9b8cd98cac88f5f2f16b42/api/src/processing/services ؛ LICENSE در همان commit: AGPLv3. gallery-dl tree: https://github.com/mikf/gallery-dl/tree/ba971ee32512958dc577c859c48f58261ea07997
- **S9** Android wrapper: https://github.com/yausername/youtubedl-android/tree/d725d5c9a18c3a99a13ee0308bf78275dc310760 ؛ release: https://github.com/yausername/youtubedl-android/releases/tag/0.18.1 ؛ issue page size: https://github.com/yausername/youtubedl-android/issues/331
- **S10** NewPipe: https://github.com/TeamNewPipe/NewPipeExtractor/tree/f2db882f8b26a696d0829cf4b3d103c328092dc6
- **S11** YTDLnis: https://github.com/deniscerri/ytdlnis/tree/8c3f0db8b0943d7721cb028e6c7d09472f618bb7 ؛ Seal: https://github.com/JunkFood02/Seal/tree/5a4f5fb920e668424b4ffffa321d36f269c2e019
- **S12** yt-dlp LICENSE: https://github.com/yt-dlp/yt-dlp/blob/c404ebb1d95c121005dccef65b551abe3b785cca/LICENSE ؛ wrapper LICENSE در S9.
- **S13** Pinterest official Get Pin: https://developers.pinterest.com/docs/api/v5/pins-get/
- **S14** YouTube Developer Policies، خصوصاً III.E.1 و III.E.6: https://developers.google.com/youtube/terms/developer-policies
- **S15** Android page sizes: https://developer.android.com/guide/practices/page-sizes
- **S16** long-running workers: https://developer.android.com/develop/background-work/background-tasks/persistent/how-to/long-running
- **S17** Media3 Transformer: https://developer.android.com/media/media3/transformer

محدودیت منابع: صفحات رسمی Threads media و X lookup در این بررسی fetch نشدند؛ دربارهٔ پوشش/قیمت/مجوز فعلی APIهای رسمی آن‌ها ادعای تأییدشده نداریم. کدهای ثالث صرفاً شاهد پیاده‌سازی‌اند، نه اجازهٔ سرویس برای دانلود و نه تضمین کارکرد زنده.
