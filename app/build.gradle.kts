plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

// The range reserved for Audio, so that no two of the owner's apps ever share a version code.
val versionCodes = 1_300_000_001..1_399_999_999
val audioVersionCode =
    providers
        .environmentVariable("AUDIO_VERSION_CODE")
        .map { value ->
            val code = requireNotNull(value.trim().toIntOrNull()) { "AUDIO_VERSION_CODE must be an integer: $value" }
            require(code in versionCodes) {
                "AUDIO_VERSION_CODE must be between ${versionCodes.first} and ${versionCodes.last}: $code"
            }
            code
        }.orElse(versionCodes.first)
val audioVersionName = providers.environmentVariable("AUDIO_VERSION_NAME").orElse("0.1.0")

// Only a stableRelease build that has ANDROID_KEYSTORE_PATH is signed with the release key; without it,
// it stays unsigned, and dev keeps the debug key (docs/rules/builds.md). The owner's other apps read
// the same variables, so a shell that exports them must leave every other build here alone.
val requestsStableRelease =
    gradle.startParameter.taskNames.any { it.contains("stableRelease", ignoreCase = true) }
val releaseKeystorePath =
    providers
        .environmentVariable("ANDROID_KEYSTORE_PATH")
        .orNull
        ?.takeIf { it.isNotBlank() && requestsStableRelease }
        ?.also { path ->
            val missing =
                listOf("ANDROID_KEYSTORE_PASSWORD", "ANDROID_KEY_ALIAS", "ANDROID_KEY_PASSWORD")
                    .filter { providers.environmentVariable(it).orNull.isNullOrEmpty() }
            require(missing.isEmpty()) { "ANDROID_KEYSTORE_PATH is set, so release signing also needs $missing." }
            require(file(path).isFile) { "ANDROID_KEYSTORE_PATH does not name a file." }
            // A signed build must not carry the default version by accident.
            val unset =
                listOf("AUDIO_VERSION_CODE", "AUDIO_VERSION_NAME")
                    .filter { providers.environmentVariable(it).orNull.isNullOrBlank() }
            require(unset.isEmpty()) { "A signed release also needs $unset." }
        }

android {
    namespace = "org.iloni.audio"
    compileSdk {
        version =
            release(libs.versions.compileSdk.get().toInt()) {
                minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
            }
    }

    signingConfigs {
        if (releaseKeystorePath != null) {
            create("release") {
                storeFile = file(releaseKeystorePath)
                storePassword = providers.environmentVariable("ANDROID_KEYSTORE_PASSWORD").get()
                keyAlias = providers.environmentVariable("ANDROID_KEY_ALIAS").get()
                keyPassword = providers.environmentVariable("ANDROID_KEY_PASSWORD").get()
            }
        }
    }

    defaultConfig {
        applicationId = "org.iloni.audio"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = audioVersionCode.get()
        versionName = audioVersionName.get()
    }

    flavorDimensions += "channel"
    productFlavors {
        create("dev") {
            dimension = "channel"
            isDefault = true
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
            resValue("string", "app_name", "Audio Dev")
            // Never published. With the debug key on devRelease too, `./scripts/dev.sh android --static`
            // installs over devDebug and keeps its data.
            signingConfig = signingConfigs.getByName("debug")
        }
        create("stable") {
            dimension = "channel"
            resValue("string", "app_name", "Audio")
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // No signing config here: it would override the flavors'.
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.toVersion(libs.versions.jvmTarget.get())
        targetCompatibility = JavaVersion.toVersion(libs.versions.jvmTarget.get())
    }

    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            // Without the optimizing compiler, which takes more than 1 GB for Robolectric's code and saves
            // no time, the JVM reserves only 48 MB for compiled code, which fills up.
            it.jvmArgs("-XX:TieredStopAtLevel=1", "-XX:ReservedCodeCacheSize=256m")
        }
    }

    lint {
        abortOnError = true
        warningsAsErrors = false
    }
}

room {
    // Exported schemas are committed, so that every migration can be tested against them.
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.window)
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material3.adaptive.navigation.suite)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.room.runtime)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.car.app)
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)

    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.compose.ui.test.junit4)
}
