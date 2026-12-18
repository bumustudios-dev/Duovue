# Keep line numbers for readable stack traces in Play vitals, but hide file names.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Play Billing's own usage logger (datatransport) is excluded in app/build.gradle.kts so the app has no network
# permission; the library catches the missing classes at run time.
-dontwarn com.google.android.datatransport.**
