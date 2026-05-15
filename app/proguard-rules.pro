# ============================================================
# PhotoLens ProGuard rules
# isMinifyEnabled is currently false for release. These rules
# are here so that enabling minification in future never
# silently breaks production.
# ============================================================

# ── Keep line numbers for crash reporting ───────────────────
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# ── Kotlin ──────────────────────────────────────────────────
-keep class kotlin.Metadata { *; }
-keepclassmembers class **$WhenMappings { *; }
-keepclassmembers class kotlin.jvm.internal.DefaultConstructorMarker { *; }

# ── Hilt / Dagger ───────────────────────────────────────────
-keep class dagger.hilt.** { *; }
-keep @dagger.hilt.android.lifecycle.HiltViewModel class * { *; }
-keepclassmembers class * {
    @javax.inject.Inject <fields>;
    @javax.inject.Inject <init>(...);
}

# ── Room ────────────────────────────────────────────────────
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-keepclassmembers class * {
    @androidx.room.Query <methods>;
    @androidx.room.Insert <methods>;
    @androidx.room.Update <methods>;
    @androidx.room.Delete <methods>;
}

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
-keep class com.photolens.data.model.** { *; }
-keep class com.photolens.data.local.PhotoDescriptionEntity { *; }

# ── Coil ────────────────────────────────────────────────────
-keep class coil.** { *; }

# ── OkHttp ──────────────────────────────────────────────────
-dontwarn okhttp3.**
-keep class okhttp3.** { *; }
-keepclassmembers class okhttp3.** { *; }
-dontwarn okio.**

# ── OSS Licenses ────────────────────────────────────────────
-keep class com.google.android.gms.oss.licenses.** { *; }

# ── DataStore / Preferences ─────────────────────────────────
-keep class androidx.datastore.** { *; }

# ── Accompanist ─────────────────────────────────────────────
-keep class com.google.accompanist.** { *; }

# ── Suppress warnings from transitive deps ──────────────────
-dontwarn java.lang.invoke.**
-dontwarn javax.annotation.**
-dontwarn org.codehaus.**
-dontwarn sun.misc.Unsafe
