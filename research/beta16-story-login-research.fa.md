# beta16 — تحقیق کد برنامه‌های دانلود استوری و بازطراحی ورود

درخواست کاربر: تحقیق ادامه پیدا کند، روش ورود پروژه‌های متن‌باز بررسی و بر اساس شواهد پیاده‌سازی شود؛ APK آزمایشی تحویل داده شود. درخواست فایل آزمایشی در این دور جای تصمیم قبلیِ عدم ارائه فایل را می‌گیرد؛ به معنی ادعای صحت ورود واقعی نیست.

## منابع خوانده‌شده (کد واقعی، نه صرف README)

1. **AndroidWithRossyn/Instagram-Downloader — Apache-2.0**، commit `94852939b69b446a6eb41810b1c3f6f9605eee77`:
   - https://github.com/AndroidWithRossyn/Instagram-Downloader/blob/94852939b69b446a6eb41810b1c3f6f9605eee77/app/src/main/java/com/banrossyn/ininsta/story/downloader/LoginActivity.java
   - LoginActivity صفحه رسمی را در WebView با JavaScript و UA پیش‌فرض باز می‌کند؛ با مشاهده sessionid/csrftoken/ds_user_id ذخیره و مرورگر را می‌بندد.
   - CommonAPI.java همان نشست را به reels_tray و reels_media می‌دهد. این مدرک معماری است، نه اثبات کارکرد امروز روی S22.
   - موارد ردشده: موفقیت صرف وجود کوکی، پاک‌کردن همه کوکی‌ها در هر ورود و SharedPreferences معمولی. این‌ها به اپ منتقل نشدند.
2. **AzeemIdrisi/InstaLoaderApp — GPL-3.0**، commit `d9d8b80779afa659f3ca59973d924e9b19505879`:
   - https://github.com/AzeemIdrisi/InstaLoaderApp/blob/d9d8b80779afa659f3ca59973d924e9b19505879/app/src/main/python/instaloader_service/session.py
   - از Instaloader.login(username,password)، حالت pending برای TwoFactorAuth و ذخیره/بازیابی session استفاده می‌کند؛ test_session نام کاربری تأییدشده را مقایسه می‌کند.
   - افزودن فرم رمز عبور/2FA اختصاصی رد شد؛ صفحه رسمی اینستاگرام مسئول رمز و challenge می‌ماند. هیچ کد GPL کپی یا dependency جدیدی افزوده نشد.
3. **mhchofficial/InstagramDownloader — مخزن عمومی بدون مجوز مشخص**، commit `7670f3f09cfcf13c31a28a3f0f37c0c933c71d1e`:
   - https://github.com/mhchofficial/InstagramDownloader/blob/7670f3f09cfcf13c31a28a3f0f37c0c933c71d1e/app/src/main/java/com/akatsuki/igdownloader/ui/screens/WebViewIgScreen.kt
   - Compose WebView و ذخیره CookieManager؛ کد، کوکی را Log می‌کند. **روش logging رد شد و هیچ کدی کپی نشد.** عمومی‌بودن مخزن را مجوز متن‌باز فرض نمی‌کنیم.
4. **InvertedX/instory — MIT**، commit `f3e8aa410bddb5cc64ee6dc2e823c041cddfe733`:
   - https://github.com/InvertedX/instory/blob/f3e8aa410bddb5cc64ee6dc2e823c041cddfe733/lib/utils/api.dart
   - استوری/هایلایت از api.storiesig.com دریافت می‌شود؛ راه‌حل نشست مستقیم نیست. به‌دلیل وابستگی شخص ثالث و نبود تضمین سرویس رد شد؛ اپ به این سرور وصل نمی‌شود.
5. **instaloader/instaloader — MIT**، instaloadercontext.py، تابع test_login:
   - https://github.com/instaloader/instaloader/blob/1edcfb49130506d222d53ea283ae94334f99252c/instaloader/instaloadercontext.py
   - مسیر فعلی تأیید: توکن fb_dtsg و profile GraphQL doc27937681195819736 برای ds_user_id؛ این مسیر مدرن از قبل در اپ بود و حفظ شد، نه اینکه به صرف پیدا شدن اپ دیگر حذف شود.
6. **subzeroid/instagrapi**، commit `1cfc2879f9a65214ace9769b808fe3dbc7b8adbc`:
   - https://github.com/subzeroid/instagrapi/blob/1cfc2879f9a65214ace9769b808fe3dbc7b8adbc/instagrapi/mixins/auth.py
   - تنظیمات نشست شامل user_agent است و مسیرهای login از account_info استفاده می‌کنند. هیچ کد یا کتابخانه‌ای کپی نشد؛ API خصوصی و ریسک challenge نادیده گرفته نمی‌شود.

## یافته‌های کد خود اپ و تغییرهای این نسخه

- WebView قبلاً وانمود می‌کرد desktop Chrome124 است. اکنون UA واقعی WebView دستگاه حفظ می‌شود؛ UA با نشست در فضای رمزگذاری‌شده ذخیره و در درخواست web حساب دوباره استفاده می‌شود. نشست‌های قدیمی با مقدار null سازگارند؛ مسیر guest و mobile UA بی‌اجازه عوض نشده‌اند.
- در صفحه دارای کوکی معتبر ولی فاقد Relay token، verifier قبلی فوراً خطا می‌داد. اکنون فقط در همین شاخه یک درخواست current_user در **همان WebView، same-origin و بدون redirect** انجام می‌شود. هویت پاسخ باید دقیقاً با ds_user_id برابر باشد. مشاهده کوکی به‌تنهایی موفقیت نیست.
- محدودیت429، challenge، هویت نامطابق و origin غیرمجاز همچنان رد می‌شوند؛ پشت خطا endpointهای پیاپی امتحان نمی‌شوند.
- سیاست قدیمی navigation تمام iframeهای غیراینستاگرام را نیز مسدود می‌کرد؛ این می‌توانست iframe امن CAPTCHA را خراب کند. اکنون main-frame فقط Instagram HTTPS پورت443 است؛ subframeهای HTTPS در sandbox و same-origin policy خود Chromium بارگذاری می‌شوند. هیچ هدر کوکی برنامه به origin خارجی فرستاده نمی‌شود. HTTP/file/intent/javascript ممنوع‌اند.
- دکمه کوتاه «ادامه» برای تأیید دوباره بعد از challenge/تأیید دستی افزوده شد؛ خطای قبلی با همان کوکی مانع دائمی ادامه نیست. retry صریح حداقل5ثانیه و429 حداقل60ثانیه فاصله دارد. Back تاریخچه WebView را طی می‌کند، نه اینکه وسط مراحل ورود فوراً ببندد.
- opt-in حساب برای محتوای عمومی همچنان جدا و پیش‌فرض خاموش است. ورود، اجازه خودکار استفاده از حساب نیست. ذخیره رمز، کوکی در لاگ، سرویس ثالث و fake success اضافه نشده‌اند.

## آزمون و حدود ادعا

تست Chromium برای مسیر GraphQL، شاخه بدون توکن، هویت نامطابق، challenge و429؛ تست encrypted UA persistence و مصرف UA در درخواست حساب؛ تست سیاست iframe/main-frame اضافه شده‌اند. داده‌های تست مصنوعی‌اند و صریحاً ورود حساب واقعی محسوب نمی‌شوند.

نسخه beta16/code18؛ ساخت و اجرای دستگاه باید پس از commit انجام شود. نتیجه هنوز ثبت نشده است. حساب واقعی/رمز در اختیار عامل نیست و از کاربر در چت درخواست نمی‌شود. APK آزمایشی با گزارش دقیق موفق/ناموفق تحویل می‌شود، نه با ادعای «بدون باگ».

### اتصال ورود به انتخاب مسیر استوری
پروژه‌های مستقیم بررسی‌شده نشست را برای استوری استفاده می‌کنند. در اپ ما ورود عمداً opt-in حساب را فعال نمی‌کرد ولی پس از موفقیت فوراً به عقب می‌رفت؛ کاربر ممکن بود همچنان درخواست مهمان بفرستد. اکنون بعد از **تأیید هویت موفق** یک انتخاب کوتاه «استفاده از حساب / حالت مهمان» نمایش داده می‌شود. فقط کلیک صریح گزینه حساب، اجازه وابسته به همان شناسه را فعال می‌کند؛ dismiss یا گزینه مهمان اجازه نمی‌دهند. انتخاب قبلیِ همین حساب حفظ می‌شود. این اتصال، رضایت را حذف یا ورود را معادل رضایت نمی‌کند. تست Compose برای نبود opt-in خودکار و دو انتخاب اضافه شد.

## نتیجه ثبت‌شده پیش از ارائه APK

- کد نهایی برنامه `14eeaf90bb6de124a07425fcd50cf0bf1b3f380e`؛ beta16/code18.
- PR CI **49119993727** سبز: واحد/ساخت job151098975643، دستگاه API29/job151099952046 وAPI33/job151099952031 موفق. پنج آزمون BrowserLoginVerifier در annotationها `skipped=False` دارند. این‌ها Chromium واقعی با پاسخ‌های کنترل‌شده‌اند، نه حساب واقعی اینستاگرام.
- JVM navigation-policy و آزمون encrypted UA/explicit-consent به مجموعه رگرسیون افزوده شدند. شش حالت JS routing/status با Node محلی و پنج تست ابزار Python نیز موفق بودند.
- تست زنده خارجی **49119988090** روی هر دو API فقط با **youtube-verification** شکست خورد؛ Pinterest pin، برد کامل/کوتاه، دریافت فایل‌های مجموعه، ZIP/readback و RSS تصویری شکست گزارش نکردند. guest Instagram در این اجرا فعال نبود و موفق فرض نمی‌شود.
- اولین ساخت با نبود import TextButton شکست خورد و اصلاح شد؛ اجرای اولیه دیگر نیز با Maven429 متوقف شد. این شکست‌ها با نتایج نهایی بالا جایگزین می‌شوند، نه اینکه ساخت ناموفق موفق اعلام شود.
- APK آزمایشی ARM64: artifact **16678488592** از run49119993727، ZIP برابر76443074بایت. https://github.com/PaRHaM-M0/Aumakua/actions/runs/49119993727/artifacts/16678488592
- ورود حساب واقعی، دانلود کامل حساب واقعی و نصب ارتقا هنوز تأیید نشده‌اند. امضای debug پایدار بین runnerها از قبل حل نشده است؛ حذف برنامه راه‌حل دائمی اعلام نمی‌شود. release/merge انجام نشد.
- بنا به درخواست صریح آخر کاربر فایل **آزمایشی** ارائه می‌شود؛ ادعای نسخه بدون باگ، رفع guest refusal یا رفع YouTube نداریم.
