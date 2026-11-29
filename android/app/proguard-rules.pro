# v2Text shrink rules. We shrink (remove unused code) but do NOT obfuscate, so class and method names stay
# readable in crash reports and nothing that is looked up by name can break.
-dontobfuscate

# JNI: the C functions are named after these classes and methods (Java_com_v2text_app_engine_...).
-keep class com.v2text.app.engine.WhisperNative { native <methods>; }
-keep class com.v2text.app.engine.ParakeetNative { native <methods>; }

# Keep source file / line numbers for readable stack traces in the on-phone crash report.
-keepattributes SourceFile,LineNumberTable

# Anthropic SDK: its own consumer rules (META-INF/proguard/anthropic-java-core.pro) are applied automatically.
# OkHttp / Okio optional platform integrations not present on Android:
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn javax.annotation.**
# Compile-time-only annotation referenced by the SDK's optional OpenTelemetry tracing (not used at runtime).
-dontwarn com.google.auto.value.AutoValue
