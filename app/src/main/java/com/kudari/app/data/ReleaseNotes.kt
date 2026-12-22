package com.kudari.app.data

import org.json.JSONArray

/**
 * What one or more releases changed, split the way drivers read it: new features and bug fixes.
 * CI writes each GitHub release body as Markdown with "## New features" and "## Bug fixes"
 * sections (see .github/scripts/release-notes.sh); lines outside those sections land in [other].
 */
data class ReleaseNotes(
    val features: List<String> = emptyList(),
    val fixes: List<String> = emptyList(),
    val other: List<String> = emptyList()
) {
    val isEmpty: Boolean get() = features.isEmpty() && fixes.isEmpty() && other.isEmpty()

    /** This release's notes followed by [older]'s, without repeating a line. */
    operator fun plus(older: ReleaseNotes) = ReleaseNotes(
        features = (features + older.features).distinct(),
        fixes = (fixes + older.fixes).distinct(),
        other = (other + older.other).distinct()
    )

    companion object {
        private enum class Section { FEATURES, FIXES, OTHER }

        private val BULLET = Regex("""^\s*(?:[-*+•]|\d+[.)])\s+""")

        /** Reads a release body. Unknown headings and loose text are kept under [other]. */
        fun parse(body: String?): ReleaseNotes {
            if (body.isNullOrBlank()) return ReleaseNotes()
            val features = mutableListOf<String>()
            val fixes = mutableListOf<String>()
            val other = mutableListOf<String>()
            var section = Section.OTHER
            for (raw in body.lines()) {
                val line = raw.trim()
                if (line.isEmpty()) continue
                // GitHub's generated footer, not something a driver needs.
                if (line.startsWith("**Full Changelog**", ignoreCase = true)) continue
                val heading = headingText(line)
                if (heading != null) {
                    section = sectionFor(heading)
                    continue
                }
                val text = clean(line.replace(BULLET, ""))
                if (text.isEmpty()) continue
                when (section) {
                    Section.FEATURES -> features += text
                    Section.FIXES -> fixes += text
                    Section.OTHER -> other += text
                }
            }
            return ReleaseNotes(features.distinct(), fixes.distinct(), other.distinct())
        }

        /** "## Bug fixes", "**New features**" or "Bug fixes:" → the heading's words; else null. */
        private fun headingText(line: String): String? = when {
            line.startsWith("#") -> line.trimStart('#').trim()
            line.length > 4 && line.startsWith("**") && line.endsWith("**") -> line.trim('*').trim()
            line.endsWith(":") && !BULLET.containsMatchIn(line) && line.length <= 40 -> line.dropLast(1).trim()
            else -> null
        }

        private fun sectionFor(heading: String): Section {
            val h = heading.lowercase()
            return when {
                "fix" in h || "bug" in h -> Section.FIXES
                "feature" in h || "new" in h || "added" in h -> Section.FEATURES
                else -> Section.OTHER
            }
        }

        /** Drops Markdown emphasis and a trailing pull request number such as "(#83)". */
        private fun clean(text: String): String = text
            .replace(Regex("""\s*\(#\d+\)\s*$"""), "")
            .replace("**", "")
            .replace("`", "")
            .trim()
    }
}

/** One published Kudari release, as listed in Settings > About > Past updates. */
data class ReleaseEntry(
    val versionCode: Int,
    val versionName: String,
    /** ISO-8601 time GitHub published it, e.g. "2026-12-08T18:57:45Z"; empty if unknown. */
    val publishedAt: String,
    val notes: ReleaseNotes
) {
    /** "2026-12-08", or empty. */
    val publishedDate: String get() = publishedAt.take(10)
}

object ReleaseHistory {
    /** Reads GitHub's release list, newest first, skipping drafts, pre-releases and odd tags. */
    fun parse(json: String): List<ReleaseEntry> {
        val array = JSONArray(json)
        val entries = mutableListOf<ReleaseEntry>()
        for (i in 0 until array.length()) {
            val release = array.optJSONObject(i) ?: continue
            if (release.optBoolean("draft") || release.optBoolean("prerelease")) continue
            val tag = release.optString("tag_name")
            val code = AppUpdater.versionCodeFromTag(tag) ?: continue
            val body = if (release.isNull("body")) null else release.optString("body")
            val published = if (release.isNull("published_at")) "" else release.optString("published_at")
            entries += ReleaseEntry(code, AppUpdater.versionNameOf(release), published, ReleaseNotes.parse(body))
        }
        return entries.sortedByDescending { it.versionCode }
    }

    /** Releases after [fromExclusive] up to and including [toInclusive], newest first. */
    fun between(entries: List<ReleaseEntry>, fromExclusive: Int, toInclusive: Int): List<ReleaseEntry> =
        entries.filter { it.versionCode in (fromExclusive + 1)..toInclusive }.sortedByDescending { it.versionCode }

    /** Every change in [entries] in one list, newest release's lines first. */
    fun combined(entries: List<ReleaseEntry>): ReleaseNotes =
        entries.sortedByDescending { it.versionCode }.fold(ReleaseNotes()) { acc, e -> acc + e.notes }

    /**
     * Whether to show "What's new" on this start. Yes once per new build, after an update only:
     * never on a fresh install. [lastSeen] is 0 when this feature has never run on the device,
     * so [wasUpdated] (the package was replaced since it was first installed) decides then.
     */
    fun shouldShowWhatsNew(current: Int, lastSeen: Int, wasUpdated: Boolean): Boolean =
        current > lastSeen && (lastSeen > 0 || wasUpdated)

    /** The release range "What's new" covers: everything since [lastSeen], or just this build. */
    fun whatsNewFrom(current: Int, lastSeen: Int): Int = if (lastSeen in 1 until current) lastSeen else current - 1
}
