plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

/** Short git SHA at build time (matches :app) so a watch build can be identified. */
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
    namespace = "io.rg2.radio.wear"
    compileSdk = 36

    defaultConfig {
        // Same applicationId as the phone app: this is its Wear OS counterpart.
        applicationId = "io.rg2.radio"
        minSdk = 30          // Wear OS 3+
        targetSdk = 34       // current Wear OS platform
        versionCode = 2
        versionName = "0.2.0"
        buildConfigField("String", "GIT_SHA", "\"${gitRevision()}\"")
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
    // Shared radio + scanner + weather data/networking layer.
    implementation(project(":core"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.guava.android)

    // Jetpack Compose (shared BOM) + Compose for Wear OS (its own Material).
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.wear.compose.material)
    implementation(libs.androidx.wear.compose.foundation)
    implementation(libs.androidx.wear.ongoing)
    implementation(libs.androidx.wear.tiles)
    implementation(libs.androidx.wear.protolayout)
    implementation(libs.androidx.wear.protolayout.material)
    implementation(libs.androidx.wear.protolayout.expression)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    // Media3: the watch runs its own ExoPlayer + media session (standalone).
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.session)
    implementation(libs.media3.datasource.okhttp)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.robolectric)
    testImplementation(libs.conscrypt.openjdk.uber)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
}
