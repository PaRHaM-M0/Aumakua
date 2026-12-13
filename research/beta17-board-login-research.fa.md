# بررسی برد پینترست و ورود — کار در جریان beta17

گزارش گوشی کاربر: beta16 ورود را کامل نمی‌کند و پینترست کار نمی‌کند. نتیجهٔ CI قبلی این گزارش را رد نمی‌کند؛ ورود واقعی با حساب آزمایش نشده بود.

## پروژه‌ها و روش عملی

### gallery-dl: برد کامل با API وب و bookmark
منبع ثابت: https://github.com/mikf/gallery-dl/blob/ba971ee32512958dc577c859c48f58261ea07997/gallery_dl/extractor/pinterest.py

- `PinterestAPI.board`: گرفتن شناسه با BoardResource، username و slug و detailed.
- `board_pins`: خواندن BoardFeedResource با react_grid_pin و prepend=false.
- `_pagination`: مصرف data (آرایه یا results)، سپس resource.options.bookmarks؛ تکرار تا پایان، نه فقط اولین صفحه.
- `_call`: درخواست مستقیم API؛ بارگذاری موفق HTML پیش‌شرط نیست. هدرهای وب، app version و csrf مهمان دارد.
- عکس/ویدیو/صفحات داستان در extractor جدا تحلیل می‌شوند؛ yt-dlp به‌تنهایی جای استخراج همهٔ عکس‌های برد نیست.
- این بررسیِ کد منبع است، نه ادعای دانلود موفقِ برد کاربر در گوشی.

### افزونهٔ مرورگر: DOM زنده و اسکرول
منبع ثابت: https://github.com/rrokutaro/pinterest-board-downloader/blob/65a2ac344099c97a7ff5010b9fe7f7affddbe132/browser-extension/client.js

افزونه روی تب واقعی پینترست کار می‌کند: Download All اسکرول خودکار و گردآوری پین‌های قابل مشاهده را اجرا می‌کند؛ برای جزئیات PinResource نیز درخواست دارد. این روش به session و DOM مرورگر متکی است. توقف اسکرول به‌تنهایی اثبات کامل‌بودن برد نیست. برای موتور پس‌زمینهٔ اندروید، API صفحه‌بندی‌شده انتخاب اصلی است؛ کد افزونه کپی نشده است.

RSS و widget محدود، جایگزین برد کامل مختلط نیستند. عدد شمارش بدون پوشش شناسه‌ها هم معیار کافی نیست.

## ورود واقعی در پروژه‌های بازمتن

بررسی‌های ثابت قبلی با مسیرها و مجوزها در `research/beta16-story-login-research.fa.md` ثبت شده‌اند:

- AndroidWithRossyn/Instagram-Downloader: LoginActivity.java، صفحه رسمی WebView + CookieManager، سپس ارسال session به API محتوا.
  https://github.com/AndroidWithRossyn/Instagram-Downloader/blob/94852939b69b446a6eb41810b1c3f6f9605eee77/app/src/main/java/com/banrossyn/ininsta/story/downloader/LoginActivity.java
- AzeemIdrisi/InstaLoaderApp: Python/Instaloader، ورود با رمز و 2FA، ذخیره و test_login نشست.
  https://github.com/AzeemIdrisi/InstaLoaderApp/blob/d9d8b80779afa659f3ca59973d924e9b19505879/app/src/main/python/instaloader_service/session.py
- Instaloader: بررسی هویت نشست با bootstrap و GraphQL؛ وجود cookie به‌تنهایی تأیید ورود نیست.
  https://github.com/instaloader/instaloader/blob/1edcfb49130506d222d53ea283ae94334f99252c/instaloader/instaloadercontext.py
- instagrapi: login_by_sessionid و account_info؛ حفظ مشخصات نشست، نه فقط cookie.
  https://github.com/subzeroid/instagrapi/blob/1cfc2879f9a65214ace9769b808fe3dbc7b8adbc/instagrapi/mixins/auth.py

انتخاب این برنامه همچنان ورود رسمی WebView و بررسی هویت است؛ فرم رمز اختصاصی، لاگ cookie و backend شخص ثالث انتخاب نشده‌اند. رضایت جداگانهٔ استفاده از حساب برای محتوای عمومی حفظ می‌شود.

## تغییرات این مرحله

- حذف پیش‌شرط موفقیت HTML از درخواست Pinterest Resource؛ csrf مستقل مهمان و هدرهای وب مطابق روش gallery-dl.
- پشتیبانی data.results علاوه بر data آرایه در BoardFeed.
- اصلاح مسیر verifier: شکست/redirect درخواست خانه دیگر مانع آزمایش current_user در همان مرورگر نمی‌شود؛ 429 همچنان توقف است.
- Continue بدون cookie آماده دیگر بی‌صدا برنمی‌گردد؛ خطای نیاز به ورود می‌دهد. WebChromeClient نصب شد.
- گرید lazy سه‌ستونه با thumbnail، انتخاب، بازکردن پست و هدرهای تمام‌عرض.
- انتخاب متن کپسول پس از رویداد رهاکردن لمس، نه فقط focus.
- دکمه دانلود thumbnail از URL واقعاً دریافت‌شده، در پیش‌نمایش Instagram، external و هر دو بخش batch؛ بدون تبدیل ویدیو به دانلود کامل.

## وضعیت تأیید

تست ابزارهای Python: ۵ مورد موفق؛ diff check بدون خطا. تست‌های Kotlin/Android و بررسی گوشی هنوز لازم‌اند. این سند و تغییرات، ادعای رفع قطعی ورود یا پینترست روی گوشی نیستند. هیچ APK این مرحله هنوز برای استفاده تأیید نشده است.

## نتیجهٔ نهایی CI همین تغییرات

کد بررسی‌شده: `4bec695`، beta17/code19.

- آفلاین: https://github.com/PaRHaM-M0/Aumakua/actions/runs/49134389095 — build/unit و دستگاه‌های API29 و API33 همگی موفق. اجرای PR جداگانهٔ 49134395755 نیز موفق است.
- زنده: https://github.com/PaRHaM-M0/Aumakua/actions/runs/49134998975 — build موفق؛ هر دو دستگاه در مجموعهٔ زنده فقط یک شکست گزارش کرده‌اند: `youtubePublicSampleWithAudio` با `youtube-verification`.
- تست‌های زندهٔ پینترست (پین، برد اصلی و کوتاه یکسان، انتقال فایل/ZIP، RSS مستقل) در این اجرا شکست نداشتند. این نتیجه به محیط runner محدود است؛ اثبات عملکرد روی گوشی کاربر نیست.
- ورود واقعی حساب همچنان آزمایش نشده است؛ آزمون Chromium، endpointهای ساختگی را بررسی می‌کند و نباید ورود واقعی نامیده شود.
- تست اختصاصی تعاملی/بصری برای هر سه تغییر UI هنوز اضافه نشده است؛ کامپایل و مجموعهٔ رگرسیون عمومی جای آن را نمی‌گیرد.
- برای ادعای «همه‌چیز درست شد» یا انتشار نهایی مبنا نداریم؛ شکست YouTube و تأیید واقعی ورود/گوشی باز مانده‌اند. APK جدید در این پاسخ به‌عنوان نسخهٔ رفع‌شده تحویل نمی‌شود.

## ادامهٔ بررسی و تست تعاملی

- یک مسیر توقف دائمی ورود پیدا شد: اولین تلاش با cookieها ثبت می‌شد و شکست موقت ناشی از navigation باعث می‌شد همان cookieها هیچ‌وقت خودکار دوباره بررسی نشوند. `LoginAttemptGate` اکنون حداکثر سه تلاش با فاصلهٔ ۳۰ ثانیه برای خطای گذرا دارد؛ رد هویت/challenge تلاش خودکار را متوقف می‌کند و 429 حداقل یک دقیقه توقف دارد. تغییر cookie راه دورزدن این توقف نیست.
- هنگام navigation بررسی خودکار انجام نمی‌شود؛ درخواست‌های browser fetch زمان محدود دارند. Continue هنگام بارگذاری قابل دسترس است و بارگذاری بی‌پایان بعد از ۴۵ ثانیه امکان بازیابی دارد.
- دکمهٔ رسمی Facebook در صفحهٔ Instagram قبلاً به‌علت ممنوعیت navigation مسدود بود. اکنون فقط سه میزبان مشخص facebook.com/www.facebook.com/m.facebook.com برای همین مرورگر پذیرفته‌اند؛ استخراج نشست همچنان فقط Instagram است، هیچ cookieای از طریق client برنامه به Facebook فرستاده نمی‌شود و دامنه‌های مشابه رد می‌شوند. این تغییر به‌معنی آزمایش ورود واقعی Facebook نیست.
- Referer دانلود thumbnail مطابق سرویس بازشده است، نه همیشه Instagram. کلید state دکمه با شناسه/URL پایدار شد تا recompositionِ external با receivedAt جدید، busy را پاک نکند.
- تست‌های دستگاه برای لمس دوبارهٔ کپسولِ سه سرویس، سه ستون مربعی، بازکردن پست/checkbox/لمس طولانی و صف‌کردن فقط تصویر thumbnail اضافه شدند. تست مدل و محدودیت تلاش ورود هم اضافه شد.
- اجرای d28e470 خطایی در خود تست جدید نشان داد: فراخوانی assertion همگام‌شونده داخل runOnIdle مجاز نیست. تست اصلاح شد؛ آن اجرای ناموفق، موفقیت اعلام نمی‌شود. تست گرید همان اجرا شکست نداشت.
- تست زندهٔ برد علاوه بر فایل‌های برد، اکنون thumbnail ویدیوی واقعی را جدا دریافت و ابعاد decodeشدهٔ عکس را بررسی می‌کند.

### خطای واقعی یافت‌شده با تست لمس

اجرای 7f4e485 نشان داد روش InteractionSource برای کپسول کافی نبود: هنگام تغییر سرویس در یک editor همچنان فوکوس‌دار، انتخاب روی یک caret می‌ماند (`TextRange(25,25)` به‌جای انتخاب کل URL). این بار خطا صرفاً از تست نبود. پیاده‌سازی به مشاهدهٔ غیرمصرف‌کنندهٔ pointer در pass نهایی و اعمال انتخاب بعد از caret خود TextField تغییر کرد. drag و لمس طولانی از انتخاب خودکار مستثنا هستند. تست حذف یا ضعیف نشده است.

همچنین تست یکپارچهٔ capture کوکی HttpOnly در WebView، بررسی هویت، ذخیرهٔ رمزگذاری‌شده و default-off ماندن رضایت اضافه شد. پاسخ‌های این تست ساختگی و same-origin هستند و ورود واقعی حساب محسوب نمی‌شوند. نشانگر پایان رمزگذاری‌شدهٔ Pinterest مطابق gallery-dl و عبور از صفحهٔ صرفاً layout با cursor معتبر نیز تست شدند.

## نتیجهٔ تست کامل پیش از بسته‌بندی جداگانه

کد d7e3054:
- آفلاین/PR: 49137901910، build/unit و دستگاه‌های API29 و API33 همگی موفق.
- زنده: 49137896999، فقط YouTube با youtube-verification شکست داشت؛ تست‌های جدید کپسول، گرید، دکمه thumbnail، یکپارچهٔ capture نشست و Pinterest شکست نداشتند.
- هش گواهی امضای debug میان اجرای PR و اجرای دستی متفاوت بود و با بستهٔ قبلی نیز یکسان نبود؛ بنابراین تحویل به‌عنوان آپدیت beta16 درست نیست. برای جلوگیری از الزام حذف داده‌ها، CI بستهٔ آزمایشی ایزوله با شناسهٔ `com.aumakua.app.trial.b19` و نام `Aumakua beta17` می‌سازد. هر دو ABI تحویل/تست با همین حالت ساخته می‌شوند، نه فقط تغییرنام فایل APK. build عادی توسعه‌دهنده و release این تغییر شناسه را ندارند.
- فایل app-debug-info.json همراه APK شامل نسخه، شناسهٔ واقعی خوانده‌شده از manifest، SHA-256 فایل، گواهی امضا، اندازه و ABI است. امضا با apksigner پایدار بررسی می‌شود. هیچ کلید خصوصی یا گذرواژه‌ای وارد مخزن نشده است.
