# مرحلهٔ ۵ — گزارش آزمون بتا و جمع‌بندی

**وضعیت: باز / آمادهٔ بسته‌شدن نیست.** گیت‌های خودکار پایه سبز هستند؛ اما آزمون زندهٔ SoundCloud معیار کیفیت منبع را برآورده نکرده و آزمون دستی روی نصب بتا هنوز ثبت نشده است. این گزارش عمداً این دو مورد را به‌عنوان قبولی اعلام نمی‌کند.

## نتایج خودکار

| گیت | اجرا | نتیجه |
|---|---|---|
| تست واحد، ساخت debug APK، ممیزی اجزای native، ساخت APK تست instrumented | [CI run 52848295578](https://github.com/PaRHaM-M0/Aumakua/actions/runs/52848295578), SHA `20c7ba32cf6c341ce71d604ba8f358bed01ed7af` | موفق |
| Device smoke معمولی | همان اجرا، API 29 و API 33 | هر دو موفق |
| آزمون‌های زندهٔ موسیقی (`live_music=true`) | [CI run 52845560569](https://github.com/PaRHaM-M0/Aumakua/actions/runs/52845560569), SHA `20c7ba32cf6c341ce71d604ba8f358bed01ed7af` | build و تست واحد موفق؛ device smoke به‌علت گیت SoundCloud ناموفق |
| diff hygiene | `git diff --check` | موفق پیش از commitهای آزمون |

در اجرای زنده، آزمون YouTube Music و کشف زندهٔ Deezer/SoundCloud اجرا شدند. آزمون مستقیم Spotify نیز رفتار «نیازمند مجوز» را بررسی می‌کند؛ بدون مجوز، metadata ساختگی تولید نمی‌شود.

### جزئیات live provider

- **YouTube Music:** تست live برای یک شناسهٔ ویدیوی عمومی، عنوان و سازنده را از oEmbed گرفت؛ thumbnail، اگر وجود داشته باشد، باید از میزبان مجاز `i.ytimg.com` باشد. این تست metadata است و دسترسی به audio یا مجوز دانلود را اثبات نمی‌کند.
- **Deezer:** کشف metadata موفق بود. preview زنده دریافت و decode شد: `479827` بایت، `29989 ms` و دارای audio track. این فقط preview کوتاه است؛ full-track نیست.
- **Spotify:** لینک track شناخته شد، اما نتیجهٔ metadata خالی و issue برابر `spotify-authorization-required` بود. بنابراین Spotify metadata در این پیاده‌سازی عمومی پذیرفته نشده است.
- **SoundCloud:** جست‌وجوی زنده نتیجه داد، ولی آزمون full-track عمداً **رد شد**: در ۵۳ کاندید بررسی‌شده هیچ منبع lossless یا حداقل ۲۵۶ kbps پیدا نشد. آمار API 29: `source_quality_missing=51`، `extractor_refused=2`، بدون original؛ مقادیر حداکثر ABR/برآوردشده: `0:2, 96:1, 128:2, 160:46`. چهار preview format مشاهده شد. هیچ فایل full-track از این آزمون پذیرفته یا دانلود نشد. معیار کیفیت را پایین نیاوردیم.
- Device smoke زنده روی هر دو API ناموفق بود. جزئیات قابل‌استخراج API 29 همان نبودن منبع SoundCloud واجدشرایط است؛ API 33 نیز در اجرای live ناموفق شد. این را با smoke معمولیِ سبز یکی نمی‌گیریم.

## ثبت منبع metadata به‌ازای فیلد

| سرویس | فیلد | منبع واقعی در پیاده‌سازی | نتیجه/محدودیت ثبت‌شده |
|---|---|---|---|
| Spotify | عنوان، هنرمند، آلبوم، تصویر | در مسیر فعلی از API عمومی واکشی نمی‌شود؛ فقط لینک track تشخیص داده می‌شود | بدون OAuth، `spotify-authorization-required` و بدون track metadata |
| YouTube Music | عنوان | پاسخ `title` از `youtube.com/oembed` برای ویدیو/شناسهٔ دقیق | در live test عنوان غیرخالی دریافت شد |
| YouTube Music | هنرمند/سازنده | `author_name` از همان پاسخ oEmbed؛ الزام وجود دارد | در live test سازندهٔ غیرخالی دریافت شد؛ نام کانال لزوماً هنرمند موسیقی نیست |
| YouTube Music | تصویر | `thumbnail_url` از oEmbed، فقط اگر HTTPS و میزبان دقیق `i.ytimg.com` باشد | اختیاری؛ تست live نبودن تصویر را هم مجاز می‌داند |
| YouTube Music | آلبوم، preview، audio | در مدل metadata این مسیر ارائه نمی‌شود | آزمون حاضر آن‌ها را ادعا نمی‌کند |
| Deezer | شناسه و عنوان | `id` و `title` از ردیف track در پاسخ جست‌وجو/resolve؛ آداپتر Streamrip پین‌شده با مسیر metadata-only | کشف زنده موفق؛ فقط ID عددی و عنوان معتبر وارد مدل می‌شوند |
| Deezer | هنرمند | `artist.name` از همان ردیف track | از پاسخ Deezer؛ در دادهٔ ناقص ممکن است خالی بماند |
| Deezer | تصویر جلد | `album.cover_xl` و در نبود آن `album.cover_big`؛ فقط HTTPS | اختیاری |
| Deezer | preview | `preview` از ردیف track، فقط CDNهای allowlistشدهٔ Deezer | در این اجرای زنده preview دریافت و decode شد؛ حدود ۳۰ ثانیه، نه full-track |
| SoundCloud | عنوان | خروجی extractor اختصاصی SoundCloud برای جست‌وجو (`yt-dlp scsearch`): `title`؛ در metadata مستقیم، SoundCloud extractor و در fallback، پاسخ Streamrip | جست‌وجوی زنده نتیجه داشت؛ full-track واجدشرایط پیدا نشد |
| SoundCloud | هنرمند | `artist` و در نبود آن `uploader` از خروجی جست‌وجوی extractor؛ در fallback metadata، `artist` از پاسخ Streamrip | منبع بسته به مسیر، extractor یا fallback Streamrip است |
| SoundCloud | تصویر | `thumbnail` از خروجی extractor یا fallback metadata؛ فقط HTTPS | اختیاری؛ آزمون انتقال به مرحلهٔ tag کردن فایل نرسید |
| SoundCloud | مدت/توضیح | metadata extractor؛ در fallback، `duration_ms` و `description` از track پاسخ Streamrip | فقط در صورت موجود بودن؛ ۵۳ candidate زنده بررسی شد، اما هیچ‌کدام کیفیت لازم برای پذیرش انتقال را نداشتند |
| SoundCloud | audio/کیفیت | فرمت‌های اعلام‌شدهٔ extractor و metadata مجوز/دانلود از Streamrip؛ معیار پذیرش مستقل حداقل ۲۵۶ kbps یا lossless است | ۰ از ۵۳ candidate واجدشرایط؛ preview یا metadata به‌عنوان full-track پذیرفته نمی‌شود |

مبنای مسیر Deezer و fallback صوتی SoundCloud، کد `tools/streamrip_bridge.py` و آداپتر محدودشدهٔ `ExternalEngine.kt` است؛ Streamrip برای Deezer فقط search/resolve metadata را اجرا می‌کند و این مسیر، دریافت full-track Deezer نیست. SoundCloud جست‌وجوی فهرست را از extractor می‌گیرد و برای metadata دسترسی/کیفیت می‌تواند از extractor یا fallback استفاده کند؛ بنابراین منبع باید برای هر فیلد و مسیر جداگانه خوانده شود.

## مرحلهٔ ۲ — پذیرش زندهٔ سرویس‌ها و metadata (بدون دانلود صوت)

**نتیجه: جریان‌های زنده در این اجرا به upstream refusal یا فهرست ناقص برخورد کردند؛ هیچ‌کدام به‌عنوان انتقال کامل ثبت نشده‌اند.** گیت مرحلهٔ ۲ به ورودی `live_profile_posts`, `live_youtube` و `live_pinterest_enumeration` در workflow وصل است؛ انتخاب هرکدام، تست metadata موسیقی را نیز در حالت metadata-only اجرا می‌کند. `live_music` اجرا نشد. این اجرا هیچ preview یا full-track موسیقی دریافت نکرد و مسیر انتقال/انتخاب کیفیت/tagging/preview playback و معیار کیفیت SoundCloud تغییر نکرد.

مدرک اصلی: [CI run 52864056022](https://github.com/PaRHaM-M0/Aumakua/actions/runs/52864056022)، SHA `5bec8b04d6d0360e73d89564eadb1e8c46546998`؛ unit tests/build و device smoke هر دو API 29 و API 33 سبز. نتایج provider در هر دو API یکسان بودند. «سبز» در اینجا یعنی آزمون refusal/unavailability را دقیق و بدون ادعای موفقیت کامل ثبت کرد، نه اینکه دانلود رسانه موفق بوده باشد.

### ماتریس metadata زنده

| سرویس | نتیجهٔ واقعی این اجرا | منبع فیلدها و وضعیت فقدان |
|---|---|---|
| Spotify | metadata صفر؛ بدون track ساختگی | لینک track به `spotify-authorization-required` رسید. عنوان/هنرمند/جلد منبع ندارند تا زمانی که مجوز فراهم شود؛ وضعیت نیازمند مجوز باقی می‌ماند. |
| YouTube Music | عنوان، سازنده و thumbnail همگی حاضر بودند؛ هر سه field در live test اعتبارسنجی شدند | عنوان از `youtube.com/oembed.title`، سازنده از `author_name` و تصویر از `thumbnail_url`؛ thumbnail از میزبان مجاز. هیچ media/audio URL واکشی نشد. |
| Deezer | ۵ track نتیجه دادند؛ عنوان ۵/۵ حاضر؛ artist صفر از ۵؛ cover صفر از ۵ | عنوان از Deezer track API (`title`). منبع artist، `artist.name`، ولی در پنج ردیف خالی/غایب بود. منبع تصویر `album.cover_xl` و سپس `cover_big` بود، ولی در پنج ردیف خالی/غایب بود. فیلدهای غایب unavailable ثبت شدند، نه حدس زده یا جایگزین. |
| SoundCloud | ۵ track نتیجه دادند؛ عنوان ۵/۵ و creator ۵/۵ حاضر؛ thumbnail صفر از ۵ | عنوان از `yt-dlp` extractor `title`؛ سازنده از `artist` یا fallback فیلد `uploader`. تصویر از `thumbnail` همان extractor می‌آمد، اما برای پنج ردیف خالی/غایب بود. هیچ audio دانلود نشد. |

دادهٔ فوق در API 29 و API 33 یکسان گزارش شد. بنابراین **metadata کامل Deezer و تصویر SoundCloud در این snapshot تأیید نشده‌اند**؛ فقط فیلدهای موجود با منبع واقعی پذیرفته شدند.

### نتایج غیرموسیقی زنده

| سرویس/نمونه | نتیجه با شاهد | طبقه‌بندی |
|---|---|---|
| Instagram پروفایل/posts | `public-feed-http-401`؛ صفر پروفایل کامل شد و صفر cover decode شد | upstream access refusal؛ feed ناقص و download success ادعا نمی‌شود |
| Instagram Reels عمومی | `guest-bootstrap-endpoint-cooldown` | upstream cooldown؛ Reel/cover موفق ادعا نمی‌شود |
| جست‌وجوی guest برای Apple | upstream rate limit | هیچ نتیجهٔ حساب/posts ادعا نشد |
| Pinterest، برد پنج‌بخشی `pin.it/35bsZ6sJQ` | `metadata:not-found`, coverage نامعلوم؛ هیچ انتقالی انجام نشد | برد پنج‌بخشی مستقل و unavailable؛ نتایج mixed board جایگزین آن نیست |
| Pinterest، mixed board `Parhamofficial/cool-crafts` | expected=18، seen=17، pages=1، sections=0؛ `complete=false` | upstream listing ناقص؛ هیچ media transfer یا ZIP انجام نشد |
| YouTube، دو نمونهٔ عمومی | هر دو روی API 29 و 33 با `youtube-verification` متوقف شدند | refusal صریح upstream؛ هیچ فایل کامل/قابل‌دانلود ثبت نشد |

شواهد provider و reasonها در annotationهای همان run ثبت شده‌اند. شکست upstream در اینجا pass دانلود نیست؛ تست فقط صادقانه unavailable را گزارش می‌کند و از ارائهٔ نتیجهٔ ناقص به‌عنوان کامل جلوگیری می‌کند. هیچ آزمون mixed-board به برد پنج‌بخشی نسبت داده نشده است.

## آزمون دستی بتا — هنوز انجام/ثبت نشده

این محیط CI شبیه‌ساز را اجرا می‌کند، اما نصب و بررسی دستی توسط کاربر بتا را انجام نداده است. برای بستن milestone، این جدول باید روی build بتای نصب‌شده تکمیل و شواهد (نسخه، دستگاه/API، زمان و نتیجه) به گزارش افزوده شود:

| بررسی دستی | نتیجه | شواهد |
|---|---|---|
| نصب و اجرای بتای فعلی؛ ثبت `versionName/versionCode` | در انتظار tester | در انتظار |
| جست‌وجوی Deezer؛ تطبیق عنوان/هنرمند/جلد و پخش preview، بدون ادعای full-track | در انتظار tester | در انتظار |
| لینک YouTube Music؛ تطبیق عنوان/سازنده و thumbnail در صورت وجود | در انتظار tester | در انتظار |
| لینک Spotify؛ مشاهدهٔ پیام نیاز به مجوز و نبود نتیجهٔ جعلی | در انتظار tester | در انتظار |
| جست‌وجوی SoundCloud؛ ثبت metadata و وضعیت دسترسی/کیفیت واقعی منبع | در انتظار tester | در انتظار |
| Batch، Favorites/Monitor، Instagram و اعلان پیشرفت: smoke دستی جریان‌های اصلی | در انتظار tester | در انتظار |

## تصمیم نسخه و معیار بستن

- `VERSION_NAME` همچنان `3.2.0-beta.2` و `VERSION_CODE` همچنان `40` است؛ نسخه افزایش داده نشده است.
- مرحلهٔ ۵ را فقط بعد از ثبت اجرای دستی بتا و تعیین تکلیف روشن معیار SoundCloud می‌توان بست. تا وقتی منبع واقعی SoundCloud معیار را پاس نکرده، یا تصمیم محصولیِ صریحی برای تغییر معیار ثبت نشده، انتقال full-track پذیرفته نیست.
- Spotify در وضعیت فعلی «metadata پذیرفته‌شده» نیست؛ فقط محدودیت authorization ثبت شده است. برای پذیرش metadata آن، مسیر مجاز و منبع داده باید جداگانه فراهم و آزموده شود.
- این نتایج live وابسته به سرویس‌های بالادستی و زمان اجرا هستند؛ اجرای موفق fixture یا device smoke معمولی جایگزین نتیجهٔ live یا آزمون دستی بتا نیست.
