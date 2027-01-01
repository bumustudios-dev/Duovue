# Duovue: dual camera, front and back

Duovue is an Android camera app that uses the front and the back camera at the same time and saves one photo or one video that shows both. It has no internet permission, no ads, no analytics and no account.

- Package: `com.bumustudios.dualcam`
- Google Play: https://play.google.com/store/apps/details?id=com.bumustudios.dualcam
- F-Droid: not there yet. F-Droid asks for a public source that has been maintained for at least 6 months; this one starts in December 2026. Until then the same `fdroid` build is in Releases
- Signed APKs built from this repository: [Releases](https://github.com/bumustudios-dev/Duovue/releases)
- Website and privacy policy: https://bumustudios.github.io/duovue/ and https://bumustudios.github.io/duovue/privacy/
- License: GPL-3.0-or-later (see [LICENSE](LICENSE) and [NOTICE](NOTICE))

## What it does

- On every phone with a front and a back camera: one tap takes the scene, a short count follows, then the front camera takes you. Duovue joins the two shots. Two-take video works the same way: film the scene (up to 60 seconds), then yourself while it plays.
- On phones that can run two cameras at once (Android 11 or later and hardware support from the phone maker): live front and back photo and video in one file, with sound and no watermark.
- The look can be changed on the result screen, after the shot: window, circle, stacked, side by side, swap. "Join 2 photos" does the same with two pictures you already have.
- A gallery by day with a calendar, a short film of the month made on the phone, a home screen widget, and a daily reminder that is off until you turn it on.
- Live layouts: picture in picture (round or rounded square, drag to move, pinch to resize, tap to swap), top and bottom, side by side, one camera full frame. Layouts can be switched while recording. 9:16 or 16:9 output.
- Camera basics: zoom, light, tap to focus and expose, focus and exposure lock, 3 and 10 second timer, volume keys and Bluetooth selfie remotes as the shutter, grid, dim screen for long takes, sound level meter.
- The app never records a black frame as "dual". Settings > "This phone" shows what the phone reports, offline, and can try both cameras together for a moment even where the phone does not list the pair.
- Photos are saved to `Pictures/Duovue` and videos to `Movies/Duovue` in the phone's gallery.
- Languages: English, Turkish, Spanish, Portuguese, Arabic, Burmese, Thai, Vietnamese, Filipino, Indonesian.
- Screenshots (`fastlane/metadata/android/en-US/images/phoneScreenshots/`) are the app's own screens on the Android emulator. The photographs in them are AI-generated sample pictures; they show no real person.

## Privacy facts

Everything stays on the phone. The app has no permission that allows network access, so it cannot upload, track or show ads. You can check this yourself (see "Verify it yourself" below).

| Permission | Why | When |
|---|---|---|
| `android.permission.CAMERA` | Preview, photos and videos | Asked at first use |
| `android.permission.RECORD_AUDIO` | Sound in videos. Optional: if you deny it, videos are saved without sound | Asked before the first video |
| `android.permission.MODIFY_AUDIO_SETTINGS` | Route a Bluetooth headset microphone for recording | Install-time, no prompt; cannot reach the network |
| `android.permission.WRITE_EXTERNAL_STORAGE` | Save into Pictures and Movies on Android 9 and older only (`maxSdkVersion="28"`) | Android 9 and older |
| `android.permission.POST_NOTIFICATIONS` | The daily reminder, a local notice made by the phone itself | Asked only when you turn the reminder on (Android 13 and later) |
| `android.permission.RECEIVE_BOOT_COMPLETED` | Sets the reminder again after a restart. The receiver is disabled until the reminder is on | Install-time, no prompt; cannot reach the network |
| `com.android.vending.BILLING` | Play build only: ask the Google Play app on the phone whether Duovue Pro was bought | Install-time, Play build only |
| `com.bumustudios.dualcam.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | Added by AndroidX Core. A signature permission the app grants to itself so its internal broadcast receivers cannot be called by other apps | Install-time, not a network permission |

Not requested: `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `com.google.android.gms.permission.AD_ID`, location, contacts, phone. The manifest removes `INTERNET`, `ACCESS_NETWORK_STATE` and `AD_ID` explicitly (`tools:node="remove"`), and the release build fails if any of them, or any ads, analytics or crash-reporting library, comes back (`verifyNoNetwork*` tasks in `app/build.gradle.kts`).

- No data is collected or shared. Google Play's Data safety section for Duovue says "No data collected" and "No data shared with third parties".
- No third-party SDKs for ads, analytics or crash reporting.
- On Android 10 and later the app has no permission to read your gallery: it sees only the pictures it made itself. "Join 2 photos", Reaction mode and Studio use Android's photo picker, which hands over just the files you choose.
- Settings (layout, language, reminder, Pro status) are kept in the app's private storage and are removed when the app is uninstalled. Backup is off (`allowBackup="false"`).
- "Send feedback" opens your own email app; you decide what to send.

## Verify it yourself

Each claim below can be checked without trusting us. The detailed proofs, with the exact commands and their output for this release, are in [docs/VERIFY.md](docs/VERIFY.md).

| # | Claim | How to check |
|---|---|---|
| 1 | No analytics | No analytics library in the dependency tree: `./gradlew :app:dependencies --configuration fdroidReleaseRuntimeClasspath` (and `playReleaseRuntimeClasspath`). The release build fails if one is added (`verifyNoNetwork*` in [app/build.gradle.kts](app/build.gradle.kts)) |
| 2 | No Firebase Analytics | Same dependency tree: no `com.google.firebase` group; no `google-services` plugin in the build files |
| 3 | No Crashlytics or Sentry | Same dependency tree: no `firebase-crashlytics`, no `io.sentry`. Crash counts come only from Android's own opt-in reports in Play Console |
| 4 | No ad SDK | Same dependency tree: no `play-services-ads`, UMP, Unity Ads or Vungle/Liftoff; no `AD_ID` permission |
| 5 | No telemetry | No network permission (6), so nothing can be sent. Play Billing's own usage logger (`com.google.android.datatransport`) is excluded in the Play build; the F-Droid build has no Google library at all |
| 6 | No internet permission | [app/src/main/AndroidManifest.xml](app/src/main/AndroidManifest.xml) removes `INTERNET`, `ACCESS_NETWORK_STATE` and `AD_ID`. On any APK: `aapt2 dump permissions Duovue.apk`. On the phone: Settings > Apps > Duovue > Permissions shows no network access |
| 7 | Photos and videos never leave the device | Without a network permission the app cannot upload. Files are written with `MediaStore` to `Pictures/Duovue` and `Movies/Duovue` ([camera/MediaSaver.kt](app/src/main/kotlin/com/bumustudios/dualcam/camera/MediaSaver.kt)); sharing happens only when you tap Share and pick another app |
| 8 | No third-party server connections | No network permission and no network code. VERIFY.md section 8 lists zero sockets and zero bytes for the app's uid during a full session, with the commands to repeat it on your phone. An Exodus Privacy report of the Play build has been requested, but Exodus has not analysed the app yet, so there is no report to link. The same tracker and permission scan can be run on any APK with [exodus-standalone](https://github.com/Exodus-Privacy/exodus-standalone) |
| 9 | The distributed APK matches the source | `tools/verify-apk.sh v3.0.0 Duovue-3.0.0-fdroid.apk fdroid` builds the tag in a fresh clone and compares everything except the signature (see "Reproduce a release" below). The Google Play build is re-signed and split by Google, so it can be compared only after removing Google's additions; the steps are in VERIFY.md section 9 |
| 10 | Dual camera really works | Live dual capture depends on the phone. Duovue reads what the phone reports (Android 11+, `CameraManager.getConcurrentCameraIds`, and on Android 12+ `isConcurrentSessionConfigurationSupported`) and shows the result; phones that cannot run two cameras get the honest sequential mode. Settings > "This phone" shows the facts behind the answer and offers a short trial of both cameras. Phone models confirmed by us on real hardware are listed in [docs/VERIFY.md](docs/VERIFY.md) section 10. As of 3.0.0 that list is empty: the capture pipeline is tested on the emulator with one camera feeding both windows, and real concurrent capture is reported by the phone, not yet confirmed by us |

### Reproduce a release

```
git clone https://github.com/bumustudios-dev/Duovue.git && cd Duovue
tools/verify-apk.sh v3.0.0 /path/to/Duovue-3.0.0-fdroid.apk fdroid
```

The script clones the tag into a temporary folder, runs `./gradlew :app:assembleFdroidRelease`, and compares the two APKs with `apksigcopier compare` (or by unpacking both and diffing everything except the signature files). It prints `MATCH` or the differing entries. Each GitHub release states the JDK, Gradle and build-tools versions it was built with, and lists the SHA-256 of the unsigned APK as well as the signed one.

## Duovue Pro

The Play build sells **Duovue Pro**, a one-time purchase through Google Play (no subscription). Without Pro, the first 3 saves that use a Pro feature are free, and every Pro feature can be tried in the preview. The purchase goes through the Google Play app on the phone; Duovue only asks it whether Pro was bought and keeps that answer on the phone.

The F-Droid build and the APKs in this repository's Releases (`fdroid` flavor) have **every Pro feature unlocked**, with no purchase code and no Google library in them. If you want to support the work, the Play purchase is the way to do it, but nothing is locked in the `fdroid` build.

Pro features in 3.0 (some need a phone that runs both cameras at once; the app shows which ones work on yours):
- each camera saved as its own file next to the combined video;
- Studio: change the layout and trim to the frame after recording;
- Reaction mode: play one of your videos and record yourself next to it;
- teleprompter (on the screen only, never in the video) and dual timelapse;
- microphone choice (wired, USB, Bluetooth), stereo, 48 kHz, gain and noise suppression;
- privacy covers: pixelate, blur or cover faces and number plates in photos and videos;
- HEVC, higher bitrate, 24, 25 and 60 fps where the phone delivers it, 1:1 and 4:5 frames, frame styles, presets.

## Build

Requirements: JDK 17 or newer, Android SDK with platform 36 (set `sdk.dir` in `local.properties` or `ANDROID_HOME`). Gradle comes with the wrapper.

```
git clone https://github.com/bumustudios-dev/Duovue.git
cd Duovue

# F-Droid flavor: no Google libraries, Pro unlocked. Output is unsigned:
./gradlew assembleFdroidRelease
#   app/build/outputs/apk/fdroid/release/app-fdroid-release-unsigned.apk

# Play flavor: Play Billing and Play In-App Review.
./gradlew assemblePlayRelease
#   Purchases cannot be verified without the Play licensing key (billing.properties, not in this repository),
#   so a self-built Play flavor will not unlock Pro. Use the fdroid flavor for your own builds.

# Unit tests
./gradlew testFdroidDebugUnitTest
```

Sign an unsigned APK with your own key to install it:

```
zipalign -p 4 app-fdroid-release-unsigned.apk aligned.apk
apksigner sign --ks my.jks --out Duovue.apk aligned.apk
```

A build you sign with your own key installs next to nothing else: Android does not let an APK signed with one key update an app signed with another. Uninstall the other version first (your gallery files stay).

Files that the maintainers keep outside the repository and that a build never needs: `keystore.properties` (Play upload key) and `billing.properties` (Play licensing public key). Their absence is expected.

## Signing keys

| Source | Signed by | Certificate SHA-256 |
|---|---|---|
| Google Play | Google Play app signing | shown on the Play listing's "About this app" page as installed |
| GitHub Releases | BumuStudios "duovue-foss" key | `39:9A:B5:5C:EF:D3:0A:16:EB:96:CB:FD:C8:B8:DB:FD:5C:FF:4C:BE:37:6F:05:90:D9:23:9B:5E:83:C9:D2:11` |

Check a downloaded APK with `apksigner verify --print-certs Duovue.apk` and compare the SHA-256 digest, and check the file against `SHA256SUMS` in the release.

## Repository layout

- `app/src/main/kotlin/.../camera/`: concurrent camera probe, GL compositor (both camera textures drawn into one frame), MediaCodec/MediaMuxer recorder, photo composer, layout math.
- `app/src/main/kotlin/.../days/`: gallery by day, film of the month, reminder and widget.
- `app/src/main/kotlin/.../studio/` and `.../reaction/`: re-layout and trim after recording, and Reaction mode (MediaExtractor + MediaCodec, no media player library).
- `app/src/main/kotlin/.../billing/`: Pro state machine (shared); `app/src/play/` Play Billing gateway; `app/src/fdroid/` always-unlocked gateway.
- `app/src/main/kotlin/.../ui/`: Jetpack Compose screens.
- `fastlane/metadata/android/`: store text and screenshots used by F-Droid.
- `tools/genstrings.py` (+ `tools/strings_studio.py`, `tools/strings_v3.py`, `tools/lang/`): generate the translated `strings.xml` files.
- `tools/verify-apk.sh`: compare a release APK with a build of the same tag.
- `docs/VERIFY.md`: the proofs for each privacy claim, per release.

## Contributing, security, changes

- [CONTRIBUTING.md](CONTRIBUTING.md)
- [SECURITY.md](SECURITY.md): report vulnerabilities privately.
- [CHANGELOG.md](CHANGELOG.md)

## Name and icon

The code is GPL-3.0-or-later. The name "Duovue", the Duovue icon and the store graphics are not covered by the license (see [NOTICE](NOTICE)). Forks are welcome under the GPL; please publish them under a different name and icon.

Contact: bumustudios@gmail.com
