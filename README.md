# متجر أبو أيوب للتطبيقات

تطبيق أندرويد مكتوب بلغة **Java** يقرأ قائمة التطبيقات من مستودع الفهرس:
`https://raw.githubusercontent.com/belaroug/abouayoub-store/main/apps.json`

## المزايا
- واجهة عربية بالكامل (RTL) مع السحب للتحديث (`SwipeRefreshLayout`).
- تحميل الأيقونات مباشرة من GitHub مع ذاكرة مؤقتة (`LruCache`).
- عرض حالة كل تطبيق تلقائياً: **تثبيت** / **تحديث** / **فتح**.
- تنزيل ملفات الـ APK مع شريط تقدم ونسبة مئوية وتتبّع تحويلات GitHub Releases.
- التثبيت عبر `FileProvider` وطلب صلاحية تثبيت التطبيقات غير المعروفة عند الحاجة.
- التوافق: Android 7.0 (`minSdk 24`) إلى Android 15 (`targetSdk 35`).

## التحميل
حمّل أحدث نسخة جاهزة للتثبيت (`abouayoub-store-v1.0.0.apk`) من قسم [Releases](https://github.com/belaroug/abouayoub-store-app/releases/latest).
