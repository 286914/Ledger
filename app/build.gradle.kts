plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.example.ledger"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.example.ledger"
        minSdk = 24                // API 24+ 用 java.time，靠 desugaring 兜底
        targetSdk = 35
        versionCode = 8
        versionName = "1.3.1"
        // 只保留主流真机 ABI（体积优化）
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
        // 只打包中文/英文资源，剔除其余语言（体积优化）
        @Suppress("DEPRECATION")
        resourceConfigurations += listOf("zh", "en")
    }
    // 离线环境缺 lint-gradle 依赖，跳过 release 的 lintVital 检查（不影响构建产物）
    lint {
        checkReleaseBuilds = false
    }
    // 固定发布签名：密钥随项目保存，不再依赖可能被重置的 ~/.android/debug.keystore
    signingConfigs {
        create("release") {
            storeFile = file("../signing/ledger-release.jks")
            storePassword = "ledger2026"
            keyAlias = "ledger"
            keyPassword = "ledger2026"
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
    }
    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.14" } // 对应 Kotlin 1.9.24
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    // 指纹 / 面部识别解锁（AndroidX BiometricPrompt，兼容 API 23+）
    implementation("androidx.biometric:biometric:1.4.0-alpha05")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.navigation:navigation-compose:2.8.5")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
    // 毛玻璃背景模糊：底部导航条透出并模糊后面的账单内容
    implementation("dev.chrisbanes.haze:haze-jetpack-compose:0.7.0")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.2")
}
