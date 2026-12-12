# تلاش نهایی: دادهٔ واقعی، روش‌های ردشده و شرط دسترسی

تاریخ۲۰۲۶-۱۲-۱۱. گزارش قبلی و درخواست سخت‌گیرانهٔ مهمان همچنان معتبر است. هیچ حساب/رمز/کوکی کاربر استفاده نشده و هیچ backend ثالث پنهانی اضافه نشده است.

## یافته‌های تازه و اصلاح سورس

- PR2801 Instaloader، head=f2989c310738bfc528c0689bed467bfbcc0ce119 (هنوز draft): فهرست هایلایت با doc38168009559465141 و data.highlights.edges/page_info، محتوای استوری و هایلایت با doc29341065465524437 و reel_ids_arr شامل highlight:ID. تست زندهٔ نویسنده **با ورود** بوده: @9gag با۲۱۵هایلایت در۳صفحه و @instagram با۷هایلایت. این شاهد مهمان نیست.
- کد قبلی برنامه برای لیست هایلایت hashقدیمی و برای محتوای آن endpointموبایل داشت. هر دو مسیر عمومی به قرارداد جدید منتقل شده‌اند، کنترل owner/شناسه و cursorتکراری اضافه شده و محدودیت یک‌صفحه حذف شده است. مسیر عمومی همچنان از clientکاملاً guest است؛ از نشست حساب به‌صورت مخفی استفاده نمی‌شود.
- PR2795 مسیر profile با doc27937681195819736 را به api/graphql منتقل می‌کند. enrichment برنامه از همین قرارداد برای کاندیدهای عکس/تعداد استفاده می‌کند؛ نه تغییر URLامضاشده یا بزرگ‌سازی مصنوعی.
- HTTP200 با errors.code=1675004 واقعاً rate limit است، نه پاسخ سالم یا خطای parser؛ اکنون cooldown باز می‌کند و تست ثابت می‌کند endpointبعدی زده نمی‌شود.

## تشخیص مستقل Pinterest

اجرای diagnostic-only49034176802 از داخل CI، بدون ساخت APK و بدون sessionحساب، widgetبرد نمونه را واقعاً دریافت کرد:
- ۱۹پین؛ تعدادی story_pin_data فقط با id از نوع **رشتهٔ واقعاً پر**، بدون pages؛ embed.src واقعاً null؛ is_video=false.
- بنابراین فرضیهٔ قبلی «فقط placeholderهای null» کافی نبود و عمداً این رکوردها عکس کامل فرض نمی‌شوند؛ می‌توانند cover یک storyچندصفحه‌ای باشند.
- تلاش محدود برای PinResource با detailed بلافاصله403 گرفت؛ probe به‌جای تعویض هویت/چرخشIP/ادامهٔ درخواست‌ها متوقف شد.
- PinFall سورس واقعی پشتیبانی از pages[].video علاوه بر pages[].blocks[].video دارد؛ parserبرنامه فقط دومی را داشت. این ساختار و خطای resource_response.error اکنون پشتیبانی می‌شوند. برای حفظ مسیر تک‌پینِ قبلاً موفق گوشی، PinResource ابتدا unauth و فقط در404 یک detailed جایگزین دارد؛ از story.id یا aggregated_id شناسهٔ پین ساختگی تولید نمی‌شود.

## منابع بررسی‌شده و مواردی که راه‌حل آماده نیستند

- https://github.com/instaloader/instaloader/pull/2801 — قرارداد جدید، تست با نشست؛ نه اثبات مهمان.
- https://github.com/instaloader/instaloader/pull/2795 — profile metadata و api/graphql.
- https://github.com/davidvasandani/instaloader/pull/3 و https://github.com/mautrix/meta/pull/466 — تشخیص code1675004 درHTTP200.
- https://github.com/celikfana-lab/pinfall/blob/e9a5d457db01f43043032bb41b9e75427ae86a98/src/jsonx.c — ساختار story video؛ src/api.c نشان می‌دهد enrichment v3 فقط درحالت authenticated فراخوانی می‌شود. استفاده از آن به‌عنوان راه‌حل اثبات‌شدهٔ مهمان رد شد.
- https://github.com/horizonbymuneeb/pin-saver/blob/main/SPEC.md — field_set_key=react_grid_pin، cursor و محدودیت paginationمهمان؛ روش بازنویسی original و عدم‌تضمین audio پروژه برای این برنامه پذیرفته نشد.
- https://www.reddit.com/r/DataHoarder/comments/yfx70h/instagram_how_to_download_the_entire_story/ — نتایج جست‌وجو خوانده شد؛ fetchمستقیم403. گزارش thumbnailبه‌جایhighlight و شکست ابزارها نشان می‌دهد توصیهٔ یک سایت مساوی proof نیست. هیچ اسکریپت پیشنهادی نظرات اجرا نشد.
- https://www.reddit.com/r/shortcuts/comments/1gbuka4/any_way_to_get_instagram_profile_pics_in_higher/ — راهکار۱۰۸۰پیکسلی با احراز هویت گزارش شده؛ نه اثبات endpointرایگان مهمان.
- https://github.com/subzeroid/insta-dl — backendپیش‌فرض HikerAPI با token و هزینه، backendجایگزین با login. «no login» درfrontend به معنی backendبدون نشست/هزینه نیست؛ ادعای zero-ban آن پذیرفته نشد.
- https://github.com/storysaveto/instagram-story-downloader-client — خودREADME می‌گوید resolverسورس mock است و backendواقعی جداست؛ جایگزین موتور برنامه نیست.
- https://github.com/goat255/instagram-stories-highlights-scraper — showcaseِ Actor پولی، نه سورس موتور قابل‌انتقال.

## مرز تصمیم

هیچ شاهد قابل‌تکراری از موتور مستقیم و رایگان مهمان که روی هرIP استوری/هایلایت و avatar۱۰۰۰ بدهد پیدا نشده است؛ این به معنی ناممکن‌بودن تمام روش‌ها نیست. نتیجهٔ موفق backendسایت‌هایی مثلSave-Free روش پنهان آن‌ها را اثبات نمی‌کند.

اگر مسیر جدید مهمان هم منع دسترسی بگیرد، دو مسیر دارای شاهد باقی‌اند: نشست رسمی و اختیاری خود کاربر با هشدار ریسک (نیازمند تغییر شرط قبلی «public همیشه guest») یا سرویس APIثالث با موافقت صریح دربارهٔ هزینه و ارسالusername. هیچ‌کدام بدون اجازهٔ کاربر فعال نمی‌شوند. تا قبل از تست واقعی نباید این اصلاحات «رفع کامل» اعلام شوند.

## نتیجهٔ اجرای نهایی این دور

- commit `a2f80e3`، نسخه۱.۲.۰-beta.10، code12.
- run49034412685: build/unit و تست آفلاین هر دوAPI29/API33 موفق.
- run49034405309 باlive_public=true/live_external=true: build/unit موفق؛ تست زنده هر دو دستگاه ناموفق. Instagram پیش از دریافت پروفایل باHTTP429 متوقف شد؛ بنابراین امکان تست مثبت قرارداد جدید/ابعاد۱۰۰۰ فراهم نشد. برد همچنان به همان story-id-onlyِ فاقدmediaرسید؛ YouTube verification نیز برقرار بود. این نسخه رفع کامل نیست.
- APKآزمایشی ARM64 با وضعیت فوق تحویل شد: https://github.com/PaRHaM-M0/Aumakua/actions/runs/49034405309/artifacts/16642975201 (ZIP۷۶۳۵۹۹۷۹بایت).
- نتیجهٔ تشخیصی49034176802: widget۱۹پین، story_id واقعاً رشتهٔ پر؛ PinResource detailedHTTP403 و توقفprobe. افزودنAPIv3ِ auth-only یا تبدیلcoverبهstoryکامل پذیرفته نشد.
- مرحلهٔ بعد نیازمند تصمیم صریح کاربر دربارهٔ تغییر شرط «public همیشه guest» برای وروداختیاری است، یا تأیید سرویس ثالث با بررسی جداگانهٔ هزینه/حریم خصوصی. هیچ‌کدام هنوز پیاده‌سازی/فعال نشده‌اند. هیچ merge/release انجام نشد.

## beta11: حالت حساب و آزمایش واقعی RSS
- ورود به‌تنهایی رضایت برای رسانه عمومی نیست: گزینه پیش‌فرض خاموش، رضایت متصل به شناسه حساب و حذف رضایت هنگام خروج. تست‌های مصنوعی، جای تست حساب واقعی را نمی‌گیرند.
- بررسی عمومی Actions 49036236735: cool-crafts.rss پاسخ ۲۰۰، ۱۸ آیتم، ۱۷ عکس، یک آیتم بدون عکس؛ cute-actresses.rss و my-type.rss پاسخ ۴۰۴. widget قبلی ۱۹ آیتم داشت؛ پس کامل‌بودن برد اثبات نشده است.
- خروجی RSS انتخاب مستقل در پیش‌نمایش است و حالت آن در صف ذخیره می‌شود. حالت پیش‌فرض همان برد کامل ترکیبی باقی ماند. فید عکس، ویدئو یا کل کاروسل را تضمین نمی‌کند و بازنویسی حدسی 236x به originals انجام نمی‌شود.
- وضعیت حقیقی پیش از CI: تست حساب واقعی در دسترس نیست؛ برد کامل ترکیبی و آواتار واقعی حداقل ۱۰۰۰ پیکسل هنوز تأیید نشده‌اند. YouTube در تست زنده قبلی با تأیید ضدربات مسدود بود.
