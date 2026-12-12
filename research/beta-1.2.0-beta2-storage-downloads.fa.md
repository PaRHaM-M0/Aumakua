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
