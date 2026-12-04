plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "com.remby.tv"
    compileSdk = 36
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "com.remby.tv"
        minSdk = 23
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0"

        // 首次启动时预填的服务器地址。
        //
        // 公开版必须留空：由用户扫码或手输，代码里不写死任何一家服务商的地址
        // —— 写死等于把客户端和一台服务器绑死，也没法做通用分发。
        // 自家部署想省掉这一步，把它改成 "https://your.host" 即可，只此一处。
        buildConfigField("String", "DEFAULT_SERVER", "\"\"")
    }

    buildFeatures {
        buildConfig = true
    }

    // 一个免费产品，按 ABI 拆成 32/64 位两个 APK；功能与 applicationId 完全一致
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

    // 二维码生成（手机扫码填账号 / 片名）。纯 Java，不依赖 Android，
    // 所以直接放 libs/ 里当本地 jar，不走远程仓库 —— 构建可以离线跑
    implementation(files("libs/core-3.4.1.jar"))
}
