# Third-Party Notices

Kudari is built on open source software, open map data and public web services. This file lists them with their licenses and terms. Each one remains the property of its owners and is used under its own license, separate from Kudari's own [LICENSE](LICENSE).

## Libraries bundled in the app

| Component | License |
|---|---|
| [Android Jetpack (AndroidX)](https://developer.android.com/jetpack/androidx): Activity, Compose UI, Material 3, Material Icons, Core, Lifecycle, Room, DataStore, CameraX, Car App Library | [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0) |
| [Kotlin standard library](https://kotlinlang.org/) and [kotlinx.coroutines](https://github.com/Kotlin/kotlinx.coroutines) | [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0) |
| [MapLibre Native for Android](https://github.com/maplibre/maplibre-native) | [BSD 2-Clause License](https://github.com/maplibre/maplibre-native/blob/main/LICENSE.md) |
| [OkHttp](https://square.github.io/okhttp/) (Square) | [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0) |
| [ZXing](https://github.com/zxing/zxing) core | [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0) |
| [Coil](https://coil-kt.github.io/coil/) | [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0) |
| [Google Play services](https://developers.google.com/android/guides/overview): Auth, Location, Nearby | [Android Software Development Kit License](https://developer.android.com/studio/terms) and [Google APIs Terms of Service](https://developers.google.com/terms) |

Test-only tools (JUnit, Robolectric, Espresso, AndroidX Test) are used to build and test Kudari but are not included in the app.

## Fonts

| Font | License |
|---|---|
| [Geist](https://vercel.com/font) | SIL Open Font License 1.1, see [`licenses/Geist-OFL.txt`](licenses/Geist-OFL.txt) |
| [Saira Condensed](https://fonts.google.com/specimen/Saira+Condensed) | SIL Open Font License 1.1, see [`licenses/SairaCondensed-OFL.txt`](licenses/SairaCondensed-OFL.txt) |
| [Space Grotesk](https://github.com/floriankarsten/space-grotesk) | SIL Open Font License 1.1, see [`licenses/SpaceGrotesk-OFL.txt`](licenses/SpaceGrotesk-OFL.txt) |
| [Plus Jakarta Sans](https://github.com/tokotype/PlusJakartaSans) | SIL Open Font License 1.1, see [`licenses/PlusJakartaSans-OFL.txt`](licenses/PlusJakartaSans-OFL.txt) |
| [JetBrains Mono](https://github.com/JetBrains/JetBrainsMono) | SIL Open Font License 1.1, see [`licenses/JetBrainsMono-OFL.txt`](licenses/JetBrainsMono-OFL.txt) |

## Map data and services

Kudari does not bundle map data. It requests it at runtime from these services, each under its own terms:

| Service | Used for | Credit and terms |
|---|---|---|
| [OpenStreetMap](https://www.openstreetmap.org/copyright) | Underlying map, road and place data | © OpenStreetMap contributors, [Open Database License (ODbL)](https://opendatacommons.org/licenses/odbl/) |
| [OpenFreeMap](https://openfreemap.org/) | Vector map tiles and map fonts | OpenFreeMap © [OpenMapTiles](https://openmaptiles.org/), data from OpenStreetMap |
| [OpenStreetMap tile server](https://operations.osmfoundation.org/policies/tiles/) | Raster map tiles | [Tile Usage Policy](https://operations.osmfoundation.org/policies/tiles/) |
| [Humanitarian OSM Team tiles](https://www.hotosm.org/) (openstreetmap.fr) | Raster map tiles | © OpenStreetMap contributors, tiles by HOT hosted by OpenStreetMap France |
| [Esri World Imagery](https://www.arcgis.com/home/item.html?id=10df2279f9684e4a9f6a7f08febac2a9) | Satellite imagery | Source: Esri, Maxar, Earthstar Geographics, and the GIS User Community. [Esri terms of use](https://www.esri.com/en-us/legal/terms/full-master-agreement) |
| [Nominatim](https://nominatim.org/) | Place search | [Nominatim Usage Policy](https://operations.osmfoundation.org/policies/nominatim/) |
| [Photon](https://photon.komoot.io/) by Komoot | Place search | Data © OpenStreetMap contributors |
| [OSRM](https://project-osrm.org/) | Driving routes | [OSRM demo server terms](https://github.com/Project-OSRM/osrm-backend/wiki/Demo-server) |
| [Valhalla](https://valhalla.github.io/valhalla/) (public server run by FOSSGIS) | Driving routes, including avoid tolls | Data © OpenStreetMap contributors; subject to the FOSSGIS server's usage terms |
| [Overpass API](https://overpass-api.de/) (overpass-api.de, maps.mail.ru, overpass.private.coffee, overpass.kumi.systems) | Speed limits and road markers | Data © OpenStreetMap contributors |
| [TomTom Traffic API](https://developer.tomtom.com/traffic-api) (optional) | Live traffic incidents | © TomTom, [TomTom terms](https://www.tomtom.com/legal/) |
| [TomTom Reverse Geocoding API](https://developer.tomtom.com/reverse-geocoding-api) (optional) | Posted speed limits where OpenStreetMap has none | © TomTom, [TomTom terms](https://www.tomtom.com/legal/) |
| [Google Drive API](https://developers.google.com/drive) (optional) | Trip backup | [Google APIs Terms of Service](https://developers.google.com/terms) |

## Images

The rally banner images in the app (`img_racetrack_banner_*.jpg`, `img_rally_track_banner_*.jpg`) were generated with Google Gemini for this project.

## Design

The UI design system is inspired by [shadcn/ui](https://ui.shadcn.com/) ([MIT License](https://github.com/shadcn-ui/ui/blob/main/LICENSE.md)). No shadcn/ui code is bundled.
