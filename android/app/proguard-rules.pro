# Keep kotlinx.serialization serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.nornir.app.**$$serializer { *; }
-keepclassmembers class com.nornir.app.** {
    *** Companion;
}
-keepclasseswithmembers class com.nornir.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}
