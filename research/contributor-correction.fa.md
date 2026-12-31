# بررسی اصلاح انتساب اشتباه GitHub Contributors

## نتیجهٔ بررسی واقعی مخزن

- clone ابتدا shallow بود؛ برای پرهیز از نتیجهٔ غلط، تاریخچهٔ شاخهٔ جاری با `git fetch --unshallow origin arena/a4c69d87-aumakua` کامل شد.
- ۱۸ commit دارای author **و** committer اشتباه هستند. این صرفاً یک Collaborator با دسترسی قابل حذف نیست؛ تغییر فهرست دسترسی‌ها انتساب این commitها را اصلاح نمی‌کند.
- همان ۱۸ commit در ancestry هر دو شاخهٔ remote (`main` و شاخهٔ نشست) و tag `v1.0.0` وجود دارند.
- نمونهٔ اولین commit آلوده: `a539e91370a2f14246f1c0c0ca1ab42140223d84`؛ نمونهٔ آخر: `c02887d244871e7d8ebddf5ae2cf196049631230`.
- API Contributors همچنان دو حساب با شمارش ۱۸ و ۶ نشان می‌دهد. نسبت شمارش ممکن است به cache و شاخهٔ پیش‌فرض مربوط باشد؛ نباید با تعداد تمام commitهای شاخهٔ کاری یکی فرض شود.
- API مخزن در زمان بررسی صفر fork عمومی گزارش کرد؛ این اثبات نبود clone، fork خصوصی یا نسخهٔ ذخیره‌شده نیست.
- PRهای ۱ تا ۶ دارای refهای head هستند؛ PR6 باز است. refهای PR و merge قدیمی با push معمولی شاخه‌ها پاک نمی‌شوند.
- `.mailmap` موجود آدرس اشتباه را به مالک واقعی نگاشت می‌کند؛ شواهد موجود نشان می‌دهد تا الان برای حذف نمودار کافی نبوده. commitهای جدید هویت درست دارند.

## منابع رسمی و حدود نتیجه

1. [GitHub: Viewing a project's contributors](https://docs.github.com/en/repositories/viewing-activity-and-data-for-your-repository/viewing-a-projects-contributors)
   - contributors graph بر مبنای شاخهٔ پیش‌فرض است؛ merge/empty commit شمرده نمی‌شوند؛ اتصال ایمیل commit به حساب اثر دارد.
   - بعد از rewrite/force-push، آمار ممکن است حدود ۲۴ ساعت برای refresh نیاز داشته باشد؛ پس از آن، در صورت امکان حساب، تماس با Support توصیه شده است.
   - متن رسمی از [سورس مستندات](https://github.com/github/docs/blob/main/content/repositories/viewing-activity-and-data-for-your-repository/viewing-a-projects-contributors.md) نیز خوانده شد.
2. [GitHub: Removing sensitive data from a repository](https://docs.github.com/en/authentication/keeping-your-account-and-data-secure/removing-sensitive-data-from-a-repository)
   - rewrite شناسهٔ commitها/فرزندان را تغییر می‌دهد، امضاهای commit/tag را از اعتبار می‌اندازد، روی PRها و حفاظت شاخه اثر دارد و نیاز به هماهنگی cloneها دارد.
   - force-push به‌تنهایی cached commit URLها، PR refs و clone/fork دیگران را پاک نمی‌کند.
   - GitHub صریحاً می‌گوید Support دادهٔ غیرحساس را purge نمی‌کند؛ انتساب اشتباه را نباید بدون مبنا «نشت secret» اعلام کرد. درخواست refresh آمار با درخواست purge اطلاعات حساس فرق دارد.
3. [git-filter-repo](https://github.com/newren/git-filter-repo): ابزار اصلاح metadata تاریخی با mailmap؛ برای یک هویت اشتباه باید هر دو author و committer دقیقاً اصلاح شوند. اگر trailer/message شامل انتساب اشتباه باشد جداگانه بررسی شود؛ نام‌های قانونی کتابخانه‌ها حذف نشوند.

## مسیر پیشنهادی، به ترتیب

این برنامهٔ اقدام است؛ مراحل مخرب اجرا **نشده‌اند**.

1. بازبینی منشأ این ۱۸ commit و تأیید این‌که هویت automation اشتباه بوده، نه حذف انتساب یک مشارکت‌کنندهٔ واقعی. تصحیح metadata مالکیت حقوقی جدید ایجاد نمی‌کند.
2. توقف تغییرات هم‌زمان، ثبت تمام heads/tags/PRها، ذخیرهٔ backup خصوصی کامل بیرون از repo عمومی، و برنامهٔ بازگردانی.
3. در محیط نگهداری مجزا، بازنویسی دقیق author و committer با نگاشت ایمیل اشتباه به ایمیل تأییدشدهٔ مالک؛ حفظ محتوای کد و انتساب قانونی وابستگی‌ها. تمام branches/tags حاوی commitهای موردنظر باید در scope باشند.
4. کنترل مستقل نتیجه: جست‌وجوی raw author/committer/trailer در تمام refها، مقایسهٔ treeها قبل/بعد برای اطمینان از تغییرنکردن کد، و بررسی نام‌ها/ایمیل‌های قدیمی در فایل‌ها، PR text و release notes.
5. به‌روزرسانی هماهنگ شاخهٔ پیش‌فرض، شاخه‌های دیگر و tagها با حفاظت در برابر تغییر هم‌زمان؛ بازاعتبارسنجی CI و تطبیق tag با سورس release. حذف/بازسازی tag بدون توجه به منشأ release قبلی درست نیست.
6. مدیریت PRهای قدیمی و refهای غیرقابل‌نوشتن GitHub، انتظار حدود ۲۴ ساعت، سپس بررسی مجدد sidebar، graph و REST API. در صورت آمار نادرست، تماس مالک با GitHub Support برای refresh با توضیح واقعی انتساب اشتباه؛ تضمین purge دادهٔ غیرحساس نداریم.
7. هماهنگی cloneهای قدیمی تا تاریخچهٔ قبلی دوباره push نشود. بررسی مجدد پس از هر تغییر.

## چرا همین حالا force-push انجام نشد؟

قواعد این نشست فقط کار و push روی شاخهٔ جاری را مجاز می‌دانند. اصلاح کامل مستلزم تغییر `main`، tag قدیمی و مدیریت refهای دیگر است؛ rewrite تنها همین شاخه نه نمودار مبتنی بر main را درست می‌کند، نه شرط «هیچ اثر در مخزن» را برآورده می‌کند، و PR را هم پیچیده می‌کند. بنابراین هیچ main/tag/PR حذف یا بازنویسی نشده و حذف Contributors اعلام نمی‌شود.

## چه چیزی را می‌توان تضمین کرد؟

می‌توان انتساب اشتباه را در تاریخچهٔ قابل‌کنترل اصلاح و نمایش GitHub را پس از refresh بررسی کرد. **تضمین حذف همهٔ آثار از اینترنت، clone دیگران و cacheهای GitHub ممکن نیست.** ساخت مخزن جدید نیز به‌تنهایی چنین تضمینی نمی‌دهد و مشکلات مهاجرت URL/issue/release/update checker دارد؛ به همین دلیل راه‌حل بی‌هزینه یا کامل محسوب نمی‌شود.
