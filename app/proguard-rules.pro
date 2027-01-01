# Keep data models
-keep class com.gpstv.player.data.model.** { *; }

# Glide
-keep public class * implements com.bumptech.glide.module.GlideModule
-keep public class * extends com.bumptech.glide.module.AppGlideModule

# OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
