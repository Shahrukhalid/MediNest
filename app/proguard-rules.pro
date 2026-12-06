# Room, Hilt and Compose ship their own consumer rules.
# Strip verbose/debug logging in release so no clinical data reaches logcat.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# SQLCipher uses JNI callbacks into these classes.
-keep class net.zetetic.database.** { *; }
