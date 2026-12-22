# R8 / ProGuard rules untuk Nexora Cloud (mengecilkan APK rilis dengan aman)

# TDLib JNI bindings (dipanggil langsung dari libtdjni.so)
-keep class org.drinkless.tdlib.** { *; }
-keepclassmembers class org.drinkless.tdlib.** { *; }
-dontwarn org.drinkless.tdlib.**

# JSch (SFTP reflection for modern crypto/key algorithms)
-keep class com.jcraft.jsch.** { *; }
-dontwarn com.jcraft.jsch.**
-dontwarn org.bouncycastle.**
-dontwarn org.ietf.jgss.**

# Apache Commons Net (FTP/FTPS)
-dontwarn org.apache.commons.net.**

# OkHttp / Okio
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**

# Google Play Services & ML Kit
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-dontwarn com.google.android.gms.**
-dontwarn com.google.mlkit.**
-dontwarn com.google.errorprone.annotations.**

# Keep Backup/Vault/Data model classes that may be inspected reflectively
-keep class com.nexoracloud.app.data.tdlib.** { *; }
-keep class com.nexoracloud.app.data.cloud.** { *; }
