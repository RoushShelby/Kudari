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
    // CI passes the build number, so every Lite build is newer than the last and installs over it.
    val build = System.getenv("LITE_BUILD_NUMBER")?.toIntOrNull() ?: 1
    versionCode = build
    versionName = "1.1.0-lite.$build"
  }

  // Android installs an update only when it is signed with the same key as the app already on the
  // phone. CI restores one fixed key (the same DEBUG_KEYSTORE_BASE64 secret the main app uses) and
  // names it here; without it, each runner made its own throwaway debug key and every Lite build
  // needed an uninstall first. Local builds keep the usual debug key.
  signingConfigs {
    create("ciDebug") {
      storeFile = System.getenv("LITE_KEYSTORE_PATH")?.let { file(it) }
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }
  buildTypes {
    getByName("debug") {
      if (System.getenv("LITE_KEYSTORE_PATH") != null) {
        signingConfig = signingConfigs.getByName("ciDebug")
      }
    }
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
