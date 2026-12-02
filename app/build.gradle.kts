import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.hilt.android)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.nizhal.gallery"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "com.nizhal.gallery"
        minSdk = 26
        targetSdk = 37
        versionCode = project.findProperty("versionCode")?.toString()?.toIntOrNull()
            ?: System.getenv("VERSION_CODE")?.toIntOrNull()
            ?: 1010199
        versionName = project.findProperty("versionName")?.toString()
            ?: System.getenv("VERSION_NAME")
            ?: "1.1.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        vectorDrawables {
            useSupportLibrary = true
        }
    }

    val localKeystoreProps = Properties().apply {
        val propsFile = rootProject.file("keystore.properties")
        if (propsFile.exists()) {
            propsFile.inputStream().use { load(it) }
        }
    }
    val releaseKeystorePath = System.getenv("RELEASE_KEYSTORE_PATH")
        ?: project.findProperty("RELEASE_KEYSTORE_PATH")?.toString()
        ?: System.getenv("RELEASE_STORE_FILE")
        ?: project.findProperty("RELEASE_STORE_FILE")?.toString()
        ?: localKeystoreProps.getProperty("RELEASE_KEYSTORE_PATH")
        ?: localKeystoreProps.getProperty("storeFile")
    val releaseKeystorePassword = System.getenv("RELEASE_KEYSTORE_PASSWORD")
        ?: project.findProperty("RELEASE_KEYSTORE_PASSWORD")?.toString()
        ?: localKeystoreProps.getProperty("RELEASE_KEYSTORE_PASSWORD")
        ?: localKeystoreProps.getProperty("storePassword")
    val releaseKeyAlias = System.getenv("RELEASE_KEY_ALIAS")
        ?: project.findProperty("RELEASE_KEY_ALIAS")?.toString()
        ?: localKeystoreProps.getProperty("RELEASE_KEY_ALIAS")
        ?: localKeystoreProps.getProperty("keyAlias")
    val releaseKeyPassword = System.getenv("RELEASE_KEY_PASSWORD")
        ?: project.findProperty("RELEASE_KEY_PASSWORD")?.toString()
        ?: localKeystoreProps.getProperty("RELEASE_KEY_PASSWORD")
        ?: localKeystoreProps.getProperty("keyPassword")

    val hasReleaseSigning = !releaseKeystorePath.isNullOrBlank() &&
        rootProject.file(releaseKeystorePath).exists() &&
        !releaseKeystorePassword.isNullOrBlank() &&
        !releaseKeyAlias.isNullOrBlank() &&
        !releaseKeyPassword.isNullOrBlank()

    signingConfigs {
        create("release") {
            if (hasReleaseSigning) {
                storeFile = rootProject.file(releaseKeystorePath!!)
                storePassword = releaseKeystorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    val enableAbiSplits = project.hasProperty("releaseAbiSplits") ||
        System.getenv("RELEASE_ABI_SPLITS")?.equals("true", ignoreCase = true) == true
    if (enableAbiSplits) {
        splits {
            abi {
                isEnable = true
                reset()
                include("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
                isUniversalApk = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = true
        lintConfig = rootProject.file("config/lint/lint.xml")
        error += setOf(
            "HardcodedDebugMode",
            "SetJavaScriptEnabled",
            "AllowBackup",
            "ExportedContentProvider",
            "ExportedService",
            "ExportedActivity",
            "ExportedReceiver",
            "TrustAllX509TrustManager",
            "BadHostnameVerifier",
            "StringFormatInvalid",
            "StringFormatCount"
        )
    }
}

dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:ui"))
    implementation(project(":core:database"))
    implementation(project(":core:datastore"))
    implementation(project(":core:media"))
    implementation(project(":core:security"))

    implementation(project(":feature:home"))
    implementation(project(":feature:albums"))
    implementation(project(":feature:viewer"))
    implementation(project(":feature:editor"))
    implementation(project(":feature:manager"))
    implementation(project(":feature:privacy"))
    implementation(project(":feature:metadata"))
    implementation(project(":feature:settings"))
    implementation(project(":feature:about"))
    implementation(project(":feature:deviceinfo"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.lifecycle.runtime.ktx)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.activity.compose)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material3.window.size)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.compose.animation)
    implementation(libs.compose.foundation)

    implementation(libs.navigation.compose)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)
    implementation(libs.splashscreen)
    implementation(libs.coil.compose)
    implementation(libs.coil.video)
    implementation(libs.datastore.preferences)
    implementation(libs.work.runtime.ktx)
    implementation(libs.biometric)
    implementation(libs.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)

    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.espresso.core)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)
}
