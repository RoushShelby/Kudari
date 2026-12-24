package com.kudari.app.data

import com.kudari.app.model.DestinationSuggestion
import com.kudari.app.model.MapPoiItem
import com.kudari.app.model.NearbyAlerts
import com.kudari.app.model.PoiCategory
import java.util.Locale

/**
 * Searches for a type of place instead of a name: "gas station", "food", "coffee near me". These
 * are answered by what OpenStreetMap says a place is, whatever it is called, closest first, so the
 * Valero around the corner comes before an "H-E-B Gas Station" across town. Pure logic (no Android
 * types) so it is unit tested; the lookups themselves live in [TrafficAndRoutingService].
 */
object GeneralSearch {

    /** One type of place a driver can ask for. */
    data class Kind(
        /** Shown as the name of a place that has none, and in "Gas station near Georgetown". */
        val label: String,
        /** Everything that means this type, lowercase and singular where that reads naturally. */
        val words: List<String>,
        /** OpenStreetMap tags of this type: key to its values. */
        val tags: Map<String, List<String>>,
        /** The map's own category these places are drawn under, or null when the map has none. */
        val category: PoiCategory? = null,
        /** Names in [category] that are this type. Empty means the whole category is. */
        val nameHints: List<String> = emptyList(),
        /** Names in [category] that are never this type. */
        val notNamed: List<String> = emptyList(),
        /** For a kind of food: matches the "cuisine" tag or the place's name. */
        val cuisine: String? = null
    ) {
        /** True when a place drawn on the map is of this type. */
        fun includes(poi: MapPoiItem): Boolean {
            if (category == null || poi.category != category) return false
            if (notNamed.any { nameHas(poi.name, it) }) return false
            return nameHints.isEmpty() || nameHints.any { nameHas(poi.name, it) }
        }
    }

    private val CHARGERS = listOf("tesla", "supercharger", "charg", "electrify", "evgo", "blink", "ev")
    private val EATING = mapOf("amenity" to listOf("restaurant", "fast_food", "cafe", "food_court"))

    private fun cuisine(label: String, cuisine: String, hints: List<String>, vararg words: String) =
        Kind(label, words.toList(), EATING, PoiCategory.FOOD_DRINK, hints, cuisine = cuisine)

    val KINDS: List<Kind> = listOf(
        Kind(
            "Gas station",
            listOf("gas", "gas station", "gas pump", "fuel", "fuel station", "petrol", "petrol station", "gasoline", "diesel", "filling station"),
            mapOf("amenity" to listOf("fuel")), PoiCategory.GAS, notNamed = CHARGERS
        ),
        Kind(
            "EV charger",
            listOf("ev charger", "ev charging", "ev charging station", "charger", "charging station", "car charger", "electric charger"),
            mapOf("amenity" to listOf("charging_station")), PoiCategory.GAS, CHARGERS
        ),
        Kind(
            "Restaurant",
            listOf("food", "restaurant", "place to eat", "places to eat", "somewhere to eat", "eat", "lunch", "dinner", "diner"),
            EATING, PoiCategory.FOOD_DRINK
        ),
        Kind(
            "Fast food", listOf("fast food", "drive thru", "drive through"),
            mapOf("amenity" to listOf("fast_food")), PoiCategory.FOOD_DRINK,
            listOf(
                "mcdonald", "whataburger", "wendy", "burgerking", "tacobell", "sonic", "chickfila", "subway", "popeyes", "kfc",
                "raisingcane", "pandaexpress", "jackinthebox", "arby", "wingstop", "dairyqueen", "chipotle", "fiveguys"
            )
        ),
        Kind(
            "Coffee shop", listOf("coffee", "coffee shop", "cafe", "coffee house", "espresso"),
            mapOf("amenity" to listOf("cafe"), "shop" to listOf("coffee")), PoiCategory.FOOD_DRINK,
            listOf("coffee", "starbucks", "espresso", "dutchbros", "dunkin", "roaster")
        ),
        cuisine("Pizza", "pizza", listOf("pizza", "domino", "papajohn", "littlecaesars"), "pizza", "pizza place", "pizzeria"),
        cuisine("Burgers", "burger", listOf("burger", "whataburger", "mcdonald", "wendy", "fiveguys", "innout"), "burger", "burger place", "hamburger"),
        cuisine("Mexican food", "mexican|tex-mex|taco", listOf("taco", "taqueria", "mexican", "chuy"), "taco", "mexican", "mexican food", "mexican restaurant", "taco place", "tex mex"),
        cuisine("Barbecue", "barbecue|bbq", listOf("bbq", "barbecue", "barbeque", "smokehouse", "rudy"), "bbq", "barbecue", "barbeque"),
        cuisine("Chinese food", "chinese", listOf("china", "chinese", "panda", "wok"), "chinese", "chinese food", "chinese restaurant"),
        cuisine("Sushi", "sushi|japanese", listOf("sushi", "japanese", "hibachi"), "sushi", "japanese food", "japanese restaurant"),
        cuisine("Italian food", "italian", listOf("italian", "olivegarden", "trattoria"), "italian", "italian food", "italian restaurant"),
        cuisine("Sandwiches", "sandwich", listOf("sandwich", "subway", "jerseymike", "jimmyjohn", "firehousesubs", "deli"), "sandwich", "sandwich shop", "sub shop", "deli"),
        cuisine("Breakfast", "breakfast|pancake|brunch", listOf("breakfast", "ihop", "denny", "wafflehouse", "pancake", "crackerbarrel"), "breakfast", "brunch"),
        Kind(
            "Ice cream", listOf("ice cream", "ice cream shop", "frozen yogurt"),
            mapOf("amenity" to listOf("ice_cream"), "shop" to listOf("ice_cream")), PoiCategory.FOOD_DRINK,
            listOf("icecream", "creamery", "baskinrobbins", "coldstone", "marbleslab", "amys")
        ),
        Kind(
            "Bakery", listOf("bakery", "donut", "doughnut", "donut shop"),
            mapOf("shop" to listOf("bakery", "pastry")), PoiCategory.FOOD_DRINK,
            listOf("bakery", "donut", "doughnut", "shipley", "krispykreme", "kolache")
        ),
        Kind(
            "Bar", listOf("bar", "pub", "brewery"),
            mapOf("amenity" to listOf("bar", "pub", "biergarten"), "craft" to listOf("brewery")), PoiCategory.FOOD_DRINK,
            listOf("bar", "pub", "tavern", "brewery", "brewing", "taproom", "saloon")
        ),
        Kind(
            "Grocery store", listOf("grocery", "grocery store", "supermarket", "food store"),
            mapOf("shop" to listOf("supermarket", "grocery")), PoiCategory.SHOPPING,
            listOf("heb", "walmart", "kroger", "aldi", "wholefoods", "traderjoe", "randalls", "sprouts", "grocery", "supermarket", "costco", "samsclub", "publix", "safeway")
        ),
        Kind(
            "Convenience store", listOf("convenience store", "corner store"),
            mapOf("shop" to listOf("convenience")), PoiCategory.SHOPPING,
            listOf("7eleven", "circlek", "bucee", "wawa", "sheetz", "quiktrip", "convenience", "foodmart")
        ),
        Kind(
            "Store", listOf("store", "shop", "shopping"),
            mapOf("shop" to listOf("supermarket", "convenience", "department_store", "mall", "variety_store", "wholesale", "general", "hardware", "doityourself", "electronics", "clothes")),
            PoiCategory.SHOPPING
        ),
        Kind("Mall", listOf("mall", "shopping mall", "shopping center"), mapOf("shop" to listOf("mall")), PoiCategory.SHOPPING, listOf("mall", "outlet")),
        Kind(
            "Hardware store", listOf("hardware store", "hardware", "home improvement"),
            mapOf("shop" to listOf("hardware", "doityourself")), PoiCategory.SHOPPING,
            listOf("homedepot", "thehomedepot", "lowe", "ace", "hardware", "harborfreight")
        ),
        Kind(
            "Auto parts", listOf("auto part", "auto parts store", "car part", "car parts store", "part store"),
            mapOf("shop" to listOf("car_parts")), PoiCategory.AUTO_PARTS,
            listOf("autozone", "oreilly", "advanceauto", "napa", "autoparts", "parts")
        ),
        Kind(
            "Auto repair", listOf("mechanic", "auto repair", "car repair", "auto shop", "repair shop", "oil change", "body shop"),
            mapOf("shop" to listOf("car_repair")), PoiCategory.AUTO_PARTS,
            listOf("repair", "mechanic", "automotive", "jiffylube", "valvoline", "firestone", "service", "collision", "lube", "oil")
        ),
        Kind(
            "Tire shop", listOf("tire", "tire shop", "tyre", "tire store", "flat tire"),
            mapOf("shop" to listOf("tyres")), PoiCategory.AUTO_PARTS, listOf("tire", "tyre", "firestone", "goodyear", "ntb")
        ),
        Kind("Car wash", listOf("car wash", "carwash"), mapOf("amenity" to listOf("car_wash")), PoiCategory.AUTO_PARTS, listOf("wash", "carwash")),
        Kind(
            "Pharmacy", listOf("pharmacy", "drug store", "drugstore"),
            mapOf("amenity" to listOf("pharmacy")), PoiCategory.HEALTH, listOf("pharmacy", "cvs", "walgreens", "riteaid", "drug")
        ),
        Kind(
            "Hospital", listOf("hospital", "emergency room"),
            mapOf("amenity" to listOf("hospital")), PoiCategory.HEALTH, listOf("hospital", "medicalcenter", "emergency")
        ),
        Kind(
            "Clinic", listOf("clinic", "urgent care", "doctor", "doctors office"),
            mapOf("amenity" to listOf("clinic", "doctors")), PoiCategory.HEALTH,
            listOf("clinic", "urgent", "family", "pediatric", "doctor", "care")
        ),
        Kind("Hotel", listOf("hotel", "motel", "place to stay", "lodging"), mapOf("tourism" to listOf("hotel", "motel", "guest_house"))),
        Kind("Parking", listOf("parking", "parking lot", "parking garage"), mapOf("amenity" to listOf("parking"))),
        Kind("Restroom", listOf("restroom", "bathroom", "toilet", "public restroom"), mapOf("amenity" to listOf("toilets"))),
        Kind("Rest area", listOf("rest area", "rest stop", "truck stop"), mapOf("highway" to listOf("rest_area", "services"))),
        Kind("ATM", listOf("atm", "cash machine"), mapOf("amenity" to listOf("atm"))),
        Kind("Bank", listOf("bank", "credit union"), mapOf("amenity" to listOf("bank"))),
        Kind("Gym", listOf("gym", "fitness center"), mapOf("leisure" to listOf("fitness_centre"))),
        Kind("Park", listOf("park", "playground"), mapOf("leisure" to listOf("park", "playground"))),
        Kind("Library", listOf("library"), mapOf("amenity" to listOf("library"))),
        Kind("Post office", listOf("post office"), mapOf("amenity" to listOf("post_office"))),
        Kind("Movie theater", listOf("movie theater", "movie theatre", "movie", "cinema"), mapOf("amenity" to listOf("cinema"))),
        Kind("Hair salon", listOf("hair salon", "haircut", "barber", "barber shop", "barbershop"), mapOf("shop" to listOf("hairdresser", "barber"))),
        Kind("Laundromat", listOf("laundromat", "laundry"), mapOf("shop" to listOf("laundry")))
    )

    private val byWord: Map<String, Kind> = buildMap {
        for (k in KINDS) for (w in k.words) putIfAbsent(w, k)
    }

    private val leadIn = Regex("^(?:(?:find|show|get|take|me|to|a|an|the|some|any|nearest|closest|nearby|local|good)\\s+)+")
    private val nearMe = Regex("\\s+(?:near me|near by|nearby|near here|around me|around here|close by|close to me|closest|nearest)$")

    /**
     * The type of place [query] asks for, or null when it names a place, a town or an address.
     * Plurals, "near me", "nearest ..." and a small typo in a longer word are understood, and
     * "gas sta" already counts while "gas station" is being typed.
     */
    fun of(query: String): Kind? {
        val q = query.lowercase(Locale.US)
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()
            .replace(nearMe, "")
            .replace(leadIn, "")
            .trim()
        if (q.length < 2) return null
        byWord[q]?.let { return it }
        for (s in singulars(q)) byWord[s]?.let { return it }
        if (q.length < 5) return null
        // Part way through the second word: "gas sta", "fast fo".
        if (' ' in q) byWord.entries.firstOrNull { it.key.startsWith(q) }?.let { return it.value }
        // A slip in a longer word ("resturant"), unless it is how a known chain's name starts.
        val key = LocalPlaceIndex.normalize(q)
        if (FuzzyPlaceMatcher.COMMON_BRANDS.any { LocalPlaceIndex.normalize(it).startsWith(key) }) return null
        val wordCount = q.count { it == ' ' }
        val forms = singulars(q) + q
        return byWord.entries.firstOrNull { (w, _) ->
            w.length >= 6 && w[0] == q[0] && w.count { it == ' ' } == wordCount && forms.any { FuzzyPlaceMatcher.distance(it, w) == 1 }
        }?.value
    }

    /** What [q] could be the plural of: "movies" gives "movie" and "movy", "gas" gives "ga". */
    private fun singulars(q: String): List<String> = buildList {
        if (q.endsWith("s") && !q.endsWith("ss")) add(q.dropLast(1))
        if (q.endsWith("ies")) add(q.dropLast(3) + "y")
        if (q.endsWith("ches") || q.endsWith("shes")) add(q.dropLast(2))
    }

    /** True when [name], or one of its words, starts with [hint] (a normalized word or run-together name). */
    private fun nameHas(name: String, hint: String): Boolean {
        // Two or three letters ("ev", "bar", "ace") must be a whole word: "Everett's" is no charger.
        val words = name.split(' ', '/', '&').map { LocalPlaceIndex.normalize(it) }.filter { it.isNotEmpty() }
        if (hint.length <= 3) return words.any { it == hint }
        return words.indices.any { i -> words.drop(i).joinToString("").startsWith(hint) }
    }

    /**
     * The OpenStreetMap (Overpass) query for places of [kind] within [radiusMeters]. Kept to
     * places people can use: private parking lots and restrooms are left out.
     */
    fun overpassQuery(kind: Kind, lat: Double, lng: Double, radiusMeters: Int): String {
        val around = String.format(Locale.US, "(around:%d,%.5f,%.5f)", radiusMeters, lat, lng)
        val parts = kind.tags.entries.flatMap { (key, values) ->
            val tag = "[\"$key\"~\"^(${values.joinToString("|")})$\"]"
            if (kind.cuisine == null) {
                listOf("nwr$around$tag[\"access\"!~\"^(private|no)$\"];")
            } else {
                listOf(
                    "nwr$around$tag[\"cuisine\"~\"${kind.cuisine}\",i];",
                    "nwr$around$tag[\"name\"~\"${kind.cuisine}\",i];"
                )
            }
        }
        return "[out:json][timeout:8];(${parts.joinToString("")});out tags center $MAX_ANSWERS;"
    }

    /** Photon's "osm_tag" filters for [kind], or none when tags alone can't tell (kinds of food). */
    fun photonTags(kind: Kind): List<String> =
        if (kind.cuisine != null) emptyList() else kind.tags.flatMap { (key, values) -> values.map { "$key:$it" } }

    /**
     * [places] closest to [lat],[lng] first, each place once. Unlike a search by name, neighbours
     * in one shopping center are kept apart: two rows are the same place only when their names agree
     * or one of them has no name of its own.
     */
    fun closestFirst(kind: Kind, places: List<DestinationSuggestion>, lat: Double, lng: Double): List<DestinationSuggestion> {
        val out = ArrayList<DestinationSuggestion>()
        for (item in places.sortedBy { NearbyAlerts.distanceMeters(lat, lng, it.lat, it.lng) }) {
            val i = out.indexOfFirst { samePlace(kind, it, item) }
            when {
                i < 0 -> out += item
                // Keep whichever row says more: a real name, then a street address.
                isUnnamed(kind, out[i]) && !isUnnamed(kind, item) -> out[i] = item
                !hasAddress(out[i]) && hasAddress(item) && !isUnnamed(kind, item) ->
                    out[i] = out[i].copy(displayName = item.displayName)
            }
        }
        return out
    }

    private fun isUnnamed(kind: Kind, s: DestinationSuggestion) = s.shortName == kind.label
    private fun hasAddress(s: DestinationSuggestion) = s.displayName.any { it.isDigit() } && s.displayName != s.shortName

    private fun samePlace(kind: Kind, a: DestinationSuggestion, b: DestinationSuggestion): Boolean {
        val meters = NearbyAlerts.distanceMeters(a.lat, a.lng, b.lat, b.lng)
        if (meters > 150.0) return false
        if (isUnnamed(kind, a) || isUnnamed(kind, b)) return meters < 60.0
        val x = LocalPlaceIndex.normalize(a.shortName)
        val y = LocalPlaceIndex.normalize(b.shortName)
        return x.startsWith(y) || y.startsWith(x)
    }

    /** Circles searched in turn until enough places are found, so a busy area stays quick. */
    val RADII_METERS = listOf(2_500, 8_000, 25_000)
    const val ENOUGH = 8
    private const val MAX_ANSWERS = 400
}
