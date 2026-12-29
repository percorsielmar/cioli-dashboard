-keepattributes *Annotation*, InnerClasses, Signature, Exceptions
-renamesourcefileattribute SourceFile
-keepattributes SourceFile,LineNumberTable

# Tink (security-crypto) references compile-only annotations.
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**

# Serializers of this app's DTOs are looked up through their companions.
-keepclassmembers class it.percorsisolari.cioli1917.data.remote.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
