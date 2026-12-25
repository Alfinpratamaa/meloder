# General attributes needed for reflection, serialization, Room, and Jackson
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod, RuntimeVisibleAnnotations, AnnotationDefault

# youtubedl-android & FFmpeg wrapper
-keep class com.yausername.** { *; }
-keepclassmembers class com.yausername.** { *; }
-dontwarn com.yausername.**

# Jackson (used by youtubedl-android to map VideoInfo / VideoFormat)
-keep class com.fasterxml.jackson.** { *; }
-keepclassmembers class com.fasterxml.jackson.** { *; }
-dontwarn com.fasterxml.jackson.**
-dontwarn java.beans.**

# kotlinx.serialization
-keepattributes RuntimeInvisibleAnnotations, RuntimeInvisibleParameterAnnotations
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.meloder.app.**$$serializer { *; }
-keepclassmembers class com.meloder.app.** {
    *** Companion;
}
-keepclasseswithmembers class com.meloder.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Meloder domain models & Room entities/DAOs
-keep class com.meloder.app.domain.** { *; }
-keep class com.meloder.app.data.local.db.** { *; }

# WorkManager workers
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# OkHttp & Coil
-dontwarn okhttp3.**
-dontwarn okio.**
-keep class okhttp3.internal.publicsuffix.** { *; }
-dontwarn coil3.**
