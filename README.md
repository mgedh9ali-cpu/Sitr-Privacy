# سِتر | Sitr Privacy

تطبيق محلي لأندرويد 10 فأحدث. واجهة عربية وإنجليزية بإعدادات قليلة. الإصدار الرسمي ملف APK واحد للحزمة `com.sitr.privacy`، دون كاميرا أو إنترنت.

## الاستخدام
1. **حماية الشاشة:** اضغط تفعيل الحماية ثم امنح إذن الظهور فوق التطبيقات عند أول استخدام. اضغط مجددًا للإيقاف. يخفف سطوع كامل المساحة التي يسمح بها النظام.
2. **إخفاء الإشعارات:** يشرح التطبيق إعدادات النظام المناسبة دون إذن قراءة الإشعارات. في HyperOS: الإعدادات ← الإشعارات ومركز التحكم ← شاشة القفل أو الإشعارات العائمة. ويمكن استخدام قفل التطبيقات لإخفاء محتوى إشعاراتها.
3. **إضافة زر إلى لوحة التحكم:** أضف بلاطة حماية الشاشة الواحدة للتشغيل والإيقاف. إذا كان النظام لا يدعم الإضافة من التطبيق فافتح تحرير لوحة التحكم. على شاومي تكون اللوحة من أعلى اليمين في بعض الإعدادات.
4. **الإعدادات:** قوة التعتيم (تُطبق في الاتجاهين)، أو حجب كامل اختياري يمنع النظر واللمس عند مغادرة سِتر، مع زر إيقاف ظاهر وآمن. السماح بإشعار الإيقاف اختياري. تبقى حماية إعدادات سِتر الموجودة في التحديثات القديمة حتى إيقافها بعد فتح القفل.

الإصدار 1.5.1 يعطل أوضاع الحواف والقراءة والجدولة والتشغيل التلقائي عند التحديث. تبقى قوة التعتيم والمظهر واللغة وإعداد القفل. لا يطلب صلاحية الوصول إلى الإشعارات أو إمكانية الوصول أو إحصاءات الاستخدام. لا يقرأ الشاشة أو الرسائل. لا تظهر خيارات الوجه في التطبيق الرسمي.

**حدود التأثير:** التعتيم برمجي، والحجب الكامل يغطي البكسلات أمام كل المشاهدين ولا يمكن استخدام المنطقة المغطاة. لا يغير اتجاه ضوء البكسلات ولا يحاكي العزل البصري الحقيقي للشاشة. لا يعتمد عليه لحماية كلمات المرور أو الإشعارات الحساسة. قد يخفي أندرويد الطبقة فوق نوافذ النظام والتطبيقات الحساسة، وقد يرفض بعض التطبيقات اللمس بوجود طبقة. القوة ليست نسبة حماية. يحترم حد عتامة اللمس الذي يعلنه النظام. يمكن إيقافه من لوحة التحكم أو إشعار الإيقاف.

## Android project

Native Kotlin and Jetpack Compose Material 3. Use JDK 21, SDK 37.2 and Build Tools 36.0.0. Run:

```sh
./gradlew test lintCoreRelease lintFaceRelease assembleDebug assembleRelease assembleCoreDebugAndroidTest --continue
# On an isolated test device with overlay permission:
./gradlew connectedCoreDebugAndroidTest
```

The core flavor has no camera or network permission. The face flavor remains for build compatibility but is not part of the simplified release. The release workflow publishes only the core APK. Release builds are unsigned unless `SITR_STORE` points to the configured PKCS12 keystore (alias `sitr`) and `SITR_PASSWORD` is available. Never commit secrets or change signing keys. Existing signed installations require the same signing certificate.

The software overlay is constrained by [Android touch-opacity limits](https://developer.android.com/about/versions/12/behavior-changes-all#untrusted-touch-events). Actual viewing-angle control requires compatible physical display hardware. Review device/emulator results separately; Redmi Note 14 testing is not implied by CI success.
