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
| SoundCloud: provenance و artwork | حفظ flat search محدود برای نامزدها، سپس استخراج metadata جزئی per-track فقط وقتی artist/cover در سطر search ناقص است؛ خواندن `thumbnail` و `thumbnails[]` از hostهای SoundCloud/CDN مجاز | **live: ۵/۵ title، creator و artwork URL مجاز**؛ decode تصویر در گیت metadata ادعا نمی‌شود؛ در این دور کد موسیقی تغییر نکرد |
| Pinterest: provenance و decode عکس | منبع مستقل `title/owner/caption/cover/thumbnail/renditions`؛ rendition کوچک برای thumbnail و بزرگ‌ترین rendition سرو‌شده برای تصویر؛ fetch payload و decode واقعی پیکسل‌ها | **تک‌برد عکس قبول شد** در `phoneReportedImageStoryBoardDownloadsEveryImage`: حداقل ۷ مورد، provenance هر فیلد و decode bitmap برای همهٔ موارد برگشتی؛ این قبولی به معنی کامل‌بودن boardهای دیگر نیست. شمارش برد هم اصلاح شد: `Board.pin_count` شمارندهٔ کل است؛ count بخش‌ها به آن جمع نمی‌شود و IDهای تکراری بین feedها فقط یک‌بار شمرده می‌شوند. تست‌های overlap و union اضافه شدند |
| Instagram discovery metadata | ثبت منبع برای `id/username/full_name/avatar/followers` در user search؛ URL عکس در رشتهٔ source ذخیره نمی‌شود | parser و unit fixture اضافه شد؛ live public posts/Reels هنوز upstream rate-limited است و هیچ cover زنده‌ای decode نشده |
| تست parserها | آزمون Deezer metadata source، fallback cover، رد host جعلی؛ آزمون SoundCloud thumbnail جعلی و metadata مفقود | **آزمون‌ها اضافه شد**؛ اجرای Gradle محلی در این محیط به‌علت نبود Java انجام‌پذیر نبود |
| اجرای adapter آماده‌شده | `python3 tools/prepare_media_engine.py`؛ اجرای zipapp با `self-test`؛ `py_compile`؛ 37 تست Python ابزار؛ `bash -n tools/device_smoke.sh`; `git diff --check` | **موفق محلی** روی نسخهٔ نهایی |
| Build و unit tests اندروید | `./gradlew testDebugUnitTest` و CI Android build | **پاس روی `866e80f` در run `52980062704` تا مرحلهٔ Unit tests + debug APK**؛ تست‌های Kotlin، build و instrumented APK build سبز. این run عمداً live archive را هم اجرا کرد و device gate آن به‌دلیل incomplete listing زیر باز ماند؛ CI عادی بدون live flag جداگانه برای تأیید نهایی لازم است |
| Live metadata | `LIVE_MUSIC_METADATA=true` روی دستگاه یا ورودی موجود workflow با `live_music=true` (این آخری علاوه‌بر metadata، transfer gateها را هم اجرا می‌کند)؛ Deezer باید حداکثر پنج نتیجه با title، artist و cover مجاز داشته باشد؛ SoundCloud باید title/creator و artwork URL مجاز داشته باشد؛ YouTube Music باید oEmbed title/author و thumbnail URL را ثبت کند. Spotify بدون مجوز فقط `spotify-authorization-required` است، نه قبولی metadata | **پاس در `52920181956`:** Deezer title/artist/cover برابر ۵/۵، SoundCloud title/creator/cover برابر ۵/۵، YouTube oEmbed metadata/thumbnail حاضر؛ Spotify فقط authorization-required |
| انتقال‌های عمومی مستقل | اجرای `LIVE_EXTERNAL=true`, `LIVE_YOUTUBE=true`, `LIVE_PINTEREST_TRANSFER=true`; هر مورد باید payload واقعی را ذخیره و decode کند. refusal فقط UNAVAILABLE | **mixed-board/YouTube کامل نیستند:** YouTube `youtube-verification`؛ Pinterest boardهای 18 و 47تایی به‌ترتیب 17 و 45 pin داشتند و انتقال کامل متوقف شد. جداگانه، تست تصویرهای تک‌برد `phoneReportedImageStoryBoardDownloadsEveryImage` در `52938805722` قبول شد: همهٔ عکس‌های برگشتی payload غیرصفر و decode پیکسلی داشتند |
| Pinterest archive | `LIVE_PINTEREST_ARCHIVE=true` مستقل از transfer/enumeration؛ تعداد مورد انتظار، هر entry، integrity/decode و round-trip را assert کن | **هنوز NOT ACCEPTED:** run `52980062704` روی `866e80f` دوباره expected 18 و seen 17 (یک page، صفر section) یافت. تست archive به‌صورت UNAVAILABLE متوقف شد؛ چون گیت live اجباری است، هر دو device job قرمز شدند. هیچ transfer کامل یا ZIP/round-trip تأیید نشد |
| Instagram public/profile/Reels | اجرای مستقل گیت‌های profile و Reels؛ فقط نمونهٔ واقعی با listing و تصویر decode‌شده قبولی؛ `401`, cooldown, rate limit, bootstrap refusal = UNAVAILABLE | **parser provenance برای discovery تکمیل شد؛ live `52932498868` UNAVAILABLE:** guest search، posts و Reels همگی upstream-rate-limit؛ `completed_profiles=0`, `decoded_covers=0` |

## شواهد زندهٔ تکمیلی و موارد باز

- `52922445323` (`40757af`, live_music): unit/build سبز؛ queryهای SoundCloud به ۱۰ bucket و ۶۲ ورودی (۵۹ search result + ۳ لینک مستند) گسترش یافتند. صفر original/lossless/>=256 kbps؛ بیشینه 160 kbps. انتقالی انجام نشد.
- `52928791072` (`b051c65`, live_external): unit/build سبز، device gates رد شدند. YouTube دو نمونه را با `youtube-verification` رد کرد و هیچ media output موفقی نبود. Pinterest mixed board با expected 18 فقط 17 pin داشت؛ board دیگر expected 47 فقط 45 داشت؛ full transfer متوقف شد.
- `52938805722` (`f079732`, فقط `live_pinterest_transfer=true`; هیچ music flag): unit/build سبز؛ test تمام عکس‌های board تک‌عکس `phoneReportedImageStoryBoardDownloadsEveryImage` پاس شد و test logger آن را به‌عنوان transfer/decode واقعی requirement کرد. mixed-board test همچنان 17/18 بود و CI live کلی رد شد؛ photo pass را به‌جای board/archive acceptance حساب نکن. API 33 نیز در همان run failure device regression داشت، اما annotations علت دقیق را نشان نداد.
- `52940139278` (`f436399`, CI عادی، هیچ live provider flag): unit/build و Device smoke API 29/33 سبز. این فقط regression پایه را تأیید می‌کند و گیت live Pinterest را اجرا نکرد.
- `52931072181` (`b051c65`, live_pinterest_archive): archive gate رد شد؛ expected 18, seen 17, یک feed page، بدون section؛ ZIP و round-trip موفق ادعا نمی‌شود.
- `52980062704` (`866e80f`, `live_pinterest_archive=true`): unit tests و buildهای debug/instrumented سبز؛ دادهٔ زنده باز هم expected 18, seen 17 را داد. گیت به‌عنوان UNAVAILABLE متوقف شد و device jobها به‌درستی آن را قبولی حساب نکردند؛ هیچ item transfer/ZIP round-trip ثبت نشد.
- `52932498868` (`b051c65`, live_profile_posts): unit/build و smoke API 29/33 سبز؛ این CI pass فقط instrumentation را می‌گوید. Instagram guest search/posts/Reels از upstream `rate-limit` گرفتند؛ `completed_profiles=0`, `decoded_covers=0`.
- YouTube Music oEmbed metadata و thumbnail URL حاضر؛ audio/media fetch نشده.
- Deezer metadata: title، artist و cover مجاز هرکدام `5/5`; host کاورها `cdn-images.dzcdn.net`. تصویرها در این گیت decode نشده‌اند.
- SoundCloud metadata: title، creator و artwork URL مجاز هرکدام `5/5`، host `i1.sndcdn.com`; discovery هیچ audio دانلود نکرد.
- Deezer preview: `479827` بایت، decode شد، `duration_ms=29989`, `audio_track=true`, `full_track=false`؛ preview full-track نیست.
- Spotify: `spotify-authorization-required`, بدون metadata ساختگی.

این runهای live عمداً قبولی‌نما نیستند: refusal یا ناقص‌بودن فهرست به‌عنوان **UNAVAILABLE/NOT ACCEPTED** ثبت شده. بازمانده‌های قطعی: SoundCloud full-track تحت معیار کیفیت فعلی، انتقال/آرشیو Pinterest کامل، YouTube media transfer، و Instagram profile/Reels دریافت‌شده و decodeشده.

## دستور اجرای نهایی

1. پیش از build، `python3 tools/prepare_media_engine.py` اجرا شود تا bridge اصلاح‌شده داخل zipappی که APK استفاده می‌کند قرار بگیرد.
2. گیت‌های محلی: `python3 app/build/generated/mediaEngine/assets/media-engine/streamrip.zip self-test`, `python3 -m py_compile tools/streamrip_bridge.py`, `python3 -m unittest` برای ابزارهای unit، `bash -n tools/device_smoke.sh` و `git diff --check`.
3. CI روی SHA نهایی: unit tests، build و Device smoke روی API 29 و 33. قرمزی هر check یا instrumentation test مانع ادعای تکمیل است.
4. سپس گیت‌های live هرکدام با flag مستقل اجرا شوند؛ گزارش تعداد و علت غیبت فیلدها/موردها را ذخیره کند. یک refusal upstream تنها به‌عنوان `UNAVAILABLE` ثبت شود؛ در صورت نیاز به اعتبارنامه یا رفع محدودیت upstream، ردیف همان گیت باز می‌ماند.
5. معیار «مرحلهٔ دوم کامل» فقط وقتی برقرار است که همهٔ گیت‌های انتقال و archive در محیط مجاز واقعی پاس شوند. تا آن زمان، فقط adapter/test/CIهای پاس‌شده را می‌توان کامل نامید.
