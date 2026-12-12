# Pinterest: تشخیص خودکار پین در برابر برد

نیاز کاربر: URL کامل `https://www.pinterest.com/Parhamofficial/cool-crafts/` و کوتاه `https://pin.it/3SS11K4sJ` دو ورودی برای **همان برد** هستند. pin.it از ظاهر ID قابل طبقه‌بندی نیست و هرگز پیشاپیش پین یا برد فرض نمی‌شود.

## مسیر پیاده‌سازی

- ورودی Pinterest به پین با `/pin/<id>/`، برد با `/<owner>/<slug>/` (به‌جز مسیرهای رزروشدهٔ search/login/settings/...) و لینک کوتاه تقسیم می‌شود.
- کوتاه‌لینک در resolver با حداکثر۶ تغییرمسیر و دامنهٔ مجاز همان سرویس دنبال می‌شود؛ فقط مقصد نهایی به پین یا برد طبقه‌بندی می‌شود. مسیر واسط url_shortener فقط برای دنبال‌کردن redirect مجاز است، نه content دانلودی یا صفحهٔ دلخواه.
- مسیر برد از BoardResource با username+slug شناسه و **نام واقعی برد** را می‌گیرد، سپس همهٔ BoardFeedResource pageها را با bookmark دنبال می‌کند. page_size پارامتر هر درخواست است، نه سقف کل. حلقه روی cancellation، cursor تکراری و صفحهٔ بی‌پیشرفت محافظ دارد.
- پین‌ها بر اساس ID بدون تغییر ترتیب deduplicate می‌شوند؛ تصاویر با بزرگ‌ترین candidate واقعاً برگشته و ویدیوها با extractor مستقل هر پین پردازش می‌شوند. شکست هر پین یا ناقص‌بودن شمارش pin_count به شکست صریح عملیات می‌انجامد، نه «کل برد» ساختگی. تغییر هم‌زمان برد ممکن است نیاز به retry واقعی داشته باشد.
- دادهٔ collectionName/Owner/Id و sourceUrl هر پین در مدل موقت استخراج حفظ می‌شود. در صف URL semantic ذخیره و هنگام اجرا metadata تازه گرفته می‌شود؛ CDN URLها به payload ماندگار افزوده نمی‌شوند.
- هم برای URL کامل و هم لینک کوتاهی که به برد رسیده، خروجی ZIP به‌صورت خودکار فعال است. حالت default همهٔ آیتم‌ها را دانلود می‌کند؛ انتخاب صریح subset همچنان ممکن است.
- نام ZIP: `<board-owner>_pinterest-board_<actual-board-name>_<UTC-download-time>_<board-id>.zip`؛ پوشهٔ داخلی همین مرجع برد را دارد. هر پین یک شمارهٔ پست می‌گیرد؛ کاروسل همان پین `1_1`/`1_2` است و TXT متناظر `1.txt` حفظ می‌شود.
- تست fixture برای بیش از۲۰۰ پین عکس/ویدیو، عبور bookmark، طبقه‌بندی URL، حفظ نام برد و رد نتیجهٔ ناقص اضافه شد. live opt-in مقایسهٔ ID/ترتیب پین‌ها برای همین دو URL را انجام می‌دهد؛ هنوز نتیجهٔ زندهٔ موفق ثبت نشده است.

## منبع و مرزها

منطق resource/username/slug/bookmark با بررسی سورس PinterestCollectionIE و PinterestBaseIE در yt-dlp تدوین شده است؛ کپی کورکورانهٔ خروجی video-only انجام نشده:
https://github.com/yt-dlp/yt-dlp/blob/1cc573c4f1944a84f96c6ab683a7b1c05c30926d/yt_dlp/extractor/pinterest.py

private/secret board، refusal عمومی، پاسخ ناقص و story pin چندصفحه‌ای که extractor همهٔ مدیاهای آن را برنگرداند نباید به موفقیتِ کل برد تعبیر شوند. هیچ راه دورزدن login یا backend ناشناسِ شخص ثالث اضافه نشده است. مقایسهٔ live ترتیب در حین تغییر برد ممکن است به‌درستی fail شود؛ تست fixture با تست live یکی نیست.

نتیجهٔ live پیش از اضافه‌شدن board reader: CI49003518659 روی API29 و33 هر دو Pinterest را با short-link-redirect-unrecognized و YouTube را با youtube-verification رد کردند. دامنهٔ دقیق api.pinterest.com برای مسیر واسط url_shortener نیز به allowlist ریدایرکت اضافه شد؛ این مجوز شامل صفحهٔ محتوای API، میزبان دلخواه یا انتقال کوکی نیست. موفقیت دانلود از این تغییر به‌تنهایی استنتاج نمی‌شود.

تست زندهٔ دور board reader روی API29: نمونهٔ پین `3ri58b3kj` پس از اجازهٔ redirect API دیگر در annotations خطای تست نداشت؛ نتیجهٔ نهایی هر دو API باید جدا بررسی شود. YouTube همچنان verification می‌خواهد. تست برد به pinterest-board-pin-id رسید؛ مطابق فیلتر رسمی PinterestCollectionIE، فقط `type=pin` وارد شمارش می‌شود و placeholderهای فاقد type کنار گذاشته می‌شوند. guard pin_count همچنان مانع ادعای کامل‌بودن برد ناقص است. این اصلاح نیاز به اجرای مجدد live دارد.
