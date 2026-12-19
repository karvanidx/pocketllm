# Keep the JNI bridge classes: native symbols are looked up by class name.
-keep class com.arm.aichat.** { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}
-keep class kotlin.Metadata { *; }
