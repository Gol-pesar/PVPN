# Keep JNI entry points and native VPN callbacks intact under R8
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

-keep class com.example.vpn.RustCoreBridge {
    *;
}

-keep class com.example.vpn.WorkerVpnService {
    *;
}

-keep class com.example.MainActivity {
    *;
}

-keep class com.example.model.** {
    *;
}

# Keep CameraX and ZXing QR scanner reflection classes
-keep class androidx.camera.** {
    *;
}
-keep class com.google.zxing.** {
    *;
}

# Preserve Kotlin metadata, coroutines, and DataStore safety
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable
-keep class kotlin.Metadata { *; }
-dontwarn kotlinx.coroutines.**
-dontwarn androidx.camera.**
-dontwarn com.google.zxing.**
