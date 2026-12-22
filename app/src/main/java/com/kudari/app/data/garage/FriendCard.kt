package com.kudari.app.data.garage

/** How shiny a card is. Each finish unlocks at a level, so a shiny card has been earned. */
enum class CardFinish(val key: String, val label: String, val fromLevel: Int) {
    PLAIN("plain", "Plain", 1),
    FOIL("foil", "Foil", 25),
    HOLO("holo", "Holofoil", 50);

    companion object {
        /** The shiniest finish a car on [level] has unlocked. */
        fun unlockedAt(level: Int): CardFinish = entries.last { level >= it.fromLevel }

        fun fromKey(key: String?): CardFinish? = entries.firstOrNull { it.key == key }
    }
}

/** How rare a card is, from the car's level. [color] is ARGB. */
enum class CardRarity(val fromLevel: Int, val label: String, val color: Long) {
    STOCK(1, "Stock", 0xFFA1A1AA),
    STREET(10, "Street", 0xFF4ADE80),
    SPORT(25, "Sport", 0xFF38BDF8),
    RACE(50, "Race", 0xFFC084FC),
    LEGEND(75, "Legend", 0xFFFBBF24);

    /** One to five stars. */
    val stars: Int get() = ordinal + 1

    companion object {
        fun of(level: Int): CardRarity = entries.last { level >= it.fromLevel }
    }
}

/** A number a card can show. [code] is what the QR code carries, so it must never change. */
enum class CardStat(val code: Int) {
    DRIVES(1),
    /** In meters, so each phone shows it in its own units. */
    DISTANCE(2),
    /** In meters. */
    NEW_ROAD(3);

    companion object {
        fun fromCode(code: Int): CardStat? = entries.firstOrNull { it.code == code }
    }
}

data class CardStatValue(val stat: CardStat, val value: Long)

/** Tells which own picture belongs to a card: its checksum and how many bytes it has. */
data class CardPicture(val checksum: Long, val bytes: Int)

/** Where a handle on a card belongs. [code] is what the QR code carries, so it must never change. */
enum class SocialPlatform(val code: Int, val label: String) {
    INSTAGRAM(1, "Instagram"),
    TIKTOK(2, "TikTok"),
    YOUTUBE(3, "YouTube"),
    X(4, "X"),
    SNAPCHAT(5, "Snapchat"),
    FACEBOOK(6, "Facebook"),
    DISCORD(7, "Discord"),
    TWITCH(8, "Twitch");

    companion object {
        fun fromCode(code: Int): SocialPlatform? = entries.firstOrNull { it.code == code }
        fun fromKey(key: String?): SocialPlatform? = entries.firstOrNull { it.name == key }
    }
}

/**
 * A social media handle the owner chose to put on their cards. On a friend's card it is only ever
 * shown as text: Kudari never makes a link out of it or opens it.
 */
data class SocialHandle(val platform: SocialPlatform, val handle: String) {
    val text: String get() = "@$handle"

    companion object {
        const val MAX_HANDLE = 32
        private val ALLOWED = Regex("[A-Za-z0-9._-]{1,$MAX_HANDLE}")

        /** The handle in what the driver typed, with or without an @ or as a profile link. Null when there is none. */
        fun typed(platform: SocialPlatform, raw: String): SocialHandle? =
            read(platform, raw.trim().substringBefore('?').trimEnd('/').substringAfterLast('/').removePrefix("@"))

        /** A handle exactly as it should be. Anything else, such as a link or odd characters, is refused. */
        fun read(platform: SocialPlatform, handle: String): SocialHandle? =
            if (ALLOWED.matches(handle)) SocialHandle(platform, handle) else null
    }
}

/** Which picture of a car friends get: the preset, the own cut-out when [presetKey] is empty, or the real photo. */
data class FriendLook(val presetKey: String, val sendsPhoto: Boolean = false)

/**
 * A car as its owner shares it with a friend, face to face. It holds only what is printed on the
 * card. Where and when the car was driven, its routes and the owner's account are never part of it.
 */
data class FriendCard(
    /** The owner's car id, so scanning a car again updates its card instead of adding another. */
    val id: String,
    /** The name the owner chose for their cards, or empty. */
    val driver: String,
    val carName: String,
    /** The preset the car was made from, or empty for the owner's own picture. */
    val presetKey: String,
    val backgroundKey: String,
    val xp: Int,
    /** What the card shows, in the owner's order. A stat left out was not shared. */
    val stats: List<CardStatValue>,
    val betaTester: Boolean = false,
    val picture: CardPicture? = null,
    /**
     * A small copy of the owner's own background, shown in place of [backgroundKey] once it is here.
     * With no preset and no [picture] it is a photo of the real car, which has no car in front of it.
     */
    val scene: CardPicture? = null,
    /** The finish the owner picked, or empty for the best one unlocked. */
    val finishKey: String = "",
    /** The accent color the owner picked, as RGB, or null for the rarity's own color. */
    val accentRgb: Int? = null,
    /** Only when the owner typed one in. */
    val social: SocialHandle? = null
) {
    val level: Int get() = GarageXp.levelFor(xp)
    val rank: GarageRank get() = GarageXp.rankFor(level)
    val rarity: CardRarity get() = CardRarity.of(level)

    /** The owner's finish, but never one the car has not unlocked. */
    val finish: CardFinish
        get() {
            val unlocked = CardFinish.unlockedAt(level)
            val picked = CardFinish.fromKey(finishKey) ?: return unlocked
            return if (picked <= unlocked) picked else unlocked
        }

    companion object {
        const val MAX_DRIVER = 24

        /** A driver name for a card, or empty. */
        fun cleanDriver(raw: String): String =
            raw.replace(Regex("[<>\\p{Cntrl}]"), " ").trim().take(MAX_DRIVER)

        /** The card for one of the driver's own cars. */
        fun of(
            car: GarageCarEntity,
            progress: GarageCarProgress,
            driver: String,
            betaTester: Boolean,
            picture: CardPicture?,
            style: CarCardStyle = CarCardStyle(),
            social: SocialHandle? = null,
            scene: CardPicture? = null,
            look: FriendLook = FriendLook(car.presetKey)
        ): FriendCard = FriendCard(
            id = car.id,
            driver = cleanDriver(driver),
            carName = GarageRepository.cleanName(car.name),
            presetKey = look.presetKey,
            backgroundKey = GarageBackground.fromKey(car.backgroundKey)
                .let { if (it == GarageBackground.OWN) GarageBackground.shared(style.scene.key) else it }.key,
            xp = progress.xp,
            stats = style.stats.map { stat ->
                CardStatValue(
                    stat,
                    when (stat) {
                        CardStat.DISTANCE -> (progress.miles * METERS_PER_MILE).toLong()
                        CardStat.DRIVES -> progress.drives.toLong()
                        CardStat.NEW_ROAD -> (progress.newRoadMiles * METERS_PER_MILE).toLong()
                    }
                )
            },
            betaTester = betaTester,
            picture = picture,
            scene = scene.takeIf { look.sendsPhoto || style.sendsOwnScene(car) },
            finishKey = style.finish?.key.orEmpty(),
            accentRgb = style.scheme?.let { (it.onDark and 0xFFFFFF).toInt() },
            social = social
        )

        const val METERS_PER_MILE = 1609.344
    }
}
