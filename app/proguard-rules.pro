# Project-specific R8 rules.
# AndroidX Compose, Kotlin and PDFBox provide their own consumer rules.
# PDFBox Android references this optional decoder, which is not bundled.
# Standard PDF parsing remains available; JPEG2000 filters need the external decoder.
-dontwarn com.gemalto.jp2.**

# Sherpa-ONNX and Piper phonemizer expose native JNI entry points.
-keep class com.k2fsa.sherpa.onnx.** { *; }
-keep class com.github.csukuangfj.piper.phonemize.** { *; }

# ONNX Runtime JNI looks up these Java classes by name; R8 must not rename or strip them.
-keep class ai.onnxruntime.** { *; }
