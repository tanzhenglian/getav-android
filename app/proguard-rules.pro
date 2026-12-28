# Keep JavaScript interface methods
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Keep Kotlinx Serialization models
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class io.github.tanzhenglian.getav.android.model.**$$serializer { *; }
-keepclassmembers class io.github.tanzhenglian.getav.android.model.** {
    *** Companion;
}
-keepclasseswithmembers class io.github.tanzhenglian.getav.android.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}
