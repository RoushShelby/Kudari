import java.time.Duration

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
  alias(libs.plugins.androidx.room)
}

android {
  namespace = "com.kudari.app"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = "com.kudari.app"
    minSdk = 24
    targetSdk = 36
    // CI numbers every build with its run number so each release installs over the last one.
    val runNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull()
    versionCode = runNumber ?: 6
    // CI works out the version people see (.github/scripts/version.sh).
    versionName = System.getenv("KUDARI_VERSION")
      ?: "${providers.gradleProperty("kudari.version").get()}-dev"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

    // Phones have ARM chips. The map library's x86 copies are for emulators and doubled the download.
    // -Pkudari.allAbis=true keeps them, to run a build in an emulator.
    if (providers.gradleProperty("kudari.allAbis").orNull != "true") {
      ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }

    // Free TomTom Traffic API key for live crash/jam/closure reports. CI passes it from the
    // TOMTOM_API_KEY repository secret. Left empty, live incidents are simply turned off.
    val tomtomKey = (System.getenv("TOMTOM_API_KEY") ?: "").replace("\"", "")
    buildConfigField("String", "TOMTOM_API_KEY", "\"$tomtomKey\"")
    // Unlocks the Beta Tester achievement. Set to false for the first Play Store release, so it
    // can't be earned after that. Drivers who already have it keep it.
    buildConfigField("boolean", "BETA_TESTING", "true")
  }

  // Release builds are signed with the key named by the KEYSTORE_PATH, KEY_ALIAS, STORE_PASSWORD and
  // KEY_PASSWORD environment variables. CI uses the same key as earlier builds so installs update.
  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = System.getenv("KEY_ALIAS") ?: "upload"
      keyPassword = System.getenv("KEY_PASSWORD")
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      // R8 shrinks and obfuscates the release build and drops unused resources. Libraries bring
      // their own keep rules; ours are in proguard-rules.pro. CI saves mapping.txt with each
      // release so crash stack traces can be decoded.
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      signingConfig = signingConfigs.getByName("debugConfig")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  // The map library comes twice, for Vulkan and for OpenGL ES. Compressed, that costs a few MB of
  // download instead of about 19.
  packaging {
    jniLibs {
      useLegacyPackaging = true
      // CI puts a patched copy in src/main/jniLibs, which comes before the one in MapLibre's package.
      pickFirsts += "**/libmaplibre-opengl.so"
    }
  }
  testOptions {
    unitTests {
      isIncludeAndroidResources = true
      all {
        // Failures show in the CI log, and a hung test stops the run instead of holding it for hours.
        it.testLogging {
          events("failed")
          exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        }
        it.timeout.set(Duration.ofMinutes(15))
      }
    }
  }
  lint {
    baseline = file("lint-baseline.xml")
    abortOnError = true
  }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

// Room writes each database version's schema here; CI fails if a change is not committed.
room {
  schemaDirectory("$projectDir/schemas")
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files
// to match the convention used in Web projects.
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  ignoreList.add("FIREBASE_APPCHECK_DEBUG_TOKEN")
}

// Some unused dependencies are commented out below instead of being removed.
// This makes it easy to add them back in the future if needed.
dependencies {
  implementation(platform(libs.androidx.compose.bom))
  // implementation(libs.accompanist.permissions)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.car.app)
  implementation(libs.androidx.car.app.projected)
  // Scanning a friend's Garage card: CameraX shows the camera, ZXing reads and draws the QR codes.
  implementation(libs.androidx.camera.camera2)
  implementation(libs.androidx.camera.core)
  implementation(libs.androidx.camera.lifecycle)
  implementation(libs.androidx.camera.view)
  implementation(libs.zxing.core)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  // implementation(libs.androidx.datastore.preferences) -> enabled below
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  // implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.coil.compose)
  // Open-source GL map renderer (2D + tilted 3D with extruded buildings), fed by keyless OpenFreeMap tiles.
  // The vulkan-opengl package draws with Vulkan where the phone has it and OpenGL ES where it doesn't. The
  // plain android-sdk package is Vulkan only since 13.0 and crashes on phones without it (Moto E4).
  implementation(libs.maplibre.android)
  // Daily background check for a new Kudari release (built-in updater notification).
  implementation(libs.androidx.work.runtime.ktx)
  // Google sign-in + Drive authorization (Google Identity Services). Firebase was removed.
  implementation(libs.play.services.auth)
  implementation(libs.kotlinx.coroutines.play.services)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.okhttp)
  implementation(libs.play.services.location)
  // Swapping Garage cards with a friend code, straight between two phones.
  implementation(libs.play.services.nearby)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  "ksp"(libs.androidx.room.compiler)
}
