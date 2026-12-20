package dev.letsmoe.wayfare.session

import dev.letsmoe.wayfare.engine.GeoPoint
import dev.letsmoe.wayfare.session.model.FeedEntry
import kotlinx.coroutines.flow.StateFlow

/**
 * What the core needs from the phone it runs on. The Android app implements this; tests and the
 * JVM tools use simple fakes.
 */
public interface DeviceServices {
    /** Milliseconds since the epoch, corrected against network time where the platform can. */
    public fun now(): Long

    /** The latest position fix, or null when there is none (no permission, no signal). */
    public val location: StateFlow<GeoPoint?>

    /** Shows a game event to the player, unless they are looking at that game right now. */
    public fun notify(
        gameId: String,
        gameName: String,
        entry: FeedEntry,
    )

    /**
     * Upcoming timers of a game, to alert the player even if the app is suspended. Replaces the
     * previous list for that game.
     */
    public fun scheduleTimerAlerts(
        gameId: String,
        gameName: String,
        timers: List<TimerAlert>,
    )
}

public data class TimerAlert(
    val id: String,
    val label: String,
    val at: Long,
)

/** Small settings that live outside any game: identity, name, relays. */
public interface Settings {
    /** The player's identity key, created on first launch; the platform keeps it encrypted. */
    public suspend fun identityKey(): ByteArray?

    public suspend fun saveIdentityKey(key: ByteArray)

    public suspend fun name(): String?

    public suspend fun saveName(name: String)

    public suspend fun relays(): List<String>?

    public suspend fun saveRelays(relays: List<String>)
}

/** [Settings] in memory, for tests and the JVM tools. */
public class InMemorySettings : Settings {
    private var identity: ByteArray? = null
    private var name: String? = null
    private var relays: List<String>? = null

    override suspend fun identityKey(): ByteArray? = identity

    override suspend fun saveIdentityKey(key: ByteArray) {
        identity = key.copyOf()
    }

    override suspend fun name(): String? = name

    override suspend fun saveName(name: String) {
        this.name = name
    }

    override suspend fun relays(): List<String>? = relays

    override suspend fun saveRelays(relays: List<String>) {
        this.relays = relays
    }
}
