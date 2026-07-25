# PeaksTracker ProGuard / R8 rules

# Keep model classes used by Gson (full keep for reflection)
-keep class com.peaks.tracker.data.model.** { *; }
-keep class com.peaks.tracker.data.api.** { *; }

# Gson
-keepattributes Signature
-keepattributes *Annotation*
-dontwarn sun.misc.**
-keep class com.google.gson.** { *; }
-keep class * implements com.google.gson.TypeAdapter
-keep class * implements com.google.gson.TypeAdapterFactory
-keep class * implements com.google.gson.JsonSerializer
-keep class * implements com.google.gson.JsonDeserializer

# Retrofit
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}
-dontwarn org.codehaus.mojo.animal_sniffer.IgnoreJRERequirement
-dontwarn javax.annotation.**
-dontwarn kotlin.Unit
-dontwarn retrofit2.KotlinExtensions
-dontwarn retrofit2.KotlinExtensions$*

# OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
-keepnames class okhttp3.internal.publicsuffix.PublicSuffixDatabase

# osmdroid
-keep class org.osmdroid.** { *; }
-dontwarn org.osmdroid.**

# Kotlin
-dontwarn kotlin.**
-keepclassmembers class **$WhenMappings { <fields>; }

# Adivery SDK + optional mediation partners (not all on classpath)
-keep class com.adivery.sdk.** { *; }
-dontwarn com.adivery.data.**
-dontwarn com.google.android.gms.ads.**
-dontwarn com.google.android.gms.internal.ads.**
-dontwarn com.mbridge.msdk.**
-dontwarn com.unity3d.ads.**
-dontwarn com.chartboost.sdk.**
-dontwarn com.ironsource.mediationsdk.**
-dontwarn com.startapp.sdk.**
-dontwarn com.huawei.hms.ads.identifier.**
-dontwarn linc.com.amplituda.**
