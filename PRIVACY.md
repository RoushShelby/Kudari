# Kudari Privacy Policy

_Last updated: December 22, 2026_

## Summary

Kudari has no servers and no accounts of its own. Your drives are stored on your phone. Nothing is sold, shared for advertising, or sent to the developer.

## Data stored on your device

Kudari saves the drives you record (route, speed, acceleration, g-force, speed-limit events, trip names), your settings, saved and recent places, the last place the map showed your car (so the map opens there next time), and any profile photo you choose. This data stays in the app's private storage on your phone until you delete it or uninstall the app.

## Location

Kudari uses your device's location while you drive to show your position, record your route, look up speed limits and give directions. Location is processed on your device.

If you turn on starting drives with Kudari closed (Settings → Driving, off by default) and set location to "Allow all the time", Kudari also uses your location in the background, but only while a drive is being recorded. A notification shows the whole time, with a button to stop.

## Car Bluetooth, sensed driving and voice search (optional)

"Start when my car's Bluetooth connects" lets Kudari see your paired devices so you can pick your car. The devices you pick are stored only on your phone and left out of Android's cloud backup. "Start when driving is sensed" uses Google Play services on your phone to tell when you are in a vehicle. Both are off until you turn them on.

Voice search opens your phone's own speech app (usually Google's), which handles the recording under its own privacy policy. Kudari receives only the words, and searches for them like typed text.

## Map, search and routing services

To draw maps, search for places, calculate routes and find the traffic lights around you and the lights and stop signs along a route, Kudari sends the needed coordinates or search text to public mapping services: OpenStreetMap tiles and Nominatim, Humanitarian OSM Team tiles (hosted by OpenStreetMap France), OpenFreeMap, Esri ArcGIS map tiles, Photon (Komoot), OSRM routing, Valhalla routing (a public server run by FOSSGIS), and the Overpass API. To show live crashes, jams and closures, Kudari also sends the map area around you to the TomTom Traffic API, and where OpenStreetMap has no posted speed limit it sends your current position and heading to TomTom's Reverse Geocoding API to look one up. These requests do not include your name or Google account. Each service has its own privacy policy.

## Update checks

Kudari checks GitHub (api.github.com) for a newer Kudari release, and downloads the APK from GitHub if you choose to update. These requests include the Kudari version you are running and your IP address, as any web request does. They do not include your location or your drives.

## Android backup

Your recorded drives, saved places, your last map position and Google account details are excluded from Android's automatic cloud backup to Google. Your app settings may be included in it if you have device backup turned on. A cable or phone-to-phone transfer that you start yourself copies everything, as it does for any app.

## Road Book

The Road Book lists the named roads you have driven. To find their names and shapes, Kudari asks the Overpass API for the public road map of the areas your saved drives went through, and, when you open a road's page, for the rest of that road. Your drives themselves, their times and your speeds are not sent. The finished Road Book stays on your phone. It is not part of the Google Drive backup, and deleting a drive also removes what was looked up for it.

## Garage pictures

The cars in your Garage and their pictures stay on your phone, apart from the optional Google Drive backup below. If you choose "Make my own", Kudari opens your own Gemini app, or Android's share sheet, with a copy of the photo you picked. The copy leaves out the photo's location. Nothing is sent unless you send it there, and Google's privacy policy covers what happens to it in Gemini.

A picture you pick as your own Garage background is cropped, shrunk and saved on your phone without its location. It is on the drive cards you share only if you choose it there. A photo you add of your real car is saved the same way and is never on a card you share.

## Swapping cards with friends (optional)

Your card holds one car's name, picture, level, XP and stats (miles, drives and miles on new roads), your Beta Tester badge if you have it, and, only if you type them in, a name and a social media handle. If your car stands in front of your own background picture, the card also holds a copy of that, unless you pick another scene for the card. It never holds your location, your routes or your Google account. Your QR code links your phone to the phone that scans it, and both cards are swapped over that link. If you choose to only send your card, or the phones can't be linked, the card goes straight from your screen to your friend's camera as QR codes. Neither way uses the internet, and anyone who scans the code gets the card and everything on it. Kudari uses your camera only while you are scanning. Camera images are read on your phone and are never saved or sent.

A friend code links the phones the same way, for when you'd rather type than scan. Each code, scanned or typed, is random, works once and stops working after 10 minutes, and the QR screen then makes a new one. While a code is on your screen, or while you look for a friend's, Google Play services on your phone uses Bluetooth and Wi-Fi to find the other phone and connect straight to it. Other phones nearby can see that a Kudari phone is there, under a random name, but not who you are. Both cards are sent over that encrypted connection only after both phones prove they have the same code. The cards don't go through the internet or a server. Android asks for the nearby devices permission, or location on Android 12 and older, the first time you use a code. Kudari does not use it to work out where you are.

Friends' cards stay on your phone until you remove them, apart from the optional Google Drive backup below.

A crew is a group of friends, and there is no server that knows about it. Each phone keeps its own list: the crew's name and color, a random number for the crew, and for each driver the name they typed in, a random number that is only used in that crew, and a short code made from their car's own random number, which finds their card in your binder. That is all a crew's QR code holds, besides a one-time code to link the two phones. It never holds anyone's location. Anyone who scans it can join and sees those names, so show it only to people you want in the crew. When someone joins, both phones swap their lists and car cards the way described above. Removing a driver only changes your own list, and after you leave, the others keep your name until they remove it.

## Google sign-in and Google Drive backup (optional)

You can use Kudari without signing in. If you sign in with Google, Kudari asks for the `drive.file` permission, which only lets the app see and edit files and folders it creates. It cannot see the rest of your Google Drive.

With backup turned on, Kudari writes `kudari_backup.json`, containing your drives, settings, Garage cars, friends' cards and crews, into the Drive folder you choose. Each car picture you added yourself, your own Garage background and photos of your real cars, is saved next to it in a `kudari_car_….json` file. It reads your Google account name, email address and profile photo to show who is signed in. This information goes only between your phone and Google. The developer never receives it.

Kudari's use of information received from Google APIs adheres to the [Google API Services User Data Policy](https://developers.google.com/terms/api-services-user-data-policy), including the Limited Use requirements.

## Deleting your data

You can delete any drive in the app, or erase everything at once with Settings → About → Delete all my data. Uninstalling Kudari removes everything stored on your phone. To remove your backup, delete the Kudari folder, or `kudari_backup.json` and any `kudari_car_….json` files, from Google Drive. You can revoke Kudari's access at any time at [myaccount.google.com/permissions](https://myaccount.google.com/permissions).

## Children

Kudari is not directed at children under 13.

## Contact

Questions: kudariapp.dev@gmail.com
