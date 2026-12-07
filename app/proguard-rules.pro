# Kudari release build rules. Libraries (Room, MapLibre, OkHttp, Play services, Car App, Compose)
# ship their own consumer rules; only what they don't cover is here.

# Readable crash stack traces: keep line numbers, hide source file names. Decode with the
# mapping.txt CI saves next to each release.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Strip verbose and debug logging from release builds. Warnings and errors stay.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}

# Classes Android creates by name from the manifest are kept automatically. The car app service
# and its session are also created by the Car App Library; keep their constructors to be safe.
-keep class com.kudari.app.auto.** extends androidx.car.app.CarAppService { <init>(); }
-keep class com.kudari.app.auto.** extends androidx.car.app.Session { <init>(...); }
