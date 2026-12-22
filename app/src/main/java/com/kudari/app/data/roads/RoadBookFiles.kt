package com.kudari.app.data.roads

import java.io.File
import java.io.RandomAccessFile
import kotlin.math.roundToInt

/**
 * The looked-up roads of the saved drives, in plain text files in the app's private storage:
 * `drives.tsv` says which road each part of a drive was on, `ways.tsv` holds those roads' names
 * and shapes, and `whole/` the roads looked up from end to end. All of it can be worked out again
 * from the drives, so nothing here is backed up. Not safe to use from two threads at once.
 */
class RoadBookFiles(private val dir: File) {
    private class Saved(val distanceMeters: Double, val roads: DriveRoads)

    private val drives = LinkedHashMap<String, Saved>()
    private val ways = LinkedHashMap<Long, BookWay>()
    private val whole = LinkedHashMap<Long, WholeRoad>()
    private var loaded = false
    private val checked = HashSet<String>()

    private val drivesFile get() = File(dir, "drives.tsv")
    private val waysFile get() = File(dir, "ways.tsv")
    private val wholeDir get() = File(dir, "whole")

    /** The roads of a drive, unless it got longer since they were looked up. */
    fun roadsOf(driveId: String, distanceMeters: Double): DriveRoads? {
        load()
        return drives[driveId]?.takeIf { it.distanceMeters == distanceMeters }?.roads
    }

    fun way(id: Long): BookWay? {
        load()
        return ways[id]
    }

    fun wholeRoads(): List<WholeRoad> {
        load()
        return whole.values.toList()
    }

    fun save(driveId: String, distanceMeters: Double, roads: DriveRoads, driveWays: List<BookWay>) {
        load()
        dir.mkdirs()
        endLastLine(waysFile)
        endLastLine(drivesFile)
        val newWays = driveWays.filter { it.id !in ways }
        // Ways first: a drive must never point at a road that isn't there.
        if (newWays.isNotEmpty()) waysFile.appendText(newWays.joinToString("") { encode(it) + "\n" })
        newWays.forEach { ways[it.id] = it }
        val saved = Saved(distanceMeters, roads)
        drivesFile.appendText(encode(driveId, saved) + "\n")
        drives[driveId] = saved
    }

    fun saveWhole(road: WholeRoad) {
        load()
        val id = road.ways.minOfOrNull { it.id } ?: return
        wholeDir.mkdirs()
        writeWhole(File(wholeDir, "$id.tsv")) {
            (if (road.goesOn) "goes on" else "whole") + "\n" + road.ways.joinToString("") { encode(it) + "\n" }
        }
        whole[id] = road
    }

    /** Forgets every drive not in [driveIds], and the roads only they were on. */
    fun keepOnly(driveIds: Set<String>) {
        load()
        if (!drives.keys.retainAll(driveIds)) return
        val used = drives.values.flatMapTo(HashSet()) { it.roads.wayByCell.asIterable() }
        ways.keys.retainAll(used)
        val gone = whole.filterValues { road -> road.ways.none { it.id in used } }.keys.toList()
        gone.forEach {
            whole.remove(it)
            File(wholeDir, "$it.tsv").delete()
        }
        dir.mkdirs()
        writeWhole(drivesFile) { drives.entries.joinToString("") { encode(it.key, it.value) + "\n" } }
        writeWhole(waysFile) { ways.values.joinToString("") { encode(it) + "\n" } }
    }

    private fun load() {
        if (loaded) return
        loaded = true
        if (waysFile.isFile) waysFile.forEachLine { line -> decodeWay(line)?.let { ways[it.id] = it } }
        if (drivesFile.isFile) drivesFile.forEachLine { line -> decodeDrive(line)?.let { drives[it.first] = it.second } }
        wholeDir.listFiles()?.forEach { file ->
            val lines = file.readLines()
            val roadWays = lines.drop(1).mapNotNull(::decodeWay)
            if (roadWays.isNotEmpty()) whole[roadWays.minOf { it.id }] = WholeRoad(roadWays, goesOn = lines[0] != "whole")
        }
    }

    /** A crash can leave half a line behind; new lines must not continue it. */
    private fun endLastLine(file: File) {
        if (!checked.add(file.name) || file.length() == 0L) return
        val last = RandomAccessFile(file, "r").use {
            it.seek(it.length() - 1)
            it.read()
        }
        if (last != '\n'.code) file.appendText("\n")
    }

    private fun writeWhole(file: File, text: () -> String) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(text())
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }

    private fun encode(driveId: String, saved: Saved): String {
        val runs = StringBuilder()
        val cells = saved.roads.wayByCell
        var i = 0
        while (i < cells.size) {
            var end = i
            while (end < cells.size && cells[end] == cells[i]) end++
            if (runs.isNotEmpty()) runs.append(' ')
            runs.append(end - i).append('x').append(cells[i])
            i = end
        }
        return listOf(FORMAT, driveId, saved.distanceMeters, if (saved.roads.complete) 1 else 0, runs, END).joinToString("\t")
    }

    /** Null for a line that a crash cut short, or that an older format wrote: it is looked up again. */
    private fun decodeDrive(line: String): Pair<String, Saved>? = runCatching {
        val f = line.split('\t')
        require(f.size == 6 && f[0] == FORMAT && f[5] == END)
        val cells = ArrayList<Long>()
        for (run in f[4].split(' ')) {
            if (run.isEmpty()) continue
            val (count, way) = run.split('x')
            repeat(count.toInt()) { cells += way.toLong() }
        }
        f[1] to Saved(f[2].toDouble(), DriveRoads(cells.toLongArray(), complete = f[3] == "1"))
    }.getOrNull()

    private fun encode(way: BookWay): String {
        val shape = way.lats.indices.joinToString(" ") { "${micro(way.lats[it])},${micro(way.lngs[it])}" }
        return listOf(
            way.id, way.highway, if (way.oneway) 1 else 0, clean(way.name), clean(way.ref),
            way.firstNode, way.lastNode, shape, END
        ).joinToString("\t")
    }

    private fun decodeWay(line: String): BookWay? = runCatching {
        val f = line.split('\t')
        require(f.size == 9 && f[8] == END)
        val shape = f[7].split(' ').map { it.split(',') }
        BookWay(
            id = f[0].toLong(),
            highway = f[1],
            oneway = f[2] == "1",
            name = f[3].ifEmpty { null },
            ref = f[4].ifEmpty { null },
            firstNode = f[5].toLong(),
            lastNode = f[6].toLong(),
            lats = DoubleArray(shape.size) { shape[it][0].toInt() / 1e6 },
            lngs = DoubleArray(shape.size) { shape[it][1].toInt() / 1e6 }
        )
    }.getOrNull()

    private fun micro(degrees: Double): Int = (degrees * 1e6).roundToInt()

    private fun clean(text: String?): String = text.orEmpty().replace(Regex("\\p{Cntrl}"), " ").trim()

    private companion object {
        /** Change this when the matching gets better, so every drive is looked up again. */
        const val FORMAT = "1"
        const val END = "."
    }
}
