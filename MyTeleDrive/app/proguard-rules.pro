# TDLib JNI rules (bundled via consumer-rules.pro, reinforced here)
-keep class org.drinkless.tdlib.** { *; }
-dontwarn org.drinkless.tdlib.**

# Room entities
-keep class com.teledrive.my.data.TeleFile { *; }

# Keep BuildConfig
-keep class com.teledrive.my.BuildConfig { *; }
