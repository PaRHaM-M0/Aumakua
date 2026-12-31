# مرحلهٔ ۳ — گزارش freeze و آزمون بتا

**وضعیت: beta.3 ساخته شد؛ مرحلهٔ ۳ هنوز باز است.** Unit/build و regression عادی سبز هستند، اما revalidation زنده دو device gate را به‌علت refusalهای واقعی upstream رد کرد و آزمون دستی tester روی گوشی واقعی هنوز انجام نشده است.

## Freeze و محافظت از دانلود موسیقی

- SHA کد freeze‌شده: `303a2408ee549dce7e22d9c23e0386b745c28777` (`fix: validate Pinterest board count refresh identities`).
- diff این freeze فقط شامل `PinterestBoards.kt` و `PinterestBoardsTest.kt` است؛ هیچ فایل یا مسیر دانلود موسیقی در این تغییرات نیست.
- نسخه طبق درخواست صریح افزایش یافت: `VERSION_NAME=3.2.0-beta.3` و `VERSION_CODE=41`؛ این افزایش فقط یک‌بار انجام شد.
- `.review/` دست‌نخورده ماند.

## آزمون خودکار و artifactها

CI عادی beta.3 روی SHA `5153c056d1384b9867d0388e2edd22fc5ebb4c9d`: [run 53003360648](https://github.com/PaRHaM-M0/Aumakua/actions/runs/53003360648) — unit/build/instrumented APK و smoke regression عادی API 29/33 **موفق**.

| آزمون | دستگاه/محیط | نتیجه |
|---|---|---|
| Unit tests، debug APK، ممیزی native و JavaScript runtime، ساخت APKهای instrumented x86_64 | runner لینوکسی با JDK 17 | موفق |
| Device smoke regression | Android emulator، profile `Pixel 6`، API 29 | موفق |
| Device smoke regression | Android emulator، profile `Pixel 6`، API 33 | موفق |

Artifact نصب beta.3: [دانلود artifact](https://github.com/PaRHaM-M0/Aumakua/actions/runs/53003360648/artifacts/18346380375) — `Aumakua-3.2.0-beta.3-arm64-v8a-apk`، فایل APK و فایل `.apk.sha256` درون ZIP artifact؛ حجم ZIP برابر 79,151,238 بایت است. artifactهای instrumented و گزارش‌ها نیز در [همان run](https://github.com/PaRHaM-M0/Aumakua/actions/runs/53003360648) هستند. GitHub Actions این artifactها را با retention محدود نگه می‌دارد.

این run عادی در حالت PR بود و گیت‌های provider زنده را فعال نکرد. نتیجهٔ زندهٔ جداگانه روی همان revision beta.3 در [run 53004803588](https://github.com/PaRHaM-M0/Aumakua/actions/runs/53004803588) ثبت شد؛ ورودی‌ها `music=false`, `music_metadata=true`, `youtube=true`, `pinterest_enumeration=true`, `pinterest_archive=true` بودند. unit/build و artifact ساخت موفق شدند، اما device smoke هر دو API به‌علت گیت archive رد شد:

| مسیر زنده | نتیجهٔ API 29 و API 33 | طبقه‌بندی |
|---|---|---|
| Pinterest mixed board | `expected=18, seen=17`, یک feed page، بدون section/cursor؛ full/short archive gate متوقف شد و ZIP نساخت | فهرست upstream ناقص؛ archive پذیرفته نشد |
| Pinterest پنج‌بخشی | توقف در `metadata:not-found`؛ انتقالی انجام نشد | coverage نامعلوم / refusal |
| YouTube دو نمونه | هر دو `youtube-verification`؛ هیچ فایل رسانه‌ای موفقی نماند | refusal upstream، نه دانلود موفق |
| Instagram public posts/search | posts با `public-feed-http-401` و `completed_profiles=0, decoded_covers=0`; جست‌وجو rate-limited | refusal upstream |
| Instagram Reels | `guest-bootstrap-endpoint-cooldown`; Reel/cover موفق ادعا نشد | refusal upstream |
| SoundCloud metadata | title/creator/cover برابر ۵/۵؛ artwork واقعی ۵/۵ دریافت و decode شد؛ audio دریافت نشد | metadata و تصویر برای همین نمونه تأیید؛ نه دانلود ترک |
| Deezer metadata | title/artist/cover برابر ۵/۵؛ artwork واقعی ۵/۵ دریافت و decode شد؛ audio دریافت نشد | metadata و تصویر برای همین نمونه تأیید؛ نه full-track |
| YouTube Music metadata | title/creator/thumbnail حاضر؛ artwork 21,011 بایتی با ابعاد 480×360 دریافت و decode شد؛ audio/media fetch نشد | metadata و تصویر برای همین نمونه تأیید |
| Spotify | `spotify-authorization-required`; metadata ساختگی ساخته نشد | unavailable تا دسترسی مجاز فراهم شود |

در نتیجه، live music flag خاموش بود و هیچ audio/music file منتقل نشد. این اجرای automated metadata، بررسی دستی روی بتای نصب‌شده محسوب نمی‌شود. اجرای diagnostic-only [run 53006415378](https://github.com/PaRHaM-M0/Aumakua/actions/runs/53006415378) نیز فقط schema عمومی را بررسی کرد و هیچ رسانه‌ای منتقل نکرد.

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

- گیت‌های live در run `53004803588` اجرا شدند: YouTube verification، Instagram upstream refusal، Pinterest mixed listing ناقص و پنج‌بخشی بدون metadata. این‌ها اکنون با evidence روی beta.3 تعیین‌تکلیف شده‌اند، اما موفقیت انتقال/آرشیو نیستند؛ Pinterest archive test در هر دو API required/skipped شد و device jobs شکست خوردند.
- Automated music metadata فقط برای همان نمونه‌ها را ثابت می‌کند: SoundCloud و Deezer هرکدام ۵/۵ متادیتا و تصویر decodeشده؛ YouTube Music یک نمونهٔ دارای متادیتا/thumbnail decodeشده؛ Spotify فقط نیاز به مجوز را صادقانه گزارش کرد. Tester باید همین رفتارها را روی APK نصب‌شده بررسی و ثبت کند؛ audio music دانلود نشد.
- آزمون دستی جریان‌های Batch، Favorites/Monitor، Instagram، اعلان‌ها و چهار سرویس موسیقی هنوز تکمیل نشده است. جزئیات معیار providerها در `phase-2-acceptance-matrix.fa.md` و `phase-5-stage-two-execution-plan.fa.md` هستند.
- به‌درخواست کاربر، beta.3 با code 41 به‌عنوان **candidate آزمایشی، نه نسخهٔ پذیرفته‌شده** ساخته شد. هیچ ادعای رفع upstream یا قبولی دستی از این شماره‌گذاری نتیجه نمی‌شود.
- APK debug ایزولهٔ `.trial.b41` و checksum همراهش در artifact بالا هستند؛ انتشار production امضا‌شده اجرا نشد.

### شرط بستن مرحله

Tester باید APK beta.3 را روی گوشی واقعی نصب و جریان‌های جدول بالا را بررسی کند؛ نسخه، مدل دستگاه/API، نتیجهٔ هر جریان و شواهد امن ثبت شوند. گیت‌های upstream نیز جداگانه با نتیجهٔ واقعی (انتقال موفق یا refusal مشخص و پذیرفته‌شده) تعیین تکلیف شوند. فقط بعد از بازبینی این شواهد می‌توان مرحله را بست یا نسخهٔ بعدی را در آینده افزایش داد.
