import com.android.build.api.variant.FilterConfiguration

// GoodPing VPN and SideVPN: the same app under two names. All that a brand has of its own is its flavor
// below and its folder in src. The app of v2rayNG stands next to them in :app, and shares its native libraries.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

/** The version that the API compares with android_version_update. Another one makes another release. */
val appVersion = providers.gradleProperty("APP_VERSION").getOrElse("1.0")

/** 1.0 is 10000, 1.2.3 is 10203. Android installs an update only over a smaller number. */
val appVersionCode = appVersion.split('.').map(String::toInt).let { it + List(3 - it.size) { 0 } }
    .fold(0) { code, part -> code * 100 + part }

val keystore = providers.environmentVariable("GOODPING_KEYSTORE").orNull

android {
    namespace = "com.goodping.vpn"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        minSdk = 24
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersion

        // The page behind the second one holds nothing but another address of the API.
        buildConfigField("String", "API", "\"https://napi.sibdoni.com\"")
        buildConfigField("String", "API_BACKUP", "\"https://raw.githubusercontent.com/digikeln/digikeln/refs/heads/main/digikeln2\"")
        // How often it is looked at whether the VPN is still there, in minutes.
        buildConfigField("int", "KEEP_EVERY", "5")

        splits {
            abi {
                isEnable = true
                reset()
                // Phones and tablets have no others.
                include(*providers.gradleProperty("ABI_FILTERS").getOrElse("arm64-v8a;armeabi-v7a").split(';').toTypedArray())
                // And one package for both of them, for whoever doesn't know which one a phone needs.
                isUniversalApk = !providers.gradleProperty("ABI_FILTERS").isPresent
            }
        }
    }

    flavorDimensions += "brand"
    productFlavors {
        create("goodping") {
            dimension = "brand"
            applicationId = "com.goodping.vpn"
            // On Telegram.
            buildConfigField("String", "SUPPORT", "\"goodpiing\"")
        }
        create("sidevpn") {
            dimension = "brand"
            applicationId = "com.sidevpn"
            buildConfigField("String", "SUPPORT", "\"SideVPNsupp1\"")
        }
        // By this name the API knows which updates to answer with.
        configureEach { buildConfigField("String", "BRAND", "\"$name\"") }
    }

    signingConfigs {
        if (keystore != null) {
            create("goodping") {
                storeFile = file(keystore)
                storePassword = System.getenv("GOODPING_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("GOODPING_KEY_ALIAS")
                keyPassword = System.getenv("GOODPING_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("goodping")
        }
        // The same as the release, with an API that runs on the computer of the test, and shorter to wait for.
        create("trial") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            buildConfigField("String", "API", "\"http://127.0.0.1:18080\"")
            buildConfigField("String", "API_BACKUP", "\"http://127.0.0.1:18081/other\"")
            buildConfigField("int", "KEEP_EVERY", "1")
        }
    }

    sourceSets {
        getByName("main") {
            jniLibs.directories.add("../app/libs")
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    androidResources {
        // Only the texts of the app itself, which are in Persian. Those of the libraries come along.
        localeFilters += listOf("fa")
        // Only the settings of v2rayNG ask for it.
        ignoreAssetsPatterns += "geoip-only-cn-private.dat"
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
            // For the root mode of v2rayNG.
            excludes += "**/libhevsockstun.so"
        }
        resources {
            excludes += listOf("META-INF/*.version", "META-INF/**/LICENSE*", "DebugProbesKt.bin", "kotlin/**")
        }
    }

    testOptions {
        unitTests.all {
            it.useJUnitPlatform()
            it.testLogging {
                events("failed")
                exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
            }
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

androidComponents {
    onVariants { variant ->
        variant.outputs.forEach { output ->
            // The names that the settings of the API give as an example.
            val name = when (output.filters.firstOrNull { it.filterType == FilterConfiguration.FilterType.ABI }?.identifier) {
                "arm64-v8a" -> "arm64v8"
                "armeabi-v7a" -> "armv7"
                null -> "universal"
                else -> "test"
            }
            output.outputFileName.set("${variant.flavorName}-$name.apk")
        }
    }
    // The package for all would hold what the libraries have for computers as well.
    onVariants(selector().withBuildType("release")) { variant ->
        variant.packaging.jniLibs.excludes.addAll("**/x86/**", "**/x86_64/**")
    }
}

dependencies {
    // Xray with Whisper and Echo, see compile-xray-whisper.sh.
    implementation(files("../app/libs/libv2ray.aar"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.runtime.ktx)
    implementation(libs.lifecycle.viewmodel.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.gson)
    implementation(libs.okhttp)
    coreLibraryDesugaring(libs.desugar.jdk.libs)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}
