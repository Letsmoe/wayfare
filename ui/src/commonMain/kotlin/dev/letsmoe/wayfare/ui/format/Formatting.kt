package dev.letsmoe.wayfare.ui.format

import kotlin.math.roundToLong

private const val SECOND = 1_000L
private const val MINUTE = 60 * SECOND
private const val HOUR = 60 * MINUTE
private const val DAY = 24 * HOUR
private const val METERS_PER_KM = 1_000.0
private const val TENS_OF_KM = 10.0
private const val KILOMETER = 1_000L
private const val HUNDRED_METERS = 100L
private const val TEN_KM = 10_000L
private const val HUNDREDS_OF_KM = 100_000L

/** A duration as `h:mm:ss`, e.g. `0:04:09`. Negative durations show as zero. */
fun formatDuration(millis: Long): String {
    val totalSeconds = maxOf(millis, 0L) / SECOND
    val hours = totalSeconds / 3_600
    val minutes = totalSeconds / 60 % 60
    val seconds = totalSeconds % 60
    return "$hours:${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
}

/** A distance as `450 m`, `1.2 km` or `14 km`. */
fun formatDistance(meters: Long): String {
    if (meters < METERS_PER_KM) return "${maxOf(meters, 0L)} m"
    val km = meters / METERS_PER_KM
    return if (km < TENS_OF_KM) "${oneDecimal(km)} km" else "${km.roundToLong()} km"
}

/**
 * How big a play area is, as `about 12 km across`. [formatDistance] already rounds to a tenth of a
 * kilometre below 10 km and to whole kilometres above; the extremes are rounded further, to 100 m
 * below a kilometre and to 10 km from 100 km up, as nobody can picture the difference.
 */
fun formatAcross(meters: Long): String {
    val rounded =
        when {
            meters < KILOMETER -> maxOf(meters / HUNDRED_METERS, 1L) * HUNDRED_METERS
            meters >= HUNDREDS_OF_KM -> meters / TEN_KM * TEN_KM
            else -> meters
        }
    return "about ${formatDistance(rounded)} across"
}

/** A length of time for rules and settings: `30 min`, `2 h`, `1 h 30 min`. */
fun formatMinutes(minutes: Long): String {
    val hours = minutes / 60
    val rest = minutes % 60
    return when {
        hours == 0L -> "$rest min"
        rest == 0L -> "$hours h"
        else -> "$hours h $rest min"
    }
}

/** How long ago something happened, coarsely: `just now`, `5 min ago`, `2 h ago`, `3 d ago`. */
fun formatAgo(millisAgo: Long): String =
    when {
        millisAgo < MINUTE -> "just now"
        millisAgo < HOUR -> "${millisAgo / MINUTE} min ago"
        millisAgo < DAY -> "${millisAgo / HOUR} h ago"
        else -> "${millisAgo / DAY} d ago"
    }

/** A score for a scoreboard row: points as they are, milliseconds as a duration. */
fun formatScore(
    score: Long,
    milliseconds: Boolean,
): String = if (milliseconds) formatDuration(score) else score.toString()

private fun oneDecimal(value: Double): String {
    val tenths = (value * 10).roundToLong()
    return "${tenths / 10}.${tenths % 10}"
}

/** The label of a game's phase as the home page shows it; unknown phases are shown capitalised. */
fun formatPhase(phase: String): String =
    when (phase) {
        "new" -> "Starting"
        "lobby" -> "In the lobby"
        "running" -> "Playing"
        "finished" -> "Finished"
        else -> phase.replaceFirstChar { it.uppercase() }
    }

/** A position as `52.52000, 13.40500`, five decimals (about a metre), from the integer microdegrees. */
fun formatLatLon(
    latE6: Long,
    lonE6: Long,
): String = "${degrees(latE6)}, ${degrees(lonE6)}"

private const val E6 = 1_000_000L
private const val SHOWN_DECIMALS = 5

private fun degrees(e6: Long): String {
    val sign = if (e6 < 0) "-" else ""
    val magnitude = kotlin.math.abs(e6)
    val fraction = (magnitude % E6).toString().padStart(6, '0').take(SHOWN_DECIMALS)
    return "$sign${magnitude / E6}.$fraction"
}
