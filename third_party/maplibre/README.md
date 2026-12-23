# Patched MapLibre for old Adreno chips

`no-vao-on-old-adreno.patch` is MapLibre's open pull request
[#5200](https://github.com/maplibre/maplibre-native/pull/5200) by Alan D V Garcia, fitted to
`android-v13.8.0` (BSD 2-Clause, like MapLibre). Without it the graphics driver of Adreno 2xx, 3xx and
4xx chips crashes while the map draws, seen on a Moto E4 (Adreno 308).

`build-maplibre.yml` builds only the OpenGL ES library with the patch and publishes it once as the
pre-release `maplibre-13.8.0-adreno`. `build-apk.yml` puts it in the APK in place of MapLibre's own copy,
after checking it against `SHA256SUMS`. A build without it still works, but crashes on those chips.
Phones with Vulkan don't use this library.

Remove all of this once a MapLibre release has the fix.
