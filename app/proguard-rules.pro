# 通用：保留反射/序列化所需的元信息。
-keepattributes Signature, *Annotation*, InnerClasses, EnclosingMethod

# OkHttp / Okio 自带 consumer 规则，补平台相关的 dontwarn。
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# AndroidX Security Crypto 依赖 Tink（含 protobuf 与 KeyManager），裁剪会导致加密存储运行时崩溃。
-keep class com.google.crypto.tink.** { *; }
-dontwarn com.google.crypto.tink.**
-keep class androidx.security.crypto.** { *; }
-dontwarn androidx.security.crypto.**

# CameraX 自带 consumer 规则；保留以防分析回调被裁剪。
-keep class androidx.camera.** { *; }
-dontwarn androidx.camera.**

# 本应用的数据行与会话核心（直接引用，保留以稳妥）。
-keep class com.sxm.livetranslate.data.** { *; }
-keep class com.sxm.livetranslate.service.** { *; }