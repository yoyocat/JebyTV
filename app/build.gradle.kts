plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.serialization")
}

fun gitOutput(vararg args: String): String = try {
    val process = ProcessBuilder(listOf("git") + args)
        .directory(rootDir)
        .redirectErrorStream(true)
        .start()
    val text = process.inputStream.bufferedReader().use { it.readText() }.trim()
    process.waitFor()
    text
} catch (e: Exception) {
    ""
}

val commitCount = gitOutput("rev-list", "--count", "HEAD").toIntOrNull() ?: 1
val workTreeDirty = gitOutput("status", "--porcelain").isNotEmpty()
val gitHash = gitOutput("rev-parse", "--short", "HEAD").ifEmpty { "unknown" } +
    if (workTreeDirty) "-dirty" else ""
val commitTime = gitOutput("log", "-1", "--format=%cd", "--date=format:%Y-%m-%d %H:%M")
    .ifEmpty { "unknown" }

android {
    namespace = "com.remby.tv"
    compileSdk = 36
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "com.remby.tv"
        minSdk = 23
        targetSdk = 34
        versionCode = commitCount
        versionName = "0.2.0"

        buildConfigField("String", "DEFAULT_SERVER", "\"\"")
        buildConfigField("String", "GIT_HASH", "\"$gitHash\"")
        buildConfigField("String", "BUILD_TIME", "\"$commitTime\"")
    }

    buildFeatures {
        buildConfig = true
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("armeabi-v7a", "arm64-v8a")
            isUniversalApk = false
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }

    packaging {
        resources.excludes += setOf("META-INF/*.kotlin_module", "META-INF/DEPENDENCIES")
    }
}

dependencies {
    implementation("androidx.recyclerview:recyclerview:1.3.2")

    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-ui:1.11.1")
    implementation("androidx.media3:media3-datasource-okhttp:1.11.1")
    implementation("io.github.anilbeesetti:nextlib-media3ext:1.11.1-0.19.0")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("io.coil-kt:coil:2.7.0")

    testImplementation(kotlin("test"))

    implementation(files("libs/core-3.4.1.jar"))
}
