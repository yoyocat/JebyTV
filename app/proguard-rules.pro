# 保留 kotlinx.serialization 生成的 serializer
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.remby.tv.**$$serializer { *; }
-keepclassmembers class com.remby.tv.** {
    *** Companion;
}
-keepclasseswithmembers class com.remby.tv.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Media3 / nextlib
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**
-keep class io.github.anilbeesetti.nextlib.** { *; }
