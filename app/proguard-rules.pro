# Nizhal ProGuard Rules
-keepattributes *Annotation*
-keepattributes SourceFile,LineNumberTable

# Hilt
-keep class dagger.hilt.** { *; }
-keep class javax.inject.** { *; }

# Room
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *

# Coil
-keep class coil.** { *; }

# Media3
-keep class androidx.media3.** { *; }

# Keep data classes
-keep class com.nizhal.gallery.core.media.model.** { *; }
-keep class com.nizhal.gallery.core.database.entity.** { *; }

# Strip debug-only AppLogger calls in release builds
-assumenosideeffects class com.nizhal.gallery.core.common.AppLogger {
    public void d(...);
    public void w(...);
}
