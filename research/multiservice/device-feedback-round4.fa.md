# بازخورد تست گوشی و بررسی Pinterest / YouTube

## مشاهدهٔ واقعی کاربر، نه استنتاج از CI

S22 Ultra: TikTok، Threads، دانلود پست Instagram و X موفق؛ پروفایل Instagram بدون session همچنان ناموفق؛ Pinterest خطای لینک نامعتبر با عنوان PINTEREST؛ YouTube بدون نتیجهٔ قابل‌دانلود. URL نمونهٔ شکست‌خورده هنوز دریافت نشده، بنابراین بازتولید همان درخواست/نوع پین/ویدیو ممکن نیست.

## یافته‌ها و اصلاح‌ها

- Pinterest: allowlist فقط .com را قبول می‌کرد. extractor رسمی چندین دامنهٔ منطقه‌ای را می‌پذیرد. دامنه‌های دقیق متناظر اضافه شدند (نه wildcard ناامن)، همچنین مسیر اشتراک `/pin/<id>/sent/` و slug عدددار. این یک علت بالقوه/قابل‌تست است، نه اثبات علت URL خاص کاربر.
- مهم‌تر: extractor فعلی yt-dlp برای Pinterest اساساً ویدیو استخراج می‌کند؛ پین تصویری با نبود `formats` شکست می‌خورد. مسیر مستقل PinResource برای **تصویر پین** اضافه شد: ID دقیق، بزرگ‌ترین تصویر واقعاً برگردانده‌شده، محدودیت حجم پاسخ، دانلود بدون Cookie از HTTPS pinimg.com و بدون بازنویسی حدسی `/originals/`. ویدیو/داستان/embedded pin همچنان به موتور ویدیویی سپرده می‌شوند؛ داستان تصویری چندصفحه‌ای هنوز با این parser جدید پوشش اثبات‌شده ندارد.
- پروفایل مهمان: رد شدن HTML قبلاً فوراً cooldown سراسری می‌گذاشت و API مستقل پروفایل را هم مسدود می‌کرد. رد HTML اکنون فقط یک فرصت API مستقل باقی می‌گذارد؛ رد API یا 429 همچنان retry storm را متوقف می‌کند. تست 403 HTML سپس 200 JSON اضافه شد. اگر Instagram هر دو را رد کند، داده‌ای برای نمایش نداریم؛ ادعای رفع زنده نداریم.
- متن کپشن استخراج‌شدهٔ سرویس‌های خارجی قبلاً اصلاً به مدل منتقل نمی‌شد. description واقعی اکنون حفظ و در UI باز/بسته می‌شود؛ یک آیتم ابتدا باز، چند آیتم ابتدا بسته. جزئیات پست Instagram ابتدا باز است، مجموعهٔ highlight ابتدا بسته؛ حالت بسته دیگر سه خط کپشن را نمایش نمی‌دهد.
- خروجی سرویس‌های خارجی اکنون سرویس، صاحب، عنوان خوانا (با حفظ فارسی)، ID پایدار و شماره دارد؛ نویسه‌های مسیر/کنترل حذف می‌شوند و پسوند واقعی MKV/MP4 حفظ می‌شود. شماره‌گذاری فایل‌های داخل ZIP در Packagers تغییر نکرده است.

## بررسی YouTube و مرز اثبات

1. سورس wrapper نسخهٔ 0.18.1 در commit `d725d5c9a18c3a99a13ee0308bf78275dc310760` خوانده شد: قبل از هر اجرا `--js-runtimes quickjs:<native path>` و `--ffmpeg-location` تزریق می‌کند، همچنین TMPDIR، SSL_CERT_FILE، PYTHONHOME و LD_LIBRARY_PATH را تنظیم می‌کند. پس «QuickJS اصلاً معرفی نشده» علت اثبات‌شده نیست.
   https://github.com/yausername/youtubedl-android/blob/d725d5c9a18c3a99a13ee0308bf78275dc310760/library/src/main/java/com/yausername/youtubedl_android/YoutubeDL.kt
2. سورس yt-dlp در زمان بررسی `1cc573c4f1944a84f96c6ab683a7b1c05c30926d` است؛ نسخهٔ بسته‌بندی‌شده همچنان lock 2026.12.6 است، نه master. EJS provider از بستهٔ yt_dlp_ejs استفاده می‌کند؛ QuickJS چالش را در فایل موقت با `--script` اجرا می‌کند. arithmetic smoke قبلی به‌تنهایی اثبات حل امضای YouTube نیست.
   https://github.com/yt-dlp/yt-dlp/blob/1cc573c4f1944a84f96c6ab683a7b1c05c30926d/yt_dlp/extractor/youtube/jsc/_builtin/quickjs.py
   https://github.com/yt-dlp/yt-dlp/blob/1cc573c4f1944a84f96c6ab683a7b1c05c30926d/yt_dlp/extractor/youtube/jsc/_builtin/ejs.py
3. گزارش عمومی issue 18226 دربارهٔ 403 متناوب YouTube حتی با EJS و JS runtime وجود دارد. گزارش شخص ثالث شاهد قطعی خطای کاربر ما نیست؛ صرفاً نشان می‌دهد نصب runtime تضمین عبور از محدودیت سرویس نیست.
   https://github.com/yt-dlp/yt-dlp/issues/18226
4. PO Token با JS signature یکی نیست. قبل از تعیین client/context/session، token ثابت داخل APK یا تغییر تصادفی client راه‌حل معتبر نیست.
   https://github.com/yt-dlp/yt-dlp/wiki/PO-Token-Guide
5. برای جلوگیری از خطای بی‌اطلاعات، exception موتور فقط در حافظه به کدهای allowlist تبدیل می‌شود: verification/token/JS/format/network/rate-limit. URL، token و stderr خام ذخیره یا نمایش داده نمی‌شوند. دریافت کد خطای جدید و URL نمونه لازم است؛ هنوز رفع YouTube یا دانلود زندهٔ موفق ادعا نمی‌شود.

Pinterest source:
https://github.com/yt-dlp/yt-dlp/blob/1cc573c4f1944a84f96c6ab683a7b1c05c30926d/yt_dlp/extractor/pinterest.py

## خطر حساب

- رمزنگاری session و محدودیت origin/redirect مانع بخشی از نشت داده است، نه تضمین عدم challenge، rate-limit یا suspension از سمت Instagram.
- مرورگر ورود در بررسی دارای شرط ناامن endsWith("instagram.com") بود (شامل lookalike)؛ navigation اکنون همان origin policy دقیق HTTPS Instagram را استفاده می‌کند. file/content access و mixed content نیز غیرفعال شد. ورود موفق پس از این تغییر هنوز به تست نیاز دارد.
- Monitor پس از rate-limit، challenge یا login-required دیگر به سراغ بقیهٔ حساب‌ها در همان اجرا نمی‌رود. اجرای دوره‌ای آینده همچنان تابع تنظیمات کاربر است؛ قفل دائمی/تعلیق سراسری حساب پیاده‌سازی نشده است.
- برای حساب اصلی تضمین ریسک صفر نداریم و برای بازتولید خطای عمومی به رمز/کوکی کاربر نیازی نیست.

## Contributors

API هنوز همان انتساب اشتباه را نشان می‌دهد. راهبرد کامل و محدودیت PR refs، tags، cache و cloneها در `research/contributor-correction.fa.md` ثبت است. این نشست فقط مجاز به push روی شاخهٔ جاری است؛ تغییر main/tag/حذف repo یا force-push چندشاخه انجام نشده. حذف صحیح انتساب automation با حذف اعلان‌های قانونی کتابخانه‌ها متفاوت است.

### تفکیک کپشن پست و اسلاید

کپشن مشترک یک پست چنداسلایدی یک‌بار و ابتدا باز نمایش داده می‌شود؛ وقتی چند کپشن متفاوت برگشت، هرکدام جدا و ابتدا بسته‌اند. عنوان کارت به دو خط محدود است تا متن طولانی جای کنترل کپشن را نگیرد. field_set_key مسیر Pinterest مطابق سورس رسمی `unauth_react_main_pin` است.

### اندازهٔ خروجی قبلی ARM64 (نه build اصلاحات این فایل)

CI 48994919791 روی commit 78993d2 موفق بود. annotation اندازهٔ APK خام ARM64 را **125,560,888 bytes** ثبت کرد؛ artifact ZIP دانلودی ID 16625447433 برابر **76,150,152 bytes** است. این دو اندازه متفاوت‌اند؛ اندازهٔ ZIP را نباید با APK استخراج‌شده یکی گفت. ۲۵۷ ELF و ۵ شکست alignment 64-bit در همان audit گزارش شده: gate انتشار 16KB هنوز باز نشده است.

استخراج metadata موتور نیز به ۱۲۰ ثانیه محدود شد تا در صورت گیرکردن JS/شبکه spinner نامحدود نماند؛ مسیر لغو موجود process را متوقف می‌کند و کد `metadata-timeout` نمایش داده می‌شود. این محدودیت روی مدت دانلود ویدیوی حجیم اعمال نشده است. اطمینان از پاک‌شدن همهٔ child processها همچنان نیاز به تست دارد.

## ادامه با لینک‌های واقعی کاربر

- نمونه Pinterest `https://pin.it/3ri58b3kj`: fetch آزمایشی این محیط HTTP403 داد؛ مقصد redirect از این نتیجه قابل اثبات نیست. از آن نباید نتیجه گرفت خود لینک خراب است یا روی شبکهٔ گوشی قطعاً رد می‌شود.
- نمونه YouTube `https://youtu.be/8vpN5ILAK0Q?is=pPm68KEjfdng4ev0`: ابزار دریافت صفحه، آن را به watch همان ID برد و عنوان/description عمومی برگرداند. این دانلود media توسط موتور داخل APK نیست؛ خروجی ویدیو/صدا در شبکهٔ گوشی هنوز آزمایش نشده است.
- تست URL برای همین نمونه‌ها و m.youtube.com، music، shorts و embed اضافه شد. URL موتور YouTube اکنون به watch همان ID، بدون trackerهای share، canonical می‌شود؛ مسیر Shorts برای نام‌گذاری حفظ می‌شود.
- چرخ‌دندهٔ کیفیت در بالای پیش‌نمایش Instagram، مرورگر پروفایل/collection و پیش‌نمایش خارجی اضافه شد؛ گزینه‌ها برای هر ویدیوی واقعاً برگشته محاسبه می‌شوند. انتخاب Instagram در snapshot ماندگار worker اعمال می‌شود، نه تغییر کیفیت عکس. در batch بدون پیش‌نمایش کیفیت همچنان از تنظیمات پیش‌فرض صف می‌آید؛ انتخاب دقیق کیفیت برای منابعی که هنوز استخراج نشده‌اند ادعا نمی‌شود.
- مقایسهٔ تصویر Instagram از همهٔ candidates و display_resources با مساحت، به‌جای اولویت‌دادن بی‌قید به display_url، انجام می‌شود. بالاترین نسخهٔ واقعاً برگشته انتخاب می‌شود، نه تضمین فایل original پنهان.
- الگوی نام نهایی: `<owner>_<kind>_<UTC-download-time>_<content-id>_<slide>.<ext>`؛ برای Instagram kind برابر post/reel/story/highlight است، برای سرویس‌های دیگر نام سرویس و برای لینک Shorts برابر youtube-shorts. نام ZIP همین ریشه بدون شمارهٔ اسلاید است. داخل ZIP قرارداد شماره‌گذاری 1.jpg/1.txt و 1_1.jpg/1_2.mp4 حفظ شده است. Z یعنی زمان UTC دانلود، نه تاریخ انتشار حدسی.
- لوگوی جدید واقعاً با ابزار تولید تصویر ساخته شد، نه طرح دستی با ادعای AI. artwork و منبع در logo/ نگهداری می‌شود؛ خروجی launcher با زمینهٔ تمام‌لبه و نماد در safe zone ماسک adaptive، بدون حاشیهٔ سفید/قاب تودرتو تولید شد. تأیید سلیقه‌ای کاربر هنوز دریافت نشده است.
- ریسک حساب: pause پایدار حساب برای challenge/login-required تا ورود تازه، و cooldown پایدار برای rate-limit (پیش‌فرض۱۵دقیقه، رعایت Retry-After عددی تا۲۴ساعت) اضافه شد. بقیهٔ درخواست‌های authenticated پیش از ارسال آن را بررسی می‌کنند. این کاهش retry است، نه تضمین عدم تعلیق. هشدار صریح قبل از ورود اضافه شد.
- مرجع رسمی Instagram بند۴.۲ دسترسی خودکار بدون اجازه را حتی در حالت logged-out منع می‌کند و بند۶ اختیار محدودکردن دسترسی دارد: https://help.instagram.com/581066165581870 . هیچ تضمین «بدون خطر بن» داده نمی‌شود.

اصلاح صریح کاربر: آیدی صاحب محتوا پیش از نوع/سرویس قرار می‌گیرد، هم در نام فایل تکی و هم ریشه و نام ZIP، تا مرتب‌سازی اسمی محتواهای یک پیج را کنار هم قرار دهد. تست رگرسیون برای انواع Instagram و سرویس‌های خارجی اضافه شد.

## نتیجهٔ اولین اجرای live موتور Android برای نمونه‌ها

CI 49002733549 روی f7dcd45: job unit/APK موفق؛ API29 تست‌های زنده را اجرا کرد: YouTube با `youtube-verification` رد شد و Pinterest با `err_invalid_link` در زنجیرهٔ کوتاه‌لینک شکست خورد. API33 پیش از تست در دانلود dependency از Maven Central HTTP429 گرفت؛ این شکست تست سایت نیست. یک rerun failed jobs درخواست شد. در ادامه مسیر واسط محدود `/url_shortener/<id>/redirect/` خود Pinterest فقط در resolver ریدایرکت مجاز شد (نه ورودی content یا هر URL دلخواه). هنوز موفقیت دانلود بعد از این تغییر اثبات نشده است.
