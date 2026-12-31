# Verifying Duovue 3.0.0

Every claim below can be checked by anyone with the source, an Android SDK and a phone or emulator. "Release build" means
`assemblePlayRelease` (Google Play) and `assembleFdroidRelease` (GitHub). The permission lists were read again for 3.0.0 on
2026-12-31; the library versions have not changed since 2.0.0. Where a check was made on an earlier version, its section says so.

| # | Criterion | Result | How to check |
|---|---|---|---|
| 1 | No analytics | Pass | Section 1 and 5: no analytics library in either dependency tree |
| 2 | No Firebase Analytics | Pass | No `com.google.firebase` group; the `google-services` plugin is gone |
| 3 | No Crashlytics or Sentry | Pass | No `firebase-crashlytics`, no `io.sentry`, no crash reporter of any kind |
| 4 | No ad SDK | Pass | No `play-services-ads`, UMP, Unity Ads, Liftoff/Vungle; no `AD_ID` permission |
| 5 | No telemetry, transitive included | Pass | Section 5: full release dependency list; Play Billing's own logger (`com.google.android.datatransport`) is excluded |
| 6 | No INTERNET permission | Pass | Section 6: `aapt2 dump permissions` of both release APKs |
| 7 | Photos and videos never leave the device | Pass | No network permission (6); files go to MediaStore `Pictures/Duovue` and `Movies/Duovue` only; Share is user-initiated |
| 8 | No third-party server connections | Pass | Section 8: zero sockets and zero bytes for the app's uid during a full capture session |
| 9 | The APK is verifiable against the source | Pass | Section 9: `tools/verify-apk.sh`, two identical fdroid builds, Play verification steps |
| 10 | Dual camera really works | Probe and fallback | Section 10: honest probe, "Does my phone support it?" screen, fallback; real-device list |

## 1 to 4. No analytics, no Firebase, no crash reporter, no ads

Removed in 2.0.0: Google Mobile Ads (AdMob), the Unity Ads and Liftoff mediation adapters, the User Messaging Platform
(consent), Firebase Analytics, Firebase Crashlytics, the `google-services` and Crashlytics Gradle plugins, Play In-App
Updates, and the app's own event code. The studio's shared ads module `core-monetize` is not part of the build
(`settings.gradle.kts` does not include it) and is not in the public source tree.

The release build refuses to build if any of these come back: `./gradlew :app:verifyNoNetworkPlayRelease
:app:verifyNoNetworkFdroidRelease` fails when the merged manifest asks for `INTERNET`, `ACCESS_NETWORK_STATE`,
`ACCESS_WIFI_STATE` or `AD_ID`, or when the release runtime classpath contains any of the groups `com.google.firebase`,
`com.google.android.gms:play-services-ads*`, `com.google.android.gms:play-services-measurement*`,
`com.google.android.ump`, `com.unity3d.ads`, `com.vungle`, `com.google.mlkit`, `com.google.android.datatransport`,
`com.google.ads`. It runs before every `assemble*Release` and `bundle*Release`.

## 5. Every library in the release builds

Generated with `./gradlew :app:dependencies --configuration fdroidReleaseRuntimeClasspath` (and `playReleaseRuntimeClasspath`),
flattened to the resolved versions.

**fdroid (159 modules):** all open source (AndroidX and Jetpack Compose, CameraX, Kotlin and kotlinx, Guava, Dagger,
annotations). No Google Play services and no Google Play library at all.

```
androidx.activity:activity-compose:1.13.0
androidx.activity:activity-ktx:1.13.0
androidx.activity:activity:1.13.0
androidx.annotation:annotation-experimental:1.4.1
androidx.annotation:annotation-jvm:1.9.1
androidx.annotation:annotation:1.9.1
androidx.appcompat:appcompat-resources:1.1.0
androidx.appcompat:appcompat:1.1.0
androidx.arch.core:core-common:2.2.0
androidx.arch.core:core-runtime:2.2.0
androidx.autofill:autofill:1.0.0
androidx.camera.featurecombinationquery:featurecombinationquery:1.7.0
androidx.camera.viewfinder:viewfinder-core:1.5.1
androidx.camera:camera-camera2-pipe:1.7.0
androidx.camera:camera-camera2:1.7.0
androidx.camera:camera-common:1.7.0
androidx.camera:camera-core:1.7.0
androidx.camera:camera-lifecycle:1.7.0
androidx.camera:camera-video:1.7.0
androidx.camera:camera-view:1.7.0
androidx.collection:collection-jvm:1.5.0
androidx.collection:collection-ktx:1.5.0
androidx.collection:collection:1.5.0
androidx.compose.animation:animation-android:1.11.3
androidx.compose.animation:animation-core-android:1.11.3
androidx.compose.animation:animation-core:1.11.3
androidx.compose.animation:animation:1.11.3
androidx.compose.foundation:foundation-android:1.11.3
androidx.compose.foundation:foundation-layout-android:1.11.3
androidx.compose.foundation:foundation-layout:1.11.3
androidx.compose.foundation:foundation:1.11.3
androidx.compose.material3:material3-android:1.4.0
androidx.compose.material3:material3:1.4.0
androidx.compose.material:material-icons-core-android:1.7.8
androidx.compose.material:material-icons-core:1.7.8
androidx.compose.material:material-icons-extended-android:1.7.8
androidx.compose.material:material-icons-extended:1.7.8
androidx.compose.material:material-ripple-android:1.11.3
androidx.compose.material:material-ripple:1.11.3
androidx.compose.runtime:runtime-android:1.11.3
androidx.compose.runtime:runtime-annotation-android:1.11.3
androidx.compose.runtime:runtime-annotation:1.11.3
androidx.compose.runtime:runtime-retain-android:1.11.3
androidx.compose.runtime:runtime-retain:1.11.3
androidx.compose.runtime:runtime-saveable-android:1.11.3
androidx.compose.runtime:runtime-saveable:1.11.3
androidx.compose.runtime:runtime:1.11.3
androidx.compose.ui:ui-android:1.11.3
androidx.compose.ui:ui-geometry-android:1.11.3
androidx.compose.ui:ui-geometry:1.11.3
androidx.compose.ui:ui-graphics-android:1.11.3
androidx.compose.ui:ui-graphics:1.11.3
androidx.compose.ui:ui-text-android:1.11.3
androidx.compose.ui:ui-text:1.11.3
androidx.compose.ui:ui-tooling-preview-android:1.11.3
androidx.compose.ui:ui-tooling-preview:1.11.3
androidx.compose.ui:ui-unit-android:1.11.3
androidx.compose.ui:ui-unit:1.11.3
androidx.compose.ui:ui-util-android:1.11.3
androidx.compose.ui:ui-util:1.11.3
androidx.compose.ui:ui:1.11.3
androidx.compose:compose-bom:2026.06.00
androidx.concurrent:concurrent-futures-ktx:1.1.0
androidx.concurrent:concurrent-futures:1.1.0
androidx.core:core-backported-fixes:1.0.0
androidx.core:core-ktx:1.18.0
androidx.core:core-viewtree:1.0.0
androidx.core:core:1.18.0
androidx.cursoradapter:cursoradapter:1.0.0
androidx.customview:customview-poolingcontainer:1.0.0
androidx.customview:customview:1.0.0
androidx.documentfile:documentfile:1.0.0
androidx.drawerlayout:drawerlayout:1.0.0
androidx.dynamicanimation:dynamicanimation:1.0.0
androidx.emoji2:emoji2:1.4.0
androidx.exifinterface:exifinterface:1.4.2
androidx.fragment:fragment:1.1.0
androidx.graphics:graphics-path:1.0.1
androidx.interpolator:interpolator:1.0.0
androidx.legacy:legacy-support-core-utils:1.0.0
androidx.lifecycle:lifecycle-common-java8:2.10.0
androidx.lifecycle:lifecycle-common-jvm:2.10.0
androidx.lifecycle:lifecycle-common:2.10.0
androidx.lifecycle:lifecycle-livedata-core-ktx:2.10.0
androidx.lifecycle:lifecycle-livedata-core:2.10.0
androidx.lifecycle:lifecycle-livedata:2.10.0
androidx.lifecycle:lifecycle-process:2.10.0
androidx.lifecycle:lifecycle-runtime-android:2.10.0
androidx.lifecycle:lifecycle-runtime-compose-android:2.10.0
androidx.lifecycle:lifecycle-runtime-compose:2.10.0
androidx.lifecycle:lifecycle-runtime-ktx-android:2.10.0
androidx.lifecycle:lifecycle-runtime-ktx:2.10.0
androidx.lifecycle:lifecycle-runtime:2.10.0
androidx.lifecycle:lifecycle-viewmodel-android:2.10.0
androidx.lifecycle:lifecycle-viewmodel-compose-android:2.10.0
androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0
androidx.lifecycle:lifecycle-viewmodel-ktx:2.10.0
androidx.lifecycle:lifecycle-viewmodel-savedstate-android:2.10.0
androidx.lifecycle:lifecycle-viewmodel-savedstate:2.10.0
androidx.lifecycle:lifecycle-viewmodel:2.10.0
androidx.loader:loader:1.0.0
androidx.localbroadcastmanager:localbroadcastmanager:1.0.0
androidx.media3:media3-common:1.9.0
androidx.media3:media3-container:1.9.0
androidx.media3:media3-muxer:1.9.0
androidx.navigation:navigation-common-android:2.9.8
androidx.navigation:navigation-common:2.9.8
androidx.navigation:navigation-compose-android:2.9.8
androidx.navigation:navigation-compose:2.9.8
androidx.navigation:navigation-runtime-android:2.9.8
androidx.navigation:navigation-runtime:2.9.8
androidx.navigationevent:navigationevent-android:1.0.0
androidx.navigationevent:navigationevent-compose-android:1.0.0
androidx.navigationevent:navigationevent-compose:1.0.0
androidx.navigationevent:navigationevent:1.0.0
androidx.print:print:1.0.0
androidx.profileinstaller:profileinstaller:1.4.0
androidx.savedstate:savedstate-android:1.4.0
androidx.savedstate:savedstate-compose-android:1.4.0
androidx.savedstate:savedstate-compose:1.4.0
androidx.savedstate:savedstate-ktx:1.4.0
androidx.savedstate:savedstate:1.4.0
androidx.startup:startup-runtime:1.1.1
androidx.tracing:tracing-android:1.3.0
androidx.tracing:tracing-ktx:1.3.0
androidx.tracing:tracing:1.3.0
androidx.transition:transition:1.6.0
androidx.vectordrawable:vectordrawable-animated:1.1.0
androidx.vectordrawable:vectordrawable:1.1.0
androidx.versionedparcelable:versionedparcelable:1.1.1
androidx.viewpager:viewpager:1.0.0
androidx.window:window-core-android:1.5.0
androidx.window:window-core:1.5.0
androidx.window:window:1.5.0
com.google.auto.value:auto-value-annotations:1.6.3
com.google.code.findbugs:jsr305:3.0.2
com.google.dagger:dagger:2.59
com.google.errorprone:error_prone_annotations:2.28.0
com.google.guava:failureaccess:1.0.2
com.google.guava:guava:33.3.1-android
com.google.guava:listenablefuture:9999.0-empty-to-avoid-conflict-with-guava
com.google.j2objc:j2objc-annotations:3.0.0
jakarta.inject:jakarta.inject-api:2.0.1
javax.inject:javax.inject:1
org.checkerframework:checker-qual:3.43.0
org.jetbrains.kotlin:kotlin-bom:1.8.0
org.jetbrains.kotlin:kotlin-stdlib-common:2.4.20
org.jetbrains.kotlin:kotlin-stdlib:2.4.20
org.jetbrains.kotlinx:atomicfu-jvm:0.28.0
org.jetbrains.kotlinx:atomicfu:0.28.0
org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0
org.jetbrains.kotlinx:kotlinx-coroutines-bom:1.9.0
org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm:1.9.0
org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0
org.jetbrains.kotlinx:kotlinx-serialization-bom:1.7.3
org.jetbrains.kotlinx:kotlinx-serialization-core-jvm:1.7.3
org.jetbrains.kotlinx:kotlinx-serialization-core:1.7.3
org.jetbrains:annotations:23.0.0
org.jspecify:jspecify:1.0.0
```

**play: the same list plus these 9:**

```
com.android.billingclient:billing-ktx:9.2.1
com.android.billingclient:billing:9.2.1
com.google.android.gms:play-services-base:18.5.0
com.google.android.gms:play-services-basement:18.9.0
com.google.android.gms:play-services-tasks:18.2.0
com.google.android.play:core-common:2.0.4
com.google.android.play:review-ktx:2.0.2
com.google.android.play:review:2.0.2
org.jetbrains.kotlin:kotlin-stdlib-jdk7:1.8.0
```

What the play-only libraries do:
- `com.android.billingclient:billing` (Play Billing 9.2.1): the Duovue Pro purchase. It binds to the Google Play Store app on
  the phone (IPC); the Play Store app does any network traffic under its own permissions. The library declares Google's
  `datatransport` logger (`transport-api`, `transport-runtime`, `transport-backend-cct`), which uploads billing-library usage
  logs to Google and is what would add `INTERNET` and `ACCESS_NETWORK_STATE`. Duovue excludes it in `app/build.gradle.kts`.
  The library builds that logger inside a catch-all and, without the classes, logs "Skipping logging since initialization
  failed" and carries on (checked in the 9.2.1 bytecode, class `com.android.billingclient.a5`, and on the emulator).
  `play-services-location`, also declared by Billing and used by none of its classes, is excluded too.
- `play-services-base`, `-basement`, `-tasks`: required by Billing's API surface; they hold no component that phones home.
- `com.google.android.play:review` and `core-common`: Play In-App Review, IPC to the Play Store app, no permission.

`androidx.media3:media3-common` (pulled in by CameraX) declares `ACCESS_NETWORK_STATE` for ExoPlayer's network-type observer.
Duovue plays nothing through media3 and records with its own MediaCodec pipeline, so the permission is removed in the manifest
with `tools:node="remove"`; media3 treats a missing permission as "unknown network".

## 6. Permissions of the release APKs

`aapt2 dump permissions app/build/outputs/apk/play/release/app-play-release.apk`:

```
package: com.bumustudios.dualcam
uses-permission: name='android.permission.MODIFY_AUDIO_SETTINGS'
uses-permission: name='android.permission.POST_NOTIFICATIONS'
uses-permission: name='android.permission.RECEIVE_BOOT_COMPLETED'
uses-permission: name='android.permission.CAMERA'
uses-permission: name='android.permission.RECORD_AUDIO'
uses-permission: name='android.permission.WRITE_EXTERNAL_STORAGE' maxSdkVersion='28'
uses-permission: name='com.android.vending.BILLING'
permission: com.bumustudios.dualcam.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION
uses-permission: name='com.bumustudios.dualcam.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION'
```

`aapt2 dump permissions app/build/outputs/apk/fdroid/release/app-fdroid-release-unsigned.apk`:

```
package: com.bumustudios.dualcam
uses-permission: name='android.permission.MODIFY_AUDIO_SETTINGS'
uses-permission: name='android.permission.POST_NOTIFICATIONS'
uses-permission: name='android.permission.RECEIVE_BOOT_COMPLETED'
uses-permission: name='android.permission.CAMERA'
uses-permission: name='android.permission.RECORD_AUDIO'
uses-permission: name='android.permission.WRITE_EXTERNAL_STORAGE' maxSdkVersion='28'
permission: com.bumustudios.dualcam.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION
uses-permission: name='com.bumustudios.dualcam.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION'
```

- `CAMERA`, `RECORD_AUDIO`: runtime permissions the user grants; the microphone is optional (video without sound).
- `WRITE_EXTERNAL_STORAGE` up to Android 9 only, to save into the gallery.
- `MODIFY_AUDIO_SETTINGS`: a normal permission that lets Pro audio route a Bluetooth headset microphone.
- `POST_NOTIFICATIONS`: only for the daily reminder, a local notice; asked when the person turns the reminder on, never before.
- `RECEIVE_BOOT_COMPLETED`: sets the reminder's alarm again after a restart. `BootReceiver` is `android:enabled="false"` in the
  manifest and is switched on only together with the reminder.
- `com.android.vending.BILLING` (play only): lets the Play Store app handle the purchase.
- `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`: a signature-level permission AndroidX Core declares for the app's own
  non-exported broadcast receivers. It grants nothing to other apps and has nothing to do with the network.
- No `INTERNET`, no `ACCESS_NETWORK_STATE`, no `ACCESS_WIFI_STATE`, no `AD_ID`. Without `INTERNET`, Android does not put the
  app's uid in the `inet` group, so the kernel refuses to open an internet socket for it.

## 8. No connections: the emulator check

Method (repeatable on any phone with USB debugging):
1. Install the play release APK (`adb install app-play-release.apk`) and note the app's uid: `adb shell dumpsys package
   com.bumustudios.dualcam | grep uid=` (here `uid=10235 gids=[]`: no `inet` group).
2. Use the app for a full session: open it, take a dual photo (back, then front after the countdown), open the gallery and
   the viewer, open Settings, the Pro screen and "Does my phone support it?".
3. List sockets owned by that uid: `for f in tcp tcp6 udp udp6; do adb shell cat /proc/net/$f; done` and keep the rows whose
   `uid` column is the app's uid.
4. Check traffic counters: `adb shell dumpsys netstats detail` and look for the uid in `mAppUidStatsMap`.

Result on emulator 5580 (API 37 Google Play system image, 2026-12-14): no socket rows for uid 10235 in any of the four tables, and no row for
uid 10235 in `mAppUidStatsMap` (no byte sent or received). The uid appears only in `mUidCounterSetMap` as `set=1`, which is
Android marking the app as in the foreground, not traffic. The Pro product was not yet published when this ran, so the Pro
screen showed "Getting the price from Google Play"; on a phone, the price query and the purchase run inside the Play Store app's
own process, not Duovue's.

## 9. The APK matches the source

The build is deterministic: all versions are pinned in `gradle/libs.versions.toml` and the Gradle wrapper; no timestamps,
build-time strings or VCS data go into the APK (`vcsInfo {{ include = false }}`, `dependenciesInfo {{ includeInApk = false;
includeInBundle = false }}`); BuildConfig holds only constants; there are no `-Pandroid.injected.*` options.

- Two clean `assembleFdroidRelease` builds on the same Mac gave the same SHA-256
  (`e0ac7da9…f05712f`, 2026-12-14, before the fdroid flavour stopped being signed locally).
- A fresh clone in a different directory, built by `tools/verify-apk.sh`, matched the APK built in the working tree:
  `tools/verify-apk.sh <commit> app-fdroid-release-unsigned.apk fdroid <repo>` printed `MATCH`.

**Check a GitHub APK:**

```
tools/verify-apk.sh v3.0.0 Duovue-3.0.0-fdroid.apk fdroid
```

It clones the public repository at the tag, builds `assembleFdroidRelease`, and compares the two APKs with `apksigcopier
compare` when installed, otherwise by unpacking both and diffing everything except `META-INF/*.SF`, `*.RSA`, `*.EC`,
`*.DSA` and `MANIFEST.MF`. It prints `MATCH` or the differing files.

**Check the Google Play build on your phone.** Google Play re-signs apps with Play App Signing and delivers split APKs that
it generates from the uploaded bundle, so the signature always differs and Play adds a few entries of its own:
1. `adb shell pm path com.bumustudios.dualcam` lists `base.apk` and the splits; `adb pull` each of them.
2. Build the same tag: `./gradlew :app:bundlePlayRelease -PskipReleaseChecks` (or use `tools/verify-apk.sh v3.0.0 base.apk play`).
3. Turn the bundle into splits for your phone with bundletool: `bundletool build-apks --bundle app-play-release.aab --output
   duovue.apks --connected-device` and unzip `duovue.apks`.
4. Compare `base.apk` with `splits/base-master.apk` (and each config split) with `apksigcopier compare`, or unpack and `diff -r`
   while excluding `META-INF/` and `stamp-cert-sha256`.

Expected differences, all Google's: the signature files and signing block, the source stamp `stamp-cert-sha256`, and in
`AndroidManifest.xml` the meta-data Play adds (`com.android.vending.derived.apk.id`, `com.android.stamp.source`,
`com.android.stamp.type`). Code (`classes*.dex`), resources and assets are identical.

## 10. Dual camera: what is proven and what is not

- The app checks the phone on every start: Android 11 or newer, the system's list of camera pairs that can run together
  (`getConcurrentCameraIds`), CameraX's own list, and on Android 12+ a real session check
  (`isConcurrentSessionConfigurationSupported`) for 1280x720 on both cameras (and 1920x1080 for the full-HD streams).
- If the second camera does not deliver frames within 2 seconds, the app says so and switches to the two-shot dual photo. It
  never shows a black picture as "dual".
- Settings, "Does my phone support it?" shows the result offline, with the facts behind it.
- Confirmed on real hardware by us: none yet. Everything else is "reported by the phone, not confirmed by us". The emulator
  has no concurrent cameras; the live pipeline (compositor, encoders, muxers, two-file output, teleprompter not in the file) is
  tested on it with one camera shown in both slots (`Duovue20Test`, `CaptureFlowTest`). The owner's device checklist is
  `docs/DEVICE-TEST.md`.
