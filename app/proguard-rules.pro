# MediaPipe and ONNX Runtime call into Java from native code.
-keep class com.google.mediapipe.** { *; }
-keep class com.google.protobuf.** { *; }
-keep class ai.onnxruntime.** { *; }
-dontwarn com.google.mediapipe.**
-dontwarn com.google.protobuf.**
-dontwarn javax.annotation.**
-dontwarn com.google.auto.value.**
# MediaPipe logs through Flogger, which finds its caller by class name on the stack: renaming breaks it
# ("no caller found on the stack") and the first FaceLandmarker crashes in release builds.
-keep class com.google.common.flogger.** { *; }
-dontwarn com.google.common.flogger.**
