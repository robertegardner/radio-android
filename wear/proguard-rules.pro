# kotlinx.serialization: keep generated serializers for @Serializable classes.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**

-keepclassmembers class **$$serializer { *; }
-keepclasseswithmembers class io.rg2.radio.** {
    *** Companion;
}
-keepclasseswithmembers @kotlinx.serialization.Serializable class io.rg2.radio.** {
    <fields>;
}

# OkHttp optional platform / TLS providers not bundled on Android.
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn javax.annotation.**
