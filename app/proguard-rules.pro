# Obscura Proguard Rules
-keepattributes *Annotation*
-dontwarn javax.crypto.**
-dontwarn java.security.**

# Keep models used in binary packing and serialization
-keep class com.obscura.gallery.data.model.** { *; }
-keep class com.obscura.gallery.crypto.** { *; }
-keep class com.obscura.gallery.core.crypto.** { *; }
-keep class com.obscura.gallery.core.keystore.** { *; }
