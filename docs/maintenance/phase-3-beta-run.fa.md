# مرحلهٔ ۳ — گزارش freeze و آزمون بتا

**وضعیت: باز؛ بتای بعدی ساخته/اعلام نشده است.** آزمون خودکار build و دستگاه‌های مجازی روی کد freeze‌شده موفق شد، اما آزمون دستی tester روی گوشی واقعی و تعیین تکلیف گیت‌های upstream هنوز ثبت نشده‌اند. طبق شرط مرحله، نسخه افزایش نیافته و checksum انتشار جدید ساخته نشده است.

## Freeze و محافظت از دانلود موسیقی

- SHA کد freeze‌شده: `303a2408ee549dce7e22d9c23e0386b745c28777` (`fix: validate Pinterest board count refresh identities`).
- diff این freeze فقط شامل `PinterestBoards.kt` و `PinterestBoardsTest.kt` است؛ هیچ فایل یا مسیر دانلود موسیقی در این تغییرات نیست.
- نسخه حفظ شد: `VERSION_NAME=3.2.0-beta.2` و `VERSION_CODE=40`.
- `.review/` دست‌نخورده ماند.

## آزمون خودکار و artifactها

CI مربوط به همین SHA: [run 52997095338](https://github.com/PaRHaM-M0/Aumakua/actions/runs/52997095338) — نتیجهٔ کلی **success**.

| آزمون | دستگاه/محیط | نتیجه |
|---|---|---|
| Unit tests، debug APK، ممیزی native و JavaScript runtime، ساخت APKهای instrumented x86_64 | runner لینوکسی با JDK 17 | موفق |
| Device smoke regression | Android emulator، profile `Pixel 6`، API 29 | موفق |
| Device smoke regression | Android emulator، profile `Pixel 6`، API 33 | موفق |

Artifactهای workflow در صفحهٔ run قابل دریافت‌اند (retention محدود GitHub Actions):

- `Aumakua-3.2.0-beta.2-arm64-v8a-apk` — 79,150,974 بایت؛ APK debug ساخته‌شده برای build این run، **نه** انتشار بتای بعدی.
- `device-test-apks` — 83,457,663 بایت؛ APK برنامه و APK تست برای emulator.
- `unit-test-report`، `device-smoke-api-29` و `device-smoke-api-33` — گزارش‌ها و شواهد regression.

این workflow در حالت PR اجرا شد و گیت‌های provider زنده را فعال نکرد؛ سبز بودن emulator smoke اثبات انتقال زنده یا پذیرش provider نیست. دریافت مستقیم artifact در محیط این گزارش به‌علت محدودیت دسترسی به host ذخیره‌سازی GitHub انجام نشد؛ artifactها در run لینک‌شده باقی‌اند.

## آزمون دستی واقعی — در انتظار

هیچ tester گوشی واقعی در دسترس نبود؛ بنابراین مورد زیر **انجام‌نشده** است، نه قبول‌شده. دستگاه، نسخهٔ نصب‌شده و شواهد واقعی کاربر باید بعد از تست در این گزارش ثبت شوند.

| جریان | نتیجهٔ دستی | نسخه/دستگاه و شاهد |
|---|---|---|
| نصب و اجرای APK بتای نصب‌شده | در انتظار tester | نسخهٔ گزارش‌شدهٔ فعلی: `3.2.0-beta.2 (40)`؛ دستگاه واقعی هنوز ثبت نشده |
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
- بنابراین `VERSION_NAME` و `VERSION_CODE` **عمداً بالا نرفتند**، بتای بعدی/Release candidate ساخته یا ثبت نشد و checksum انتشار جدیدی ادعا نمی‌شود.

### شرط ادامه

پس از آن‌که tester روی گوشی واقعی APK نصب‌شده را اجرا کرد، نسخه و مدل دستگاه/API، نتیجهٔ هر جریان و شواهد امن را در جدول بالا ثبت می‌کنیم. سپس گیت‌های upstream را جداگانه با نتیجهٔ واقعی (موفقیت انتقال یا refusal مشخص و پذیرفته‌شده) تعیین تکلیف می‌کنیم. تنها پس از بازبینی این شواهد دربارهٔ افزایش یک‌بارهٔ نسخه تصمیم می‌گیریم.
