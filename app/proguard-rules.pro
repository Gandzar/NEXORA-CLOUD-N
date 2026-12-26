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

# Google Play Services, Firebase & ML Kit
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-dontwarn com.google.android.gms.**
-dontwarn com.google.firebase.**
-dontwarn com.google.mlkit.**
-dontwarn com.google.errorprone.annotations.**

-keep class com.google.firebase.** { *; }
-keep class androidx.security.crypto.** { *; }
-dontwarn androidx.security.crypto.**

# Keep all data models, repositories, and stores from obfuscation
-keep class com.nexoracloud.app.data.** { *; }
-keepclassmembers class com.nexoracloud.app.data.** { *; }
-keep class com.nexoracloud.app.transfer.** { *; }
-keepclassmembers class com.nexoracloud.app.transfer.** { *; }
-keep class com.nexoracloud.app.NexoraApplication { *; }
-keep class com.nexoracloud.app.CrashActivity { *; }
-keep class com.nexoracloud.app.MainActivity { *; }
