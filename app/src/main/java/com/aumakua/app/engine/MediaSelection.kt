package com.aumakua.app.engine

/** Empty selection deliberately means all. Nonempty invalid selections never expand to all. */
object MediaSelection {
    fun items(items: List<MediaItem>, selected: Set<Int>): List<MediaItem> = items
        .filter { selected.isEmpty() || it.index in selected }
        .mapIndexed { i, item -> item.copy(index = i + 1) }
}
