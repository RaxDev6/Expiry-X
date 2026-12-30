# Keep Gson / Retrofit DTO models
-keep class com.expiryx.data.remote.dto.** { *; }
-keepattributes Signature
-keepattributes *Annotation*
-dontwarn okhttp3.**
-dontwarn retrofit2.**
-keepclassmembers class * {
    @com.google.gson.annotations.SerializedName <fields>;
}
