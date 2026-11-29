# Nizhal R8 / ProGuard Rules
# Rely on consumer rules shipped by Hilt, Coil, Media3, WorkManager, and AndroidX.
-keepattributes *Annotation*,Signature
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Room databases and entities inspected at runtime via annotations
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *

# Strip debug-only AppLogger calls in release builds
-assumenosideeffects class com.nizhal.gallery.core.common.AppLogger {
    public static void d(...);
    public static void i(...);
    public static void w(...);
    public static void e(...);
    public void d(...);
    public void i(...);
    public void w(...);
    public void e(...);
}
