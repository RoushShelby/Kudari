package com.kudari.app.ui.theme

/**
 * Three seed colors (packed ARGB) that a full Material 3 color scheme is generated from.
 * Used for both the "wallpaper photo" palette and the user's own custom palette.
 */
data class SeedPalette(
    val primary: Int,
    val secondary: Int,
    val tertiary: Int
) {
    fun encode(): String = listOf(primary, secondary, tertiary).joinToString(",")

    companion object {
        /** Kudari's own rally orange / amber / green, used as the starting custom palette. */
        val KudariDefault = SeedPalette(
            primary = 0xFFEA580C.toInt(),
            secondary = 0xFFD97706.toInt(),
            tertiary = 0xFF16A34A.toInt()
        )

        fun decode(raw: String?): SeedPalette? {
            val parts = raw?.split(",")?.mapNotNull { it.trim().toIntOrNull() } ?: return null
            if (parts.size != 3) return null
            return SeedPalette(parts[0], parts[1], parts[2])
        }

        /** Picks primary/secondary/tertiary seeds from colors extracted out of a photo. */
        fun fromExtracted(colors: List<Int>): SeedPalette? {
            if (colors.isEmpty()) return null
            val primary = colors.first()
            val pHue = ColorMath.toHsl(primary)[0]
            val secondary = colors.drop(1).firstOrNull() ?: shiftHue(primary, 0f, satScale = 0.55f)
            val tertiary = colors.drop(1)
                .filter { it != secondary }
                .maxByOrNull { ColorMath.hueDistance(ColorMath.toHsl(it)[0], pHue) }
                ?: shiftHue(primary, 60f, satScale = 1f)
            return SeedPalette(primary, secondary, tertiary)
        }

        private fun shiftHue(color: Int, degrees: Float, satScale: Float): Int {
            val hsl = ColorMath.toHsl(color)
            return ColorMath.fromHsl(hsl[0] + degrees, (hsl[1] * satScale).coerceIn(0f, 1f), hsl[2])
        }
    }
}

/** Every Material 3 color role, as packed ARGB ints. Built from a [SeedPalette]. */
data class SchemeRoles(
    val primary: Int,
    val onPrimary: Int,
    val primaryContainer: Int,
    val onPrimaryContainer: Int,
    val inversePrimary: Int,
    val secondary: Int,
    val onSecondary: Int,
    val secondaryContainer: Int,
    val onSecondaryContainer: Int,
    val tertiary: Int,
    val onTertiary: Int,
    val tertiaryContainer: Int,
    val onTertiaryContainer: Int,
    val background: Int,
    val onBackground: Int,
    val surface: Int,
    val onSurface: Int,
    val surfaceVariant: Int,
    val onSurfaceVariant: Int,
    val inverseSurface: Int,
    val inverseOnSurface: Int,
    val error: Int,
    val onError: Int,
    val errorContainer: Int,
    val onErrorContainer: Int,
    val outline: Int,
    val outlineVariant: Int,
    val surfaceDim: Int,
    val surfaceBright: Int,
    val surfaceContainerLowest: Int,
    val surfaceContainerLow: Int,
    val surfaceContainer: Int,
    val surfaceContainerHigh: Int,
    val surfaceContainerHighest: Int
) {
    companion object {
        /** Generates all roles using the Material 3 tone mapping for light or dark schemes. */
        fun from(seeds: SeedPalette, dark: Boolean): SchemeRoles {
            val p = palette(seeds.primary, minSat = 0f, maxSat = 0.95f)
            val s = palette(seeds.secondary, minSat = 0f, maxSat = 0.6f)
            val t = palette(seeds.tertiary, minSat = 0f, maxSat = 0.9f)
            val pHue = ColorMath.toHsl(seeds.primary)[0]
            val pSat = ColorMath.toHsl(seeds.primary)[1]
            val n = Palette(pHue, (pSat * 0.08f).coerceAtMost(0.06f))
            val nv = Palette(pHue, (pSat * 0.18f).coerceAtMost(0.14f))
            return if (!dark) {
                SchemeRoles(
                    primary = p.tone(40), onPrimary = p.tone(100),
                    primaryContainer = p.tone(90), onPrimaryContainer = p.tone(10),
                    inversePrimary = p.tone(80),
                    secondary = s.tone(40), onSecondary = s.tone(100),
                    secondaryContainer = s.tone(90), onSecondaryContainer = s.tone(10),
                    tertiary = t.tone(40), onTertiary = t.tone(100),
                    tertiaryContainer = t.tone(90), onTertiaryContainer = t.tone(10),
                    background = n.tone(98), onBackground = n.tone(10),
                    surface = n.tone(98), onSurface = n.tone(10),
                    surfaceVariant = nv.tone(90), onSurfaceVariant = nv.tone(30),
                    inverseSurface = n.tone(20), inverseOnSurface = n.tone(95),
                    error = 0xFFB3261E.toInt(), onError = 0xFFFFFFFF.toInt(),
                    errorContainer = 0xFFF9DEDC.toInt(), onErrorContainer = 0xFF410E0B.toInt(),
                    outline = nv.tone(50), outlineVariant = nv.tone(80),
                    surfaceDim = n.tone(87), surfaceBright = n.tone(98),
                    surfaceContainerLowest = n.tone(100), surfaceContainerLow = n.tone(96),
                    surfaceContainer = n.tone(94), surfaceContainerHigh = n.tone(92),
                    surfaceContainerHighest = n.tone(90)
                )
            } else {
                SchemeRoles(
                    primary = p.tone(80), onPrimary = p.tone(20),
                    primaryContainer = p.tone(30), onPrimaryContainer = p.tone(90),
                    inversePrimary = p.tone(40),
                    secondary = s.tone(80), onSecondary = s.tone(20),
                    secondaryContainer = s.tone(30), onSecondaryContainer = s.tone(90),
                    tertiary = t.tone(80), onTertiary = t.tone(20),
                    tertiaryContainer = t.tone(30), onTertiaryContainer = t.tone(90),
                    background = n.tone(6), onBackground = n.tone(90),
                    surface = n.tone(6), onSurface = n.tone(90),
                    surfaceVariant = nv.tone(30), onSurfaceVariant = nv.tone(80),
                    inverseSurface = n.tone(90), inverseOnSurface = n.tone(20),
                    error = 0xFFF2B8B5.toInt(), onError = 0xFF601410.toInt(),
                    errorContainer = 0xFF8C1D18.toInt(), onErrorContainer = 0xFFF9DEDC.toInt(),
                    outline = nv.tone(60), outlineVariant = nv.tone(30),
                    surfaceDim = n.tone(6), surfaceBright = n.tone(24),
                    surfaceContainerLowest = n.tone(4), surfaceContainerLow = n.tone(10),
                    surfaceContainer = n.tone(12), surfaceContainerHigh = n.tone(17),
                    surfaceContainerHighest = n.tone(22)
                )
            }
        }

        private fun palette(seed: Int, minSat: Float, maxSat: Float): Palette {
            val hsl = ColorMath.toHsl(seed)
            return Palette(hsl[0], hsl[1].coerceIn(minSat, maxSat))
        }
    }

    private class Palette(val hue: Float, val sat: Float) {
        private val cache = HashMap<Int, Int>()
        fun tone(t: Int): Int = cache.getOrPut(t) { ColorMath.tone(hue, sat, t) }
    }
}

/**
 * Pulls the dominant, distinct colors out of an image's pixels. Pure Kotlin so it can be unit
 * tested; the Android side only decodes and downsamples the bitmap.
 */
object DominantColorExtractor {

    fun extract(pixels: IntArray, maxColors: Int = 6): List<Int> {
        if (pixels.isEmpty()) return emptyList()
        // Quantize to 4 bits per channel (4096 buckets) and average the real colors in each.
        val counts = IntArray(4096)
        val sumR = LongArray(4096)
        val sumG = LongArray(4096)
        val sumB = LongArray(4096)
        var opaque = 0
        for (px in pixels) {
            if (ColorMath.alpha(px) < 128) continue
            val r = ColorMath.red(px)
            val g = ColorMath.green(px)
            val b = ColorMath.blue(px)
            val key = ((r shr 4) shl 8) or ((g shr 4) shl 4) or (b shr 4)
            counts[key]++
            sumR[key] += r.toLong()
            sumG[key] += g.toLong()
            sumB[key] += b.toLong()
            opaque++
        }
        if (opaque == 0) return emptyList()

        data class Candidate(val color: Int, val count: Int, val hsl: FloatArray, val score: Double)

        val candidates = ArrayList<Candidate>()
        for (key in 0 until 4096) {
            val n = counts[key]
            if (n == 0) continue
            val color = ColorMath.argb(
                (sumR[key] / n).toInt(),
                (sumG[key] / n).toInt(),
                (sumB[key] / n).toInt()
            )
            val hsl = ColorMath.toHsl(color)
            val share = n.toDouble() / opaque
            // Favor colorful, mid-lightness colors; near-black and near-white make poor seeds.
            val lightPenalty = when {
                hsl[2] < 0.1f || hsl[2] > 0.93f -> 0.15
                hsl[2] < 0.2f || hsl[2] > 0.85f -> 0.5
                else -> 1.0
            }
            val score = share * (0.25 + hsl[1]) * lightPenalty
            candidates += Candidate(color, n, hsl, score)
        }

        // Merge neighbouring buckets: greedily take the best color, then skip ones too close to it.
        val picked = ArrayList<Candidate>()
        for (c in candidates.sortedByDescending { it.score }) {
            val tooClose = picked.any { p ->
                val hueGap = ColorMath.hueDistance(p.hsl[0], c.hsl[0])
                val bothGrey = p.hsl[1] < 0.15f && c.hsl[1] < 0.15f
                val lightGap = kotlin.math.abs(p.hsl[2] - c.hsl[2])
                if (bothGrey) lightGap < 0.25f else hueGap < 22f && lightGap < 0.3f
            }
            if (!tooClose) picked += c
            if (picked.size >= maxColors) break
        }
        return picked.map { it.color }
    }
}
