# برنامهٔ اجرایی تکمیل مرحلهٔ دوم

این برنامه معیار پذیرش و کارهای قابل‌اجرا را از گزارش providerها جدا می‌کند. موفق‌شدن build یا تستی که یک refusal را ثبت کرده، فقط یعنی تشخیص/گزارش‌دادن درست بوده است؛ **موفقیت انتقال یا کامل‌بودن metadata نیست**.

## معیار قبولی مشترک

- برای metadata: منبع هر یک از `title`، `artist/creator` و `cover` در خروجی adapter ثبت شود؛ فیلد خالی باید علت صریح `unavailable:...` داشته باشد. منبع/URL اعلام‌شده توسط provider، خودش اثبات دانلود یا decode تصویر نیست.
- برای انتقال: مورد نمونه باید با URL دقیق resolve شود، پاسخ کامل ذخیره شود، اندازهٔ غیرصفر و نوع رسانه معتبر باشد و decode/پخش/آزمون محتواییِ مربوط به همان مورد بگذرد. listing، preview، refusal یا فایل صفر/ناقص قبولی نیست.
- برای آرشیو: enumeration تعداد کل و کلیدهای مورد انتظار را کامل کند، همهٔ entryها بدون خطا ساخته و خوانده شوند و محتوای entryها با انتقال مستقل تطبیق داده شود. ناقص‌بودن تعداد یک مورد را قرمز می‌کند.
- provider refusal مجاز است به‌عنوان **UNAVAILABLE** گزارش شود؛ شمارندهٔ قبولی انتقال باید صفر بماند. Retry محدود و فقط برای خطاهای موقت؛ عدم دسترسی/محدودیت نرخ را پنهان نکن.

## کارهای کد و گیت‌ها

| مورد | تغییر/گیت مشخص | وضعیت در این شاخه |
|---|---|---|
| Deezer: artist و کاورِ مفقود در search | اگر search row ناقص باشد، lookup عمومی track/artist/album با سقف ۱۶ درخواست در کل جست‌وجوی پنج‌ردیفی؛ فقط cover host/path مجاز؛ attribution per-field و شمارندهٔ attempts/failures/recovered؛ هیچ download API/preview promotion | **artist mapping اصلاح و live ثابت شد: ۵/۵؛ cover هنوز ۰/۵**. public track/album response keys ثبت شد؛ آخرین logger علت‌های خالی/host/path را جدا می‌کند، ولی هنوز live روی آن نسخه اجرا نشده |
| SoundCloud: provenance و artwork | حفظ flat search محدود برای نامزدها، سپس استخراج metadata جزئی per-track فقط وقتی artist/cover در سطر search ناقص است؛ خواندن `thumbnail` و `thumbnails[]` از hostهای SoundCloud/CDN مجاز | **live: ۵/۵ title، creator و artwork URL**؛ URLها هنوز جداگانه decode نشده‌اند |
| تست parserها | آزمون Deezer metadata source، fallback cover، رد host جعلی؛ آزمون SoundCloud thumbnail جعلی و metadata مفقود | **آزمون‌ها اضافه شد**؛ اجرای Gradle محلی در این محیط به‌علت نبود Java انجام‌پذیر نبود |
| اجرای adapter آماده‌شده | `python3 tools/prepare_media_engine.py`؛ اجرای zipapp با `self-test`؛ `py_compile`؛ 37 تست Python ابزار؛ `bash -n tools/device_smoke.sh`; `git diff --check` | **موفق محلی** روی نسخهٔ نهایی |
| Build و unit tests اندروید | `./gradlew testDebugUnitTest` و CI Android build | **محلی مسدود به‌علت نبودن Java**؛ اما PR CI `52885957065` روی SHA نهایی `217f50b` موفق شد: unit tests، build، Device smoke API 29 و API 33 |
| Live metadata | `LIVE_MUSIC_METADATA=true` روی دستگاه یا ورودی موجود workflow با `live_music=true` (این آخری علاوه‌بر metadata، transfer gateها را هم اجرا می‌کند)؛ Deezer باید حداکثر پنج نتیجه با title، artist و cover مجاز داشته باشد؛ SoundCloud باید title/creator و artwork URL مجاز داشته باشد؛ YouTube Music باید oEmbed title/author و thumbnail URL را ثبت کند. Spotify بدون مجوز فقط `spotify-authorization-required` است، نه قبولی metadata | **جزئی: YouTube، SoundCloud ۵/۵، Deezer artist ۵/۵ سبزند؛ Deezer cover صفر از پنج مانع قبولی است** |
| انتقال‌های عمومی مستقل | اجرای جداگانهٔ `LIVE_EXTERNAL=true`, `LIVE_YOUTUBE=true`, `LIVE_PINTEREST_TRANSFER=true`; هر مورد باید payload واقعی را ذخیره و decode کند. refusal فقط UNAVAILABLE | **در انتظار**؛ enumeration Pinterest قبولی انتقال محسوب نمی‌شود |
| Pinterest archive | `LIVE_PINTEREST_ARCHIVE=true` مستقل از transfer/enumeration؛ تعداد مورد انتظار، هر entry، integrity/decode و round-trip را assert کن | **در انتظار**؛ شواهد قبلی 17/18 و پنج‌بخشی `metadata:not-found` مردود/ناقص‌اند |
| Instagram public/profile/Reels | اجرای مستقل گیت‌های profile و Reels؛ فقط نمونهٔ واقعی با listing و تصویر decode‌شده قبولی؛ `401`, cooldown, rate limit, bootstrap refusal = UNAVAILABLE | **در انتظار دسترسی عمومی قابل‌استفاده**؛ refusalهای قبلی انتقال موفق نیستند |

## شاهد اجرای زندهٔ اخیر و کار باز

اجرای اولیهٔ `workflow_dispatch` شمارهٔ `52871026547` روی SHA `f850b73` با `live_music=true` ناموفق شد؛ mappingهای adapter پیگیری و اصلاح شدند. اجرای زندهٔ بعدی `52883577465` روی SHA `c2899f3` نیز به‌درستی ناموفق ماند چون coverهای Deezer و انتقال full-track SoundCloud کامل نشدند. پس از افزودن تشخیص شکل پاسخ cover، CI عادی PR شمارهٔ `52885957065` روی SHA نهایی `217f50b` سبز شد (unit/build و Device smoke API 29/33)؛ آزمون live با logger تشخیصیِ تازه هنوز اجرا نشده. خروجی‌های live قبلی:

- YouTube Music: title و creator از oEmbed و thumbnail حاضر؛ هیچ audio/media fetch نشده.
- Deezer preview: `479827` بایت، decode شد، `duration_ms=29989`, `audio_track=true`, `full_track=false`. این فقط قبولی preview است.
- SoundCloud metadata: `5/5` title و creator، `3/5` artwork از `i1.sndcdn.com`; دو artwork همچنان مفقودند.
- Deezer: اجرای بعدی پس از اصلاح parser نشان داد artist `5/5` شد؛ cover هنوز `0/5` و album API پاسخ قابل‌استفاده‌ای نداد. bridge اکنون فقط نام keyهای خام و امنِ search/track/album را در علت شکست ثبت می‌کند و فیلدهای cover جایگزین `picture_*` را هم می‌شناسد؛ این تشخیص/فالبک تازه هنوز live rerun نشده.
- SoundCloud پس از خواندن `thumbnails[]`: `5/5` title، creator و artwork مجاز (`i1.sndcdn.com`) ثبت شد؛ URL تصویر گزارش شد، decode تصاویر در این گیت metadata انجام نشده.
- SoundCloud full-track acceptance: اجرای بعدی در ۵۳ نتیجه هنوز هیچ کاندیدای مجاز نیافت؛ `0` original؛ بیشترین bitrate دیده‌شده 160 kbps (44 نتیجه)، 128 (2)، و 96 (2). این گیت شکست خورده است؛ 320/256 یا انتقال موفق ادعا نمی‌شود.
- Spotify: `spotify-authorization-required`, بدون metadata ساختگی.

## دستور اجرای نهایی

1. پیش از build، `python3 tools/prepare_media_engine.py` اجرا شود تا bridge اصلاح‌شده داخل zipappی که APK استفاده می‌کند قرار بگیرد.
2. گیت‌های محلی: `python3 app/build/generated/mediaEngine/assets/media-engine/streamrip.zip self-test`, `python3 -m py_compile tools/streamrip_bridge.py`, `python3 -m unittest` برای ابزارهای unit، `bash -n tools/device_smoke.sh` و `git diff --check`.
3. CI روی SHA نهایی: unit tests، build و Device smoke روی API 29 و 33. قرمزی هر check یا instrumentation test مانع ادعای تکمیل است.
4. سپس گیت‌های live هرکدام با flag مستقل اجرا شوند؛ گزارش تعداد و علت غیبت فیلدها/موردها را ذخیره کند. یک refusal upstream تنها به‌عنوان `UNAVAILABLE` ثبت شود؛ در صورت نیاز به اعتبارنامه یا رفع محدودیت upstream، ردیف همان گیت باز می‌ماند.
5. معیار «مرحلهٔ دوم کامل» فقط وقتی برقرار است که همهٔ گیت‌های انتقال و archive در محیط مجاز واقعی پاس شوند. تا آن زمان، فقط adapter/test/CIهای پاس‌شده را می‌توان کامل نامید.
