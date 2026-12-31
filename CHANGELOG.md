# Changelog

Versions are tagged `vX.Y.Z` in this repository. Version codes in brackets.

## 3.0.0 [8], 2026-12-31

New
- One camera screen for every phone. Where both cameras cannot run at once, one tap takes the scene and then you, with the live window in place while you wait.
- Result screen: change the look (window, circle, stacked, side by side, swap) after the shot, then save or share.
- Two-take video: film the scene (up to 60 seconds), then yourself while it plays.
- Join 2 photos, with Android's photo picker.
- Gallery by day with a calendar; the film of the month, made on the phone; a home screen widget; a daily reminder, off until it is turned on.
- "This phone" shows what the phone reports and can try both cameras together for a moment.
- Burmese, Thai, Vietnamese, Filipino and Indonesian. A new icon.

Changed
- New permissions, both only for the reminder: `POST_NOTIFICATIONS` (asked when the reminder is turned on) and `RECEIVE_BOOT_COMPLETED` (its receiver is disabled until then). Still no network permission.

Fixed
- The camera could stop taking pictures after a visit to Reaction mode.
- The camera comes back by itself after another app has used it.
- A pipeline that delivers no frames is noticed and restarted; a second shot that fails can be tried again without losing the first.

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
