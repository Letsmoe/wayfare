package dev.letsmoe.wayfare.ui.screens.settings

/** One phone maker's way of switching off background limits, as collected by dontkillmyapp.com. */
data class BatteryGuide(
    val id: String,
    /** Short name for the tab. */
    val tab: String,
    val title: String,
    val steps: List<String>,
    /** The page on dontkillmyapp.com with the latest details. */
    val link: String,
)

/** The battery guides and the choice of the one that fits a phone. */
object BatteryGuides {
    val Xiaomi =
        BatteryGuide(
            id = "xiaomi",
            tab = "Xiaomi",
            title = "Xiaomi, Redmi, POCO (HyperOS and MIUI)",
            steps =
                listOf(
                    "Open Settings > Apps > Manage apps > Wayfare, and turn Autostart on.",
                    "On the same page open Battery saver and choose No restrictions.",
                    "Open the recent apps view, touch and hold the Wayfare card (or tap the menu on it) " +
                        "and choose Lock, so it is not cleared.",
                    "Allow notifications for Wayfare, including notifications on the lock screen.",
                ),
            link = "https://dontkillmyapp.com/xiaomi",
        )

    val ColorOs =
        BatteryGuide(
            id = "coloros",
            tab = "realme / OPPO",
            title = "realme, OPPO, OnePlus (ColorOS)",
            steps =
                listOf(
                    "Open Settings > Apps > App management > Wayfare > Battery usage, and allow background activity.",
                    "On the same page turn on Auto launch (also found under Settings > Apps > Auto launch).",
                    "Open Settings > Battery > More battery settings > Optimise battery use, find Wayfare and choose Don't optimise.",
                    "Open the recent apps view and lock the Wayfare card with the lock icon in its menu.",
                ),
            link = "https://dontkillmyapp.com/oppo",
        )

    val Samsung =
        BatteryGuide(
            id = "samsung",
            tab = "Samsung",
            title = "Samsung (One UI)",
            steps =
                listOf(
                    "Open Settings > Apps > Wayfare > Battery and choose Unrestricted.",
                    "Open Settings > Battery > Background usage limits. Turn off Put unused apps to sleep, " +
                        "and remove Wayfare from the sleeping and deep sleeping lists.",
                    "Open the recent apps view, tap the Wayfare icon above its card and choose Keep open.",
                ),
            link = "https://dontkillmyapp.com/samsung",
        )

    val Other =
        BatteryGuide(
            id = "other",
            tab = "Other",
            title = "Other phones",
            steps =
                listOf(
                    "Open Settings > Apps > Wayfare > Battery and choose Unrestricted (the wording differs between makers).",
                    "Look for Autostart, Auto launch or Protected apps in the settings and allow Wayfare.",
                    "Lock the Wayfare card in the recent apps view if your phone offers it.",
                ),
            link = "https://dontkillmyapp.com",
        )

    val all: List<BatteryGuide> = listOf(Xiaomi, ColorOs, Samsung, Other)

    /** The guide for a phone's manufacturer, as `Build.MANUFACTURER` spells it. */
    fun forManufacturer(manufacturer: String): BatteryGuide {
        val maker = manufacturer.trim().lowercase()
        return when {
            listOf("xiaomi", "redmi", "poco", "blackshark").any { it in maker } -> Xiaomi
            listOf("realme", "oppo", "oneplus").any { it in maker } -> ColorOs
            "samsung" in maker -> Samsung
            else -> Other
        }
    }
}
