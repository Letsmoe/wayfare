package dev.letsmoe.wayfare.nostr

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The kind of every Wayfare outer event: a regular-range kind (stored by relays, one per event),
 * not used by any NIP at the time of writing. See DECISIONS.md for how it was picked.
 */
public const val WAYFARE_KIND: Int = 4247

/** How long relays that honor NIP-40 keep an event: 30 days. */
public const val EXPIRATION_SECONDS: Long = 30L * 24 * 3600

private const val FORMAT_VERSION = 1

/** An inner event recovered by [Envelope.open], and whether it was addressed to a team. */
public data class OpenedEvent(
    val event: NostrEvent,
    val teamScoped: Boolean,
)

/** What sits inside the game-encrypted layer: either the inner event itself or a team ciphertext. */
@Serializable
private data class Layer(
    @SerialName("v") val version: Int = FORMAT_VERSION,
    val event: NostrEvent? = null,
    val team: String? = null,
)

/**
 * Wraps signed inner events for relays and unwraps them again.
 *
 * Relays see only the outer event: a throwaway author, [WAYFARE_KIND], an hourly tag and
 * ciphertext. The inner event, signed by the player's identity key, is NIP-44 encrypted with the
 * game key; team-scoped events are encrypted with the team key first, so other teams (and
 * relays) cannot tell how many teams there are.
 */
public object Envelope {
    /**
     * Seals [inner] for the game, published at [now] (epoch seconds). With [team], the event is first
     * encrypted for that team so only its members can read it, though everyone in the game can
     * relay it. The outer event is signed with a fresh random key.
     */
    public fun seal(
        inner: NostrEvent,
        game: GameKeys,
        team: TeamKeys? = null,
        now: Long,
    ): NostrEvent {
        val layer =
            if (team == null) {
                Layer(event = inner)
            } else {
                Layer(team = Nip44.encrypt(inner.toJson(), team.encryptionKey))
            }
        val content = Nip44.encrypt(wireJson.encodeToString(Layer.serializer(), layer), game.encryptionKey)
        val tags =
            listOf(
                listOf("h", windowTag(game, windowIndex(now))),
                listOf("expiration", (now + EXPIRATION_SECONDS).toString()),
            )
        return NostrEvent.sign(KeyPair.generate(), createdAt = now, kind = WAYFARE_KIND, tags = tags, content = content)
    }

    /**
     * Opens [outer] with the game key and, for team-scoped events, the first of [teams] that can
     * read it. Returns null when the event is not for this game, is for a team not in [teams], is
     * damaged, or its inner signature does not verify; callers have nothing useful to do with the
     * difference, so there is none to report.
     */
    public fun open(
        outer: NostrEvent,
        game: GameKeys,
        teams: Collection<TeamKeys> = emptyList(),
    ): OpenedEvent? {
        val layer = outer.takeIf { it.kind == WAYFARE_KIND }?.let { decryptLayer(it, game) }
        val opened =
            when {
                layer == null || layer.version != FORMAT_VERSION -> null
                layer.event != null -> OpenedEvent(layer.event, teamScoped = false)
                layer.team != null -> openTeamLayer(layer.team, teams)
                else -> null
            }
        // The inner signature is what authenticates the player; everyone with the game key could forge the rest.
        return opened?.takeIf { it.event.verify() }
    }

    private fun decryptLayer(
        outer: NostrEvent,
        game: GameKeys,
    ): Layer? =
        catching {
            wireJson.decodeFromString(Layer.serializer(), Nip44.decrypt(outer.content, game.encryptionKey))
        }.getOrNull()

    /** Tries each team key; a team's ciphertext fails authentication under any key but its own. */
    private fun openTeamLayer(
        ciphertext: String,
        teams: Collection<TeamKeys>,
    ): OpenedEvent? {
        val json =
            teams.firstNotNullOfOrNull { team ->
                catching { Nip44.decrypt(ciphertext, team.encryptionKey) }.getOrNull()
            }
        val inner = json?.let { catching { NostrEvent.fromJson(it) }.getOrNull() }
        return inner?.let { OpenedEvent(it, teamScoped = true) }
    }
}
