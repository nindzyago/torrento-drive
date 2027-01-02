import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "io.github.nindzyago.torrentodrive"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    ndkVersion = "29.0.14206865"

    defaultConfig {
        applicationId = "io.github.nindzyago.torrentodrive"
        minSdk = 28
        targetSdk = 36
        versionCode = 31
        versionName = "0.14.0"
        // where a test build looks for its updates; empty: GitHub releases
        buildConfigField("String", "LOCAL_UPDATES", "\"\"")
        // where anonymous usage counters go (analytics/, PRIVACY.md); empty, as in every build but the releases: no counters
        val metricsUrl = findProperty("metricsUrl") as String? ?: System.getenv("METRICS_URL")
        buildConfigField("String", "METRICS_URL", "\"${metricsUrl.orEmpty()}\"")
        // the engine in engine/ is built for the processors TV boxes have; see README for the emulator
        ndk.abiFilters += (findProperty("abis") as String? ?: "arm64-v8a,armeabi-v7a").split(",")
    }

    // Release key: from environment variables (CI) or keystore.properties (your machine, git-ignored).
    // Without either, release builds come out unsigned.
    val keystore = Properties().apply {
        rootProject.file("keystore.properties").takeIf { it.exists() }?.reader()?.use(::load)
    }
    fun secret(name: String): String? = System.getenv(name) ?: keystore.getProperty(name)
    val storePath = secret("RELEASE_STORE_FILE")
    signingConfigs {
        if (storePath != null) create("release") {
            storeFile = file(storePath)
            storePassword = secret("RELEASE_STORE_PASSWORD")
            keyAlias = secret("RELEASE_KEY_ALIAS")
            keyPassword = secret("RELEASE_KEY_PASSWORD")
        }
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
        }
        // A test build for the home network, made by tools/lan.sh. It is a separate app beside the released one,
        // signed with this machine's debug key, and gets its updates from this machine.
        create("local") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            applicationIdSuffix = ".local"
            signingConfig = signingConfigs.getByName("debug")
            buildConfigField("String", "LOCAL_UPDATES", "\"${findProperty("localUpdates") ?: ""}\"")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // byedpi, the native core of the ByeDPI connection method
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.31.6"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// 0.7.0.1, 0.7.0.2…: test builds are counted, so that each one updates the one before
androidComponents.onVariants(androidComponents.selector().withBuildType("local")) { variant ->
    val build = (findProperty("localBuild") as String? ?: "0").toInt()
    variant.outputs.forEach {
        it.versionCode.set(it.versionCode.get() * 1000 + build)
        it.versionName.set("${it.versionName.get()}.$build")
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.09.00")
    implementation(composeBom)
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.tv:tv-material:1.1.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("org.jsoup:jsoup:1.23.2")
    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-ui:1.11.1")
    // FFmpeg audio decoders (AC3, E-AC3, DTS, TrueHD…): many TV boxes have no decoder for them and play such tracks silently
    implementation("org.jellyfin.media3:media3-ffmpeg-decoder:1.9.0+1")

    // certificate checks for the Rust engine; the version goes with rustls-platform-verifier in engine/Cargo.lock
    implementation("org.rustls:rustls-platform-verifier:0.2.0@aar")

    testImplementation("junit:junit:4.13.2")
    // android.jar has org.json only as stubs; unit tests need the real thing
    testImplementation("org.json:json:20250517")
}
