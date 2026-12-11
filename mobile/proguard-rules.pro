-keep class com.aisling.somawatch.MobileDataLayerService { *; }
-keep class com.aisling.somawatch.MobileMainActivity { *; }
-dontwarn com.google.android.gms.**

# Keep Jetpack Health Connect client, records, permissions, and IPC mapping classes intact under R8
-keep class androidx.health.connect.client.** { *; }
-keep class androidx.health.connect.client.records.** { *; }
-keep class androidx.health.connect.client.records.metadata.** { *; }
-keep class androidx.health.connect.client.permission.** { *; }
-keep class androidx.health.platform.client.** { *; }
-keepattributes Signature, RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations
