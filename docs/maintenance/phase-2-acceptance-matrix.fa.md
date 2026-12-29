# مرحلهٔ ۲ — ماتریس پذیرش و خط مبنا

این سند گام ۱ از مرحلهٔ ۲ است: معیار موفقیت هر provider را پیش از تغییر بعدی کد تثبیت می‌کند. هدف این گام، تعریف «چه چیزی اثبات محسوب می‌شود» است؛ نه اعلام قبولی providerها.

## واژگان نتیجه

| برچسب | معنی | چه چیزی را اثبات نمی‌کند |
|---|---|---|
| `TRANSFER_VALIDATED` | روی دستگاه، بایت‌های رسانه واقعاً دریافت شده‌اند و نوع رسانه با decoder/validator خوانده شده است؛ در صورت ادعای archive، ZIP هم بازخوانی و محتوایش کنترل شده است. | دسترس‌پذیری همهٔ محتواهای همان provider در آینده یا برای همهٔ کاربران |
| `UPSTREAM_UNAVAILABLE` | خطای زندهٔ مجاز با stage مشخص و پیام unavailable ثبت شده؛ فایل موفق یا ZIP ناقص تحویل نشده است. | دانلود موفق یا کامل بودن provider |
| `DISCOVERY_ONLY` | نتیجه یا metadata واقعی پیدا شده است. | انتقال، decode، کیفیت یا کامل بودن مجموعه |
| `NOT_PROVEN` | اجرا ناقص/مبهم است، پوشش ثابت نشده یا شواهد لازم در CI وجود ندارد. | موفقیت؛ حتی اگر build یا test کلی سبز باشد |
| `FIXTURE_ONLY` | تست با دادهٔ ساختگی، parser یا unit test رفتار کد را بررسی می‌کند. | دسترسی upstream یا انتقال زنده |

**قاعدهٔ شاهد:** نتیجهٔ provider فقط از اجرای زندهٔ همان مسیر و آزمون انتقال/خواندن فایل پذیرفته می‌شود. Unit test، build، metadata، تست RSS یا سبزشدن CI به‌تنهایی شاهد `TRANSFER_VALIDATED` نیستند. اگر یک تست برای رفتار unavailable پاس شود، نتیجه همچنان `UPSTREAM_UNAVAILABLE` است، نه انتقال موفق.

## معیارهای provider

### SoundCloud — ترک کاملِ واجدشرط

قبولی انتقال برای نمونهٔ آزموده‌شده مستلزم همهٔ موارد زیر است:

1. Discovery واقعی و انتخاب source قابل‌دانلود؛ preview به‌جای source کامل پذیرفته نیست.
2. ترتیب خودکار: original lossless واقعی (FLAC/WAV)، سپس ۳۲۰ kbps یا بالاتر، سپس حداقل ۲۵۶ kbps فقط وقتی tier ۳۲۰ در metadata candidate منتخب وجود ندارد. هیچ source زیر ۲۵۶ خودکار انتخاب نمی‌شود.
3. ۱۲۸ تا ۲۵۵ kbps فقط پس از تأیید صریح کاربر با نمایش bitrate واقعی؛ اگر هیچ tier خودکار واجدشرط نیست، کاربر می‌تواند لغو کند.
4. فایل خروجی واقعی و غیرخالی؛ lossy bitrate باید حداقل tier انتخاب‌شده را در اندازه‌گیری واقعی پاس کند، نه صرفاً ۹۰٪ bitrate اعلامی. Lossless باید با codec/container واقعی FLAC یا WAV معتبر شود.
5. مدت source بیش از ۶۰ ثانیه باشد؛ مدت فایل با metadata source، با تلرانس `max(3s, 5%)` مطابقت کند.
6. Android بتواند فایل را بازخوانی/اعتبارسنجی کند؛ title و artist در تگ‌ها موجود باشند و اگر source artwork داده، تصویر تعبیه‌شده هم بررسی شود.
7. هیچ upsample یا ادعای bitrate بالاتر از اندازه‌گیری واقعی انجام نشود.

اگر candidate واجدشرط یافت نشد، فقط شمارنده‌ها و refusalهای مجاز گزارش می‌شوند؛ این نتیجه برای آن اجرا unavailable است و حکم نبودن فایل مناسب در کل سرویس نیست.

### Deezer — preview، نه full-track

- Discovery فقط `DISCOVERY_ONLY` است.
- اگر preview رسمی advertise شده، URL باید از allowlist دقیق host عبور کند؛ بایت‌های preview واقعاً دریافت شوند، فایل خالی نباشد، decoder و audio track آن را بخوانند و duration حداکثر ۴۵ ثانیه باشد.
- نتیجه در محصول و گزارش باید صریحاً **preview کوتاه** باشد. این تست هیچ‌وقت full-track را اثبات نمی‌کند.
- اگر preview advertise نشده، یا discovery/دسترسی شکست خورد، نتیجه unavailable با علت قابل‌تشخیص است؛ نباید از metadata نتیجهٔ دانلود گرفت.
- ادعای full-track فقط با منبع کاملِ مجاز و آزمون مستقلِ طول/کیفیت/decoder ممکن است؛ در خط مبنای فعلی چنین شاهدی ثبت نشده است.

### YouTube — transfer واقعی یا refusal upstream

- مسیر موفق باید رسانه را واقعاً منتقل کند، خروجی غیرخالی بدهد و audio/video trackها با validator خوانده شوند.
- refusal فقط برای stageهای صریح و allowlist‌شده پذیرفته است؛ باید به متن کاربرپسند نگاشت شود و هیچ فایل موفقی/ادعای انتقالی باقی نماند.
- verification، challenge، rate limit یا هر refusal upstream دور زده نمی‌شود. Refusal طبقه‌بندی‌شده آزمون صداقت رفتار است، نه قبولی دانلود YouTube.
- خطای ناشناخته یا stage خارج از allowlist، خطای تست است؛ نباید به unavailable عادی تبدیل شود.

### Pinterest — pin، RSS و board سه ادعای جدا هستند

**Pin تکی:** فایل واقعی منتقل شود؛ تصویر با decoder خوانده شود یا video trackها اعتبارسنجی شوند. نتیجه فقط همان pin را پوشش می‌دهد.

**RSS:** تست RSS فقط می‌تواند دریافت و decode یک تصویر RSS را ثابت کند. RSS ذاتاً جانشین enumeration کامل board نیست و برای ادعای board کامل استفاده نمی‌شود.

**Board چندبخشی/مخلوط:**

1. board identity از URLهای full/short باید یکسان باشد و فهرست item IDها مطابق انتظار باشد.
2. enumeration باید sectionها و pagination/cursorها را مصرف کند. برای نمونهٔ گزارش‌شدهٔ پنج‌بخشی، تست فعلی حداقل پنج section و شش page را مطالبه می‌کند؛ شمارندهٔ مثبت board باید با تعداد pinهای یکتای دیده‌شده تطبیق کند. شمارندهٔ نامعلوم یا اختلاف section، پوشش کامل نیست.
3. رسانهٔ نمونه از هر section واقعاً منتقل و decode/track-validate شود. برای mixed board باید عکس و ویدیو در فهرست باشند؛ thumbnail ویدیو، خود ویدیو محسوب نمی‌شود.
4. برای ادعای ZIP کامل، همهٔ itemهای enumeration‌شده باید انتقال و اعتبارسنجی شوند؛ archive باز شود، entryهای رسانه خوانده شوند، byte count با اندازهٔ entry تطبیق کند و attachmentها با خروجی‌های واقعی مقایسه شوند.
5. اگر listing ناقص است یا item/transfer به refusal می‌رسد، فقط stage/counter امن گزارش شود و ZIP ناقص ساخته/پیشنهاد نشود. این مسیر `UPSTREAM_UNAVAILABLE` است، نه موفقیت board.

## نگاشت معیارها به تست‌های موجود

| مسیر | تست زندهٔ اصلی | سطح ادعای مجاز |
|---|---|---|
| SoundCloud | `MusicSearchLiveTest.realSoundCloudTrackTransferProvesFullSourceQualityDurationAndEmbeddedTags` | انتقال/اعتبارسنجی همان candidate انتخاب‌شده |
| Deezer discovery | `MusicSearchLiveTest.realSearchReturnsSoundCloudAndDeezerTracksWithoutCallingPreviewFullAudio` | discovery فقط |
| Deezer preview | `MusicSearchLiveTest.realDeezerPreviewIsDecodedIfAdvertisedOtherwiseUnavailable` | preview کوتاه یا unavailable؛ نه full-track |
| YouTube | `LiveExternalSamplesTest.youtubePublicSampleWithAudioTransfersOrReportsExplicitUpstreamRefusal` و `latestReportedShortTransfersOrReportsExplicitUpstreamRefusal` | انتقال واقعی یا refusal upstream طبقه‌بندی‌شده |
| Pinterest pin | `LiveExternalSamplesTest.pinterestPublicSample` | همان pin تکی |
| Pinterest RSS | `LiveExternalSamplesTest.pinterestRssPhotosAreDownloadable` | تصویر RSS تکی؛ نه board |
| Pinterest پنج‌بخشی — enumeration فقط | `LiveExternalSamplesTest.fiveSectionPinterestBoardEnumerationOnly` | شمارنده/section/page/cursor کامل، یا stage upstream دقیق؛ بدون transfer/ZIP |
| Pinterest mixed board — enumeration فقط | `LiveExternalSamplesTest.mixedPinterestBoardEnumerationOnly` | شمارنده و listing کامل برای mixed board؛ بدون transfer/ZIP |
| Pinterest پنج‌بخشی — انتقال/آرشیو | `LiveExternalSamplesTest.reportedFiveSectionBoardEnumeratesAndArchivesOrReportsOpaqueMedia` | فقط پس از enumeration کامل؛ transfer/decode/archive یا refusal شمارنده‌دار بدون ZIP |
| Pinterest mixed board — هم‌ارزی و آرشیو | `LiveExternalSamplesTest.pinterestFullAndShortBoardResolveSameCollection` | هم‌هویتی full/short، listing، transfer همهٔ رسانه‌ها و ZIP؛ یا refusal صریح بدون ZIP |
| نمونه‌های دیگر Pinterest | `phoneReportedMixedBoardResolvesAndDownloads`, `phoneReportedImageStoryBoardDownloadsEveryImage`, `latestReportedBlueBoardFullMedia` | فقط همان URL و scope تعریف‌شده در تست؛ یک نمونه، اثبات همهٔ boardها نیست |

## خط مبنای شواهد در شروع این گام

- SoundCloud: اجرای `49985274407` در master plan انتقال و بررسی فایل را برای نمونهٔ همان اجرا ثبت کرده است. در اجرای `50135731699` روی API29/API33، پس از scan ده candidate هیچ tier خودکار 320/256 پیدا نشد؛ تست صریحاً 160 kbps را انتخاب کرد و فایل full-track را با bitrate اندازه‌گیری‌شدهٔ 160 kbps، duration برابر 117607/117609 ms، decode و tags تأیید کرد. این پذیرش محدود به همان source و انتخاب صریح sub-256 است؛ 320/256 ثابت نشد.
- Deezer و YouTube: اجرای تفکیک‌شدهٔ `50135731699` روی هر دو API، Deezer preview واقعی 479827 بایتی و 29989 میلی‌ثانیه‌ای با audio track ثبت کرد (full-track=false). هر دو نمونهٔ YouTube به `youtube-verification` رسیدند؛ فایل رسانهٔ موفقی باقی نماند. این آزمون رفتار preview/refusal را ثابت می‌کند، نه full-track Deezer یا دانلود YouTube. outcomeها در CI `50140868871` روی API29 و API33 نیز تکرار شدند. تلاش جداگانه برای Compose UI test تأیید صریح tier پایین در `a091838` به علت شکست Build instrumented (فقط exit code عمومی در annotation) برگشت داده شد؛ تست consent UI فعلاً پوشش‌داده‌شده محسوب نمی‌شود و نیازمند اصلاح و اعتبارسنجی مستقل است.
- Deezer: اجرای قبلی `49992498939` preview رسمی را واقعاً دریافت و decode کرده و duration کوتاه را سنجیده است؛ این full-track نیست. اجرای بعدی `50057080082` در API33 هنگام discovery به `music-provider-unavailable` رسید؛ این شکست discovery است، نه شاهد تازهٔ دانلود.
- Pinterest — گام ۳ در CI `50156759962` (API29/API33) و diagnostic-only run `50156760153`: برد mixed (`Parhamofficial/cool-crafts`) در هر دو emulator دقیقاً `expected=18, seen=18, sections=0, section_pages=0, section_cursors=0, feed_pages=1, feed_cursors=0` ثبت کرد؛ listing کامل، شامل عکس و ویدیو، و **بدون هیچ transfer یا ZIP** بود. برد گزارش‌شدهٔ پنج‌بخشی از `pin.it/35bsZ6sJQ` به `/estabadesu/ilmstbltitiai/` redirect شد، اما درخواست upstream به Pinterest `BoardResource` با HTTP 404 متوقف شد. هر دو دستگاه app نیز `metadata:not-found` گزارش کردند؛ diagnostic مستقل مرحله را دقیق‌تر به `Board-http-404` رساند. هیچ section/feed cursor قابل‌شماری به دست نیامد و coverage این board اثبات‌نشده است؛ نه transfer شد و نه ZIP ساخته شد. پس نتیجهٔ گام ۳ برای mixed board «enumeration کامل» و برای پنج‌بخشی «upstream refusal در BoardResource/404» است؛ گام ۴ فقط برای mixed board می‌تواند ادامه یابد.
- Pinterest — گام ۴ در dispatch run `50159234004` روی commit `5a6fb26` تکرار شد: اجرای نخست API29 موفق بود اما API33 روی تست UI نامرتبط `BatchScreenshotLayoutTest.onePostPerTileThreeColumnsAndIndependentOpenSelectThumbnail` با `No compose hierarchies found` fail شد. Rerun همان failed job پس از `gh run rerun ... --failed` کل run را سبز کرد؛ API29 و API33 هر دو `enumerated=18/18`, `transferred_decoded=18/18`, `photos=5`, `videos=13`, `video_frames_decoded=13`, و بدون ZIP گزارش کردند. بنابراین شکست اولیهٔ API33 مربوط به regression UI موجود بود، نه Pinterest transfer؛ انتقال/decode هر دو دستگاه پاس شد.
- Pinterest — گام ۵ در dispatch run `50164945424` روی پیاده‌سازی commit `9a3d8a5`، unit/build و API29/API33 را گذراند. هر دو URL full/short به یک board و فهرست ordered IDs یکسان رسیدند؛ شمارندهٔ مورد انتظار و enumeration `18/18` بود؛ `18/18` itemها منتقل و decode شدند؛ ZIP هر دستگاه 18 media entry با 18 unique SHA-256 داشت و تمام hashهای readback با فایل‌های مبدأ برابر بودند. API29: `zip_bytes=64240370`; API33: `zip_bytes=64240357`; هر دو `complete ZIP created`. اختلاف چند بایتی بین آرشیوهای دو دستگاه به معنای اختلاف محتوای attachment نیست؛ hashهای هر آرشیو جداگانه با source تطبیق خوردند.
- YouTube: معیار پروژه refusal upstream را حفظ می‌کند و bypass ممنوع است؛ تا وقتی گزارش live همراه با نتیجهٔ انتقال یا stage صریح ثبت نشده، نتیجه `NOT_PROVEN` باقی می‌ماند.
- CI `50057080082` روی کد `4aa8257`: unit/build و API29 سبز، API33 به‌سبب Deezer discovery قرمز. بنابراین نتیجهٔ کلی آن را «پذیرش کامل مرحلهٔ ۲» نمی‌نامیم.

## وضعیت اجرای برنامهٔ شش‌گامی

گام‌های ۱ و ۲ تکمیل‌اند. برای mixed board، گام‌های ۳ تا ۵ نیز روی API29/API33 شواهد موفق دارند: enumeration `18/18`، transfer/decode `18/18`، full/short identity برابر، و ZIP با 18 attachment یکتا و readback SHA-256 تأییدشده. گام ۳ پنج‌بخشی همچنان upstream `BoardResource`/HTTP 404 دارد و coverage نامعلوم است؛ برای آن هیچ transfer یا ZIP ادعا نمی‌شود. پس پذیرش Pinterest فقط برای mixed board مشخص‌شده است و به پنج‌بخشی یا همهٔ Pinterest تعمیم ندارد. گام ۶ روی revision `4e4d5ca` با run `50167057170` (workflow_dispatch) و `50167053209` (pull_request) سبز شد: unit/build و هر دو device API29/API33 موفق. این دو run provider live را اجرا نکردند؛ evidence live Pinterest جداگانه در run `50164945424` ثبت شده است. اجرای نهایی CI پس از این تغییر صرفاً مستنداتی نیز انجام شد تا HEAD همان branch پوشش داشته باشد. مسیر broad پنج‌بخشی همچنان خارج از پوشش باقی است.

## Latest HEAD `7016117` — Pinterest continuation (run `52583962423`)

- The run was explicitly dispatched with `live_music=false`, `live_external=false`, `live_pinterest_enumeration=true`, and `live_pinterest_archive=true`. Unit/build and API29/API33 passed after rerunning the unrelated API33 UI smoke failure. API29's live outcome: mixed board full/short identity matched; expected/enumerated `18/18`; transferred and decoded `18/18`; ZIP had 18 entries and 18 unique hashes; readback SHA-256 verified; `zip_bytes=65539435`. API33 instrumentation also reported complete 18/18 archive/readback (`zip_bytes=65539451`); rerun API33 job passed.
- The five-section target still stops at `metadata:not-found`; no complete enumeration, media transfer or ZIP is claimed. The separate diagnostic-only run `52587084818` resolved `pin.it/35bsZ6sJQ` through `api.pinterest.com` to `/estabadesu/ilmstbltitiai/`, where `BoardResource` returned HTTP 404 (`Board-http-404`).
- The same diagnostic-only run found a raw mixed-board discrepancy: board advertises 18 pins while one BoardFeed page returned 17 unique IDs; raw-feed enumeration is therefore `incomplete`. The app's full path separately passed its 18/18 count-checked supplementation and archive/readback gate above. Keep both facts visible; the raw feed alone is not accepted as complete.
- An earlier dispatch, `50362965431`, was accidentally sent as `live_music=true` rather than Pinterest. No music code was modified. Its failed SoundCloud full-quality gate examined 53 candidates, found no lossless/original or >=256 kbps candidate, and transferred no file; its bounded sample is not a service-wide claim. Music remains paused.
