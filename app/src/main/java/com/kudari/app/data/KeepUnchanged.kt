package com.kudari.app.data

/**
 * Turns a list of short [Row]s into full items, and loads only the items whose row changed since
 * last time. A drive being recorded is saved every few seconds, and that must not read every other
 * saved drive again.
 */
internal class KeepUnchanged<Row, Item>(
    private val idOf: (Row) -> String,
    /** Loads the full items with these ids, by id. One that is gone by now is left out. */
    private val load: suspend (List<String>) -> Map<String, Item>
) {
    private var kept: Map<String, Pair<Row, Item>> = emptyMap()

    suspend fun of(rows: List<Row>): List<Item> {
        val changed = rows.filter { kept[idOf(it)]?.first != it }.map(idOf)
        val loaded = if (changed.isEmpty()) emptyMap() else load(changed)
        val next = LinkedHashMap<String, Pair<Row, Item>>()
        rows.forEach { row ->
            val id = idOf(row)
            val item = loaded[id] ?: kept[id]?.takeIf { it.first == row }?.second ?: return@forEach
            next[id] = row to item
        }
        kept = next
        return next.values.map { it.second }
    }
}
