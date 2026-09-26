# Reguli ProGuard/R8 specifice aplicației.

# Media3 / ExoPlayer
-dontwarn androidx.media3.**
-keep class androidx.media3.exoplayer.hls.** { *; }

# OkHttp / Okio
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Room
-keep class com.tvrongo.tv.db.** { *; }

# Păstrăm numele modelelor folosite la serializare (org.json reflecție minimă)
-keep class com.tvrongo.tv.data.** { *; }
