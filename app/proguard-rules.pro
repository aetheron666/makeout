# Kotlin serialization metadata for @Serializable DTOs
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class com.makeout.app.** {
    *** Companion;
}
-keepclasseswithmembers class com.makeout.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Ktor / OkHttp
-dontwarn org.slf4j.**
-dontwarn io.ktor.**
-keep class io.ktor.** { *; }

# Play Services Ads
-keep class com.google.android.gms.ads.** { *; }

# Nexconn / Rong push engine
# The push plugin bundles optional OEM channels (Huawei HMS/AGC, Xiaomi, Meizu,
# OPPO, vivo, Honor) and loads them reflectively. MakeOut distributes through
# Google Play and uses FCM only, so those SDKs are intentionally absent; their
# classes must be ignored rather than shipped.
-dontwarn com.huawei.**
-dontwarn com.hihonor.**
-dontwarn com.xiaomi.**
-dontwarn com.meizu.**
-dontwarn com.heytap.**
-dontwarn com.vivo.**
-dontwarn com.oppo.**
# The engine itself is reached from the manifest and by reflection.
-keep class io.rong.push.** { *; }
-keep class io.rong.imlib.** { *; }
