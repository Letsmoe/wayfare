package dev.letsmoe.wayfare.ui.format

import kotlin.test.Test
import kotlin.test.assertEquals

class FormattingTest {
    @Test
    fun durationsShowHoursMinutesAndSeconds() {
        assertEquals("0:00:00", formatDuration(0))
        assertEquals("0:00:09", formatDuration(9_999))
        assertEquals("0:04:59", formatDuration(299_000))
        assertEquals("1:00:00", formatDuration(3_600_000))
        assertEquals("12:34:56", formatDuration(((12 * 60 + 34) * 60 + 56) * 1_000L))
    }

    @Test
    fun areaSizesAreRoundedToWhatCanBePictured() {
        assertEquals("about 800 m across", formatAcross(873))
        assertEquals("about 100 m across", formatAcross(12))
        assertEquals("about 8.5 km across", formatAcross(8_480))
        assertEquals("about 12 km across", formatAcross(12_300))
        assertEquals("about 70 km across", formatAcross(70_000))
        assertEquals("about 140 km across", formatAcross(141_421))
        assertEquals("about 1410 km across", formatAcross(1_414_213))
    }

    @Test
    fun negativeDurationsShowAsZero() {
        assertEquals("0:00:00", formatDuration(-5_000))
    }

    @Test
    fun distancesSwitchToKilometres() {
        assertEquals("0 m", formatDistance(0))
        assertEquals("450 m", formatDistance(450))
        assertEquals("999 m", formatDistance(999))
        assertEquals("1.0 km", formatDistance(1_000))
        assertEquals("1.2 km", formatDistance(1_240))
        assertEquals("9.9 km", formatDistance(9_900))
        assertEquals("14 km", formatDistance(14_400))
        assertEquals("30 km", formatDistance(30_000))
    }

    @Test
    fun minutesReadAsHoursWhenLong() {
        assertEquals("30 min", formatMinutes(30))
        assertEquals("2 h", formatMinutes(120))
        assertEquals("1 h 30 min", formatMinutes(90))
    }

    @Test
    fun agoIsCoarse() {
        assertEquals("just now", formatAgo(30_000))
        assertEquals("5 min ago", formatAgo(5 * 60_000))
        assertEquals("2 h ago", formatAgo(2 * 3_600_000L))
        assertEquals("3 d ago", formatAgo(3 * 86_400_000L))
    }

    @Test
    fun scoresFollowTheirUnit() {
        assertEquals("7", formatScore(7, milliseconds = false))
        assertEquals("0:32:15", formatScore(1_935_000, milliseconds = true))
    }

    @Test
    fun positionsKeepFiveDecimalsAndTheirSign() {
        assertEquals("52.52000, 13.40500", formatLatLon(52_520_000, 13_405_000))
        assertEquals("-33.86882, 151.20929", formatLatLon(-33_868_820, 151_209_290))
        assertEquals("0.00000, -0.00500", formatLatLon(0, -5_000))
    }

    @Test
    fun phasesGetReadableLabels() {
        assertEquals("In the lobby", formatPhase("lobby"))
        assertEquals("Playing", formatPhase("running"))
        assertEquals("Custom", formatPhase("custom"))
    }
}
