# Contributing

Thank you for looking. Duovue is maintained by a small studio, so issues and pull requests are handled on a best-effort basis.

## Issues

- Opening an issue offers two forms: a bug report and a phone report (does live capture with both cameras work on your phone?).
- Bugs: the app version (Settings > About), the phone model, the Android version, and whether Duovue offered live dual video on your phone. A screen recording helps.
- "Live dual video does not work on my phone": first check that the phone runs Android 11 or later. Concurrent camera support is decided by the phone maker; Duovue shows what the phone reports. Reports from phones that should support it but do not are very welcome.
- Feature requests are welcome. Duovue will not add anything that needs the internet permission, ads, analytics or tracking.

## Pull requests

- One topic per pull request. Describe what you changed and how you tested it (emulator, phone model).
- Kotlin, official code style (`kotlin.code.style=official`). Keep comments that explain why, not what.
- Run `./gradlew testFdroidDebugUnitTest` and `./gradlew assembleFdroidRelease` before opening the request. The release build fails if a change brings in a network permission or an ads, analytics or crash-reporting library; that check stays.
- Strings: edit `tools/genstrings.py` (all five languages in one place) and regenerate, instead of editing `values*/strings.xml` by hand. If you cannot translate a string, put the English text in every language and say so in the pull request.
- New dependencies need a reason, a free license and no network use.
- By submitting a pull request you agree that your contribution is licensed under GPL-3.0-or-later, like the rest of the code.

## Translations

New languages are welcome as pull requests to `tools/genstrings.py` plus the store text in `fastlane/metadata/android/<locale>/`.
