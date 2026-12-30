# Keep Gson / Retrofit DTO models
-keep class com.expiryx.data.remote.dto.** { *; }
-keepattributes Signature
-keepattributes *Annotation*
-dontwarn okhttp3.**
-dontwarn retrofit2.**
-keepclassmembers class * {
    @com.google.gson.annotations.SerializedName <fields>;
}

# Keep bundled ML Kit Vision models & CameraX
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.libraries.barhopper.** { *; }
-keep class com.google.android.libraries.vision.** { *; }
-dontwarn com.google.mlkit.**
-keep class androidx.camera.** { *; }
-keep class com.expiryx.scanner.** { *; }
