# Keep Room & Serialization classes
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-keepclassmembers class com.moread.app.core.model.** { *; }

# junrar
-dontwarn com.github.junrar.**
-keep class com.github.junrar.** { *; }

# pdfbox-android
-dontwarn com.tom_roush.pdfbox.**
-dontwarn org.bouncycastle.**
-dontwarn java.awt.**
