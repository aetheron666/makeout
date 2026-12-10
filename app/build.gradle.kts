import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// Firebase config is optional: without google-services.json push delivery is
// disabled at runtime and the build still succeeds.
if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
}

val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

// Release signing is opt-in: provide keystore.properties (git-ignored) in CI or
// on a release machine. Without it the release build stays debug-signed so it
// can still be installed and inspected.
val keystoreProps = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

fun cfg(key: String, fallback: String = ""): String =
    (localProps.getProperty(key) ?: providers.gradleProperty(key).orNull ?: fallback)
        .trim()
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")

android {
    namespace = "com.makeout.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.makeout.app"
        minSdk = 26
        targetSdk = 35
        // CI supplies these from the release tag; local builds keep the
        // committed defaults so nothing changes silently.
        versionCode = cfg("makeout.versionCode", "10").toIntOrNull() ?: 10
        versionName = cfg("makeout.versionName", "0.7.0")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables.useSupportLibrary = true

        buildConfigField("String", "SUPABASE_URL", "\"${cfg("makeout.supabaseUrl")}\"")
        buildConfigField("String", "SUPABASE_ANON_KEY", "\"${cfg("makeout.supabaseAnonKey")}\"")
        buildConfigField("String", "MEDIA_BUCKET", "\"makeout-media\"")
        buildConfigField("String", "GOOGLE_WEB_CLIENT_ID", "\"${cfg("makeout.googleWebClientId")}\"")
        buildConfigField("boolean", "ADS_ENABLED", cfg("makeout.adsEnabled", "true"))
        buildConfigField("String", "NATIVE_AD_UNIT_ID", "\"${cfg("makeout.nativeAdUnitId", "ca-app-pub-3940256099942544/2247696110")}\"")
        buildConfigField("String", "REWARDED_AD_UNIT_ID", "\"${cfg("makeout.rewardedAdUnitId", "ca-app-pub-3940256099942544/5224354917")}\"")
        // True while the rewarded unit is Google's official test unit. The UI
        // labels test ads, and a Play release must not ship with it on.
        buildConfigField("boolean", "ADMOB_TEST_MODE", cfg("makeout.admobTestMode", "true"))
        // Nexconn App Key is a public client identifier, not the App Secret.
        // Empty means the SDK is never initialized and Supabase chat is used.
        buildConfigField("String", "NEXCONN_APP_KEY", "\"${cfg("makeout.nexconnAppKey")}\"")
        // Data centre of the Nexconn application: SA (Saudi Arabia) for MakeOut.
        // The SDK defaults to SG, so this must match the console or connect fails.
        buildConfigField("String", "NEXCONN_AREA_CODE", "\"${cfg("makeout.nexconnAreaCode", "SA")}\"")
        // Public HTTPS pages for the legal documents. Blank means the in-app
        // copies are used, which are always available and never a dead link.
        buildConfigField("String", "LEGAL_PRIVACY_URL", "\"${cfg("makeout.privacyPolicyUrl")}\"")
        buildConfigField("String", "LEGAL_TERMS_URL", "\"${cfg("makeout.termsUrl")}\"")
        // Optional support inbox for data requests. Blank falls back to the
        // in-app Privacy Policy contact section.
        buildConfigField("String", "SUPPORT_EMAIL", "\"${cfg("makeout.supportEmail")}\"")
        // GitHub release-based updater. Disabled until the owner configures the
        // repository; no owner/repository is invented here.
        buildConfigField("boolean", "UPDATE_ENABLED", cfg("makeout.updateEnabled", "false"))
        buildConfigField("String", "UPDATE_REPO_OWNER", "\"${cfg("makeout.updateRepoOwner")}\"")
        buildConfigField("String", "UPDATE_REPO_NAME", "\"${cfg("makeout.updateRepoName")}\"")

        manifestPlaceholders["admobAppId"] =
            cfg("makeout.admobAppId", "ca-app-pub-3940256099942544~3347511713")
        // Read by the Nexconn FCM plugin to decide whether to register a token.
        manifestPlaceholders["FCM_PUSH_ENABLE"] = "true"
    }

    signingConfigs {
        create("release") {
            val storePath = keystoreProps.getProperty("storeFile")
            if (storePath != null) {
                storeFile = rootProject.file(storePath)
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = if (keystoreProps.getProperty("storeFile") != null) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    kotlinOptions {
        jvmTarget = "17"
        freeCompilerArgs += listOf(
            "-opt-in=kotlin.RequiresOptIn",
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi",
            "-opt-in=kotlinx.coroutines.ExperimentalCoroutinesApi",
        )
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "META-INF/INDEX.LIST",
                "META-INF/DEPENDENCIES",
                "META-INF/io.netty.versions.properties",
            )
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.splashscreen)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.animation)

    implementation(libs.androidx.navigation.compose)
    implementation(libs.hilt.navigation.compose)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.work)
    ksp(libs.hilt.work.compiler)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.room.paging)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.paging.runtime)
    implementation(libs.androidx.paging.compose)

    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime)

    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services)
    implementation(libs.googleid)

    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.json)
    implementation(libs.ktor.websockets)
    implementation(libs.ktor.logging)

    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)

    implementation(libs.play.services.ads)
    implementation(libs.ump)
    implementation(libs.play.billing)

    implementation(libs.nexconn.chat)
    // Nexconn push plugin. Its POM references an internal coordinate that is not
    // published (android-rust-imsdk:libcore, version "unspecified"); the native
    // libraries already ship inside ai.nexconn.chat:chat, so it is excluded.
    implementation(libs.nexconn.push.fcm) {
        exclude(group = "android-rust-imsdk", module = "libcore")
    }

    implementation(libs.androidx.exifinterface)
    implementation(libs.androidx.webkit)
    implementation(libs.androidx.browser)

    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.4")

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
