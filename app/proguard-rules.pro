# ============================================================
# PhotoLens ProGuard rules
# Release builds use R8 (isMinifyEnabled = true). Most AndroidX,
# Hilt, Room and Coil artifacts ship their own consumer rules, so
# only what reflection/JNI needs is kept here.
# ============================================================

# ── Keep line numbers for crash reporting ───────────────────
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# ── Kotlin ──────────────────────────────────────────────────
-keep class kotlin.Metadata { *; }
-keepclassmembers class **$WhenMappings { *; }
-keepclassmembers class kotlin.jvm.internal.DefaultConstructorMarker { *; }

# ── LiteRT-LM (Google AI Edge) ──────────────────────────────
# Keep all public API classes and JNI entry points so the
# native .so can find its Java/Kotlin counterparts at runtime.
-keep class com.google.ai.edge.litertlm.** { *; }
-keepclassmembers class com.google.ai.edge.litertlm.** {
    public *;
    native <methods>;
}
# Keep ToolSet implementations and their @Tool/@ToolParam annotations
-keep @com.google.ai.edge.litertlm.Tool class * { *; }
-keepclassmembers class * implements com.google.ai.edge.litertlm.ToolSet {
    @com.google.ai.edge.litertlm.Tool <methods>;
}

# ── PhotoLens data models ────────────────────────────────────
# Enums are stored by name in DataStore (safeEnum / valueOf).
-keepclassmembers enum com.photolens.data.model.** { *; }


# ── OkHttp ──────────────────────────────────────────────────
-dontwarn okhttp3.**
-dontwarn okio.**

# ── OSS Licenses ────────────────────────────────────────────
-keep class com.google.android.gms.oss.licenses.** { *; }

# ── Suppress warnings from transitive deps ──────────────────
-dontwarn java.lang.invoke.**
-dontwarn javax.annotation.**
-dontwarn org.codehaus.**
-dontwarn sun.misc.Unsafe
