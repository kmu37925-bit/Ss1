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
- **المهام:** بطاقة إنجاز يومية؛ إضافة/تعديل/حذف؛ السحب للاكتمال فقط والحذف بزر مع تأكيد والتراجع؛ الأولوية والتصنيف والمهام الفرعية؛ البحث والفلاتر.
- **التقويم:** مخطط شهري وعرض المهام التي تشمل التاريخ المحدد؛ تاريخ بداية ونهاية وحساب المدة الشاملة.
- **التكرار:** ينشئ التطبيق مثيلاً جديداً في اليوم/الأسبوع/الشهر التالي عند إكمال المهمة الحالية أو تسجيل عدم إنجازها، مع الحفاظ على السجل. التراجع عن الحالة يحذف المثيل التالي إن لم يعدّل.
- **التذكيرات:** يستخدم AlarmManager مع WorkManager للتشغيل الاحتياطي والمصالحة بعد إعادة التشغيل وتغير الوقت. يجب السماح بالإشعارات على Android 13 فما فوق. لا يطلب التطبيق صلاحية التنبيه الدقيق؛ قد تؤخر إدارة البطارية أو وضع السكون التنبيهات، ولا يمكن ضمانها إذا أوقف المستخدم التطبيق بالقوة.
- **الإحصاءات:** إجمالي، مكتمل، متبقٍ، غير منجز، ورسم أسبوعي.
- **الإعدادات:** العربية/الإنجليزية، مظهر، وإدارة التصنيفات بألوان مخصصة.
- **النسخ الاحتياطي:** JSON ذو إصدار مخطط، يتضمن المهام والمهام الفرعية والتصنيفات، لا إعدادات اللغة والمظهر. يستخدم منتقي ملفات Android دون صلاحية تخزين عامة. الاستعادة **تستبدل جميع المهام والتصنيفات** بعد تأكيد المستخدم والتحقق من البيانات بالكامل. يتضمن الإصدار الثالث العداد وسجل الإشعارات. احفظ JSON في مكان آمن أو اختر ملف dfb المشفر.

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
Kotlin 2.4.21 · Compose BOM 2025.08.01 · Material 3 · AGP 8.13.2 · Gradle 8.13 · JDK 17 · KSP · Room · Hilt · DataStore · WorkManager · Navigation Compose. minSdk 26، compileSdk 36، targetSdk 34.

## تشغيل المطور
يتطلب Android SDK Platform 36 وBuild Tools 34.0.0 وJDK 17.
```bash
bash ./gradlew --no-daemon :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```
`gradlew` برنامج تشغيل Bash يحمّل توزيع Gradle 8.13 الرسمي ويتحقق من SHA-256 المنشور. يمكنك أيضاً استعمال Gradle 8.13 المثبت محلياً أو Android Studio. GitHub Actions يرفع APK وتقارير الاختبارات/‏lint تلقائياً عند Push أو PR أو تشغيل يدوي.

## الخصوصية والأمان
لا توجد صلاحية INTERNET، ولا تسجيل حساب، ولا خادم أو إعلانات أو مفاتيح API. قاعدة Room والإعدادات في حاوية التطبيق الداخلية المحمية بنظام Android وليستا تشفيراً إضافياً؛ النسخ المستعادة تُراجع للتحقق من الإصدار والعلاقات والأحجام وإلا تفشل العملية دون استبدال البيانات. تُعطّل النسخ السحابية التلقائية للتطبيق. لا تُسجل نصوص المهام في سجل النظام. توقيع الإصدار الحقيقي ونشره يحتاجان موافقة المالك.

## اختبار قبول على جهاز Android
بعد تنزيل النسخة التجريبية، جرّب هذه المسارات على جهاز أو محاكي؛ نجاح البناء والاختبارات الوحدوية لا يثبت نجاح كل اختبارات الجهاز:
- فعّل وضع الطيران، أنشئ مهمة بفترة تاريخية وتصنيف ومهمتين فرعيتين، أغلق التطبيق وافتحه وتأكد من الاستمرار.
- اختبر اللغة العربية واتجاه السحب وواجهة الإنجليزية، ومظهر النظام والداكن والفاتح.
- أكمل مهمة متكررة وتحقق من المثيل التالي، ثم تراجع وتحقق من عدم وجود تكرار زائد.
- اختر تاريخاً داخل نطاق المهمة من التقويم، وسجّل سبب عدم الإنجاز، ثم راجع الإحصاءات.
- جدْول تذكيراً قريباً، واسمح بالإشعارات ثم أعد تشغيل الجهاز؛ جرّب أيضاً رفض الإذن دون انهيار.
- صدّر JSON إلى مجلد تختاره، عدّل مهمة ثم استعد النسخة بعد التأكيد. جرّب ملفاً تالفاً وتأكد من عدم حذف المهام.

## التدقيق الأمني المتقدم

راجِع [تقرير منهجية تدقيق MASVS وفحص التبعيات واختبارات المحاكي](security/AUDIT.md). يرفع سير العمل الأمني التقارير عند كل دفع إلى فرع المراجعة أو فرع التطبيق أو الفرع الرئيسي عند تغيير الملفات المشمولة.

## DayFlow 1.1 — historical changes to task timing

- Each task has a live elapsed-time bar and countdown in days, hours, minutes and seconds, separate from actual task/subtask completion.
- Optional start and end clock times (hour/minute) refine the existing inclusive date range; leaving them unset preserves all-day schedules.
- A reminder can use a chosen date/time or the task's deadline. The task editor supports a separate reminder note. The notification identifies the task and uses the note, with a generic lock-screen public version.
- The application does not mark a task complete when its deadline expires. Android may delay inexact alarms and persistent background work, especially with battery restrictions.
- Room migration preserves prior entries; JSON backup remains backward-compatible with version 1 input. The new backup schema writes the added fields.
- The launcher icon uses the Flow Checkmark, with a blue-to-violet background, a mint progress arc and a white flowing check.

**Installing an update:** A GitHub-hosted debug build may use a different signing certificate than an older APK. If Android reports an incompatible update, export a JSON backup before uninstalling the old build, install the new APK, and restore the backup. A database migration preserves data during compatible in-place updates, but cannot preserve files when Android uninstalls the app. Stable production signing requires a protected release key outside this repository.

### DayFlow 1.2.0

العداد هو البداية. استخدم زر لوحة المفاتيح لإدخال التاريخ والوقت بنظام 24 ساعة. الجرس للسجل والترس للإعدادات.
يعتمد العداد على الزمن المنقضي منذ الإقلاع، ثم فرق UTC عبر إعادة التشغيل. قد يتأثر بتعديل ساعة الجهاز أثناء إطفائه.
يبقى سجل التذكيرات بعد حذف المهام وقد يتضمن تفاصيل خاصة. يحفظ التصدير المشفر هذه البيانات باستخدام
AES-256-GCM وPBKDF2-HMAC-SHA256 (600000 دورة). لا يمكن استعادة كلمة المرور.
استعادة v1/v2 تُبقي العداد والسجل مع إلغاء المواعيد المستبدلة. تتحقق الاستعادة من الملف قبل استبدال البيانات.
تحقق من صلاحية النسخة الاحتياطية قبل أي إزالة للتطبيق، فقد تختلف شهادات Debug.

النسخة الافتراضية بلا إعلانات أو إذن إنترنت. الخيار dayflowTestBanner خاص باختبار Debug مع معرّفات Google التجريبية
فقط، ولا يُستخدم في بناء المراجعة. يتطلب أي تفعيل حقيقي موافقة المالك وربط الحساب ومراجعة الإفصاح والموافقة والخصوصية.
