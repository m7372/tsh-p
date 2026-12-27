# شوت بريميوم (Shot Premium)

تطبيق بث مستقل (Android) بواجهة عربية RTL: بث مباشر، أفلام، مسلسلات، بحث، وتفعيل بكود الاشتراك.

## المميزات
- تفعيل بكود الاشتراك (الكود الشامل `2027` وكل الأكواد الموجودة في `codes.json` / `subscriptions.json`).
- باقات Xtream Codes متعددة (بث مباشر + أفلام + مسلسلات + حلقات + بحث).
- مكتبة قنوات داخلية (أكثر من 4500 قناة في 99 مجموعة) مع بحث.
- مشغّل HLS مدمج (hls.js) مع دعم البث المباشر والـ VOD.
- واجهة عربية داكنة + دعم أزرار الرجوع.

## البناء
```sh
./build.sh /tmp/opencode/sdk
```
المتطلبات: JDK 17+، `android.jar` (API 34)، `d8.jar`، `apksigner.jar`، `keytool`.

## البنية
- `app/src/main/java/com/shot/premium/` — `MainActivity` (WebView + جسر JS)، `Engine` (API + بروكسي + فك تشفير الإعدادات)، `Core`.
- `app/src/main/assets/` — `index.html` (الواجهة)، `hls.min.js`، `catalog.json` (مكتبة القنوات).
- `tools/build_apk.py` — بناء APK كامل (javac → d8 → AXML + resources.arsc → apksigner).
