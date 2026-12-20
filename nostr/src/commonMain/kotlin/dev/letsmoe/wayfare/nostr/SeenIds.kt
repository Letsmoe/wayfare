package dev.letsmoe.wayfare.nostr

/**
 * Remembers the most recent [capacity] event ids so an event that arrives from several relays is
 * delivered once. Old ids are forgotten first; the worst case is delivering a very old duplicate again,
 * which downstream log appends ignore anyway. Not thread-safe; use it from one flow.
 */
internal class SeenIds(
    private val capacity: Int = DEFAULT_CAPACITY,
) {
    private val ids = LinkedHashSet<String>()

    /** True the first time [id] is added, false if it was already remembered. */
    fun add(id: String): Boolean {
        if (!ids.add(id)) return false
        if (ids.size > capacity) ids.remove(ids.first())
        return true
    }

    private companion object {
        const val DEFAULT_CAPACITY = 20_000
    }
}
