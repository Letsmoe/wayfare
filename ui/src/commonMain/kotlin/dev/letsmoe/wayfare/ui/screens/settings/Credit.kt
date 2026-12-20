package dev.letsmoe.wayfare.ui.screens.settings

/** One credit line on the about page. */
internal data class Credit(
    val name: String,
    val license: String,
    val text: String,
    val url: String,
)

internal val Credits: List<Credit> =
    listOf(
        Credit(
            "Wayfare",
            "Apache-2.0",
            "Open source. Real-world travel games among friends.",
            "https://www.apache.org/licenses/LICENSE-2.0",
        ),
        Credit(
            "Map data",
            "ODbL",
            "© OpenStreetMap contributors. Stations and districts come from OpenStreetMap.",
            "https://www.openstreetmap.org/copyright",
        ),
        Credit("Map tiles", "OpenFreeMap", "Vector tiles served by OpenFreeMap, built from OpenStreetMap data.", "https://openfreemap.org"),
        Credit("Map display", "BSD-3-Clause", "MapLibre and MapLibre Compose.", "https://maplibre.org"),
        Credit("Game rules", "MIT", "Games run on Lua, embedded in the app.", "https://www.lua.org/license.html"),
        Credit("Icons", "MIT", "Phosphor Icons.", "https://phosphoricons.com"),
        Credit("QR scanning", "Apache-2.0", "ZXing core and AndroidX CameraX.", "https://github.com/zxing/zxing"),
        Credit("QR codes", "MIT", "QR Code generator library by Project Nayuki.", "https://www.nayuki.io/page/qr-code-generator-library"),
    )
