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
| Deezer: artist و کاورِ مفقود در search | اگر search row ناقص باشد، lookup عمومی track/artist/album با سقف ۱۶ درخواست در کل جست‌وجوی پنج‌ردیفی؛ فقط cover host/path مجاز؛ attribution per-field و شمارندهٔ attempts/failures/recovered؛ هیچ download API/preview promotion | **live موفق: artist و artwork هر دو ۵/۵**؛ CDN واقعی `cdn-images.dzcdn.net` به‌صورت دقیق allowlist شد و URL هم در adapter و هم parser اندروید پذیرفته می‌شود |
| SoundCloud: provenance و artwork | حفظ flat search محدود برای نامزدها، سپس استخراج metadata جزئی per-track فقط وقتی artist/cover در سطر search ناقص است؛ خواندن `thumbnail` و `thumbnails[]` از hostهای SoundCloud/CDN مجاز | **live: ۵/۵ title، creator و artwork URL مجاز**؛ decode تصویر در گیت metadata ادعا نمی‌شود |
| تست parserها | آزمون Deezer metadata source، fallback cover، رد host جعلی؛ آزمون SoundCloud thumbnail جعلی و metadata مفقود | **آزمون‌ها اضافه شد**؛ اجرای Gradle محلی در این محیط به‌علت نبود Java انجام‌پذیر نبود |
| اجرای adapter آماده‌شده | `python3 tools/prepare_media_engine.py`؛ اجرای zipapp با `self-test`؛ `py_compile`؛ 37 تست Python ابزار؛ `bash -n tools/device_smoke.sh`; `git diff --check` | **موفق محلی** روی نسخهٔ نهایی |
| Build و unit tests اندروید | `./gradlew testDebugUnitTest` و CI Android build | **محلی مسدود به‌علت نبودن Java**؛ PR CI `52920188333` روی `994dfea` موفق شد، شامل unit tests/build و Device smoke API 29/33؛ CI نهاییِ commit مستندات هنوز باید بررسی شود |
| Live metadata | `LIVE_MUSIC_METADATA=true` روی دستگاه یا ورودی موجود workflow با `live_music=true` (این آخری علاوه‌بر metadata، transfer gateها را هم اجرا می‌کند)؛ Deezer باید حداکثر پنج نتیجه با title، artist و cover مجاز داشته باشد؛ SoundCloud باید title/creator و artwork URL مجاز داشته باشد؛ YouTube Music باید oEmbed title/author و thumbnail URL را ثبت کند. Spotify بدون مجوز فقط `spotify-authorization-required` است، نه قبولی metadata | **پاس در `52920181956`:** Deezer title/artist/cover برابر ۵/۵، SoundCloud title/creator/cover برابر ۵/۵، YouTube oEmbed metadata/thumbnail حاضر؛ Spotify فقط authorization-required |
| انتقال‌های عمومی مستقل | اجرای جداگانهٔ `LIVE_EXTERNAL=true`, `LIVE_YOUTUBE=true`, `LIVE_PINTEREST_TRANSFER=true`; هر مورد باید payload واقعی را ذخیره و decode کند. refusal فقط UNAVAILABLE | **در انتظار**؛ enumeration Pinterest قبولی انتقال محسوب نمی‌شود |
| Pinterest archive | `LIVE_PINTEREST_ARCHIVE=true` مستقل از transfer/enumeration؛ تعداد مورد انتظار، هر entry، integrity/decode و round-trip را assert کن | **در انتظار**؛ شواهد قبلی 17/18 و پنج‌بخشی `metadata:not-found` مردود/ناقص‌اند |
| Instagram public/profile/Reels | اجرای مستقل گیت‌های profile و Reels؛ فقط نمونهٔ واقعی با listing و تصویر decode‌شده قبولی؛ `401`, cooldown, rate limit, bootstrap refusal = UNAVAILABLE | **در انتظار دسترسی عمومی قابل‌استفاده**؛ refusalهای قبلی انتقال موفق نیستند |

## شاهد اجرای زندهٔ اخیر و کار باز

آخرین live workflow `52922445323` روی SHA `40757af` با `live_music=true` عمداً قرمز ماند: unit tests و build موفق شدند، اما full-track SoundCloud هیچ منبع قابل‌قبولی نداشت. این اجرا پس از گسترش محدود queryها به ۱۰ bucket و سقف ۶۲ نتیجه (۵۹ search result و ۳ لینک مستند) انجام شد. CI live قبلی `52920181956` روی `994dfea` ثابت کرد Deezer artwork مشکل parser/allowlist داشت و پس از افزودن `cdn-images.dzcdn.net` به‌صورت exact allowlist، هر دو Device smoke در تست metadata مقدار ۵/۵ دریافت کردند. اجرای PR عادی `52920188333` روی `994dfea` نیز سبز بود؛ اجرای PR روی SHA نهایی باید جداگانه کنترل شود.

- YouTube Music: title/creator از oEmbed و thumbnail URL حاضر؛ هیچ audio/media fetch نشده.
- Deezer metadata: title، artist و cover مجاز هرکدام `5/5`; host کاورها `cdn-images.dzcdn.net`. تصویر در این گیت فقط URL provenance دارد، نه decode.
- SoundCloud metadata: title، creator و artwork URL مجاز `5/5`، host `i1.sndcdn.com`; هیچ audio در گیت discovery دانلود نشد.
- Deezer preview: `479827` بایت، decode شد، `duration_ms=29989`, `audio_track=true`, `full_track=false`. preview به‌هیچ‌وجه full-track محسوب نمی‌شود.
- SoundCloud full-track/quality: در ۶۲ ورودی، `0` original و هیچ source با حداقل `256 kbps` یا lossless؛ ۵۲ نتیجه بیشینهٔ `160 kbps`، ۳ نتیجه `96 kbps`، ۲ نتیجه `128 kbps`، ۲ نتیجه bitrate صفر/نامعلوم؛ ۴ preview شناسایی شد؛ ۳ extractor refusal. هیچ انتقالی آغاز نشد و نه full-track ونه bitrate بالا ادعا نمی‌شود. این گیت **UNAVAILABLE/NOT ACCEPTED** است و فقط با منبعی که provider واقعاً اجازهٔ دریافت و کیفیت لازم را اعلام کند می‌تواند سبز شود؛ معیار را پایین نمی‌آوریم.
- Spotify: `spotify-authorization-required`, بدون metadata ساختگی.

## دستور اجرای نهایی

1. پیش از build، `python3 tools/prepare_media_engine.py` اجرا شود تا bridge اصلاح‌شده داخل zipappی که APK استفاده می‌کند قرار بگیرد.
2. گیت‌های محلی: `python3 app/build/generated/mediaEngine/assets/media-engine/streamrip.zip self-test`, `python3 -m py_compile tools/streamrip_bridge.py`, `python3 -m unittest` برای ابزارهای unit، `bash -n tools/device_smoke.sh` و `git diff --check`.
3. CI روی SHA نهایی: unit tests، build و Device smoke روی API 29 و 33. قرمزی هر check یا instrumentation test مانع ادعای تکمیل است.
4. سپس گیت‌های live هرکدام با flag مستقل اجرا شوند؛ گزارش تعداد و علت غیبت فیلدها/موردها را ذخیره کند. یک refusal upstream تنها به‌عنوان `UNAVAILABLE` ثبت شود؛ در صورت نیاز به اعتبارنامه یا رفع محدودیت upstream، ردیف همان گیت باز می‌ماند.
5. معیار «مرحلهٔ دوم کامل» فقط وقتی برقرار است که همهٔ گیت‌های انتقال و archive در محیط مجاز واقعی پاس شوند. تا آن زمان، فقط adapter/test/CIهای پاس‌شده را می‌توان کامل نامید.
