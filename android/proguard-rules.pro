# apksig reads its ASN.1 structures through reflection.
-keep class com.android.apksig.** { *; }
-dontwarn com.android.apksig.**

# The code is public anyway, and this keeps the error log readable.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable
