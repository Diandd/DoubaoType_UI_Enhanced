@file:Suppress("UnstableApiUsage")
plugins {
    id("com.android.application")
    id("kotlin-android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    compileSdkVersion("android-37.2")
    namespace = "io.github.diandd.douimehook"

    defaultConfig {
        applicationId = "io.github.diandd.douimehook"
        minSdk = 31
        targetSdk = 37
        // The fourth version component tracks fixes to this port of the upstream release.
        versionCode = 71
        versionName = "1.31.0.2"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles("proguard-rules.pro")
        }
    }
    buildFeatures {
        buildConfig = true
        compose = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    packaging {
        resources {
            merges += "META-INF/xposed/*"
            excludes += arrayOf("kotlin/**", "google/**", "**.bin")
        }
    }
    androidResources {
        // Let Android memory-map SF Pro instead of decompressing it for each axis variant.
        noCompress += "sf_pro.ttf"
        // SoundPool reads the original short effects via AssetManager.openFd().
        noCompress += "wav"
    }
    applicationVariants.all {
        val outputFileName = "DoubaoType_UI_Enhanced-${versionName}_${buildType.name}.apk"
        outputs.all {
            val output = this as? com.android.build.gradle.internal.api.BaseVariantOutputImpl
            output?.outputFileName = outputFileName
        }
    }
    dependenciesInfo {
        includeInApk = false
    }
}

dependencies {
    compileOnly("io.github.libxposed:api:102.0.0")
    implementation("io.github.libxposed:service:102.0.0")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.compose.foundation:foundation-android:1.13.1")
    implementation("androidx.compose.ui:ui-android:1.13.1")
    implementation("androidx.compose.ui:ui-graphics-android:1.13.1")
    implementation("androidx.compose.ui:ui-text-android:1.13.1")
    val miuixVersion = "0.9.5-rc08"
    implementation("top.yukonga.miuix.kmp:miuix-ui-android:$miuixVersion")
    implementation("top.yukonga.miuix.kmp:miuix-preference-android:$miuixVersion")
    implementation("top.yukonga.miuix.kmp:miuix-glass-android:$miuixVersion")
    implementation("top.yukonga.miuix.kmp:miuix-icons-symbol-android:$miuixVersion")
    implementation("io.github.kyant0:capsule:2.1.4")
    implementation("org.luckypray:dexkit:2.3.1")
}
