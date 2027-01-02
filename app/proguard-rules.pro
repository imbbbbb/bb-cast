# JNI native methods (AOSP PinyinIME engine)
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}
-keep class com.bbcast.tv.Pinyin { *; }

# Pushes.loadNote resolves persisted noteKey string names via Resources.getIdentifier
-keepclassmembers class com.bbcast.tv.R$string {
    public static int *;
}

# Ktor CIO & WebSockets (uses ServiceLoader / reflection / coroutines)
-keep class io.ktor.** { *; }
-keep class kotlinx.coroutines.** { *; }
-keepclassmembers class * implements io.ktor.server.engine.ApplicationEngineFactory { *; }

# Suppress optional JVM-only / SLF4J references inside Ktor, Okio, and dadb
-dontwarn org.slf4j.**
-dontwarn java.lang.management.**
-dontwarn javax.naming.**
-dontwarn javax.xml.**
-dontwarn org.w3c.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
-dontwarn kotlin.reflect.**
-dontwarn io.ktor.**
-dontwarn kotlinx.coroutines.**
-dontwarn okio.**
-dontwarn dadb.**
