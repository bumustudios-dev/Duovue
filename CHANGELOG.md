# Changelog

Versions are tagged `vX.Y.Z` in this repository. Version codes in brackets.

## 2.0.2 [7], 2026-12-22

- Fixed: the app closed at launch on some phones with Android 15 or 16 set to more than one language, none of them English, Turkish, Spanish, Portuguese or Arabic. Cause: `android:defaultLocale` in `locales_config.xml`. A test keeps it out.
- Text fields: Compose smart selection is off, because it can close the app on a long press while the text changes. Normal selection, copy and paste work as before.

## 2.0.1 [6], 2026-12-22

Released on Google Play only. The source is part of 2.0.2.

- Fixed: the app could close when you tapped to focus while the cameras were starting.
- First launch: the screen that explains why Duovue needs the camera and the microphone now comes before the permission dialogs, not behind them.

## 2.0.0 [5], 2026-12-15

First public source release (GPL-3.0-or-later).

Privacy
- Removed: Google Mobile Ads and its mediation adapters, the User Messaging Platform, Firebase Analytics, Firebase Crashlytics, Play In-App Updates and the app's own usage events.
- No `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE` or `AD_ID` permission. The release build fails if one of them, or an ads, analytics or crash-reporting library, comes back.
- Proofs for each claim: [docs/VERIFY.md](docs/VERIFY.md).

New
- Two flavors: `play` (Google Play, with a one-time Duovue Pro purchase) and `fdroid` (no Google libraries, every Pro feature unlocked).
- Free: zoom, light, tap to focus and expose, focus and exposure lock, timer, volume key and Bluetooth remote shutter, grid, dim screen, sound level meter, 16:9 output, one-camera layout, layout switching while recording, quick trim, "Does my phone support it?" screen, "Send a phone report". Phones without live dual camera: video with one camera at a time, switching while recording, and two-take video.
- Pro: separate file for each camera, Studio (re-layout and frame-accurate trim), Reaction mode, teleprompter, dual timelapse, microphone choice, stereo, 48 kHz, gain and noise suppression, privacy covers for faces and number plates, HEVC, bitrate, 24/25/60 fps where supported, 1:1 and 4:5, frame styles, presets.

## 1.0.2 [4], 1.0.1 [3], 1.0.0 [1, 2], 2026-11

Google Play only, closed source, with ads and Firebase. Superseded by 2.0.0.
