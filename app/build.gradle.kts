plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

/** Short git SHA of the working tree at build time, with a -dirty suffix for
 *  uncommitted changes — surfaced in the UI so test devices can be matched to a
 *  build. Uses providers.exec so it stays configuration-cache compatible. */
fun gitRevision(): String {
    fun exec(vararg cmd: String): String =
        providers.exec { commandLine(*cmd) }.standardOutput.asText.get().trim()
    return try {
        val sha = exec("git", "rev-parse", "--short", "HEAD")
        if (sha.isEmpty()) return "nogit"
        val dirty = if (exec("git", "status", "--porcelain").isNotEmpty()) "-dirty" else ""
        "$sha$dirty"
    } catch (_: Exception) {
        "nogit"
    }
}

android {
    namespace = "io.rg2.radio"
    compileSdk = 36
    ndkVersion = "27.2.12479018"

    defaultConfig {
        applicationId = "io.rg2.radio"
        minSdk = 26
        targetSdk = 36
        versionCode = 3
        versionName = "0.2.1"
        buildConfigField("String", "GIT_SHA", "\"${gitRevision()}\"")

        // libprojectM (MILKDROP visualizer). arm64 covers every real device;
        // x86_64 keeps the emulator working. ProjectMNative.available guards
        // any ABI without the lib.
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        externalNativeBuild {
            cmake {
                arguments(
                    "-DANDROID_STL=c++_static",
                    // 16 KB page-size devices (Android 15+, e.g. Pixel 10):
                    // NDK r27 needs this opt-in to link the .so with 16 KB ELF
                    // alignment, else the OS warns the app isn't compatible.
                    "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON",
                )
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    kotlinOptions {
        jvmTarget = "21"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.window)
    implementation(libs.androidx.graphics.path)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    // Required for Antigravity CPU and memory recording during app_debug sessions
    val antigravityBridgeAar = file("/home/droid/.local/lib/antigravity/antigravity-bridge.aar")
    if (antigravityBridgeAar.exists()) {
        debugImplementation(files(antigravityBridgeAar))
    }

    // Shared data/networking layer (DTOs, radio + scanner + weather clients,
    // settings, repositories) — also consumed by :wear.
    implementation(project(":core"))

    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    // Media3: ExoPlayer for Icecast streams + MediaLibraryService for
    // media session and Android Auto browse tree.
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.session)
    implementation(libs.media3.datasource.okhttp)

    // Album-art image loading (remote cover art from the iTunes Search API).
    implementation(libs.coil.compose)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.robolectric)
    testImplementation(libs.conscrypt.openjdk.uber)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
}
