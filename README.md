# متجر أبو أيوب للتطبيقات

تطبيق أندرويد مكتوب بلغة **Java** يقرأ قائمة التطبيقات من مستودع الفهرس:
`https://raw.githubusercontent.com/belaroug/abouayoub-store/main/apps.json`

## التحميل المباشر (APK)
- [تحميل `abouayoub-store-v1.0.3-release.apk` مباشرة (Release موقّع رسمياً)](https://github.com/belaroug/abouayoub-store-app/raw/main/releases/abouayoub-store-v1.0.3-release.apk)
- [صفحة الملف على GitHub](https://github.com/belaroug/abouayoub-store-app/blob/main/releases/abouayoub-store-v1.0.3-release.apk)

## المزايا
- قراءة `apps.json` فورياً عبر GitHub API (بدون انتظار الكاش 5 دقائق) مع الرجوع تلقائياً إلى `raw.githubusercontent.com` عند الحاجة.
- اكتشاف تلقائي لأي إصدارات APK جديدة مضافة في GitHub Releases حتى قبل إضافتها إلى `apps.json` (مع منع تكرار بطاقة المتجر).
- واجهة عربية بالكامل (RTL) مع السحب للتحديث (`SwipeRefreshLayout`).
- تحميل الأيقونات مباشرة من GitHub مع ذاكرة مؤقتة (`LruCache`).
- عرض حالة كل تطبيق تلقائياً: **تثبيت** / **تحديث** / **فتح**.
- تنزيل ملفات الـ APK مع شريط تقدم ونسبة مئوية وتتبّع تحويلات GitHub Releases.
- التثبيت عبر `FileProvider` وطلب صلاحية تثبيت التطبيقات غير المعروفة عند الحاجة.
- التوافق: Android 7.0 (`minSdk 24`) إلى Android 15 (`targetSdk 35`).
