# Project-specific R8 rules.
# AndroidX Compose, Kotlin and PDFBox provide their own consumer rules.
# PDFBox Android references this optional decoder, which is not bundled.
# Standard PDF parsing remains available; JPEG2000 filters need the external decoder.
-dontwarn com.gemalto.jp2.**
