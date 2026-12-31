# مرحلهٔ ۴ — جریان‌های باقی‌ماندهٔ برنامه

این پذیرش عمداً از پذیرش metadata موسیقی جدا است. سبزشدن این مرحله، جست‌وجوی metadata یا Deezer preview را قبول نمی‌کند؛ آزمون‌های metadata نیز جایگزین آزمون‌های این سند نیستند.

## پوشش مستقل

| جریان | آزمون‌های مستقل | محدودهٔ ادعا |
|---|---|---|
| Batch | `BatchLinksTest`, `BatchViewModelTest`, `DownloadUnitsTest`, `GroupedDownloadPlanTest`, `StorageAndBatchTest`, `GroupedZipPublicationTest`, `BatchScreenshotLayoutTest` | پاک‌سازی و dedupe ورودی، canonical media ID، انتخاب اسلایدها، شمارش، نام/مسیر، task پایدار و ZIP. این‌ها live دسترسی Instagram را ثابت نمی‌کنند. |
| Favorites | `FavoritesRepositoryTest`, `FavoriteCategoriesTest`, `FavoritesManagementTest`, `FavoritesAndCapsuleTest` | تغییر اتمیک repository، migration، backup، انتخاب/انتقال/حذف و cancel/confirmation در UI، اتصال Favorites به archive و انتخاب Monitor. |
| Monitor | `MonitorDiffTest`, `FavoritesAndCapsuleTest` | baseline اولیه بدون اعلان، postهای جدید قبل از cursor یا fallback زمان‌دار، story/highlight delta، تغییر/حذف highlight و پنجرهٔ نگهداری IDها. این‌ها polling زنده یا تحویل notification به دستگاه کاربر را ثابت نمی‌کنند. |
| مسیرهای Instagram | `InstagramDiscoveryTest`, `InstagramOperationsTest`, `InstagramPaginationTest`, `InstagramProfileFeedTest`, `InstagramRefusalTest`, `InstagramWebMediaTest`, `InstagramRoutingTest`, `AccountMediaAccessTest` | fixtureهای مستقل برای exact identity، profile/posts/Reels، paging، نوع رسانه، انتخاب/coauthor و refusal. `PublicProfilePostsLiveTest`, `PublicReelsLiveTest` و آزمون‌های account/live فقط با ورودی opt-in اجرا می‌شوند؛ fixture به‌جای دسترسی زنده پذیرفته نیست. |
| اعلان پیشرفت | `DownloadProgressNotificationTest`, `DownloadStateTest`, `DownloadCooldownTest` | progress determinate clamp‌شده و متنی، progress نامعلوم به‌شکل indeterminate، کانال/ongoing flags؛ pause/cancel نباید به تکمیل کاذب تبدیل شود. profile scan تعداد یافته‌شده را نشان می‌دهد و تا شروع انتقال درصد جعل نمی‌کند. |

## رفتار اعلان ممیزی‌شده

- درصد notification بین صفر و صد محدود می‌شود، متن درصد را صریحاً نشان می‌دهد و اعلان ongoing/only-alert-once است.
- وقتی اندازه/درصد transfer قابل‌محاسبه نیست، helper می‌تواند progress indeterminate بدهد؛ اسکن profile تا پیش از انتقال فقط شمارندهٔ پست‌های پیدا‌شده را نمایش می‌دهد.
- notification پایان موفق فقط بعد از اتمام کار ارسال می‌شود. خطای terminal با `KEY_NOTIFY` اعلان خطا می‌دهد؛ pause/cancel به اعلان موفق یا خطای دانلود تبدیل نمی‌شود.
- `DownloadProgressNotificationTest` payload نوتیفیکیشن را بدون ارسال اعلان واقعی یا نیاز به مجوز سیستم بررسی می‌کند.

## گیت‌های جدا از metadata

- جریان‌های Batch/Favorites/Monitor/Instagram با تست‌های بالا اجرا می‌شوند.
- تست‌های live Instagram اختیاری و وابسته به upstream هستند؛ اجرای fixture نتیجهٔ live را اعلام نمی‌کند.
- `MusicSearchTest` و `MusicSearchLiveTest` گیت‌های جدا هستند. این مرحله آن‌ها را حذف یا معادل‌سازی نمی‌کند؛ Deezer همچنان metadata/preview است، نه اثبات full-track.

## اجرای این بازبینی

`git diff --check` و parse منابع XML باید پیش از ثبت نتیجه موفق باشند. تست‌های Gradle/device و نتیجهٔ CI در این سند تنها پس از اجرای واقعی ثبت می‌شوند؛ build سبز نیز به‌تنهایی موفقیت live Instagram را ثابت نمی‌کند.
