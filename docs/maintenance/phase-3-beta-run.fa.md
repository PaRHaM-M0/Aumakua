# مرحلهٔ ۳ — گزارش freeze و آزمون بتا

**وضعیت: بتای بعدی در حال ساخت است؛ پذیرش نهایی باز می‌ماند.** به‌درخواست صریح کاربر، شمارهٔ بتا یک‌بار افزایش داده شد تا candidate قابل نصب برای آزمون فراهم شود. این اقدام به‌معنی پاس‌شدن آزمون دستی یا گیت‌های upstream نیست؛ CI نسخهٔ جدید و checksum آن هنوز باید تکمیل شوند.

## Freeze و محافظت از دانلود موسیقی

- SHA کد freeze‌شده: `303a2408ee549dce7e22d9c23e0386b745c28777` (`fix: validate Pinterest board count refresh identities`).
- diff این freeze فقط شامل `PinterestBoards.kt` و `PinterestBoardsTest.kt` است؛ هیچ فایل یا مسیر دانلود موسیقی در این تغییرات نیست.
- نسخه طبق درخواست صریح افزایش یافت: `VERSION_NAME=3.2.0-beta.3` و `VERSION_CODE=41`؛ این افزایش فقط یک‌بار انجام شد.
- `.review/` دست‌نخورده ماند.

## آزمون خودکار و artifactها

CI مربوط به همین SHA: [run 52997095338](https://github.com/PaRHaM-M0/Aumakua/actions/runs/52997095338) — نتیجهٔ کلی **success**.

| آزمون | دستگاه/محیط | نتیجه |
|---|---|---|
| Unit tests، debug APK، ممیزی native و JavaScript runtime، ساخت APKهای instrumented x86_64 | runner لینوکسی با JDK 17 | موفق |
| Device smoke regression | Android emulator، profile `Pixel 6`، API 29 | موفق |
| Device smoke regression | Android emulator، profile `Pixel 6`، API 33 | موفق |

Artifactهای run بالا مربوط به beta.2 هستند و برای تحویل beta.3 استفاده نمی‌شوند. ساخت beta.3 از همین workflow، بعد از push نسخهٔ `3.2.0-beta.3`, artifact مستقل `Aumakua-3.2.0-beta.3-arm64-v8a-apk` می‌سازد؛ workflow اکنون فایل `.sha256` همان APK را نیز در artifact می‌گذارد. لینک نهایی run/artifact و checksum پس از موفقیت CI در همین گزارش افزوده خواهد شد.

این workflow در حالت PR اجرا شد و گیت‌های provider زنده را فعال نکرد؛ سبز بودن emulator smoke اثبات انتقال زنده یا پذیرش provider نیست. دریافت مستقیم artifact در محیط این گزارش به‌علت محدودیت دسترسی به host ذخیره‌سازی GitHub انجام نشد.

## آزمون دستی واقعی — در انتظار

هیچ tester گوشی واقعی در دسترس نبود؛ بنابراین مورد زیر **انجام‌نشده** است، نه قبول‌شده. دستگاه، نسخهٔ نصب‌شده و شواهد واقعی کاربر باید بعد از تست در این گزارش ثبت شوند.

| جریان | نتیجهٔ دستی | نسخه/دستگاه و شاهد |
|---|---|---|
| نصب و اجرای APK بتای نصب‌شده | در انتظار tester | نسخهٔ candidate: `3.2.0-beta.3 (41)`؛ دستگاه واقعی هنوز ثبت نشده |
| Batch | در انتظار tester | در انتظار |
| Favorites / Monitor | در انتظار tester | در انتظار |
| Instagram | در انتظار tester | در انتظار |
| اعلان‌ها | در انتظار tester | در انتظار |
| Deezer metadata (title/artist/cover) و preview با برچسب preview | در انتظار tester | در انتظار |
| Spotify metadata/رفتار مجوز | در انتظار tester | در انتظار |
| SoundCloud metadata و tier/وضعیت واقعی source | در انتظار tester | در انتظار |
| YouTube Music metadata | در انتظار tester | در انتظار |

## گیت‌های باز و تصمیم نسخه

- وضعیت این run دربارهٔ providerها خنثی است؛ هیچ live probe اجرا نشد. گزارش‌های پیشین هنوز upstream refusal یا پوشش ناقص را ثبت می‌کنند: YouTube به `youtube-verification`، Instagram به محدودیت upstream، و Pinterest board پنج‌بخشی به پاسخ `BoardResource`/404 رسیده است. Pinterest mixed-board نیز تا وقتی اجرای live متناظر روی revision نهایی انجام نشود، از این CI سبز تأیید تازه نمی‌گیرد. جزئیات و معیارها در `phase-2-acceptance-matrix.fa.md` و `phase-5-stage-two-execution-plan.fa.md` هستند.
- آزمون tester برای metadata چهار سرویس موسیقی و جریان‌های اپ هنوز تکمیل نشده است؛ محدودیت‌های ثبت‌شدهٔ SoundCloud/Spotify هم با build سبز رفع نمی‌شوند.
- به‌درخواست کاربر، beta.3 با code 41 به‌عنوان **candidate آزمایشی، نه نسخهٔ پذیرفته‌شده** ساخته می‌شود. هیچ ادعای رفع upstream یا قبولی دستی از این شماره‌گذاری نتیجه نمی‌شود.
- تا وقتی CI build و artifact checksum را تحویل نداده، لینک دانلود نهایی هنوز ثبت‌شدنی نیست. انتشار production امضا‌شده اجرا نمی‌شود؛ candidate این مرحله همان APK debug ایزولهٔ `.trial.b41` برای نصب کنار نسخه‌های دیگر است.

### شرط بستن مرحله

Tester باید APK beta.3 را روی گوشی واقعی نصب و جریان‌های جدول بالا را بررسی کند؛ نسخه، مدل دستگاه/API، نتیجهٔ هر جریان و شواهد امن ثبت شوند. گیت‌های upstream نیز جداگانه با نتیجهٔ واقعی (انتقال موفق یا refusal مشخص و پذیرفته‌شده) تعیین تکلیف شوند. فقط بعد از بازبینی این شواهد می‌توان مرحله را بست یا نسخهٔ بعدی را در آینده افزایش داد.
