-keepattributes *Annotation*,InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.kkubunge.pinlog.**$$serializer { *; }
-keepclassmembers class com.kkubunge.pinlog.** {
    *** Companion;
}
-keepclasseswithmembers class com.kkubunge.pinlog.** {
    kotlinx.serialization.KSerializer serializer(...);
}
