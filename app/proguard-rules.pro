# Project-specific ProGuard / R8 rules for Mintlayer AIO.
# Full R8 optimization is enabled via proguard-android-optimize.txt (no -dontoptimize).
# Preserve scrubbed source file and line numbers for Android Vitals crash symbolication.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Keep Room Database generated implementation, entities, DAOs, and TypeConverters
-keep class * extends androidx.room.RoomDatabase { *; }
-keep class com.example.data.local.AppDatabase_Impl { *; }
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao class * { *; }
-keepclassmembers class * {
    @androidx.room.TypeConverter <methods>;
}

# Keep Mintlayer Rust SDK UniFFI / JNA bindings & native crypto library structures
-keep class org.mintlayer.wallet.bindings.** { *; }
-keep class fr.acinq.bitcoin.** { *; }
-keep class fr.acinq.secp256k1.** { *; }
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keep class * extends com.sun.jna.Structure { *; }
-dontwarn com.sun.jna.**

# Keep WorkManager CoroutineWorkers & Android manifest-instantiated components
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class * extends android.appwidget.AppWidgetProvider {
    public <init>();
}
-keep class * extends android.widget.RemoteViewsService {
    public <init>();
}
-keep class * extends android.content.BroadcastReceiver {
    public <init>();
}

# Keep BiometricPrompt & QR (ZXing) classes used in signing & receive flows
-keep class androidx.biometric.** { *; }
-keep class com.google.zxing.** { *; }

# OkHttp & Kotlin Coroutines safe rules for R8 full/optimize mode
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Strip any debug / verbose Android log calls from app & transitive dependencies in release builds
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}
