# Release builds use R8 (minify + shrinkResources). Libraries are shrunk, but Vault X's own code is NOT
# renamed or stripped: reflection (ViewModels, WorkManager workers, services) and readable crash logs keep working.
# (gradle.properties also turns R8 "full mode" off: it is stricter about reflection and the libraries below rely on it.)
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable
-keep class kotlin.Metadata { *; }
-keep class com.dparadox.vaultx.** { *; }
-keep class * extends androidx.lifecycle.ViewModel { <init>(...); }
-keep class * extends androidx.work.ListenableWorker { <init>(...); }
-dontobfuscate

# Ktor / Commons Compress:
-dontwarn org.slf4j.**
-dontwarn java.lang.management.**
-keep class io.ktor.** { *; }
-keep class org.apache.commons.compress.** { *; }


# Optional deps of commons-compress / others not on Android (added for R8)
# Please add these rules to your existing keep rules in order to suppress warnings.
# This is generated automatically by the Android Gradle plugin.
-dontwarn com.github.luben.zstd.BufferPool
-dontwarn com.github.luben.zstd.ZstdInputStream
-dontwarn com.github.luben.zstd.ZstdOutputStream
-dontwarn org.brotli.dec.BrotliInputStream
-dontwarn org.objectweb.asm.AnnotationVisitor
-dontwarn org.objectweb.asm.Attribute
-dontwarn org.objectweb.asm.ClassReader
-dontwarn org.objectweb.asm.ClassVisitor
-dontwarn org.objectweb.asm.FieldVisitor
-dontwarn org.objectweb.asm.Label
-dontwarn org.objectweb.asm.MethodVisitor
-dontwarn org.objectweb.asm.Type
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-keep class com.jcraft.jsch.** { *; }
-dontwarn com.jcraft.jsch.**
-keep class androidx.room.** { *; }

# ---- additions for 0.1.3 ----
# Room: generated *_Impl classes, entities and DAOs are loaded by name
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-dontwarn androidx.room.paging.**

# DataStore (protobuf-lite reads fields by name)
-keepclassmembers class * extends androidx.datastore.preferences.protobuf.GeneratedMessageLite { <fields>; }

# WorkManager workers are created through reflection from their class name stored in the work database
-keep class * extends androidx.work.CoroutineWorker { <init>(...); }
-keep class * extends androidx.work.Worker { <init>(...); }

# Media3 / ExoPlayer, Coil, OkHttp, Okio and coroutines ship their own consumer rules; keep their warnings quiet
-dontwarn okhttp3.internal.platform.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
-dontwarn javax.annotation.**
-dontwarn kotlinx.coroutines.debug.**
-dontwarn io.netty.**
-dontwarn reactor.blockhound.**

# Android framework JSON used for the upload-database export / import
-keep class android.util.JsonReader { *; }
-keep class android.util.JsonWriter { *; }

# Enums are used with valueOf()/values() by Room and settings
-keepclassmembers enum * { public static **[] values(); public static ** valueOf(java.lang.String); }

# Shizuku is called through reflection (newProcess is private since API 13)
-keep class rikka.shizuku.** { *; }
-dontwarn rikka.shizuku.**

# PDF tools (PdfBox-Android) and the Media3 Transformer
-dontwarn com.gemalto.jp2.**
-dontwarn org.bouncycastle.**
-dontwarn javax.xml.stream.**
-keep class com.tom_roush.pdfbox.** { *; }
-dontwarn androidx.media3.**

# App clone + APK sign libraries
-keep class com.reandroid.** { *; }
-keep class com.android.apksig.** { *; }
-keep class org.bouncycastle.** { *; }
-dontwarn com.reandroid.**
-dontwarn com.android.apksig.**

# smali / baksmali (ANTLR-generated parser, dexlib2)
-keep class com.android.tools.smali.** { *; }
-keep class org.antlr.** { *; }
-dontwarn com.android.tools.smali.**
-dontwarn org.antlr.**
