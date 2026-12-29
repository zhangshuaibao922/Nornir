# Keep kotlinx.serialization serializers & annotated models
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod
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
-keep @kotlinx.serialization.Serializable class com.nornir.app.** { *; }

# Keep AppWidget provider & Room generated classes
-keep class com.nornir.app.widget.** { *; }
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class com.nornir.app.** { *; }
