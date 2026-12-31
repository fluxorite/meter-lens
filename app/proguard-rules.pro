-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# ML Kit text recognition (includes vision.text and vision.common)
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_** { *; }
-keep class com.google.android.gms.vision.** { *; }
-keep class * implements com.google.firebase.components.ComponentRegistrar { *; }
-dontwarn com.google.mlkit.**

# Keep Google Play Services / ML Kit annotated members
-keep class com.google.android.gms.common.annotation.KeepName
-keepnames class * {
    @com.google.android.gms.common.annotation.KeepName *;
}
-keepclassmembers class * {
    @com.google.android.gms.common.annotation.KeepName *;
}

# Keep ExifInterface safe for release minify
-keep class androidx.exifinterface.media.ExifInterface { *; }
