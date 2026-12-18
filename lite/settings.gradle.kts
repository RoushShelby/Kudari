// Kudari Lite: a tiny stand-alone test app for very old phones (Android 4.0.3+, API 15).
// It is its own Gradle build, separate from the main app, so it never touches the main release.
// Build: ./gradlew -p lite assembleDebug
pluginManagement {
  repositories {
    google()
    mavenCentral()
    gradlePluginPortal()
  }
}

dependencyResolutionManagement {
  repositories {
    google()
    mavenCentral()
  }
}

rootProject.name = "KudariLite"
