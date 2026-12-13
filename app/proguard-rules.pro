# Keep line numbers for deobfuscated stack traces in Play Console
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Enums serialized/deserialized by name in SharedPreferences, backups, and diagnostics
-keepclassmembers enum com.gululu.aamediamate.data.LyricsCleanupField {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keepclassmembers enum com.gululu.aamediamate.data.LyricsCleanupAction {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keepclassmembers enum com.gululu.aamediamate.diagnostics.DiagnosticLevel {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keepclassmembers enum com.gululu.aamediamate.diagnostics.DiagnosticModule {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# opencc4j instantiates data/segment/convert classes reflectively via Class.newInstance()
-keep class !com.github.houbb.opencc4j.support.segment.impl.HuaBanSegment, com.github.houbb.opencc4j.** { *; }
-keep class com.github.houbb.heaven.support.instance.** { *; }

