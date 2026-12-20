package dev.letsmoe.wayfare.engine

/**
 * Stamps this device's events so that the total order stays close to real time and still
 * respects causality: a new stamp is later than the wall clock's reading and later than every
 * stamp this device has seen. An offline player's actions therefore keep their real time, which
 * is what "who claimed the region first" should mean in a real-world game.
 *
 * [wallClock] should already be corrected against network time; the clock only orders.
 */
public class HybridClock(
    private val wallClock: () -> Long,
) {
    private var last = Hlc(0, 0)

    /** A stamp for a new local event. */
    public fun next(): Hlc {
        val now = wallClock()
        last = if (now > last.millis) Hlc(now, 0) else Hlc(last.millis, last.counter + 1)
        return last
    }

    /** Records a stamp seen on another device's event, so later local stamps come after it. */
    public fun observe(remote: Hlc) {
        if (remote > last) last = remote
    }

    /** The latest stamp issued or observed. */
    public val latest: Hlc get() = last
}
