# تحقیق مستقل: پروفایل Instagram بدون ورود و عکس پروفایل با بیشترین کیفیت

## دامنه و وضعیت

طبق درخواست کاربر، این دور فقط تحقیق است: هیچ فایل کد/منبع/تنظیم build برنامه تغییر داده نشد، build یا انتشار جدیدی آغاز نشد، session یا رمز کاربر درخواست یا مصرف نشد. این گزارش به معنای رفع خطا در APK نیست.

مبنای بررسی: سورس فعلی برنامه، سورس و تاریخچهٔ دو کتابخانهٔ واقعی، مستندات رسمی Meta، و توضیحات چند سرویس عمومی. منابع تجاری شاهد ادعای ارائه‌دهنده‌اند، نه اثبات جزئیات مخفی بک‌اند یا کیفیت واقعی خروجی.

## جمع‌بندی اصلی

۱. برای پروفایل مهمان، مسیر مشخص و دارای شاهد upstream وجود دارد: **HTML صفحهٔ عمومی با درخواست navigation → JSONهای Relay داخل script → __bbox.result.data → xig_user_by_username → ادغام رکوردهای همان حساب → pk عددی**. endpoint قدیمی web_profile_info نباید تنها مرجع یا شرط لازمِ موفقیت باشد.

۲. وجود کد HTML-first در برنامه کافی نیست: parser فعلی چند تفاوت مهم با قرارداد جدید دارد. از جمله اولویت‌دادن به id به‌جای pk، الزام وجود avatar در همان رکورد، و ادغام‌نکردن همهٔ metadataهای هم‌هویت. این‌ها یافتهٔ مقایسهٔ کد هستند، نه اثبات اینکه همهٔ شکست‌های شبکهٔ گوشی از parser می‌آیند.

۳. دریافت مشخصات پروفایل و دریافت عکس واقعاً بزرگ دو مسئلهٔ مستقل‌اند. ممکن است HTML نام و شمارش را بدهد اما فقط آواتار۱۵۰پیکسلی داشته باشد. پس موفقیت metadata، موفقیت HD نیست.

۴. «سایت بدون لاگین کار می‌کند» فقط ثابت می‌کند بازدیدکننده مجبور به ورود نیست. بعضی سرویس‌ها صریحاً از backend، cache، API key یا residential proxy حرف می‌زنند. از این نمی‌توان نتیجه گرفت همان کار با یک درخواست مستقیم از هر گوشی و هر IP شدنی است. استفادهٔ پنهان سایت‌ها از session نیز بدون سورس/قرارداد یا آزمایش قابل اثبات نیست.

---

## ۱. شاهد فنی معتبر برای مسیر مهمان

### Instaloader

Snapshot سورس بررسی‌شده:
`1edcfb49130506d222d53ea283ae94334f99252c`

- `InstaloaderContext._get_page()` با anonymous session، HTML پروفایل را می‌گیرد؛ headerهای navigation آن شامل Accept: text/html، Sec-Fetch-Dest: document، Sec-Fetch-Mode: navigate، Sec-Fetch-Site: none هستند.
- redirect ورود را از صفحهٔ واقعی جدا می‌کند؛ نتیجهٔ خطا را صفحهٔ خالی موفق فرض نمی‌کند.
- `get_page_data()`، scriptهای application/json را parse می‌کند و recursive از `__bbox.result.data` نتایج query را می‌گیرد.
- `Profile._from_page()` رکوردهای `xig_user_by_username` را با هم ادغام می‌کند. توضیح صریح سورس: **id صفحه شناسهٔ کاربر نیست؛ pk شناسهٔ کاربر است.** سپس id داخلی کتابخانه را از pk می‌سازد.
- normalize آن از جمله `all_media_count` را برای شمارش مدیای صفحهٔ مهمان می‌شناسد.

این صرفاً یک ایدهٔ وبلاگی نیست: PR2765 در ۱۲ اکتبر۲۰۲۶ merge شده و نویسنده نتیجهٔ تست مستقیم با Instagram را ثبت کرده است: پروفایل عمومی بدون ورود resolve و عکس پروفایل دانلود شده؛ اما endpointهای قدیمی می‌توانسته‌اند HTTP401 بدهند.

منابع:
- [PR2765، شرح مسئله و تست](https://github.com/instaloader/instaloader/pull/2765)
- [commit مهاجرت HTML-first](https://github.com/instaloader/instaloader/commit/0cf00a60794fe41093b43148f3bb1cdebc3e316d)
- [سورس pin‌شدهٔ context](https://github.com/instaloader/instaloader/blob/1edcfb49130506d222d53ea283ae94334f99252c/instaloader/instaloadercontext.py)
- [سورس pin‌شدهٔ Profile](https://github.com/instaloader/instaloader/blob/1edcfb49130506d222d53ea283ae94334f99252c/instaloader/structures.py)

### instagrapi و دام «public یعنی بدون session»

Snapshot بررسی‌شده:
`1cfc2879f9a65214ace9769b808fe3dbc7b8adbc`

در user.py متدهای public/gql وجود دارند، اما مسیر v2 قبل از درخواست می‌تواند `inject_sessionid_to_public()` را صدا بزند؛ wrapper اصلی user_info نیز در برخی خطاها سراغ private API می‌رود. بنابراین صرف موفقیت یک نمونهٔ instagrapi یا وجود کلمهٔ public در اسم متد، شاهد موفقیتِ بدون session نیست. این کتابخانه را نباید بدون ممیزی به عنوان راه‌حل مهمان معرفی کرد.

[سورس pin‌شده](https://github.com/subzeroid/instagrapi/blob/1cfc2879f9a65214ace9769b808fe3dbc7b8adbc/instagrapi/mixins/user.py)

---

## ۲. مقایسهٔ دقیق با کد فعلی Aumakua؛ بدون تغییر کد

| محل | رفتار فعلی | تفاوت/ایراد قابل‌بررسی |
|---|---|---|
| PublicInstagramClient.profileMetadata | اول HTML، بعد API | جهت کلی درست است؛ پس تکرار پیشنهاد «اول HTML» به‌تنهایی اصلاح تازه‌ای نیست |
| PublicInstagramClient.request | headerهای navigation برای bootstrap | بیشتر headerهای لازم همین حالا وجود دارند؛ افزودن دوبارهٔ App-ID یا تغییر تصادفی UA راه‌حل اثبات‌شده نیست |
| PublicProfileHtml.parse / findUser | id غیرخالی را قبل از pk انتخاب می‌کند | اگر id از نوع Relay/opaque باشد، pk عددی صحیح کنار گذاشته می‌شود؛ پروفایل کامل ممکن است رد یا به privacyKnown=false تنزل کند |
| ProfileParser.parse | id سپس pk | همان مشکل در لایهٔ normalize هم وجود دارد |
| PublicProfileHtml.findUser | فقط رکورد usernameدار همراه avatar را می‌پذیرد | رکورد کامل privacy/counts بدون avatar ممکن است حذف شود، در حالی که query دیگر عکس همان حساب را دارد |
| PublicProfileHtml.findUser | از رکوردهای هم‌نام فقط avatar را ادغام می‌کند | queryهای جداگانهٔ مشخصات/رسانه باید با کنترل pk و هویت همان حساب ادغام شوند؛ صرف تطبیق username برای ترکیب شناسه‌های متفاوت کافی نیست |
| شمارش مدیا | media_count یا edge legacy | all_media_count صفحهٔ logged-out پوشش صریح ندارد |
| عکس HD | endpoint عددی info و fallback به avatar قبلی | fallback ممکن است۱۵۰پیکسلی باشد؛ نبود HD نباید به «دانلود اصل» تعبیر شود |
| رتبه‌بندی avatar | حدس اندازه از s150/s320 و اولویت فیلد | نام _hd یا امتیاز تخمینی۳۲۰ اندازهٔ واقعی فایل را اثبات نمی‌کند؛ برای تضمین بالاترین کیفیت باید بایت تصویر decode و ابعاد واقعی سنجیده شوند |

**حدود تشخیص:** بدون raw HTML/وضعیت transport همان اجرای شکست‌خوردهٔ گوشی، نمی‌توان گفت مشکل اصلی آن اجرا HTTP403 بوده یا parser. اگر پاسخ قبل از parse رد شده باشد، اصلاح pk به‌تنهایی آن را حل نمی‌کند. باید این دو دسته جدا ثبت شوند، بدون ذخیرهٔ cookie/HTML حساس.

---

## ۳. روش پیشنهادی دقیق برای metadata مهمان

این نقشهٔ پیاده‌سازی آینده است، نه تغییر انجام‌شده در این دور.

۱. username را normalize و validate کن؛ profile page فقط روی میزبان رسمی مجاز درخواست شود.
۲. context کاملاً جدا از حساب واردشده؛ عدم استفاده از sessionid/ds_user_id/Authorization کاربر. کوکی موقت guest، اگر لازم باشد، با credential حساب یکی نیست و نباید با آن مخلوط شود.
۳. یک درخواست navigation محدود به HTML؛ تفکیک 200 معتبر، login redirect، challenge، 401/403، 404 و 429. صفحهٔ ورودِ HTTP200 نباید پروفایل محسوب شود.
۴. تمام JSONهای application/json/Relay صفحه را با سقف بایت/عمق parse کن؛ از __bbox.result.data به xig_user_by_username برس، نه جست‌وجوی بی‌قید اولین username شبیه هدف.
۵. رکوردهای کامل/ناقص همان حساب را با pk عددی یکسان و username هدف ادغام کن؛ id opaque را جای pk نگذار. اگر فقط id legacy عددی وجود داشت با قرارداد جدا validate شود.
۶. شمارش‌های دقیق follower_count/following_count/media_count/all_media_count و پرچم is_private را normalize کن. عدد گرد‌شدهٔ og:description نباید عدد دقیق معرفی شود.
۷. اگر metadata لازم از HTML برگشت، درخواست غیرضروری به API نزن. اگر بخشی واقعاً نبود، فقط fallback محدود و قابل‌تشخیص انجام بده؛ 429/challenge نباید به زنجیرهٔ بی‌پایان endpointها تبدیل شود.
۸. نمایش metadata مستقل از دسترسی به feed/story/highlight باشد؛ شکست یک تب نباید سربرگ پروفایلِ قبلاً دریافت‌شده را حذف کند.
۹. cache کوتاه با زمان دریافت و stale state، dedupe درخواست‌های هم‌زمان، debounce جست‌وجو و احترام به Retry-After. cache قدیمی نباید به‌عنوان پاسخ تازه نمایش داده شود.

### جایگاه WebView

مرورگر guest می‌تواند آزمایش مقایسه‌ای بعدی باشد، نه پیش‌فرض اولین تلاش: سورس Instaloader نشان می‌دهد گاهی HTML مستقیم کافی است. موفقیت Chrome و شکست OkHttp روی یک شبکه می‌تواند به cookie/transport/JS تفاوت داشته باشد؛ از آن نمی‌توان خودکار نتیجه گرفت «حتماً JS لازم است». WebView برنامه نیز ممکن است cookie store مشترک با ورود داشته باشد؛ guest واقعی نیاز به جداسازی دارد. هیچ حل خودکار CAPTCHA یا چرخاندن هویت برای عبور از challenge در این تحقیق پیشنهاد نشده است.

---

## ۴. عکس پروفایل: دقیقاً کدام کیفیت؟

### داده‌هایی که باید بررسی شوند

- `profile_pic_url`: ممکن است thumbnail باشد.
- `profile_pic_url_hd`: برچسب HD، به‌تنهایی تضمین۱۰۸۰ یا original نیست.
- `hd_profile_pic_url_info`: در صورت برگشت، url و اندازه‌های اعلام‌شدهٔ نسخهٔ بزرگ‌تر.
- `hd_profile_pic_versions`: candidateهای مختلف؛ باید هم‌هویت و مربوط به عکس جاری باشند.

### روش فنی صحیح

۱. همهٔ candidateهای واقعاً برگشته برای همان user ID و عکس فعلی جمع شوند.
۲. ابتدا اندازهٔ اعلام‌شده/معتبر و سپس **ابعاد واقعی فایل دانلودشده** مقایسه شود؛ Content-Length معیار کیفیت نیست و نام فیلد هم کافی نیست.
۳. URL امضاشده بدون هیچ تغییر path/query مصرف شود؛ s150 را به s1080 تغییر نده، پارامتر stp یا امضا را حذف نکن، upscale نکن.
۴. صحت image MIME، decode، ابعاد و non-placeholder بودن بررسی شود؛ اگر URL منقضی شده، metadata همان حساب با بودجهٔ درخواست مشخص تازه شود.
۵. بالاترین فایل موجود با بایت اصلیِ همان پاسخ ذخیره شود، نه screenshot یا re-encode. ابعاد واقعی در UI/metadata اعلام شود.
۶. اگر فقط۱۵۰×۱۵۰ برگشت، همین را صریح نشان بده. آن را HD یا original معرفی نکن؛ همچنین ادعا نکن حتماً هیچ نسخهٔ بزرگ‌تری در زیرساخت Instagram وجود ندارد.

### شاهد محدودیت guest در مقابل HD

در سورس Instaloader، property `profile_pic_url` صریحاً مسیر HD موبایل را مشروط به logged-in می‌کند و در غیر این صورت از metadata وب استفاده می‌کند. شرح PR2765 نیز از thumbnail۱۵۰×۱۵۰ صفحهٔ logged-out در مقابل full-size مسیر query واردشده حرف می‌زند. بنابراین این منبع، امکان resolve پروفایل بدون ورود را پشتیبانی می‌کند، اما **HD واقعیِ بدون ورود برای همهٔ حساب‌ها را تضمین نمی‌کند**.

مسیر شناخته‌شدهٔ عددی `/api/v1/users/<user-id>/info/` می‌تواند candidateهای HD بدهد، اما نباید عمومی/بدون‌ورودِ تضمینی فرض شود. fallback فعلی برنامه به این مسیر نیز جای اثبات نتیجهٔ واقعی روی گوشی را نمی‌گیرد.

---

## ۵. سایت‌های مشابه دقیقاً چه چیزی را ثابت می‌کنند؟

| سرویس/منبع خوانده‌شده | شاهد آشکار | چیزی که اثبات نشده |
|---|---|---|
| insta-pfp | صفحهٔ عمومی از درخواست از طریق سرویس و REST API با کلید و credits صحبت می‌کند | backend دقیق و استفاده/عدم‌استفاده از session نزد ارائه‌دهنده؛ کیفیت واقعی همهٔ حساب‌ها |
| GWAA DP Viewer | خودش backend و cache و proxy کردن تصویر از CDN خودش را توضیح می‌دهد | ادعای همیشگی۱۰۸۰+، برابر بودن با فایل upload اولیه، و عدم log؛ تبلیغ به‌تنهایی audit نیست |
| Apify receptional_blender | صریحاً HTTP web_profile_info + residential proxy و sessionCookie اختیاری با موفقیت بیشتر را توضیح می‌دهد | تضمین موفقیت این actor روی حساب/شبکهٔ کاربر؛ سورس خصوصی آن را اجرا نکردیم |
| APIهای کلیددار | no Instagram login برای مشتری، اما authentication و هزینهٔ خود API | no session در backend؛ کلیدشان نباید داخل APK عمومی قرار بگیرد |

منابع:
- https://insta-pfp.com/en
- https://gwaa.net/instagram-dp-viewer
- https://apify.com/receptional_blender/instagram-profile-insights
- https://www.instagapi.com/instagram-profile-api

در منابع تجاری حتی ادعای سقف کیفیت متناقض است: یکی guest را تا حدود۳۲۰ معرفی می‌کند و دیگری۱۰۸۰+ تبلیغ می‌کند. بدون دریافت فایل واقعی و اندازه‌گیری، هیچ‌کدام مرجع سقف سراسری نیستند. این تحقیق username یا session کاربر را برای تست به این ارائه‌دهندگان ارسال نکرد.

### نتیجهٔ معماری

برای نسخهٔ بدون backend، بهترین مسیر قابل‌دفاع همان HTML-first صحیح و استفاده از دادهٔ واقعاً برگشته است. اگر نیاز محصول «موفقیت مهمان نزدیک به سایت‌های سروردار» باشد، backend تحت کنترل و شفاف یا provider دارای قرارداد باید جدا ارزیابی شود؛ هزینه، quota، ارسال username، محل نگهداری و freshness باید روشن باشند. backend به‌خودی‌خود تضمین موفقیت یا ریسک صفر نیست. استفاده از سرویس عمومی یک سایت به‌عنوان API مخفی و بی‌اجازه پیشنهاد نمی‌شود.

---

## ۶. API رسمی Meta چه می‌دهد؟

Business Discovery طبق مستندات رسمی برای دادهٔ حساب‌های professional است و در مثالش access token حساب کاربر برنامه لازم است. پس راه عمومیِ «هر username از هر نوع، بدون هیچ token یا زیرساخت» نیست. برای @corvette ممکن است نوع حساب professional مرتبط باشد، اما این مسیر هدف عمومی برنامه را کامل پوشش نمی‌دهد.

https://developers.facebook.com/documentation/instagram-platform/instagram-api-with-facebook-login/business-discovery

---

## ۷. مشاهدهٔ زنده در این دور و حدود آن

ابزار دریافت صفحه توانست URL عمومی `https://www.instagram.com/corvette/` را به نام، bio، شمارش و لیست پست‌ها تبدیل کند. این شاهد وجود دادهٔ عمومی در پاسخ آن ابزار/زیرساخت است. **نه raw HTML ارائه شد، نه request headers/cookies/روش داخلی آن ابزار، نه اندازهٔ avatar**؛ بنابراین از آن نه موفقیت OkHttp روی S22 نتیجه گرفته می‌شود، نه sessionless بودن دقیق upstream ابزار، نه HD بودن عکس. اینترنت مستقیم sandbox نیز به میزبان‌های توسعه محدود است؛ تست مستقیم و هم‌شرایط Instagram با آن انجام نشد.

هیچ عکس پروفایلی در این دور دانلود و decode نشد؛ هیچ ادعای اندازهٔ فایل واقعی برای @corvette نداریم.

## ۸. معیار لازم پیش از اعلام رفع مشکل

- raw پاسخ‌های عمومیِ بدون credential از همان شبکهٔ گوشی با ثبت امن status/content-type/stage؛ بدون cookie، signed URL یا HTML خام در log اشتراکی.
- fixture واقعی Relay با pk عددی و id opaque، queryهای جدا، آواتار بدون counts و counts بدون آواتار، all_media_count و صفحهٔ ورودِ HTTP200.
- چند حساب عمومی با اندازه/نوع متفاوت، یک نام ناموجود و metadata مجاز حساب private؛ حفظ مرز private.
- تست cold guest، تکرار محدود با cache و شبکهٔ گوشی/Wi-Fi؛ بدون درخواست‌های متوالی برای دورزدن محدودیت.
- دریافت فایل avatar و اندازه‌گیری actual width/height؛ مقایسه با آنچه مرورگر همان شبکه واقعاً می‌گیرد.
- متادیتا و avatar جداگانه pass/fail داشته باشند. نتیجهٔ «سربرگ کار کرد ولی HD نداد» نباید موفقیت کامل نامیده شود.

## تصمیم پیشنهادی تحقیق

اولویت فنی بعدی: **اصلاح قرارداد parser HTML مطابق pk و Relay و تفکیک شکست transport از parse**، نه افزودن endpoint حدسی یا تکرار headerهای موجود. پس از آن، اندازه‌گیری واقعی کیفیت avatar؛ فقط اگر دادهٔ موردنیاز در guest سرو نمی‌شود، تصمیم معماری دربارهٔ backend شفاف. هیچ‌یک در این دورِ فقط‌تحقیق اعمال نشده است.

## شاهد جدید: اجرای موفق Save-Free در مرورگر کاربر

کاربر از Network مرورگر، اجرای موفق `POST https://www.save-free.com/process` با وضعیت۲۰۰ و ساختار پاسخ را ارائه کرد. این مشاهده را خود محیط تحقیق بازتولید نکرده است.

پاسخ: `result.profile` شامل id، username، full_name، biography، count_followers، count_following، count_post، is_private، profile_full_HD و profile_img است. برای حساب عمومی NASA، دو فیلد عکس در نمونهٔ ارائه‌شده یک URL یکسان دارند. متادیتای efg عکس برچسب `profile_pic.www.1080.C3` دارد؛ actual dimensions فایل هنوز اندازه‌گیری نشده است. عکس از مسیر `/cdn/https://<instagram-cdn>/...` روی Save-Free نیز نمایش داده می‌شود؛ proxy یا redirect بودن آن بدون response headers معلوم نیست.

این شاهد، پردازش درخواست از طریق endpoint سرور Save-Free و تحویل دادهٔ ساختاریافته/URL عکس به مرورگر را تأیید می‌کند؛ منبع upstream سرور، نوع session، provider احتمالی، cache و تازگی شمارش‌ها هنوز نامعلوم است. نام فیلدهای count_* و profile_full_HD قرارداد خروجی این سایت‌اند، نه اثبات نام فیلدهای Instagram.

Payload نمونه رشتهٔ opaque شبیه Base64 است. ظاهر آن به‌تنهایی نه الگوریتم رمزگذاری، نه وجود secret و نه challenge token را ثابت می‌کند. مقدار آن، IP موجود در پاسخ، و URLهای امضاشده عمداً در گزارش ذخیره نشدند. درخواست نباید با این مقدار replay یا به برنامه اضافه شود.

گام تحقیقی بعدی: شناسایی فایل JavaScript عمومی فراخوانندهٔ process از ستون Initiator؛ بررسی شیوهٔ ساخت payload و پردازش پاسخ، بدون درخواست cookie/token یا دورزدن Cloudflare. حتی بازیابی کامل JS سمت مرورگر، لزوماً الگوریتم خصوصی استخراج روی سرور را آشکار نمی‌کند.


## ادامهٔ بعدی با اجازهٔ کاربر
پس از ارائهٔ این گزارش، کاربر تست گوشی را فرستاد و صریحاً اجازهٔ اصلاح برنامه داد. وضعیت «فقط تحقیق» بالا مربوط به آن دور است؛ اصلاحات بتای جدید و آزمون‌ها در `research/beta-1.2.0-device-feedback.fa.md` ثبت می‌شوند.
