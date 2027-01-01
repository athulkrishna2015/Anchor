import java.io.File

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.roborazzi)
}

val isBuildingBundle = gradle.startParameter.taskNames.any { it.contains("bundle", ignoreCase = true) }
val isBuildingRelease = gradle.startParameter.taskNames.any { it.contains("release", ignoreCase = true) }

android {
    namespace = "com.athulkrishna.anchor"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.athulkrishna.anchor"
        minSdk = 26
        targetSdk = 35
        // versionCode scheme: major*10000 + minor*100 + patch (1.1.1 -> 10101).
        // CI overrides via env, F-Droid via -PanchorVersionCode/Name; the
        // literals are the current release so a plain source build is sane.
        versionCode = System.getenv("ANDROID_VERSION_CODE")?.toIntOrNull()
            ?: providers.gradleProperty("anchorVersionCode").orNull?.toIntOrNull()
            ?: 10104
        versionName = System.getenv("ANDROID_VERSION_NAME")
            ?: providers.gradleProperty("anchorVersionName").orNull
            ?: "1.1.4"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Locale filtering (AGP 8.7 spelling; localeFilters is newer AGP)
        resourceConfigurations += setOf("en")
    }

    splits {
        abi {
            isEnable = !isBuildingBundle && isBuildingRelease
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = true
        }
    }

    bundle {
        abi { enableSplit = true }
        density { enableSplit = true }
        language { enableSplit = true }
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/*.kotlin_module",
                "/META-INF/*.version",
                "/META-INF/DEPENDENCIES",
                "DebugProbesKt.bin",
                "kotlin-tooling-metadata.json"
            )
        }
    }

    signingConfigs {
        create("release") {
            val keystorePath = System.getenv("KEYSTORE_FILE")
            if (!keystorePath.isNullOrBlank() && File(keystorePath).exists()) {
                storeFile = File(keystorePath)
                val storePass = System.getenv("KEYSTORE_PASSWORD") ?: ""
                storePassword = storePass
                keyAlias = System.getenv("KEY_ALIAS") ?: ""
                keyPassword = System.getenv("KEY_PASSWORD")?.takeIf { it.isNotBlank() } ?: storePass
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            isCrunchPngs = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            val keystorePath = System.getenv("KEYSTORE_FILE")
            if (!keystorePath.isNullOrBlank() && File(keystorePath).exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    // No AGP dependency-metadata signing block: F-Droid's reproducible-build
    // check (check-apk) rejects upstream APKs carrying it, and only Google
    // Play consumes it. Keeps the signed APK byte-reproducible from source.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    lint {
        disable += "NullSafeMutableLiveData"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
}

// Reference images are committed under src/test/screenshots and reused in the
// docs (android/README.md). Record in CI with recordRoborazziDebug; a plain
// testDebugUnitTest captures and compares nothing.
roborazzi {
    outputDir.set(file("src/test/screenshots"))
}

// Robolectric's Android runtime jar, resolved through Gradle (cached, with
// retries) instead of Robolectric downloading it at test time.
val robolectricRuntime: Configuration by configurations.creating
val robolectricDeps = layout.buildDirectory.dir("robolectric-deps")
val prepareRobolectricRuntime by tasks.registering(Sync::class) {
    from(robolectricRuntime)
    into(robolectricDeps)
}
tasks.withType<Test>().configureEach {
    dependsOn(prepareRobolectricRuntime)
    systemProperty("robolectric.dependency.dir", robolectricDeps.get().asFile.absolutePath)
    maxHeapSize = "2g"
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    debugImplementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi.junit.rule)

    robolectricRuntime(libs.robolectric.android.all)
}
