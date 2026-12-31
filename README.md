<p align="center">
  <img src="docs/images/kudari-logo.png" alt="Kudari logo" width="160">
</p>

<h1 align="center">Kudari</h1>

<p align="center">
  <b>A touge-themed drive tracker for Android.</b><br>
  Live GPS tracking, rally pace notes, speed and g-force telemetry, and trip replays.<br>
  <b>Designed by RoushShelby, coded with AI (Claude).</b> <a href="#how-kudari-is-made">How Kudari is made</a>
</p>

<p align="center">
  <a href="../../releases/latest"><img src="https://img.shields.io/badge/download-latest%20APK-ff7a3d?style=for-the-badge&logo=android&logoColor=white" alt="Download the latest APK"></a>
  <img src="https://img.shields.io/badge/Android-7.0%2B-3ddc84?style=for-the-badge&logo=android&logoColor=white" alt="Android 7.0 or newer">
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7f52ff?style=for-the-badge&logo=kotlin&logoColor=white" alt="Kotlin and Jetpack Compose">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-all%20rights%20reserved-lightgrey?style=for-the-badge" alt="All rights reserved"></a>
</p>

---

Kudari records your drives with live speed, g-force and route telemetry, calls out the road ahead with rally-style pace notes, and lets you relive every run afterwards with stats, speeding graphs and replays. Your drives stay on your phone unless you choose to back them up to your own Google Drive.

## How Kudari is made

Kudari is designed by RoushShelby, with ideas from family and friends. The code is written with AI (Claude), because RoushShelby doesn't have the time to learn to build all of it. That's why this version of Kudari is free. Map and road data come from OpenStreetMap contributors.

## Free, and open to read, but not open source

- **Kudari is meant to always be free.** There are no ads, no subscriptions and no paid features.
- **The source code is public so you can check its privacy for yourself.** Anyone can read exactly what the app does with your location and your drives.
- **It is view-only.** You may not copy, redistribute, resell or use any part of this code commercially, or publish your own version of the app. See [License](#license).

> Kudari is in private testing and is shared directly with testers as an APK. It is not listed on the Google Play Store.

> Kudari was formerly called **DrivePulse**. The earliest releases (v1.0.5 to v1.0.15) were published under that name. Updating from any of them moves saved trips and settings over to Kudari automatically.

## Features

### On the road
- **Live tracking** with a smoothed position marker, live speedometer and a running route trail.
- **Map looks**: Minimal (clean screens and a neutral grey map), Rally (stage styling with a dirt-road 3D world map) and Modern (a themed map with 3D buildings), plus satellite imagery.
- **Interchangeable route lines**: Neon Glow, Speed Heat (green to red by speed), Tactical Dash, Pulse Dots and Twin Rail, in your choice of color and thickness.
- **Rally pace notes** that turn your route into stage-style callouts for the corners ahead.
- **Speed limits** from OpenStreetMap, matched to the road you're on by position, heading and continuity. Untagged pieces of a road take its posted limit; anything else is marked EST as a guess from the road type. Saved road data refreshes itself after two weeks, so changed limits reach roads you drive every day. Tap the sign to check the limit again, or hold it to pick your own. The limit also shows while you drive with the map open and no drive started. Can be turned off in Settings.
- **Rally stages**: long-press a start and a finish, save the stage, and every corner is called like real pace notes. Callouts can come Very early, Early, Normal or Late. Each run is timed against a ghost of your best, and going 3 mph over a posted limit for 20 seconds ends the run.
- **Auto start and stop**: a drive starts once you're clearly driving, or as soon as you set off with a destination picked, and saves after five minutes parked. Turn on **Start when my car's Bluetooth connects** or **Start when driving is sensed** in Settings > Driving and it works with Kudari closed too (both are off by default).
- **Imperial or metric** units (mph or km/h).
- **G meter** showing lateral and longitudinal g-force in real time.
- **Search and routing** to any destination, with alternative routes and a one-tap **Home** bookmark. The route you're following stays put while its times refresh every minute, unless another way is clearly faster. Typos are forgiven ("McDonnalds" finds McDonald's). A general search such as "gas station", "food" or "coffee near me" finds the closest places of that type, whatever their name. While moving, say a place or tap a saved or recent one; typing is only for a passenger.
- **Route preview**: pick a place and the whole route shows from above in 2D. The card counts the alerts on your route, and their icons come back once you drive. Setting off goes back behind the car in your own 2D or 3D view.
- **Traffic lights and stop signs** from OpenStreetMap: lights are on the map around you even without a route, stop signs along your route, and both are in the spoken turns ("At the light, turn left"). When another road or entrance on the same side comes just before your turn, the call gives the distance and repeats once you are past it.
- **Live traffic incidents** (crashes, jams, closures and hazards) when a TomTom key is configured, refreshed every minute. Zoomed out, bunched-up alerts share one marker with a count.
- **Background recording** that keeps tracking with the screen off.

### After the drive
- **Trip stats**: distance, elapsed time, max and average speed, and speeding graphs.
- **Replays** that redraw a trip on the map, with a scrubber you can drag to any point.
- **Rename and delete** any trip.
- **Share card**: save or share a picture of a trip in four styles, light or dark. Pick its stats, background and colors, and show your Garage car on it. Foil and holofoil finishes unlock as the car levels up.
- **Your month**: a month of driving on one card to save or share, with its distance, drives, time, new roads and a calendar of the days you drove. It never shows a map or a speed. Open it from Trip Stats, and go back to earlier months.
- **Customize the Garage**: choose what it shows and in which order, and style the card your friends get. Put your car in front of a built-in scene or a picture of your own, and tap it to flip to a photo of the real one.
- **Crews**: groups of friends you join by scanning a QR code, with everyone's cars in one list. There is no account and no server: each phone keeps its own copy and updates it whenever crew members scan each other.
- **GPX export and import** for trips and rally stages.
- Drives under 10 seconds or 50 m aren't saved.

### Make it yours
- **First-launch setup** to pick your theme before your first drive.
- **Themes**: Rally or Minimal UI style; light, dark or system mode; and the Kudari palette, Material You colors from your wallpaper (Android 12+), a palette pulled from a photo, or a fully custom one.
- **Google Drive backup** (optional) to a folder you pick. Use the app without signing in to keep everything local.
- **Android Auto support** in the code. Android Auto only lists apps installed from Google Play by default, so a sideloaded APK may not appear there.

## Install

1. On your Android phone, open the [**latest release**](../../releases/latest).
2. Under **Assets**, download the **`Kudari-….apk`** file (for example `Kudari-1.5.0.apk`).
   Skip the `…-play-upload.aab` file next to it: that one is only for uploading to Google Play and can't be installed on a phone.
3. Open the downloaded APK. If Android asks, allow your browser or file manager to **install unknown apps**.
4. Open Kudari and follow the short setup: pick a look (Minimal, Rally or Modern), pick Kudari's colors or your phone's, pick how directions sound (Standard or Rally pace notes), then allow **precise location** so it can track your drive. A tutorial follows, in short chapters. You can skip it, and open it any time from Settings > About & Updates.

**Updating:** install the newer APK the same way. It installs over the old version and keeps your drives. You can also check for updates in Settings > About & Updates (automatic update checks are off unless you turn them on).

Requires Android 7.0 (API 24) or newer. The map draws with Vulkan, or with OpenGL ES 3.0 on phones that don't have Vulkan.

### Kudari Lite (older or less powerful phones)

**On phones older than Android 7, or less powerful phones, install Kudari Lite instead:** download `kudari-lite.apk` from the newest **Lite pre-release** at the top of the [Releases page](../../releases) (tagged `v1.1.0-lite.N`), then open it and install it the same way as above.

Kudari Lite is a separate, simpler app that runs on Android 4.0.4 and newer. It works fully offline, with its own Texas road map, speed limits, search and turn-by-turn directions. It isn't an update to Kudari and can be installed next to it.

## Building from source

**Requirements:** JDK 21 and the Android SDK (API 36). Android Studio works, or use the Gradle wrapper from the command line.

```bash
git clone https://github.com/RoushShelby/Kudari.git
cd Kudari

# Debug build (needs a debug.keystore in the project root, see below)
./gradlew assembleDebug

# Run the unit tests and lint
./gradlew testDebugUnitTest
./gradlew lintDebug
```

The debug build is signed with `debug.keystore` in the project root (store and key password `android`, alias `androiddebugkey`). You can generate one with:

```bash
keytool -genkey -keystore debug.keystore -storepass android -alias androiddebugkey \
  -keypass android -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US"
```

Google sign-in and Drive backup are tied to the signing key's SHA-1, so they only work on builds signed with the project's own key.

### Optional API key

No API keys are needed for maps, search or routing. Live traffic incidents use TomTom's Traffic API: set `TOMTOM_API_KEY` as an environment variable before building to turn them on. Without it, the app simply skips live incidents.

### Releases

GitHub Actions ([`build-apk.yml`](.github/workflows/build-apk.yml)) runs the tests and lint on every pull request and push. Each push to `main` builds the sideload APK and the Play AAB and publishes them as a new GitHub release, versioned from `gradle.properties` (`1.5.0`, then `1.5.1` and so on by itself). The release tag ends in the build number instead (`v1.5.<run number>`), because installed apps read it from there.

## Privacy

Kudari has no servers and no accounts of its own. Recorded drives, settings and saved places stay in the app's private storage on your phone. Map, search and routing requests send only the coordinates or search text those services need, never your name or Google account. If you turn on Google Drive backup, Kudari uses the limited `drive.file` permission and writes a single backup file to the folder you choose.

Read the full [privacy policy](PRIVACY.md).

## Credits

- Map data © [OpenStreetMap](https://www.openstreetmap.org/copyright) contributors, available under the [ODbL](https://opendatacommons.org/licenses/odbl/)
- Vector tiles by [OpenFreeMap](https://openfreemap.org/) © [OpenMapTiles](https://openmaptiles.org/), rendered with [MapLibre](https://maplibre.org/)
- Satellite imagery: Source: [Esri](https://www.esri.com/), Maxar, Earthstar Geographics, and the GIS User Community
- Routing by [OSRM](https://project-osrm.org/)
- Place search by [Nominatim](https://nominatim.org/) and [Photon](https://photon.komoot.io/) (Komoot)
- Road data from the [Overpass API](https://overpass-api.de/)
- Live traffic incidents by [TomTom](https://developer.tomtom.com/traffic-api) (optional)
- Fonts: [Geist](https://vercel.com/font) and [Saira Condensed](https://fonts.google.com/specimen/Saira+Condensed), both under the SIL Open Font License (see [`licenses/`](licenses))
- UI design inspired by [shadcn/ui](https://ui.shadcn.com/) (MIT)

Full details of every library, font and service and its license are in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

## Safety

Map data, routes and traffic may be inaccurate or out of date. Always obey posted signs, traffic laws and real road conditions, and never interact with your phone while driving. Kudari is for logging and enjoying your drives, not for racing on public roads.

## License

Kudari is free to use, and its source code is public so anyone can verify its privacy. It is **not** open source: all rights are reserved. You may read the code, and build it on your own device to check what it does, but you may not copy, modify, redistribute, sell, or use any part of it commercially or in another project without written permission. See [LICENSE](LICENSE).

That license covers Kudari's own code. Bundled libraries and fonts keep their own licenses, and map data and services have their own terms; see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
