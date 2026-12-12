# اصلاحات beta.2 بر پایهٔ تست گوشی

## شواهد و مرز نتیجه
- گزارش کاربر: دانلود تکی Pinterest و YouTube روی گوشی موفق است؛ برد پیدا/دریافت نشده، پروفایل/تب پست‌های مهمان نامطمئن، رشد دیتای برنامه پس از یک ویدیوی۱۹MB تا۱۴۰MB. این گزارش جایگزین نتایج قبلی CI نیست و برعکس؛ verification روی IP شبیه‌ساز نباید «YouTube روی گوشی کار نمی‌کند» تعبیر شود.
- آخرین تشخیص CI قبلی: expected18 / seen17 / pages1 / entries19 / bookmark missing. response envelope کامل دور انداخته می‌شد، درحالی‌که cursor می‌تواند در `resource.options.bookmarks` باشد. همهٔ۱۸ پین هنوز تأیید نشده‌اند.

## تحقیق پیش از تغییر
1. Android official: https://developer.android.com/training/data-storage/app-specific — تفکیک app files/cache/shared output، مسئولیت پاک‌سازی cache با خود برنامه، فایل کاربر باید مستقل در shared media بماند. حذف کور cache یا Clear data جای سیاست lifecycle نیست.
2. wrapper source: https://github.com/junkfood02/youtubedl-android/blob/master/library/src/main/java/com/yausername/youtubedl_android/YoutubeDL.kt — init، Python را در noBackupFilesDir/youtubedl-android/packages استخراج و yt-dlp را نصب می‌کند؛ TMPDIR از cacheDir است. این بخش موتور است، نه نسخهٔ دوم ویدیوی کاربر. سهم واقعی۱۴۰MB روی گوشی بدون اندازه‌گیری معلوم نیست؛ ادعای اندازهٔ ثابت نمی‌کنیم.
3. yt-dlp issue: https://github.com/yt-dlp/yt-dlp/issues/11674 — اتکا به --continue یا --no-keep-video برای پاک‌سازی همهٔ فایل‌های قطع‌شده کافی نیست؛ حفظ موقت برای resume و پاک‌سازی terminal باید در اپ مدیریت شود.
4. YTDLnis source: https://github.com/deniscerri/ytdlnis/blob/main/app/src/main/java/com/deniscerri/ytdl/util/FileUtil.kt — deleteConfigFiles برای config/infojsonهای کار وجود دارد؛ issue1453 همان پروژه نمونهٔ گزارش باقی‌ماندن بعضی temporaryهاست، نه اثبات بی‌نقص‌بودن اپ مرجع. https://github.com/deniscerri/ytdlnis/issues/1453
5. Pinterest source change: https://github.com/raphaelsalaja/pond/pull/108 — handler برد `www/[username]/[slug].js` و cursor در envelope resource.options.bookmarks. مرجع تطبیقی، نه API رسمی/تضمین دسترس‌پذیری بردها.

## تصمیم‌های پیاده‌سازی
- آرشیو از قبل فقط metadata و content URI خروجی دارد، نه کپی رسانه. حذف آرشیو راه‌حل پاک‌سازی موتور نیست. رسانهٔ کامل فقط در shared Downloads باقی می‌ماند؛ staging در پایان موفق/لغو حذف می‌شود.
- cache تصاویر سقف۲۴MiB دارد؛ cache yt-dlp غیرفعال است؛ موتور hash-verified سالم هر بار از assets دوباره کپی نمی‌شود. خود Python/FFmpeg حذف نمی‌شود چون قابلیت‌های دانلود/AV به آن وابسته‌اند.
- پاک‌سازی startup و روزانه: DONE/CANCELED فوراً، FAILED پس از۲۴ساعت؛ RUNNING/QUEUED/PAUSED هرگز تخلیه نمی‌شوند. پاک‌سازی دستی cache تصویر و فایل تلاش‌های FAILED را پاک می‌کند ولی pause را دست نمی‌زند. orphan تازه هم به‌علت race enqueue فوراً حذف نمی‌شود. shared Downloads/session/DB آرشیو از cleanup خارج‌اند.
- تنظیمات، اندازهٔ موتور، staging، cache، و سوابق/settings را جدا نشان می‌دهد. این زیرجمع‌ها کل اندازهٔ نصب APK/OS native libraries نیستند.
- نام فایل کوتاه owner_kind_ID و suffix اسلایدهای بعدی؛ بدون timestamp طولانی و owner عددی تکراری. شناسهٔ opaque بلند به اثرانگشت۱۰hex پایدار تبدیل می‌شود، نه جعل نام صاحب. نام ZIP برد owner_realBoardName است؛ داخل ZIP، تطبیق شمارهٔ مدیا/TXT قبلی حفظ می‌شود.
- زمان فعال هر تلاش با elapsedRealtime اندازه‌گیری و پایدار جمع می‌شود؛ queue و pause شمرده نمی‌شوند. زمان شامل metadata/mux/export است؛ میانگین، throughput مؤثر فایل‌های ذخیره‌شده تقسیم بر زمان فعال است، نه ادعای شمارش packetهای شبکه. رکوردهای قدیمی بدون داده با — نشان داده می‌شوند.
- کارت دانلود دو ستون اندازه/سرعت/ETA و خلاصهٔ زمان/میانگین دارد؛ ETA بومی فعلاً مرحله‌ای است و عنوانش همین را می‌گوید. زمان mux/ZIP نامعلوم را عدد ساختگی نمی‌دهیم.
- مرور پروفایل دیگر کل feed را همراه یک resolve جدا برای تک‌تک پست‌ها قبل از نمایش نمی‌خواند: یک page با thumbnail واقعی و cursor، Load more بدون سقف کل. summary عمداً items خالی دارد و پیش از دانلود باید به رسانهٔ کامل resolve شود؛ thumbnail جای ویدیو ذخیره نمی‌شود. public فقط guest می‌ماند، حتی با حساب واردشده.
- درخواست مهمان callTimeout25s، مرور صفحه timeout45s و لغو دارد؛ نگهداری profile موفق مستقل از failure feed ادامه دارد. cache metadata محدود و۵دقیقه‌ای است. rate limit با دورزدن/تعویض هویت یا fallback حساب پاسخ داده نمی‌شود؛ پایداری زندهٔ چندپروفایلی هنوز آزمون می‌خواهد.

## اعتبارسنجی
تست‌های نام کوتاه/عدم‌تکرارID، cursor envelope، storage policy، Room migration4، زمان و میانگین، و مرور page بدون N+1/account transport اضافه/به‌روزرسانی شدند. نتیجهٔ CI پس از push باید ثبت شود؛ این متن ادعای پاس‌شدن آزمون اجرا‌نشده نیست.

## نتیجه beta.2 و پیگیری beta.3
- `679b28a`: CI49021831388 ساخت/تست واحد موفق و APK ARM64126030475بایت. اجرای PR49021836553 با هر دو API29/33 موفق (بدون opt-in شبکه). اجرای زنده در هر دو دستگاه فقط نمونه‌های شبکه را رد کرد: Pinterest17/18 با bookmark حاضر ولی terminal، IG429/guest JSON unavailable، YouTube verification. تست مرور page بدون resolveهای N+1، migration4 و زمان/میانگین آفلاین موفق بودند.
- لینک artifact beta.2: https://github.com/PaRHaM-M0/Aumakua/actions/runs/49021831388/artifacts/16637032245
- بررسی تکمیلی: widget Pinterest فهرست مستقل عمومی است ولی فقط۵۰پین، بدون pagination؛ مرجع تطبیقی: https://brightdata.com/blog/web-data/how-to-scrape-pinterest و https://stackoverflow.com/questions/28999984/pinterest-v3-api-endpoints . رد شد: استفاده از widget به‌جای برد کامل بزرگ، استفاده از thumbnail به‌جای رسانهٔ واقعی، حذف شرط تعداد، یا اعلام۱۷پین به‌عنوان۱۸پین.
- در beta.3 فقط اگر feed یک برد کوچک با count<=50 ناقص باشد، listing مستقل widget با تطبیق board ID درخواست می‌شود. اگر همان listing نیز کمتر از count باشد، شکست صریح باقی می‌ماند. در صورت count کافی، جزئیات کامل هر pin با شناسهٔ عددی resolve می‌شود؛ سایز thumbnail widget را نتیجهٔ نهایی نمی‌گیریم. دسترسی widget در محیط fetch این نشست403 بود؛ تست زندهٔ Android باید جدا نتیجه بدهد.
- beta.3 نمونه‌های سرعت/ETA بومی که بیش از۳ثانیه تازه نشده‌اند را نشان نمی‌دهد؛ قطع گزارش به معنی سرعت آخرِ ثابت نیست. لغو fetch با لغو دانلود اشتباه نمی‌شود. تست فایل واقعی cleanup و تصویر کارت DONE در محیط آفلاین اضافه شده‌اند. اندازهٔ runtime واقعاً استخراج‌شده در شبیه‌ساز گزارش خواهد شد (اندازهٔ x86_64، نه اندازه‌گیری گوشی ARM64 کاربر).

### تشخیص beta.3 / اصلاح beta.4
- beta.3 `f426dfa`، اجرای49022869947: ساخت و unit موفق. آزمون cleanup با فایل واقعی، حفظ pause/shared output، migration و native موفق؛ تست جدید screenshot روی API33 پیش از آماده‌شدن Compose اجرا شد (No compose hierarchies)، API29 این آزمون را گذراند. آزمون را حذف نکردیم؛ انتظار آماده‌شدن hierarchy اضافه شد.
- listing مستقل widget از شبکهٔ Android عبور کرد و به تعداد کافی شناسهٔ عددی رساند، ولی refetch تک‌پین از PinResource404 گرفت. این404 دیگر نباید به «برد پیدا نشد» تعبیر شود. beta.4 دادهٔ رسانهٔ خود listing را می‌خواند و با کلید تصویر، به‌صورت یک‌به‌یک با feed غنی‌تر تطبیق می‌دهد؛ rendition بهتر feed و همهٔ صفحات آن حفظ می‌شوند، duplicateهای واقعی یک عکس با هم یکی نمی‌شوند، thumbnail ویدیوی فاقد stream جای ویدیو نمی‌رود. فقط مورد فاقد رسانه نیازمند resolve تک‌پین است. شرط کامل‌بودن count همچنان پابرجاست.
- در guest cookie jar امکان هم‌زیستی csrftoken میزبان www و دامنهٔ instagram.com یا overwrite توکن server با fallback HTML وجود داشت. حالا کوکی هم‌نام/هم‌مسیرِ قابل‌اعمال به همان origin جایگزین می‌شود و config فقط در نبود کوکی معتبر seed می‌شود. تست MockWebServer و jar برای جلوگیری از CSRF قدیمی/دوبل اضافه شد. این رفع یک علت واقعی ناپایداری است، نه تضمین رفع همهٔ429ها یا محدودیت شبکه.

### اندازه‌گیری و نتیجهٔ beta.4
- اجرای49023839017: واحد/ساخت موفق، APK خامARM64126048555بایت. native257ELF/5alignment failure همچنان gate انتشار.
- اندازه‌گیری واقعی پس از آماده‌شدن runtime در **x86_64 API29 و API33**: runtime148167641بایت، staging0، cache0، records104312بایت. این برابر اندازه‌گیری گوشیARM64 کاربر نیست و سهم APK/nativeLibraryDir نصب‌شده را هم دربرنمی‌گیرد. نتیجهٔ معتبر: دیتای نزدیک۱۴۰MiB می‌تواند overhead ثابت runtime باشد و در این آزمون، کپی ماندگار دانلود علتش نبود. تنظیمات مقدار واقعی گوشی را اندازه می‌گیرد.
- هر دو دستگاه: cleanup فایل واقعی با حفظ pause و shared output موفق. API33 تست screenshot standalone به مجوز اعلان برخورد کرد؛ منتظر Compose ماندن حلش نکرد چون پنجرهٔ permission جلوی resume بود. beta.5 مثل smoke اصلی قبل از launch مجوز را grant می‌کند؛ برنامهٔ production دورزدن مجوز نمی‌کند.
- برد هنوز در یک مدیای widget به404 رسید، پس تکمیل اعلام نمی‌شود. beta.5 پس از404 endpoint تصویر، استخراج‌کنندهٔ مستقل ویدیو را نیز امتحان می‌کند؛ اگر باز هم نشد، خطای «برد پیدا شد اما همهٔ رسانه ارائه نشد» با schema-only diagnostic می‌دهد، نه «برد یافت نشد». هیچ pin یا شرط count به‌صورت پنهانی حذف نشده است.
- liveIG در CI429/guest JSON unavailable و liveYouTube verification باقی‌اند؛ گزارش موفقیت گوشی برای دانلود تکی این دو سرویس مستقل است.
