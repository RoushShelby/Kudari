package com.kudari.app.ui.tutorial

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Directions
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.Warehouse
import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Something the driver can do on a page's subject: [lead] is the bold start of the line. */
data class TutorialPoint(val lead: String, val text: String)

/** One screen of the tutorial. [tryIt] says what to tap when its picture can be played with. */
data class TutorialPage(
    val picture: TutorialPicture,
    val title: String,
    val body: String,
    val points: List<TutorialPoint>,
    val tryIt: String? = null
)

/** A few pages on one part of the app. [key] is stored once the chapter is read, so it must never change. */
data class TutorialChapter(
    val key: String,
    val icon: ImageVector,
    val title: String,
    val blurb: String,
    val pages: List<TutorialPage>
)

/**
 * The tutorial: what every part of Kudari does, in short chapters. It opens by itself only once,
 * after the first-run setup. Drivers who update get a button in "What's new", and everyone can open
 * it from Settings > About & Updates. It never shows during a drive.
 */
object Tutorial {
    private const val PREFS = "kudari_tour"
    private const val KEY_WAITING = "tutorial_waiting"
    private const val KEY_OPENED = "tutorial_opened"
    private const val KEY_READ = "tutorial_read"

    private val _asked = MutableStateFlow(false)

    /** True while the tutorial should be on screen. */
    val asked: StateFlow<Boolean> = _asked.asStateFlow()

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The first-run setup is done: show the tutorial now, or the next time Kudari opens if that is cut short. */
    fun openAfterSetup(context: Context) {
        prefs(context).edit().putBoolean(KEY_WAITING, true).apply()
        _asked.value = true
    }

    /** Kudari was opened: a tutorial that a drive or closing the app cut short comes back. */
    fun openIfWaiting(context: Context) {
        if (prefs(context).getBoolean(KEY_WAITING, false)) _asked.value = true
    }

    fun open() {
        _asked.value = true
    }

    /** The driver finished or skipped it. */
    fun close(context: Context) {
        prefs(context).edit().putBoolean(KEY_WAITING, false).putBoolean(KEY_OPENED, true).apply()
        _asked.value = false
    }

    /** A drive started. The tutorial goes away, and doesn't come back at the next red light. */
    fun closeForDrive() {
        _asked.value = false
    }

    /** Whether the driver has ever finished or skipped it, so "What's new" can stop offering it. */
    fun wasOpened(context: Context): Boolean = prefs(context).getBoolean(KEY_OPENED, false)

    /** The keys of the chapters read to the end. */
    fun read(context: Context): Set<String> = prefs(context).getStringSet(KEY_READ, emptySet()).orEmpty().toSet()

    fun markRead(context: Context, chapter: String) {
        prefs(context).edit().putStringSet(KEY_READ, read(context) + chapter).apply()
    }

    val chapters: List<TutorialChapter> = listOf(
        TutorialChapter(
            "basics", Icons.Rounded.Map, "Around the app", "The four tabs and the map",
            listOf(
                TutorialPage(
                    TutorialPicture.TABS,
                    "Four tabs",
                    "Everything in Kudari is behind one of these.",
                    listOf(
                        TutorialPoint("Live Drive", "is the map, directions and speed."),
                        TutorialPoint("Trip Stats", "has every drive you've saved."),
                        TutorialPoint("Garage", "holds your cars, their levels, your Road Book and your friends' cards."),
                        TutorialPoint("Settings", "is where you change how it all looks and sounds."),
                        TutorialPoint("While you drive", "the tabs hide to give the map more room. Touch the screen to bring them back for a few seconds.")
                    )
                ),
                TutorialPage(
                    TutorialPicture.MAP_BUTTONS,
                    "The map and its buttons",
                    "The map stays with your car. Drag it to look around, then tap the locate button to go back.",
                    listOf(
                        TutorialPoint("Zoom", "with a pinch. Or double tap to zoom in and triple tap to zoom out."),
                        TutorialPoint("Turn the map", "with two fingers. The locate button becomes a compass, and tapping it puts north back on top."),
                        TutorialPoint("Layers", "changes the map style and picks which places show, such as gas or food."),
                        TutorialPoint("Tap a place", "on the map to see how far it is and get directions there.")
                    )
                )
            )
        ),
        TutorialChapter(
            "driving", Icons.Rounded.Navigation, "Recording a drive", "Start, pause, stop, or let it start itself",
            listOf(
                TutorialPage(
                    TutorialPicture.START_STOP,
                    "Start and stop",
                    "Tap Start Drive and go. You don't need a destination.",
                    listOf(
                        TutorialPoint("Pause", "for a break, and Resume to carry on with the same drive."),
                        TutorialPoint("Stop", "saves the drive and shows you how it went."),
                        TutorialPoint("Screen off?", "Kudari keeps recording, with a notification to show it."),
                        TutorialPoint("Very short drives", "aren't saved: under 10 seconds, or about 160 feet.")
                    )
                ),
                TutorialPage(
                    TutorialPicture.AUTO_START,
                    "Drives that start themselves",
                    "With Kudari open, a drive starts once you're clearly driving and is saved after 5 minutes parked. It's on already.",
                    listOf(
                        TutorialPoint("Car Bluetooth", "can start a drive with Kudari closed. Turn it on and pick your car."),
                        TutorialPoint("Sensed driving", "does the same in any car, but can take a minute or two. Rides as a passenger count too."),
                        TutorialPoint("Location", "has to be set to \"Allow all the time\" for those two to start by themselves. Otherwise you get a notification to tap."),
                        TutorialPoint("Find them", "in Settings > Driving.")
                    )
                )
            )
        ),
        TutorialChapter(
            "directions", Icons.Rounded.Directions, "Directions", "Search, routes, turns and the voice",
            listOf(
                TutorialPage(
                    TutorialPicture.SEARCH,
                    "Find a place",
                    "Type a name or address, or tap the microphone and say it. Typos are fine.",
                    listOf(
                        TutorialPoint("Search by type", "with words like \"gas station\" or \"food\" to get the closest ones, whatever they're called."),
                        TutorialPoint("Star", "a place to save it."),
                        TutorialPoint("House", "makes it your Home. It's on the route card once you've picked a place."),
                        TutorialPoint("Pencil", "gives a saved place your own name, like \"Work\". Searching that name finds it.")
                    )
                ),
                TutorialPage(
                    TutorialPicture.ROUTES,
                    "Pick a route",
                    "The whole route shows from above, with a card for each way there. Tap a card to choose it.",
                    listOf(
                        TutorialPoint("Time and traffic", "are on each card, and update every minute."),
                        TutorialPoint("Alerts", "on the route are counted under the cards."),
                        TutorialPoint("Just drive off", "and the drive and its directions start, or tap Start Drive."),
                        TutorialPoint("Avoid tolls", "is in Settings > Driving.")
                    )
                ),
                TutorialPage(
                    TutorialPicture.TURN,
                    "Follow the turns",
                    "The sign shows the next turn, how far it is and the road you're turning onto.",
                    listOf(
                        TutorialPoint("The color", "is how sharp it is: green is gentle, red is a hairpin."),
                        TutorialPoint("Blue and purple", "are for lanes. Blue means keep left or right, purple means take the exit."),
                        TutorialPoint("Lights and stop signs", "are on the map, and the voice uses them: \"At the light, turn left.\""),
                        TutorialPoint("Miss a turn", "and Kudari finds a new way.")
                    )
                ),
                TutorialPage(
                    TutorialPicture.VOICE,
                    "The voice",
                    "This box shows your time left, distance and arrival. Its speaker button sets how much Kudari says.",
                    listOf(
                        TutorialPoint("The X", "ends the directions. Your drive keeps recording."),
                        TutorialPoint("Standard or Rally", "voice: \"In half a mile, turn left onto Main Street\" or \"150, 4 left into square right\"."),
                        TutorialPoint("Callout timing", "makes the calls come earlier or later."),
                        TutorialPoint("Music", "gets quieter while it talks, or pauses if you prefer. All of this is in Settings > Driving.")
                    ),
                    tryIt = "Tap the speaker"
                ),
                TutorialPage(
                    TutorialPicture.MID_DRIVE,
                    "Change your mind on the way",
                    "The search button works during a drive too, without typing at the wheel.",
                    listOf(
                        TutorialPoint("Moving:", "say a place, or tap a saved or recent one."),
                        TutorialPoint("Stopped:", "you can type. It closes again when you pull away."),
                        TutorialPoint("Got a passenger?", "They can tap \"I'm a passenger\" and type at any time.")
                    )
                )
            )
        ),
        TutorialChapter(
            "limits", Icons.Rounded.Speed, "Speed limits and alerts", "The sign, your speed and what's ahead",
            listOf(
                TutorialPage(
                    TutorialPicture.SPEED_SIGN,
                    "The speed limit sign",
                    "It sits in the corner of the map, and next to your speed while you drive, even if you didn't tap Start Drive.",
                    listOf(
                        TutorialPoint("EST.", "means nobody has mapped that limit, so it's a guess from the kind of road."),
                        TutorialPoint("Two dashes", "mean there's no limit, like in a parking lot."),
                        TutorialPoint("Tap the sign", "to check the limit again. Hold it to pick one yourself."),
                        TutorialPoint("Always trust the real sign.", "Map data can be old or wrong.")
                    ),
                    tryIt = "Tap the sign to see each kind"
                ),
                TutorialPage(
                    TutorialPicture.ALERTS,
                    "Alerts on the road",
                    "Crashes, jams and mapped cameras show up on the map and update every minute.",
                    listOf(
                        TutorialPoint("Report one", "with the alert button. One tap puts it where you are."),
                        TutorialPoint("Your reports", "stay on this phone. Other drivers don't see them."),
                        TutorialPoint("Alerts only", "is a voice setting that warns you about these but skips the turns.")
                    )
                )
            )
        ),
        TutorialChapter(
            "stages", Icons.Rounded.Flag, "Rally stages", "Pace notes and timed runs",
            listOf(
                TutorialPage(
                    TutorialPicture.PACE_NOTES,
                    "Read a pace note",
                    "Rally co-drivers call corners by number. The lower the number, the tighter the corner.",
                    listOf(
                        TutorialPoint("6", "is a gentle bend and 1 is very tight."),
                        TutorialPoint("Sq", "is a square corner, like at a junction."),
                        TutorialPoint("Hp", "is a hairpin, the tightest of all."),
                        TutorialPoint("\"150, 4 left\"", "means a medium left in 150 feet, or meters if you use kilometers.")
                    )
                ),
                TutorialPage(
                    TutorialPicture.STAGE_TIMER,
                    "Make your own stage",
                    "Hold a finger on the map for the start, then again for the finish.",
                    listOf(
                        TutorialPoint("Save it", "with the flag button. Then start a drive, and the clock runs from line to line."),
                        TutorialPoint("Your best run", "comes along as a ghost, so you can see if you're ahead or behind."),
                        TutorialPoint("Stay legal:", "a run that goes over a posted limit isn't timed."),
                        TutorialPoint("Swap stages", "with friends as GPX files.")
                    )
                )
            )
        ),
        TutorialChapter(
            "after", Icons.Rounded.AutoGraph, "After the drive", "Your summary, stats and replays",
            listOf(
                TutorialPage(
                    TutorialPicture.DRIVE_COMPLETE,
                    "Drive complete",
                    "When you stop, Kudari walks you through the drive.",
                    listOf(
                        TutorialPoint("First:", "your route, distance, time, average speed and most g-force."),
                        TutorialPoint("More than one car?", "Check it picked the one you drove, so the right car gets the XP."),
                        TutorialPoint("Then:", "the XP your car earned, filling up its level."),
                        TutorialPoint("Sometimes:", "a new rank, or roads you'd never driven before."),
                        TutorialPoint("Closed it too soon?", "Open it again from the drive in Trip Stats.")
                    )
                ),
                TutorialPage(
                    TutorialPicture.REPLAY,
                    "Trip Stats",
                    "Your latest drive is at the top. Tap View all for the rest, and tap a drive to open it.",
                    listOf(
                        TutorialPoint("Replay", "the drive on the map. Drag the slider to jump to any moment."),
                        TutorialPoint("Graphs", "show your speed against the limit the whole way."),
                        TutorialPoint("Share", "makes a picture of the drive. Pick its stats, colors and background."),
                        TutorialPoint("Your month", "adds up a month of driving on one card you can share. It never shows a map."),
                        TutorialPoint("Export", "the route as a GPX file, or rename or delete the drive.")
                    )
                )
            )
        ),
        TutorialChapter(
            "garage", Icons.Rounded.Warehouse, "The Garage", "Your cars, XP, levels and ranks",
            listOf(
                TutorialPage(
                    TutorialPicture.CARS,
                    "Add your car",
                    "The car you pick in the Garage earns the XP and is your marker on the map.",
                    listOf(
                        TutorialPoint("Ready-made", "cars come in three shapes and three colors."),
                        TutorialPoint("Real photo", "uses a picture of your own car. It stays private unless you share it."),
                        TutorialPoint("Make my own", "turns your photo into a chibi car with your own Gemini app. Kudari walks you through it."),
                        TutorialPoint("Old drives count.", "The ones you already have go to your first car.")
                    )
                ),
                TutorialPage(
                    TutorialPicture.LEVEL,
                    "Earn XP",
                    "Every drive levels up the car you drove. Speed never earns anything.",
                    listOf(
                        TutorialPoint("${GarageXpText.PER_MILE} XP", "for every mile."),
                        TutorialPoint("${GarageXpText.PER_DRIVE} XP", "for finishing a drive of at least half a mile."),
                        TutorialPoint("${GarageXpText.PER_NEW_MILE} XP more", "for every mile of road you've never driven before.")
                    ),
                    tryIt = "Tap to add a drive"
                ),
                TutorialPage(
                    TutorialPicture.RANKS,
                    "Climb the ranks",
                    "Every car starts as a Wakaba, named after Japan's new driver mark, and gets a new rank every 10 levels.",
                    listOf(
                        TutorialPoint("Level 100", "is Kudari Legend."),
                        TutorialPoint("Each car", "has a level and rank of its own."),
                        TutorialPoint("Achievements", "belong to you, not to a car. They're further down in the Garage.")
                    )
                ),
                TutorialPage(
                    TutorialPicture.FLIP,
                    "Make it yours",
                    "Your car's picture is a card, and it has a back.",
                    listOf(
                        TutorialPoint("Background", "can be the rally start, a garage, a plain room or your own picture."),
                        TutorialPoint("Customize", "with the sliders button at the top: choose what the Garage shows, in what order, and how your card looks."),
                        TutorialPoint("Map marker", "can be a toy car in your car's color, your car in a badge or the classic dot.")
                    ),
                    tryIt = "Tap the card to flip it"
                )
            )
        ),
        TutorialChapter(
            "roads", Icons.Rounded.AutoStories, "The Road Book", "Collect every road you drive",
            listOf(
                TutorialPage(
                    TutorialPicture.ROAD,
                    "Every road gets a page",
                    "Drive a road and it goes in your Road Book, in the Garage tab.",
                    listOf(
                        TutorialPoint("Its page", "has the road's shape, its tightest corners and when you first drove it."),
                        TutorialPoint("Finish a road", "by driving all of it. The dashed part is what's left."),
                        TutorialPoint("On the map", "you can see all your roads at once."),
                        TutorialPoint("Older drives", "are added on Wi-Fi, a few at a time.")
                    )
                ),
                TutorialPage(
                    TutorialPicture.ROAD_TIERS,
                    "Four kinds of road",
                    "Kudari rates each road by how twisty it is. How fast you drive it doesn't matter.",
                    listOf(
                        TutorialPoint("Touge", "is Japanese for a mountain pass. These are the rare ones."),
                        TutorialPoint("Sort", "your book by newest, twistiest or most driven.")
                    )
                )
            )
        ),
        TutorialChapter(
            "friends", Icons.Rounded.Style, "Swapping cards", "Trade car cards with friends",
            listOf(
                TutorialPage(
                    TutorialPicture.SWAP,
                    "Swap with a friend",
                    "Meet another Kudari driver and trade your cars' cards. Tap Swap cards in the Garage.",
                    listOf(
                        TutorialPoint("My QR", "shows your code. When your friend scans it, both cards are swapped."),
                        TutorialPoint("Friend code", "does it with six letters and numbers. A code works once, for 10 minutes."),
                        TutorialPoint("Stay close", "with Bluetooth and Wi-Fi on. The phones talk to each other directly."),
                        TutorialPoint("Your card", "never has your location, routes or Google account on it.")
                    )
                ),
                TutorialPage(
                    TutorialPicture.CARD_FINISHES,
                    "Fill your binder",
                    "Friends' cards go in your binder. The higher a car's level, the rarer its card.",
                    listOf(
                        TutorialPoint("Rarity", "goes from Stock to Street, Sport, Race and Legend."),
                        TutorialPoint("Foil", "unlocks at level 25 and holofoil at level 50. On your own card, you choose which to show."),
                        TutorialPoint("Swap again", "later to see how far their car has come.")
                    )
                )
            )
        ),
        TutorialChapter(
            "settings", Icons.Rounded.Settings, "Settings and backup", "Your look, your data and where to find help",
            listOf(
                TutorialPage(
                    TutorialPicture.SETTINGS,
                    "Set it up your way",
                    "Settings has five short menus.",
                    listOf(
                        TutorialPoint("Rally or Minimal", "changes the whole app's style, in light or dark."),
                        TutorialPoint("Colors", "can be Kudari's, your phone's, picked from a photo or your own."),
                        TutorialPoint("Miles or kilometers", "is under Driving."),
                        TutorialPoint("Fun Settings", "has the route line's style, color and thickness.")
                    )
                ),
                TutorialPage(
                    TutorialPicture.BACKUP,
                    "Keep your drives safe",
                    "Your drives stay on this phone unless you back them up. Kudari has no servers.",
                    listOf(
                        TutorialPoint("Turn it on", "in Settings > Backup & Account. Sign in with Google and pick a folder in your own Drive."),
                        TutorialPoint("It saves", "your drives, cars, friends' cards, colors and look. Saved places and rally stages aren't in it."),
                        TutorialPoint("New phone?", "Sign in, pick the same folder and it all comes back."),
                        TutorialPoint("Do this first", "if you ever need to uninstall Kudari. Uninstalling erases what's on the phone.")
                    )
                ),
                TutorialPage(
                    TutorialPicture.FINISH,
                    "You're ready to drive",
                    "Set things up before you leave, and keep your eyes on the road.",
                    listOf(
                        TutorialPoint("Come back any time:", "the tutorial is in Settings > About & Updates."),
                        TutorialPoint("Made with AI:", "Kudari is designed by RoushShelby, with ideas from family and friends. The code is written with AI (Claude), which is why this version is free.")
                    )
                )
            )
        )
    )

    /** Every page in order, with the chapter it is in. */
    val pages: List<Pair<TutorialChapter, TutorialPage>> = chapters.flatMap { c -> c.pages.map { c to it } }

    /** Where [chapter] starts in [pages]. */
    fun firstPageOf(chapter: TutorialChapter): Int = pages.indexOfFirst { it.first == chapter }

    /** The first chapter that isn't in [read], or the very first when all of them are. */
    fun nextChapter(read: Set<String>): TutorialChapter = chapters.firstOrNull { it.key !in read } ?: chapters.first()
}

/** The XP amounts as the tutorial writes them, so they always match what a drive really earns. */
private object GarageXpText {
    val PER_MILE = com.kudari.app.data.garage.GarageXp.XP_PER_MILE.toInt()
    const val PER_DRIVE = com.kudari.app.data.garage.GarageXp.XP_PER_DRIVE
    val PER_NEW_MILE = com.kudari.app.data.garage.GarageXp.XP_PER_NEW_ROAD_MILE.toInt()
}
