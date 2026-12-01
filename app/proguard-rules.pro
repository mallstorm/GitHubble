-keepattributes SourceFile,LineNumberTable

# Room 2.6.1 preserves generated database class names, but R8 full mode also needs
# the no-argument constructor invoked reflectively during WorkManager startup.
-keepclassmembers class * extends androidx.room.RoomDatabase {
    public <init>();
}

# Mirror Manager encrypts GitHub Actions secrets with libsodium through JNA (JNI + reflection);
# without these rules the minified release build fails to load them at runtime.
-keep class com.sun.jna.** { *; }
-keepclassmembers class * extends com.sun.jna.** { public *; }
-keep class com.goterl.lazysodium.** { *; }
-dontwarn java.awt.**
-dontwarn com.sun.jna.**
