# Universal Android Agent - Production Proguard Rules

# Kotlin Coroutines
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}

# Kotlin Serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.SerializationKt
-keepclassmembers class * {
    *** Companion;
}
-keepclasseswithmembers class * {
    kotlinx.serialization.KSerializer serializer(...);
}

# Room Database
-keep class * extends androidx.room.RoomDatabase
-dontwarn androidx.room.paging.**
-keep class com.odkan.android.agent.memory.** { *; }

# Shizuku API
-keep class rikka.shizuku.** { *; }
-keep interface rikka.shizuku.** { *; }

# Jetpack Compose
-keep class androidx.compose.material3.** { *; }
-keep class androidx.compose.ui.** { *; }
