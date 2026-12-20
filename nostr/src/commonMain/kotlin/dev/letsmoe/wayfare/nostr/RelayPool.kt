package dev.letsmoe.wayfare.nostr

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Several relays used as one: publish to all, subscribe on all with duplicates removed, and fetch
 * history from all and merge it.
 *
 * Connections start immediately and live in [scope]. Redundancy is the point: a relay that is down,
 * slow or silently dropping events is covered by the others.
 */
public class RelayPool(
    urls: List<String>,
    transport: RelayTransport,
    scope: CoroutineScope,
    private val config: RelayConfig = RelayConfig(),
) {
    private val connections: Map<String, RelayConnection> =
        urls.distinct().associateWith { RelayConnection(it, transport, scope, config) }

    /** The relays of this pool. */
    public val urls: List<String> get() = connections.keys.toList()

    /** The connection to one relay, for status display. Null if [url] is not in the pool. */
    public fun connection(url: String): RelayConnection? = connections[url]

    /** Disconnects from every relay. */
    public fun close() {
        connections.values.forEach { it.close() }
    }

    /** Publishes [event] to every relay at once and reports each relay's answer. */
    public suspend fun publish(event: NostrEvent): PublishResult =
        coroutineScope {
            val outcomes = connections.map { (url, connection) -> async { url to connection.publish(event) } }
            PublishResult(outcomes.awaitAll().toMap())
        }

    /** Publishes [event] to one relay of the pool; the outbox uses this to retry relay by relay. */
    public suspend fun publishTo(
        url: String,
        event: NostrEvent,
    ): RelayOutcome = connections[url]?.publish(event) ?: RelayOutcome.Unavailable("$url is not part of this pool")

    /**
     * Live events matching [filters], from all relays, each event once. Stored events the relays
     * already have arrive first. A relay that ends the subscription is dropped from it; the rest carry on.
     * Events with a wrong id or signature are discarded.
     */
    public fun subscribe(filters: List<Filter>): Flow<NostrEvent> =
        flow {
            val seen = SeenIds()
            val streams =
                connections.values.map {
                    it.subscribe(filters).filterIsInstance<RelayFrame.Event>().map { frame ->
                        frame.event
                    }
                }
            merge(*streams.toTypedArray()).collect { event ->
                if (isTrustworthy(event) && seen.add(event.id)) emit(event)
            }
        }

    /**
     * Everything matching [filter] that the relays have stored, merged and deduplicated, oldest first.
     * Each relay is queried in pages of [RelayConfig.pageSize], walking back in time with `until`
     * as long as pages come back full. A relay that cannot be reached in time contributes nothing.
     */
    public suspend fun fetch(filter: Filter): List<NostrEvent> =
        coroutineScope {
            val perRelay = connections.values.map { connection -> async { fetchAll(connection, filter) } }
            perRelay
                .awaitAll()
                .flatten()
                .distinctBy { it.id }
                .sortedWith(compareBy({ it.createdAt }, { it.id }))
        }

    private suspend fun fetchAll(
        connection: RelayConnection,
        filter: Filter,
    ): List<NostrEvent> {
        val collected = LinkedHashMap<String, NostrEvent>()
        var until = filter.until
        var more = true
        while (more) {
            val page = fetchPage(connection, filter.copy(until = until, limit = config.pageSize))
            val hadNewEvents = page?.any { it.id !in collected } == true
            page?.forEach { collected[it.id] = it }
            val next = page?.let { nextUntil(it, hadNewEvents, filter.since) }
            more = next != null
            until = next ?: until
        }
        return collected.values.toList()
    }

    /**
     * Where the next page starts, or null if this was the last. A page that is not full is the last. The
     * boundary is inclusive, so events sharing the oldest second come again and are ignored; but a page
     * with nothing new means a whole page of one second, which cannot be paged through, so step past it.
     */
    private fun nextUntil(
        page: List<NostrEvent>,
        hadNewEvents: Boolean,
        since: Long?,
    ): Long? {
        if (page.size < config.pageSize) return null
        val oldest = page.minOf { it.createdAt }
        return (if (hadNewEvents) oldest else oldest - 1).takeIf { since == null || it >= since }
    }

    private suspend fun fetchPage(
        connection: RelayConnection,
        filter: Filter,
    ): List<NostrEvent>? =
        withTimeoutOrNull(config.fetchTimeout) {
            val page = mutableListOf<NostrEvent>()
            connection
                .subscribe(listOf(filter))
                .takeWhile {
                    it !is RelayFrame.EndOfStoredEvents &&
                        it !is RelayFrame.Closed
                }.collect { frame ->
                    if (frame is RelayFrame.Event && isTrustworthy(frame.event)) {
                        page
                            .add(frame.event)
                    }
                }
            page
        }

    private fun isTrustworthy(event: NostrEvent): Boolean = !config.verifyIncoming || event.verify()
}
