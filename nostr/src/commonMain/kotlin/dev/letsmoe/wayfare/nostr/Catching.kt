package dev.letsmoe.wayfare.nostr

import kotlinx.coroutines.CancellationException

/**
 * [runCatching] that lets coroutine cancellation through. Network and parsing code here treats every
 * other failure as "this attempt did not work", and swallowing cancellation would leak coroutines.
 */
internal inline fun <T> catching(block: () -> T): Result<T> =
    runCatching(block).onFailure { if (it is CancellationException) throw it }
