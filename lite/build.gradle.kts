plugins { id("com.android.application") version "9.1.1" }

android {
  namespace = "com.kudari.lite"
  compileSdk = 36

  defaultConfig {
    // A separate app id, so it installs next to the real Kudari instead of replacing it.
    applicationId = "com.kudari.lite"
    // Android 4.0.3 / 4.0.4 (Ice Cream Sandwich). No AndroidX or other libraries, on purpose.
    minSdk = 15
    targetSdk = 34
    versionCode = 1
    versionName = "lite-0.1"
  }

  // The offline map is read in pieces straight from the APK, which needs it stored uncompressed.
  androidResources {
    noCompress += "klm"
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_1_8
    targetCompatibility = JavaVersion.VERSION_1_8
  }
}
