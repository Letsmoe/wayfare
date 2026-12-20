package dev.letsmoe.wayfare.nostr

import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Exponential delays for retrying: [initial], doubling up to [max], each scaled by a random factor
 * of up to ±[jitter] so many phones that lost a relay together do not return together.
 */
public class Backoff(
    private val initial: Duration = 1.seconds,
    private val max: Duration = 60.seconds,
    private val jitter: Double = 0.2,
    private val random: Random = Random.Default,
) {
    /** The delay before retry number [attempt], counting from 0. */
    public fun delayFor(attempt: Int): Duration {
        val doublings = attempt.coerceIn(0, MAX_DOUBLINGS)
        val base = minOf(max, initial * (1L shl doublings).toDouble())
        return base * (1.0 + jitter * (random.nextDouble() * 2 - 1))
    }

    private companion object {
        // Past this the delay is capped by max anyway; the cap keeps the shift from overflowing.
        const val MAX_DOUBLINGS = 20
    }
}
