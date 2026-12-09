# Shrey ProGuard / R8 Rules

# Keep youtubedl-android, FFmpeg, Python/QuickJS bridge, and Jackson models
-keep class com.yausername.youtubedl_android.** { *; }
-keep class com.yausername.ffmpeg.** { *; }
-keep class com.yausername.youtubedl_common.** { *; }
-keep class com.fasterxml.jackson.** { *; }
-dontwarn com.fasterxml.jackson.**

# Keep kotlinx.serialization Navigation routes and signed update manifest models
-keepattributes *Annotation*, InnerClasses, Signature
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.shrey.downloader.navigation.**$$serializer { *; }
-keepclassmembers class com.shrey.downloader.navigation.** {
    *** Companion;
}
-keepclasseswithmembers class com.shrey.downloader.navigation.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.shrey.downloader.core.update.**$$serializer { *; }
-keepclassmembers class com.shrey.downloader.core.update.** {
    *** Companion;
}
-keepclasseswithmembers class com.shrey.downloader.core.update.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep Room database, generated implementation, DAOs, and entities
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-keep class com.shrey.downloader.core.database.** { *; }

# Keep Media3 playback service & WorkManager workers instantiated via reflection
-keep class com.shrey.downloader.core.player.ShreyAudioPlaybackService { *; }
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# Optional OkHttp / Kotlin / Android platform references
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
