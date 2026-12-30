# NexHR ProGuard / R8 Rules (Production Hardening - Phase 07)
# Ready for enabling isMinifyEnabled = true in release CI/CD pipeline.

# Keep line numbers for crash reporting without leaking original paths
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Retrofit & OkHttp
-keepattributes Signature,InnerClasses,EnclosingMethod
-keepattributes RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}
-dontwarn okhttp3.**
-dontwarn retrofit2.**

# Moshi DTOs & Kotlin reflection
-keep class com.example.core.network.** { *; }
-keep class com.example.feature.**.data.** { *; }
-keep class com.squareup.moshi.** { *; }
-keepclasseswithmembers class * {
    @com.squareup.moshi.* <fields>;
}

# Room Database
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**

# Reliability & Indonesian Localization domain contracts
-keep class com.example.core.reliability.** { *; }
-keep class com.example.core.localization.** { *; }
-dontwarn kotlinx.coroutines.**

# Strip verbose/debug logs in release builds
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}
