# متجر أبو أيوب للتطبيقات (`v2.2.0`)

تطبيق أندرويد مكتوب بلغة **Java** يقرأ قائمة التطبيقات من مستودع الفهرس:
`https://raw.githubusercontent.com/belaroug/abouayoub-store/main/apps.json`

## التحميل المباشر (APK — Release موقّع رسمياً)
- [تحميل `abouayoub-store-v2.2.0-release.apk` مباشرة](https://github.com/belaroug/abouayoub-store-app/raw/main/releases/abouayoub-store-v2.2.0-release.apk)
- [صفحة الملف على GitHub](https://github.com/belaroug/abouayoub-store-app/blob/main/releases/abouayoub-store-v2.2.0-release.apk)
- [موقع المتجر على الويب](https://belaroug.github.io/abouayoub-store/)

## المزايا
- **عدّاد مرات التحميل المباشر** بأيقونة واضحة لكل تطبيق (`↓ N تحميلات`) + بطاقة **إجمالي التحميلات** في الترويسة (يجلب البيانات من `GitHub Releases API` مع ملف احتياطي `downloads.json`).
- **4 بطاقات إحصائيات تفاعلية** في الترويسة: إجمالي التطبيقات، المثبتة، تحديثات متاحة، والتحميلات.
- **بحث فوري** + **تصنيفات ديناميكية** + **فرز** (`الأكثر تحميلاً`، `الافتراضي`، `الاسم`، `الحجم`، `التحديثات أولاً`).
- **شارات الحالة** (`✓ محدث` / `⬆ تحديث متاح` / `متاح`) + نافذة تفاصيل كاملة + زر مشاركة.
- **قراءة `apps.json` فورياً** عبر GitHub API مع الرجوع تلقائياً إلى `raw.githubusercontent.com`.
- **اكتشاف تلقائي** لإصدارات APK الجديدة على GitHub Releases مع منع تكرار الإصدارات القديمة.
- التوافق: Android 7.0 (`minSdk 24`) إلى Android 15 (`targetSdk 35`).
