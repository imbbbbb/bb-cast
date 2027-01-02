import java.util.Properties

plugins {
    id("com.android.application")
}

// 签名密钥放在仓库外，侧载升级必须一直用同一把（见 README“签名密钥”）。
// 用 Gradle 属性 bbcast.keystore 指向 keystore.properties（写在 ~/.gradle/gradle.properties）；
// 没有设置时 Release 包不签名，别人拿到代码用 assembleDebug 构建
val keystore = providers.gradleProperty("bbcast.keystore").orNull?.let { path ->
    Properties().apply { file(path).inputStream().use { load(it) } }
}

android {
    namespace = "com.bbcast.tv"
    compileSdk = 36
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "com.bbcast.tv"
        minSdk = 28
        targetSdk = 35
        versionCode = 44
        versionName = "1.4.0"
        val extraAbis = providers.gradleProperty("bbcast.abiFilters").orNull
        ndk {
            abiFilters += (extraAbis?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }
                ?: listOf("armeabi-v7a", "arm64-v8a"))
        }
        // 在线升级按顺序尝试的版本文件地址（逗号分隔：优先项目官网同源直链，失败回退 GitHub Releases）；本地测试用 -Pbbcast.updateUrl=… 覆盖
        val updateUrl = providers.gradleProperty("bbcast.updateUrl").orNull
            ?: "https://imbbbbb.github.io/bb-cast/dl/latest.json,https://github.com/imbbbbb/bb-cast/releases/latest/download/latest.json"
        buildConfigField("String", "UPDATE_URL", "\"$updateUrl\"")
    }

    buildFeatures { buildConfig = true }

    if (keystore != null) {
        signingConfigs {
            create("release") {
                storeFile = file(keystore.getProperty("storeFile"))
                storePassword = keystore.getProperty("password")
                keyAlias = "bbcast"
                keyPassword = keystore.getProperty("password")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (keystore != null) signingConfig = signingConfigs.getByName("release")
        }
    }

    lint {
        warningsAsErrors = true
        abortOnError = true
        // 外部依赖/SDK 版本升级提醒与非 ARM TV 目标规则不作为门禁阻断
        disable += setOf(
            "AndroidGradlePluginVersion",
            "GradleDependency",
            "NewerVersionAvailable",
            "OldTargetApi",
            "ChromeOsAbiSupport",
            "IconMissingDensityFolder",
            "MonochromeLauncherIcon",
        )
    }

    externalNativeBuild {
        cmake { path = file("src/main/cpp/CMakeLists.txt") }
    }

    // 词库用文件描述符直接映射，不能被压缩
    androidResources { noCompress += "dat" }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("io.ktor:ktor-server-cio:3.6.1")
    implementation("io.ktor:ktor-server-websockets:3.6.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("dev.mobile:dadb:2.0.0")
    implementation("com.google.zxing:core:3.5.4")
    testImplementation("junit:junit:4.13.2")
    // 安卓自带的 org.json 在 JVM 单元测试里是空壳，测试用真实实现
    testImplementation("org.json:json:20260814")
}
