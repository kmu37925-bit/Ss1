# DayFlow · يومي
**تطبيق مهام أندرويد أصلي — Native offline Android planner**

تنظيم يومك باللغة العربية أو الإنجليزية مع اتجاه RTL وLTR، تخزين محلي، مظهر فاتح/داكن/تلقائي، تقويم، تتبع الإنجاز، وتذكيرات.

## تنزيل ملف APK من GitHub
1. افتح [Actions](https://github.com/kmu37925-bit/Ss1/actions) واختر **Build DayFlow debug APK**.
2. افتح أحدث تشغيل **ناجح** (أخضر) على فرع التطبيق.
3. في قسم **Artifacts** اضغط **DayFlow-debug-APK**. يتطلب التنزيل تسجيل الدخول إلى GitHub. ستحصل على ZIP يحتوي على `app-debug.apk`.
4. فك الضغط وثبّت APK على جهاز Android 8.0 أو أحدث. قد يطلب Android السماح بالتثبيت من المصدر الذي تستخدمه؛ ثبّت فقط الملف الذي تنزيله من هذا المستودع. لا يمكن تثبيت APK على iPhone.
5. النسخة Debug مخصصة للاختبار وليست نسخة إصدار للمتجر. قد تختلف مفاتيح التوقيع المؤقتة بين عمليات بناء GitHub؛ عند الترقية احتفظ بنسخة JSON قبل إلغاء التثبيت لتفادي فقد البيانات.

## فهرس المزايا
- **المهام:** بطاقة إنجاز يومية؛ إضافة/تعديل/حذف؛ السحب للاكتمال أو الحذف والتراجع؛ الأولوية والتصنيف والمهام الفرعية؛ البحث والفلاتر.
- **التقويم:** مخطط شهري وعرض المهام التي تشمل التاريخ المحدد؛ تاريخ بداية ونهاية وحساب المدة الشاملة.
- **التكرار:** ينشئ التطبيق مثيلاً جديداً في اليوم/الأسبوع/الشهر التالي عند إكمال المهمة الحالية أو تسجيل عدم إنجازها، مع الحفاظ على السجل. التراجع عن الحالة يحذف المثيل التالي إن لم يعدّل.
- **التذكيرات:** يستخدم AlarmManager مع WorkManager للتشغيل الاحتياطي والمصالحة بعد إعادة التشغيل وتغير الوقت. يجب السماح بالإشعارات على Android 13 فما فوق. لا يطلب التطبيق صلاحية التنبيه الدقيق؛ قد تؤخر إدارة البطارية أو وضع السكون التنبيهات، ولا يمكن ضمانها إذا أوقف المستخدم التطبيق بالقوة.
- **الإحصاءات:** إجمالي، مكتمل، متبقٍ، غير منجز، ورسم أسبوعي.
- **الإعدادات:** العربية/الإنجليزية، مظهر، وإدارة التصنيفات بألوان مخصصة.
- **النسخ الاحتياطي:** JSON ذو إصدار مخطط، يتضمن المهام والمهام الفرعية والتصنيفات، لا إعدادات اللغة والمظهر. يستخدم منتقي ملفات Android دون صلاحية تخزين عامة. الاستعادة **تستبدل جميع المهام والتصنيفات** بعد تأكيد المستخدم والتحقق من البيانات بالكامل. احفظ النسخة في مكان آمن، فهي ليست مشفرة.

## بنية المشروع
```
app/src/main/java/com/dayflow/app/
  domain/       Models, repository contract, pure business functions
  data/         Room, DAO, Hilt modules, persistence, validation, backup, DataStore
  reminders/    AlarmManager, WorkManager, receivers, permission-aware delivery
  ui/           MVVM ViewModel, Material 3, home/editor/calendar/statistics/settings
  MainActivity.kt  Navigation Compose + activity results
  DayFlowApplication.kt
app/src/test/    JUnit tests (domain, recurrence, backup)
.github/workflows/build-apk.yml
```
Kotlin 1.9.24 · Compose Material 3 · AGP 8.5.2 · Gradle 8.7 · JDK 17 · KSP · Room · Hilt · DataStore · WorkManager · Navigation Compose. minSdk 26، compileSdk/targetSdk 34.

## تشغيل المطور
يتطلب Android SDK Platform 34 وBuild Tools 34.0.0 وJDK 17.
```bash
bash ./gradlew --no-daemon :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```
`gradlew` برنامج تشغيل Bash يحمّل توزيع Gradle 8.7 الرسمي ويتحقق من SHA-256 المنشور. يمكنك أيضاً استعمال Gradle 8.7 المثبت محلياً أو Android Studio. GitHub Actions يرفع APK وتقارير الاختبارات/‏lint تلقائياً عند Push أو PR أو تشغيل يدوي.

## الخصوصية والأمان
لا توجد صلاحية INTERNET، ولا تسجيل حساب، ولا خادم أو إعلانات أو مفاتيح API. قاعدة Room والإعدادات في حاوية التطبيق الداخلية المحمية بنظام Android وليستا تشفيراً إضافياً؛ النسخ المستعادة تُراجع للتحقق من الإصدار والعلاقات والأحجام وإلا تفشل العملية دون استبدال البيانات. تُعطّل النسخ السحابية التلقائية للتطبيق. لا تُسجل نصوص المهام في سجل النظام. توقيع الإصدار الحقيقي ونشره يحتاجان موافقة المالك.
