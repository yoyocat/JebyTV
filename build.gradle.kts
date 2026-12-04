plugins {
    id("com.android.application") version "8.11.1" apply false
    // ★ 必须 >= 2.2：nextlib-media3ext 与传递进来的 kotlin-stdlib 2.2.x 元数据是 2.2.0，
    //   用 2.0.x 编译器会报 "Module was compiled with an incompatible version of Kotlin"
    id("org.jetbrains.kotlin.android") version "2.2.10" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.2.10" apply false
}
