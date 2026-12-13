# Release shrinking (R8) rules for Loopverb.

# youtubedl-android ships no rules of its own. It talks to the bundled Python/ffmpeg and parses yt-dlp's JSON
# with Jackson (reflection), so keep it and Jackson whole.
-keep class com.yausername.** { *; }
-keep class com.fasterxml.jackson.** { *; }
-dontwarn com.fasterxml.jackson.**
-dontwarn org.apache.commons.**
# The downloader unzips its Python with commons-compress, which creates its zip "extra field" classes by reflection
# (ExtraFieldUtils). R8 made them abstract → "class … is not a concrete class" crash on a fresh install's first import.
-keep class org.apache.commons.compress.** { *; }
-dontwarn java.beans.**
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Readable stack traces in the local crash log.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
