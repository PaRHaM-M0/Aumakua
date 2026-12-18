# Master plan — بازبینی بازخورد کاربر و پذیرش نسخهٔ بعدی

این سند ترتیب اجرای خواسته‌های کاربر را مشخص می‌کند. کارها مرحله‌به‌مرحله انجام می‌شوند؛ هر مرحله قبل از رفتن به مرحلهٔ بعد باید آزمون و معیار پایان مشخص داشته باشد. موفقیت build به‌تنهایی به معنی کارکرد زندهٔ سرویس نیست.

## شواهد فعلی و خط قرمزها

- اسکرین‌شات‌های ارسالی نشان می‌دهند که صفحهٔ لینک YouTube با `youtube-verification`، صفحهٔ SoundCloud با `soundcloud-320-source-unavailable` و Pinterest با `pinterest-board-opaque-media-unavailable` تمام می‌شوند. صفحهٔ موسیقی نتایج Deezer/SoundCloud نشان می‌دهد، اما فایل قابل دریافت تحویل نمی‌دهد.
- اجرای سخت‌گیرانهٔ قبلی هم YouTube و انتقال کامل SoundCloud را قبول نکرده است. جست‌وجو/پروفایل/Reels واقعی هنوز تأیید نشده‌اند. این‌ها را با نتیجهٔ fixture یا build سبز جایگزین نمی‌کنیم.
- Deezer API معمولاً preview کوتاه ارائه می‌کند؛ آن preview را «آهنگ کامل» نمی‌نامیم. تنها منبعی را دانلود می‌کنیم که برنامه واقعاً مجاز و قادر به دریافت آن است.
- در Pinterest، RSS را به‌عنوان جایگزین کامل معرفی نمی‌کنیم. لینک مشخص `35bsZ6sJQ` باید با هویت board، هر پنج section، تعداد پین‌های کامل و انتقال رسانه‌های قابل‌دریافت آزمایش شود؛ راه‌حل نباید فقط به همین URL اختصاص داده شود.
- هیچ‌وقت محدودیت upstream را با دور زدن مجوز، استفاده از کوکی حساب برای سرویس دیگر، جعل موفقیت یا برگرداندن لیست ناقص به‌عنوان کامل پنهان نمی‌کنیم.

## ترتیب اجرا و معیار پایان

### 1) مسیریابی ورودی Home: URL در برابر عبارت موسیقی — شروع همین مرحله

- یک مسیریاب واحد برای کلیک دکمه و Enter/Go بسازیم.
- URL پشتیبانی‌شده بر اساس host/path خودش باز شود؛ روشن بودن حالت Music نباید آن را به عبارت جست‌وجو تبدیل کند.
- متن ساده فقط وقتی Music روشن است عبارت موسیقی تلقی شود. URL ناشناخته/خراب هرگز به جست‌وجوی متن خام تبدیل نشود.
- مسیر لینک‌های Deezer/Spotify از resolver مخصوص خودشان عبور کند؛ لینک‌های رسانهٔ پشتیبانی‌شده مثل Instagram، YouTube، Pinterest و SoundCloud مستقیم باز شوند.
- تست‌های واحد برای هر دو حالت Music، Enter و دکمه، لینک‌های معتبر، query ساده و URL نامعتبر؛ سپس CI بیلد/آزمون واحد و device smoke.

**پایان مرحله:** همهٔ مسیرها با همان intent resolver تصمیم بگیرند، رفتار در English/Persian روشن باشد و تست‌ها پاس شوند.

### 2) تحویل واقعی فایل در سرویس‌های بیرونی

- SoundCloud: مسیر جست‌وجو تا انتخاب source، کیفیت واقعی، طول فایل و انتقال؛ اول original lossless واقعی (FLAC/WAV)، سپس 320 kbps یا بالاتر، و فقط در نبود آن حداقل 256 kbps. Source زیر 256 فقط پس از تأیید صریح کاربر و نمایش bitrate دقیق عرضه شود؛ هیچ fallback خاموش، upsample یا ادعای 320 برای فایل کم‌کیفیت مجاز نیست. نتیجهٔ جست‌وجوی محدود باید تعداد candidateهای واقعاً بررسی‌شده و quality-tier هرکدام را ثبت کند؛ نبود 320 در sample محدود ادعای نبود آن در کل SoundCloud نیست.
- Deezer: یا منبع مجاز کامل پیدا و اعتبارسنجی شود، یا preview کوتاه با برچسب صریح و انتخاب پخش کاربر عرضه و decode شود؛ preview هرگز به‌عنوان دانلود/full-track معرفی نمی‌شود.
- YouTube: stage و علت `youtube-verification` را از گزارش امن/آزمون واقعی تفکیک کنیم؛ لینک واقعی ویدیو/Short روی دستگاه بررسی شود. اگر upstream جلوی دسترسی را می‌گیرد، آن را صریحاً blocked نگه داریم.
- Pinterest: ابتدا `35bsZ6sJQ` و سپس fixtureهای چندبخشی/تعداد بالا. Feed، section cursor، pin cursor، `expected count`, رسانهٔ opaque و انتقال تصویر/ویدیو جداگانه سنجیده شوند. RSS و full mixed board دو قابلیت متفاوت‌اند.

**پایان مرحله:** هر provider یا فایل قابل‌استفاده تحویل می‌دهد و تست انتقال/خواندن فایل پاس است، یا UI صادقانه حالت unavailable/preview را نشان می‌دهد؛ metadata به‌تنهایی pass نیست.

### 3) گزارش پیشرفت دانلود در اعلان سیستم

- هنگام انتقال فایل، notification باید پیشرفت واقعی و درصد (در صورت معلوم‌بودن اندازه/مقدار)، وضعیت‌های مناسب و پایان/خطا/لغو را نشان دهد؛ مقدار پیشرفت نباید ساختگی یا جلوتر از بایت‌های دریافت‌شده باشد.
- lifecycle اعلان با pause/resume/cancel، چند دانلود هم‌زمان، کانال اعلان و محدودیت نسخه‌های Android بررسی شود؛ tap روی اعلان باید به مورد دانلود مرتبط برسد.
- این کار فقط رفتار notification است و بازطراحی Download Manager داخل برنامه را شامل نمی‌شود؛ UI آن تا دریافت طرح کاربر دست‌نخورده می‌ماند.

**پایان مرحله:** تست‌های واحد/worker و device روی شروع، به‌روزرسانی درصد، پایان، خطا و لغو؛ اعلان هیچ‌گاه تکمیل کاذب یا درصد نادرست نشان ندهد.

### 4) Instagram: جست‌وجو، پروفایل، Reels و دانلود انتخابی

- جست‌وجوی username را از بازکردن پروفایل و از media preview جدا کنیم؛ exact username بدون fuzzy substitution.
- درخواست Posts و Reels را جداگانه و با paging/کاندیدای تصویر واقعی تست کنیم؛ Reels نباید از Posts فیلترشده تقلید شود.
- اشتراک یک post میان چند owner را در انتخاب و download به media/post ID canonical متصل کنیم؛ شمارندهٔ selection و منبع دانلود در UI و job باید یکی باشند.

**پایان مرحله:** تست‌های واقعی guest/account با skipped=0 و transferred/decoded media؛ محدودیت upstream مانع از ادعای پذیرش می‌شود.

### 5) Batch: ورودی، انتخاب، نام‌گذاری و پوشه‌بندی

- متن شلوغ در خود کادر به فهرست مرتب‌شدهٔ لینک‌های نرمال‌شده تبدیل شود؛ متن خام جایگزین محتوای تمیزشده نشود و شماره‌گذاری بیرون کادر نباشد.
- برای دانلود تکی، گروهی و ZIP یک قرارداد نام/مسیر واحد بسازیم؛ فایل‌ها زیر پوشهٔ صاحب/شناسهٔ صفحه ذخیره شوند و رفتار Batch با دانلود عادی هماهنگ باشد.
- shared post، carousel و duplicate URL با canonical IDs تست شوند؛ خطاهای جزئی نباید به موفقیت کامل گزارش شوند.

**پایان مرحله:** fixtureهای متن فارسی/انگلیسی، URLهای تکراری، چند مالک، پست مشترک و ZIP با manifest مسیرهای مورد انتظار را اثبات کنند.

### 6) Favorites و Monitor

- مدل repository را برای rename دسته، حذف عضو، انتقال یک/چند پروفایل و حذف دسته بررسی کنیم.
- حالت edit با badge منفی و تأیید Yes/No؛ long-press با انتخاب تیک‌دار و نوار Move/Delete/Cancel؛ انتقال باید اتمیک و بدون از دست‌دادن دسته‌بندی باشد.
- آیکون/جهت فلش Favorite در Monitor دقیقاً از همان کامپوننت/سمانتیک Home استفاده کند.

**پایان مرحله:** unit tests برای migration و عملیات چندانتخابی؛ UI tests برای dialog/bottom actions، cancel و confirmation.

### 7) بازطراحی تنظیمات

- از ساختار فعلی و اسکرین‌شات‌های 360dp/فونت بزرگ baseline بگیریم؛ ابتدا اطلاعات تکراری/گروه‌بندی را نقشه‌برداری کنیم.
- کیفیت ویدیو در یک ردیف قابل‌خواندن و بدون شکستن دکمه‌ها؛ About یک محل و یک بار نمایش نسخه.
- Privacy زیرمجموعهٔ About با متن کوتاه؛ Hidden Profiles زیر Privacy؛ حذف دکمهٔ جداگانهٔ License و بازکردن GPL با لمس عنوان/متن GPL.
- بخش‌های دیگر را جابه‌جا نکنیم مگر در طرح تأییدشده؛ کنتراست، RTL، اندازهٔ لمس و حالت فونت بزرگ حفظ شود.

**پایان مرحله:** Compose/UI tests برای ساختار، یک‌بار بودن version، navigation به GPL/privacy و عرض‌های باریک؛ اسکرین‌شات light/dark هر دو زبان مرور شود.

### 8) پرداخت بصری و چیدمان باقی‌مانده

- گوشهٔ tileهای پست در grid سه‌ستونه فقط اندکی گرد شود؛ Archive actions یک ردیف؛ Batch هم‌عرض Preview و Music همچنان دایره‌ای و متناسب.
- در preview بازشده از محتوای Batch و هر جای دیگری که همان actionها نمایش داده می‌شوند، سه دکمهٔ `Username`، `Open Instagram` و `Thumbnail` در یک ردیف افقی و هم‌راستا باشند؛ متن دقیق و یکسان در کل برنامه باشد. دکمهٔ Thumbnail دیگر واژهٔ Download نداشته باشد. در عرض‌های باریک، اندازه‌گذاری/فاصله/اسکرول یا راه‌حل responsive تست شود، نه اینکه بی‌صدا به ردیف بعد بشکند.
- Download Manager داخل برنامه فقط پس از دریافت طرح کاربر بازطراحی شود؛ تا آن زمان تغییرات ظاهری آن خارج از scope است.
- از تغییر گستردهٔ glass/theme در همان commit پرهیز؛ هر مورد screenshot/regression مستقل داشته باشد.

### 9) پذیرش نهایی و نسخه‌بندی

- ماتریس CI: unit/build، API29/API33، و live provider gates جدا. هر نتیجه، hash APK، package ID و محدودیت‌ها ثبت شود.
- شمارهٔ beta برای هر commit یا retry بالا نمی‌رود. ابتدا یک milestone کامل می‌شود، سپس یک APK قابل‌نصب صادر می‌شود.
- `VERSION_NAME` به‌شکل `3.2.0-beta.N`; `VERSION_CODE` برای هر APK توزیعی strictly increasing؛ package آزمایشی `.trial.b<code>` تا کنار نسخه‌های قبلی نصب بماند.
- برای هر artifact: commit منبع، run، ABI، checksum، تست‌های پاس/شکست‌خورده و عمر لینک ثبت شود. APK beta را با release رسمی امضاشده یا پذیرش همهٔ سرویس‌ها یکی نمی‌گیریم.
- نسخهٔ فعلی `3.2.0-beta.2` / code 40 ثابت می‌ماند تا milestone بعدی؛ شمارهٔ بعدی فقط بعد از جمع‌بندی مرحله‌های عملکردی و CI تعیین می‌شود.

## وضعیت شروع

- مرحلهٔ 1 تکمیل شد: `HomeInputRouter` به دکمه و IME Go متصل است؛ URLهای شناسایی‌شده مستقل از Music mode مسیر خود را دارند و متن ساده فقط با Music mode جست‌وجو می‌شود. برچسب دکمه هم بر اساس action واقعی تعیین می‌شود، نه صرفاً وضعیت toggle. تست واحد لینک‌های رسانه، Deezer/Spotify، متن، ورودی نامعتبر و نام کاربری Instagram را پوشش می‌دهد.
- اجرای محلی Gradle ممکن نبود (`JAVA_HOME` و `java` در workspace موجود نیست). CI نهایی روی commit `e8988e3` موفق بود: تست‌های واحد، debug APK و Device smoke در API29 و API33 پاس شدند. `public-diagnostics` عمداً skipped بود؛ بنابراین این نتیجه پذیرش provider زنده را ثابت نمی‌کند.
- یک اجرای زودتر API33 به‌طور گذرا با `No compose hierarchies found` شکست خورد؛ اجرای کامل بعدی روی همان کد در API29 و API33 پاس شد، پس مانع باز فعلی برای مرحلهٔ 1 نیست.
- CI اولیه روی commit قبلی تست Spotify را شکست داد؛ علت regex استخراج URL با escape اشتباه بود. regex اصلاح شد و CI بعدی و نهایی تست‌ها را پاس کردند.
- مرحلهٔ 1 تکمیل است. مرحلهٔ 2 باز است. در live run `49941618984` unit/build موفق شد، اما device smoke هر دو API29 و API33 شکست خوردند. SoundCloud در دو query و 10 candidate هیچ منبع original/lossless یا 320 kbps نداد: 7 مورد فاقد فرمت واجدکیفیت و 3 مورد با refusal عمومی extractor؛ هیچ فایلی برای انتقال انتخاب نشد. این تشخیص از counterهای امن instrumentation است؛ علت سه refusal عمومی هنوز نیازمند طبقه‌بندی بیشتر است.
- Pinterest full-board live gate همچنان باز است. `49994229730` (روی `b41b093`) سبزِ unit/build اما قرمزِ device بود: enumeration با opaque pin خیلی زود متوقف می‌شد. پس از اصلاح traversal، `49996228435` و `49996679819` fixtureهای نادرست را آشکار کردند؛ دومی نشان داد parse تصویر گمشده برای opaque ID، `AppError.NotFound` می‌دهد. این خطا اکنون فقط برای opaqueها به unavailable تبدیل می‌شود؛ numeric IDها همان رفتار قبلی را دارند.
- `49997240245` پس از unit/build سبز، هر دو device را به‌علت `pinterest-section-incomplete` رد کرد: شمارندهٔ یکی از sectionها با فهرست سرو‌شده نمی‌خواند و همان زمان traversal زود قطع می‌شد. حالا اختلاف شمارنده‌ها ثبت می‌شود، بقیهٔ section/feed cursorها هم مصرف می‌شوند و سپس refusal شمارنده‌دار می‌آید. `50039523181` فقط به‌علت assertionهای قدیمی فاقد suffix `section_missing=0` در unit شکست خورد؛ آن‌ها اصلاح شدند.
- `50040145975` و `50044182141` unit/build را گذراندند اما deviceها هنوز در مسیر widget/PinResource به 404/`NotFound` خوردند. Widget payload ممکن است `section_count` را نداشته باشد؛ بنابراین guard داخل widget کافی نبود و مسیر اصلی اکنون از preflight widget عبور نمی‌کند: ابتدا Board/sections/feeds صفحه‌بندی‌شده بررسی می‌شوند؛ widget فقط supplement شمارش‌محور برای board بدون section است. `50042061276` نیز نشان داد transfer واقعی یک نمونهٔ board ممکن است از `PinterestPublic.download` با `NotFound` رد شود؛ این را نمی‌توان موفقیت انتقال دانست. `50048016682` unit/build سبز داشت اما دو device همچنان target پنج‌بخشی را با `NotFound` رد کردند و نمونهٔ Blue با `external-extractor-or-access` متوقف شد. تست‌های live اکنون این refusalهای شناخته‌شده را به‌صورت نتیجهٔ unavailable ثبت می‌کنند، همهٔ sampleهای ممکن را می‌سنجند و در صورت هر خطای transfer از ساخت ZIP ناقص خودداری می‌کنند. اجرای `50050559266` روی commit `9dc1a13` unit/build و device smoke هر دو API29/API33 را سبز کرد؛ بااین‌حال annotation آن run فقط generic بود و نتیجهٔ دقیق live board در artifact مانده، بنابراین از آن اجرای سبز به‌تنهایی دانلود کامل Pinterest را ادعا نمی‌کنیم. اکنون تست‌ها نتیجهٔ refusal را با شمارنده‌ها ثبت می‌کنند و instrumentation report آن status امن را در خروجی CI نشان خواهد داد. همچنین `collectionExpected` به mediaهای حاصل از BoardFeed افزوده شده تا مقایسهٔ live با شمارندهٔ برد معتبر باشد؛ اجرای `50052870679` unit/build را سبز کرد، اما هر دو device smoke قرمز شدند: پنج‌بخشی به‌صراحت `not-found` در metadata پیش از اثبات listing گزارش کرد (coverage نامشخص، بدون ZIP) و مسیر full/short board به `external-extractor-or-access` خورد؛ run نه پذیرش full-board Pinterest است نه انتقال رسانهٔ آن برد. اصلاح mixed-board gate نیز listing/count evidence و transfer per-item با refusal صریح/بدون ZIP را انجام می‌دهد. اجرای `50054911603` روی commit `36e2020` unit/build و هر دو device را سبز کرد؛ اما status parser فقط `.` (progress) را ثبت کرد، نه شاخهٔ واقعی transfer/refusal، پس این run هم پذیرش فایل کامل نیست. parser اکنون status-only streamهای امن را به testcase فعال وصل می‌کند. اجرای `50057080082` روی `4aa8257`، unit/build و API29 را گذراند، ولی API33 به‌علت discovery زندهٔ Deezer با `music-provider-unavailable` شکست خورد. API29 اکنون گزارش واقعی پنج‌بخشی را نشان داد: `reason=not-found`, coverage اثبات‌نشده و بدون ZIP؛ این معتبرسازیِ رفتار unavailable است نه برد کامل. اجرای run نیز هنوز outcome روشن برای mixed board/full-short board در annotationها نداشت. مرحلهٔ ۲ Pinterest همچنان باز است؛ اجرای live بعدی باید روشن کند آیا mixed board واقعاً transfer/ZIP کامل می‌کند یا refusal مشخص می‌دهد.
- تغییر جاری در live gate: هر پنج section و تمام cursorها باید مصرف شوند؛ سپس یا نمونهٔ هر section واقعاً transfer/decode و ZIP شود، یا refusal شمارنده‌دار/transfer به‌صورت صریح گزارش شود و ZIP ناقص ساخته نشود. سبزشدن refusal فقط آزمون رفتار صادقانهٔ unavailable است، نه پذیرش دانلود کامل Pinterest. هنوز اجرای CI اصلاح‌شده با هر دو device لازم است. اجرای موسیقی `49992498939` مستقل است؛ Deezer فقط preview و SoundCloud فقط نمونهٔ آزموده‌شده دارد، پس مرحلهٔ ۲ کامل نیست.
- اجرای تفکیک‌شدهٔ live music `49943349014` (`live_music=true`, commit `4a68725`) موفق شد Discovery واقعی SoundCloud/Deezer را تأیید کند، اما هر دو API29/API33 رد کردند انتقال full-track SoundCloud: 10/10 candidate نامزد واجدشرط نشدند؛ در هر دستگاه 7 `soundcloud-320-source-unavailable` و 3 `external-extractor-or-access` بود، و `download_disabled=0`. بنابراین آزمون نه به دانلود واقعی رسید نه به decode/تگ‌ها. Unit/build همان run موفق بودند.
- تکرار live music روی commit `2a5b61a` در run `49945274158` هم همان نتیجه را داد: Unit tests و build سبز؛ Device smoke API29 و API33 قرمز. هر دستگاه 2 query و 10 candidate را بررسی کرد؛ 7 مورد کیفیت لازم نداشتند و 3 مورد refusal عمومی extractor داشتند، هیچ download-disabled یا فایل منتقل‌شده‌ای ثبت نشد. آمار امن ABR در هر دستگاه `0:2,96:1,160:4`، original واجدشرایط صفر و preview چهار بود. بنابراین diagnostic جدید جزئیات مشاهده‌شده را روشن کرد، اما پذیرش واقعی فایل کامل هنوز رخ نداده و مرحلهٔ 2 باز است. این نمونه‌گیری فقط دربارهٔ candidateهای این اجراست، نه اثبات نبود هر فایل واجدکیفیت در کل SoundCloud.
- در run `49985274407` روی commit `a4ac213`، Unit tests و build موفق شدند و آزمون live SoundCloud روی هر دو API29 و API33 فایل واقعی را منتقل کرد؛ bitrate منبع/خروجی، تطبیق مدت با metadata (بیش از 60 ثانیه، با تلرانس محدود)، decode و تگ‌های title/artist/art پاس شدند. بنابراین مسیر SoundCloud برای sourceهای واقعیِ بدون preview و حداقل 128 kbps اکنون شاهد پذیرش device دارد؛ این تضمین دسترسی به هر ترک نیست.
- در اجرای متعاقب `49992498939` روی همان کد `3951834`، Unit tests/build و تمام smokeهای device روی API29 و API33 موفق شدند. هر دو دستگاه هم انتقال/اعتبارسنجی SoundCloud و هم تست Deezer را پاس کردند: پنج نتیجهٔ Deezer preview از host رسمی `cdnt-preview.dzcdn.net` پذیرفته شد؛ تست preview واقعی را با سقف 8 MiB دریافت، با Android decode و duration را زیر 45 ثانیه سنجید. این **preview کوتاه** است، نه full-track. SoundCloud واقعی نیز source bitrate حداقل 128 kbps را با خروجی سنجید، مدت فایل را با metadata (بیش از 60s و تلرانس 5%) تطبیق داد و decode/tag readback را پاس کرد.
- اجرای پیشین `49989469110` روشن کرد که Deezer search endpoint و جزئیات track هر دو host واقعی `cdnt-preview.dzcdn.net` را advertised می‌کنند؛ این host به allowlist دقیق افزوده شد. در اجرای `49992498939` مسیر preview دیگر رد نشد. اکنون UI فقط با انتخاب صریح کاربر پیش‌نمایش را پخش می‌کند، زمان کوتاه را برچسب می‌زند و full-track را ادعا نمی‌کند.
- منبع yt-dlp ثابت‌شدهٔ `2026.12.12` را از wheel محلی بررسی کردم: original download فقط وقتی SoundCloud خودش `downloadable` و `has_downloads_left` اعلام کند درخواست می‌شود؛ 401 مخصوص دانلود original یعنی نیاز به کاربر ثبت‌شده و 403 به معنی عدم دسترسی client است. جریان پیش‌فرض عمومی، ترنسکدهایی با bitrate واقعی می‌دهد. این شواهد با refusal upstream سازگار است؛ آن را با تغییر quality filter یا تظاهر 128/256 به 320 دور نمی‌زنیم.
- تست SoundCloud اکنون خطا را با شمارش‌های امن و بدون URL/track/token گزارش می‌کند؛ پیام‌های شناخته‌شدهٔ download-disabled و HTTP 401/403 هم stage امن می‌گیرند، اما سه refusal این run هنوز پیام عمومی بودند. UI stage تازه برای YouTube verification و Pinterest refusal پیام صریح‌تری می‌دهد. با وجود این اصلاحات app-side، stage 2 را تا وقتی فایل واقعی از منبع واجدکیفیت یا وضعیت unavailable شفاف و به‌طور مستقل آزموده نشود اعلام تکمیل نمی‌کنیم.
- درخواست‌های تازه ثبت شد: مرحلهٔ 3 اعلان دانلود با درصد/وضعیت واقعی (بدون بازطراحی Download Manager)، و مرحلهٔ 8 یک‌ردیفه‌کردن و یکسان‌سازی متن actionها در سراسر برنامه: `Username | Open Instagram | Thumbnail`. طرح ظاهری Download Manager بعد از دریافت طرح کاربر اجرا می‌شود.
- بنابراین برنامه اکنون 9 مرحله دارد؛ مرحلهٔ جاری همچنان 2 است و مرحله‌های تازه ترتیب آن را دور نمی‌زنند.
- تصمیم کیفیت SoundCloud از کاربر: original lossless واقعی (FLAC/WAV) در اولویت، سپس 320 kbps یا بالاتر، سپس حداقل 256 kbps فقط اگر format tier 320 در metadata ترک منتخب موجود نباشد. 128 تا 255 خودکار ممنوع است و فقط با تأیید صریح کاربر عرضه می‌شود؛ refusal انتقال 320 مجوز downgrade خاموش نیست. پیاده‌سازی فعلی تغییر selector و اعتبارسنجی بیت‌ریت، prompt دو‌زبانه برای منبع پایین‌تر، scan همهٔ candidateهای bounded در live test پیش از رتبه‌بندی کیفیت، و گزارش امن tier/count در CI را اضافه می‌کند. 33 تست Python گزارش ابزار، syntax اسکریپت و XML ترجمه‌ها پاس شده‌اند. اجرای live CI `50129193309` روی `b445e82`، unit/build و smokeهای API29/API33 را گذراند. API29 outcome امن و واقعی ثبت کرد: بعد از بررسی 10 candidate هیچ tier خودکار واجدشرطی نبود، تست به‌صورت صریح 160 kbps را انتخاب کرد و انتقال full-track با duration برابر 117607/117609 ms، decode و tags پاس شد. این شاهد انتقال فقط برای همان source در tier صریحِ زیر 256 است؛ اثبات 320 یا 256 نیست. API33 نیز gateها را گذراند؛ گزارش امن run بعدی (`50135731699`) tier و outcome دقیق هر دو دستگاه را ثبت کرد. اجرای قبلی `50127133817` پیش از مسیر انتخاب صریح در API29 نتیجهٔ 4 candidate زیر 256 و صفر eligible داشت؛ این موجب اصلاح تست شد تا explicit fallback را واقعی منتقل و دقیقاً گزارش کند. مرحلهٔ 2 هنوز باز است.
- گام دومِ مرحلهٔ ۲ (مسیرهای موسیقی) در اجرای تفکیک‌شدهٔ `50135731699` روی `4add67a` روی API29/API33 گذشت و همان outcomeها در CI `50140868871` نیز تأیید شدند. آن run ده candidate محدود SoundCloud بررسی کرد و فقط پس از انتخاب صریح، 160 kbps را با bitrate واقعی، مدت `117607/117609 ms`، decode و tags منتقل کرد؛ 256/320 اثبات نشد. Deezer preview واقعی `479827` بایتی و `29989 ms` با audio track بود (full-track=false). هر دو URL عمومی YouTube با `youtube-verification` رد شدند و هیچ فایل موفقی باقی نماند؛ این refusal حفظ شد، نه دور زده. آزمون مستقل consent UI در تلاش قدیمی `a091838` درست build نشد و به‌علت log ناکافی آن موقع علت روشن نبود.
- پیگیری روی کد جاری: run تفکیک‌شدهٔ `50186530312` روی `27af876` همان انتقال واقعی 160 kbps SoundCloud را در هر دو API و Deezer preview را ثبت کرد. برای جست‌وجوی گسترده‌تر، تست live SoundCloud اکنون پنج query محدود را بررسی می‌کند (تا 25 candidate، بدون Deezer/Spotify اضافی) و بالاترین tier واقعیِ واجدشرط را برمی‌گزیند؛ در run `50192391761` روی `4f1c0cc` هر دو دستگاه هنوز `eligible=0` برای 256/320/lossless داشتند و فقط 160 kbps با `test_selected_lower_tier=true` منتقل شد، با duration `117607/117609 ms`, decode و tags. این نتیجه جست‌وجوی محدود است، نه اثبات نبود source واجدشرط در کل SoundCloud.
- مسیر رضایت پایین‌کیفیت از UI به یک composable مستقل منتقل و دو Compose device test اضافه شد: prompt bitrate دقیق را نشان می‌دهد؛ Confirm فقط انتخاب همان bitrate را صدا می‌زند و Cancel هیچ انتخابی نمی‌کند. این تست‌ها در run `50192391761` همراه device smoke هر دو API موفق شدند. Live transfer test هنوز Confirm را در fixture زنده شبیه‌سازی می‌کند؛ بنابراین user-click-to-provider integration را با فایل واقعی یکی نمی‌گیریم.
- YouTube در اجرای تفکیک‌شدهٔ `50188426827` روی هر دو API برای نمونهٔ عمومی و Short صریحاً `youtube-verification` upstream ثبت کرد؛ فایل موفقی منتقل نشد. طبق محدودیت کاربر، challenge/refusal را دور نمی‌زنیم؛ برای YouTube تا وجود مسیر/منبع مجاز و قابل‌دسترسی، نتیجهٔ «دانلود واقعی» منفی می‌ماند. Deezer نیز فقط preview کوتاه است، نه full-track. پس گام دوم موسیقی در breakdown شش‌گامی شواهد روشن دارد اما برای 256/320 و YouTube transfer پذیرش مثبت ندارد؛ مرحلهٔ ۲ از ۹ همچنان باز است.
- در breakdown شش‌گامی پذیرش مرحلهٔ ۲: گام ۱ (معیارها و ماتریس) تکمیل است؛ گام ۲ (موسیقی) فقط evidence موردی دارد و به‌علت نبود candidate تأییدشدهٔ 256/320 و عدم انتقال واقعی YouTube، پذیرش کامل نیست. گام ۳ در live CI `50156759962` روی API29/API33 و diagnostic-only `50156760153` اجرا شد. Mixed board (`Parhamofficial/cool-crafts`) در هر دو دستگاه با شمارندهٔ `18/18`، `sections=0`, `section_pages=0`, `section_cursors=0`, `feed_pages=1`, `feed_cursors=0` کامل enumerate شد؛ این run عمداً هیچ رسانه‌ای منتقل نکرد و ZIP نساخت. برد پنج‌بخشی `pin.it/35bsZ6sJQ` به `/estabadesu/ilmstbltitiai/` redirect شد، اما درخواست Pinterest `BoardResource` با HTTP 404 برگشت؛ app روی هر دو دستگاه `metadata:not-found` دید و diagnostic ساختاری مرحلهٔ دقیق `Board-http-404` را ثبت کرد. پس coverage این برد اثبات‌نشده و نتیجه‌اش upstream refusal در مرحلهٔ Board است؛ هیچ transfer/ZIP انجام نشد. گام ۳ برای این دو ورودی مستند است؛ برد پنج‌بخشی تا وقتی listing کامل در دسترس نباشد متوقف می‌ماند.
- گام ۴ در dispatch `50159234004` روی `5a6fb26` پس از rerun هر دو API29/API33 را گذراند: mixed board `18/18` enumerate و `18/18` transfer/decode شد (`photos=5`, `videos=13`, `video_frames_decoded=13`)؛ گام ۴ هیچ ZIP نساخت. API33 شکست اولیهٔ همین run مربوط به تست UI نامرتبط `BatchScreenshotLayoutTest...` (`No compose hierarchies found`) بود؛ rerun job شکست UI را رفع کرد و تست Pinterest را سبز نشان داد. PR run `50159247063` نیز CI کلی را سبز کرد اما flag transfer در آن روشن نبود؛ به‌عنوان شاهد انتقال استفاده نمی‌شود.
- گام ۵ در run تفکیک‌شدهٔ `50164945424` روی `9a3d8a5`، unit/build و دو device را گذراند. full/short یک collection و ordered ID list یکسان داشتند؛ `expected=18 enumerated=18 transferred_decoded=18/18`. ZIP هر دو دستگاه 18 media entry و 18 unique media hash داشت و readback SHA-256 با transferred sourceها برابر بود؛ API29 `64240370` بایت و API33 `64240357` بایت. هر دو outcome به‌طور صریح `complete ZIP created` ثبت کردند. این فقط نتیجهٔ mixed board ثابت‌شده است و برد پنج‌بخشی را پوشش نمی‌دهد.
- گام ۶ برای implementation revision `4e4d5ca` با run `50167057170` (dispatch) و PR run `50167053209` تکمیل شد: unit/build و API29/API33 همگی سبز؛ هیچ live provider در این دو run روشن نبود، بنابراین شواهد provider در همان runهای مجزای بالا گزارش شده‌اند. در live Pinterest archive run `50164945424` نیز هر دو device با outcome `complete ZIP created` گذشتند. بعد از این جمع‌بندی فقط همین دو سند تغییر کرده‌اند؛ CI نهایی روی HEAD مستنداتی `b6c5e36` با dispatch `50168737086` و PR run `50168730643` نیز گذشت (unit/build و API29/API33 همگی سبز). گزارش تفکیک‌شده نتیجهٔ Pinterest برای mixed board مثبت است، اما پنج‌بخشی به‌علت upstream 404 و coverage نامعلوم پذیرفته نیست؛ بنابراین هیچ ادعای پذیرش کلی Pinterest یا تکمیل خودکار پوشش boardها نداریم.
