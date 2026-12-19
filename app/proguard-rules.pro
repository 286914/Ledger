# Room 生成的实体/DAO 实现需保留
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }
-dontwarn androidx.room.paging.**

# Compose / Kotlin 基础保留
-keep class kotlin.Metadata { *; }
-dontwarn androidx.compose.**

# 保留注解，Compose 运行时需要
-keepattributes *Annotation*
