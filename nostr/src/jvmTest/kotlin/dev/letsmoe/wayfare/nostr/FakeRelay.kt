package dev.letsmoe.wayfare.nostr

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException

/**
 * A relay that lives in memory and speaks enough NIP-01 and NIP-42 for the client tests: it stores
 * events, answers REQ with stored events then EOSE, pushes new events to live subscriptions, and
 * can be told to misbehave (go offline, drop connections, throttle, demand AUTH).
 */
class FakeRelay(
    val url: String,
) {
    class Session(
        val out: Channel<String> = Channel(Channel.UNLIMITED),
    ) {
        val subscriptions = mutableMapOf<String, List<Filter>>()
        var authenticated = false

        @Volatile var closed = false
    }

    private val sessions = mutableListOf<Session>()
    private val events = LinkedHashMap<String, NostrEvent>()
    private val scriptedReplies = ArrayDeque<Pair<Boolean, String>>()
    val receivedAuthEvents = mutableListOf<NostrEvent>()

    /** How many EVENT messages clients sent, duplicates and rejected ones included. */
    @get:Synchronized var eventMessagesReceived = 0
        private set

    /** The most events one REQ returns, like a relay's `max_limit`. */
    @Volatile var maxLimit = 500

    /** While false, new connections are refused. */
    @Volatile var online = true

    /** When set, clients are challenged on connect and EVENTs are refused until they authenticate. */
    @Volatile var authChallenge: String? = null

    @get:Synchronized val storedEvents: List<NostrEvent> get() = events.values.toList()

    /** How many connections clients have opened over the relay's lifetime. */
    @get:Synchronized var connectionsOpened = 0
        private set

    /** Makes the next EVENT messages answer `OK <accepted> <message>` instead of the normal reply. */
    @Synchronized
    fun scriptReplies(vararg replies: Pair<Boolean, String>) {
        scriptedReplies.addAll(replies)
    }

    @Synchronized
    fun open(): Session {
        val session = Session()
        connectionsOpened++
        sessions.add(session)
        authChallenge?.let { session.out.trySend(array("AUTH", JsonPrimitive(it))) }
        return session
    }

    @Synchronized
    fun close(session: Session) {
        sessions.remove(session)
        session.closed = true
        session.out.close()
    }

    /** Cuts every open connection, as a network drop would. */
    @Synchronized
    fun dropConnections() {
        sessions.toList().forEach { close(it) }
    }

    /** Stores [event] and pushes it to subscribers, as if another client had published it. */
    @Synchronized
    fun inject(event: NostrEvent) {
        if (events.putIfAbsent(event.id, event) == null) broadcast(event)
    }

    @Synchronized
    fun receive(
        session: Session,
        text: String,
    ) {
        val message = Json.parseToJsonElement(text).jsonArray
        when (message[0].jsonPrimitive.content) {
            "EVENT" -> {
                onEvent(session, NostrEvent.fromJson(message[1].toString()))
            }

            "REQ" -> {
                onRequest(
                    session,
                    message[1].jsonPrimitive.content,
                    message.drop(2).map { Filter.fromJson(it.jsonObject) },
                )
            }

            "CLOSE" -> {
                session.subscriptions.remove(message[1].jsonPrimitive.content)
            }

            "AUTH" -> {
                onAuth(session, NostrEvent.fromJson(message[1].toString()))
            }
        }
    }

    private fun onAuth(
        session: Session,
        event: NostrEvent,
    ) {
        receivedAuthEvents.add(event)
        val challengeMatches = event.tagValues("challenge") == listOfNotNull(authChallenge)
        val valid = event.kind == 22242 && event.verify() && challengeMatches && event.tagValues("relay") == listOf(url)
        session.authenticated = valid
        session.out.trySend(
            array(
                "OK",
                JsonPrimitive(event.id),
                JsonPrimitive(valid),
                JsonPrimitive(if (valid) "" else "invalid: bad auth"),
            ),
        )
    }

    private fun onEvent(
        session: Session,
        event: NostrEvent,
    ) {
        eventMessagesReceived++
        val scripted = scriptedReplies.removeFirstOrNull()
        val reply: Pair<Boolean, String> =
            when {
                scripted != null -> {
                    scripted
                }

                authChallenge != null && !session.authenticated -> {
                    false to "auth-required: authenticate first"
                }

                !event.verify() -> {
                    false to "invalid: bad signature"
                }

                events.containsKey(event.id) -> {
                    true to "duplicate: already have this event"
                }

                else -> {
                    events[event.id] = event
                    broadcast(event)
                    true to ""
                }
            }
        session.out.trySend(
            array("OK", JsonPrimitive(event.id), JsonPrimitive(reply.first), JsonPrimitive(reply.second)),
        )
    }

    private fun onRequest(
        session: Session,
        subscriptionId: String,
        filters: List<Filter>,
    ) {
        if (authChallenge != null && !session.authenticated) {
            session.out.trySend(
                array("CLOSED", JsonPrimitive(subscriptionId), JsonPrimitive("auth-required: authenticate first")),
            )
            session.subscriptions[subscriptionId] = filters
            return
        }
        session.subscriptions[subscriptionId] = filters
        val newestFirst = compareByDescending<NostrEvent> { it.createdAt }.thenBy { it.id }
        val stored =
            filters.flatMap { filter ->
                events.values
                    .filter(filter::matches)
                    .sortedWith(newestFirst)
                    .take(limitFor(filter))
            }
        stored
            .distinctBy {
                it.id
            }.forEach { session.out.trySend(array("EVENT", JsonPrimitive(subscriptionId), eventJson(it))) }
        session.out.trySend(array("EOSE", JsonPrimitive(subscriptionId)))
    }

    private fun limitFor(filter: Filter): Int = minOf(filter.limit ?: maxLimit, maxLimit)

    private fun broadcast(event: NostrEvent) {
        for (session in sessions) {
            for ((id, filters) in session.subscriptions) {
                if (filters.any {
                        it.matches(
                            event,
                        )
                    }
                ) {
                    session.out.trySend(array("EVENT", JsonPrimitive(id), eventJson(event)))
                }
            }
        }
    }

    private fun eventJson(event: NostrEvent) = Json.parseToJsonElement(event.toJson())

    private fun array(
        type: String,
        vararg elements: JsonElement,
    ): String = JsonArray(listOf(JsonPrimitive(type)) + elements).toString()
}

/** Connects clients to [FakeRelay]s by URL without a network. */
class FakeNetwork(
    private val relays: Map<String, FakeRelay>,
) : RelayTransport {
    constructor(vararg relays: FakeRelay) : this(relays.associateBy { it.url })

    override suspend fun connect(url: String): RelaySocket {
        val relay = relays[url]?.takeIf { it.online } ?: throw IOException("cannot reach $url")
        return FakeSocket(relay, relay.open())
    }
}

private class FakeSocket(
    private val relay: FakeRelay,
    private val session: FakeRelay.Session,
) : RelaySocket {
    override val incoming: Flow<String> = session.out.receiveAsFlow()

    override suspend fun send(text: String) {
        if (session.closed) throw IOException("socket closed")
        relay.receive(session, text)
    }

    override suspend fun close() = relay.close(session)
}
