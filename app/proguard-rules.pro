# Keep SQLCipher native bindings
-keep class net.zetetic.** { *; }
-keep class net.zetetic.database.sqlcipher.** { *; }

# Keep libsignal JNI bindings
-keep class org.signal.libsignal.** { *; }
-keep class org.signal.libsignal.internal.** { *; }

# Strip Android Log calls in shrunk release builds
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
