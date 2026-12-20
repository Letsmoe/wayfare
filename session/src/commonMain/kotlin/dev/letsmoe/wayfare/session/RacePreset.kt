package dev.letsmoe.wayfare.session

import dev.letsmoe.wayfare.session.model.LatLon
import kotlin.math.abs

/** A named place on the map: a preset's start or finish. */
public data class PresetPoint(
    val name: String,
    val position: LatLon,
)

/** A zone of a [RacePreset]: a name and the names of the regions it is made of. */
public data class PresetZone(
    val name: String,
    val suburbs: List<String>,
) {
    /** A stable id from the name: "No Man's Land" is "no-mans-land". */
    public val id: String
        get() =
            name
                .lowercase()
                .replace("'", "")
                .replace(Regex("[^a-z0-9]+"), "-")
                .trim('-')
}

/** A region a preset names that the map data does not have. */
public data class MissingSuburb(
    val zone: String,
    val name: String,
)

/** What a preset made of the regions it was given: the zones, and the regions that were not there. */
public data class PresetZones(
    val zones: List<Region>,
    val missing: List<MissingSuburb>,
)

/**
 * A race somebody has played, as data: zones that are groups of regions (suburbs) by name, with the
 * start, finish and settings. The map data supplies the outlines: [zonesFrom] builds each zone as the
 * union of its regions.
 */
public data class RacePreset(
    val id: String,
    val label: String,
    /** Where the regions are fetched from; it covers every region named in [zones]. */
    val area: PlayArea,
    /** The admin level of the regions the zones are made of (9 is "Suburbs and localities" in Australia). */
    val level: Int,
    val zones: List<PresetZone>,
    val start: PresetPoint,
    val finish: PresetPoint,
    /** The name of the zone the finish is in. */
    val finishZone: String,
    val deck: String,
    val durationMinutes: Long,
) {
    /** The id of [finishZone]. */
    public val finishZoneId: String get() = zones.first { it.name == finishZone }.id

    /**
     * Each zone as the union of its regions found by name in [regions] (case, spaces and
     * punctuation ignored). The regions of a zone do not overlap, so putting all their rings into
     * one region is their union under the even-odd rule. When a name matches several regions the
     * one nearest the middle of [area] is taken. Names without a region are in [PresetZones.missing],
     * and a zone without any region is left out.
     */
    public fun zonesFrom(regions: List<Region>): PresetZones {
        val byName = regions.groupBy { nameKey(it.name) }
        val middle = area.center
        val missing = mutableListOf<MissingSuburb>()
        val built =
            zones.mapNotNull { zone ->
                val found =
                    zone.suburbs.mapNotNull { suburb ->
                        val candidates = byName[nameKey(suburb)].orEmpty()
                        val region = candidates.minByOrNull { distanceToMiddle(it, middle) }
                        if (region == null) missing += MissingSuburb(zone.name, suburb)
                        region
                    }
                if (found.isEmpty()) null else Region(zone.id, zone.name, found.flatMap { it.rings })
            }
        return PresetZones(built, missing)
    }

    private fun distanceToMiddle(
        region: Region,
        middle: LatLon,
    ): Long {
        val centre = PlayArea(region.rings).center
        return maxOf(abs(centre.latE6 - middle.latE6), abs(centre.lonE6 - middle.lonE6))
    }

    private fun nameKey(name: String): String = name.lowercase().filter { it.isLetterOrDigit() }
}

/** The races that come with the app. */
public object RacePresets {
    /**
     * The Brisbane race of the rules sheet "Brisbane: Challenges" (zone list on its page 4): three
     * teams from Shorncliffe station to Logan Hyperdome between 9 am and 4 pm. The suburb names
     * match the "Suburbs and localities" level of the published Australian map data (checked
     * against it; only "Port Of Brisbane" differs in case from "Port of Brisbane").
     */
    public val brisbane: RacePreset =
        RacePreset(
            id = "brisbane",
            label = "Brisbane (as played)",
            // A box around Brisbane, Ipswich, Redlands and Logan: every suburb of the zones overlaps it.
            area =
                PlayArea(
                    listOf(
                        listOf(
                            LatLon(-27_780_000, 152_650_000),
                            LatLon(-27_780_000, 153_350_000),
                            LatLon(-27_200_000, 153_350_000),
                            LatLon(-27_200_000, 152_650_000),
                        ),
                    ),
                ),
            level = 9,
            zones = brisbaneZones(),
            // Shorncliffe railway station, OpenStreetMap node 124989538 (also in the published au-stations.json.gz).
            start = PresetPoint("Shorncliffe station", LatLon(-27_326_966, 153_080_117)),
            // The middle of the Hyperdome Shopping Centre building, OpenStreetMap way 24513962, from Nominatim
            // (-27.6587214, 153.1713975); it lies in Shailer Park, a suburb of No Man's Land.
            finish = PresetPoint("Logan Hyperdome", LatLon(-27_658_721, 153_171_398)),
            finishZone = "No Man's Land",
            deck = "brisbane",
            durationMinutes = 420,
        )

    public val all: List<RacePreset> = listOf(brisbane)

    private fun zone(
        name: String,
        vararg lines: String,
    ): PresetZone =
        PresetZone(
            name,
            lines
                .joinToString(" ")
                .split(",")
                .map { it.trim() }
                .filter { it.isNotEmpty() },
        )

    /** Page 4 of the rules sheet, in its order. */
    @Suppress("LongMethod")
    private fun brisbaneZones(): List<PresetZone> =
        listOf(
            zone(
                "Northside",
                "Brighton, Sandgate, Shorncliffe, Deagon, Bracken Ridge, Bald Hills, Taigum, Fitzgibbon, Carseldine, Bridgeman Downs,",
                "Boondall, Zillmere, Aspley, Geebung, Albany Creek, Eatons Hill, Warner, Bray Park, Strathpine, Brendale",
            ),
            zone("Not an Actual Beach", "Nudgee Beach, Nudgee, Banyo"),
            zone("Hard Cunts", "Brisbane Airport, Pinkenba, Lytton, Port Of Brisbane"),
            zone(
                "North-North Brisbane",
                "Chermside, Chermside West, McDowall, Stafford Heights, Stafford, Kedron, Nundah, Northgate, Virginia,",
                "Wavell Heights, Kalinga, Wooloowin",
            ),
            zone(
                "North Brisbane",
                "Windsor, Lutwyche, Gordon Park, Wilston, Grange, Newmarket, Alderley, Albion, Ascot, Hamilton, Hendra,",
                "Clayfield, Eagle Farm",
            ),
            zone(
                "Defence Force",
                "Enoggera, Gaythorne, Mitchelton, Everton Park, Everton Hills, Arana Hills, Keperra, Ferny Grove, Ferny Hills,",
                "Upper Kedron, The Gap",
            ),
            zone("Burnouts Brah", "Highvale, Mount Nebo, Jollys Lookout, Cedar Creek"),
            zone(
                "Brisbush",
                "Samford Valley, Samford Village, Wights Mountain, Camp Mountain, Draper, Bunya, Enoggera Reservoir,",
                "Upper Brookfield, Brookfield, Pullenvale, Lake Manchester, Kholo, Karana Downs, Mount Crosby",
            ),
            zone("TV Mountain", "Mount Coot-tha, Bardon"),
            zone(
                "Bush Capital",
                "Brisbane City, Spring Hill, Petrie Terrace, Fortitude Valley, New Farm, Teneriffe, Newstead, Bowen Hills, Herston,",
                "Kelvin Grove, Red Hill, Paddington, Milton, Auchenflower, Ashgrove",
            ),
            zone(
                "Westside",
                "Toowong, St Lucia, Taringa, Indooroopilly, Chapel Hill, Kenmore, Kenmore Hills, Fig Tree Pocket, Chelmer, Graceville",
            ),
            zone(
                "West-Westside",
                "Jindalee, Mount Ommaney, Westlake, Riverhills, Middle Park, Jamboree Heights, Sumner, Seventeen Mile Rocks,",
                "Sinnamon Park, Sherwood, Corinda, Oxley",
            ),
            zone("Fuck", "Bellbowrie, Moggill, Anstead, Pinjarra Hills"),
            zone("Favelas of Brisbane", "Darra, Wacol, Richlands, Inala, Durack, Ellen Grove, Carole Park"),
            zone(
                "Ipswich",
                "Ipswich, North Ipswich, Tivoli, North Tivoli, Karalee, Barellan Point, Chuwar, West Ipswich, East Ipswich, Newtown,",
                "Basin Pocket, Moores Pocket, Booval, North Booval, Silkstone, Eastern Heights, Blackstone, Bundamba, Ebbw Vale,",
                "Dinmore, Riverview, New Chum, Collingwood Park, Redbank, Redbank Plains, Goodna, Gailes, Bellbird Park, Camira,",
                "Springfield, Brookwater, Augustine Heights, Springfield Central, Springfield Lakes",
            ),
            zone(
                "Da Burbs",
                "Forest Lake, Doolandella, Heathwood, Pallara, Larapinta, Willawong, Parkinson, Algester, Calamvale, Drewvale,",
                "Forestdale, Hillcrest, Browns Plains, Regents Park, Heritage Park",
            ),
            zone(
                "Southside",
                "South Brisbane, West End, Highgate Hill, Dutton Park, Woolloongabba, Kangaroo Point, East Brisbane, Coorparoo,",
                "Stones Corner, Greenslopes, Annerley, Fairfield, Yeronga, Tarragindi",
            ),
            zone("Ice", "Moorooka, Tennyson, Yeerongpilly, Rocklea"),
            zone(
                "Eastside",
                "Bulimba, Hawthorne, Balmoral, Norman Park, Morningside, Cannon Hill, Seven Hills, Murarrie, Tingalpa, Hemmant,",
                "Wakerley, Wynnum West, Wynnum, Manly West, Manly, Lota",
            ),
            zone(
                "Ran Out of Suburb Names",
                "Camp Hill, Carina, Carina Heights, Carindale, Belmont, Gumdale, Holland Park, Holland Park West, Mount Gravatt East",
            ),
            zone("Too Far From Anything", "Chandler, Ransome, Capalaba"),
            zone("Redlands", "Thorneside, Birkdale, Wellington Point, Ormiston, Cleveland, Alexandra Hills"),
            zone(
                "Boring",
                "Mount Gravatt, Upper Mount Gravatt, Mansfield, Wishart, Mackenzie, Nathan, Salisbury, Coopers Plains, Archerfield,",
                "Acacia Ridge",
            ),
            zone("Chinatown", "Sunnybank, Sunnybank Hills, Robertson, MacGregor, Eight Mile Plains, Runcorn"),
            zone("Might as Well Be Logan", "Kuraby, Underwood, Rochedale South, Stretton, Karawatha"),
            zone(
                "No Man's Land",
                "Woodridge, Logan Central, Slacks Creek, Kingston, Springwood, Daisy Hill, Shailer Park, Loganlea, Meadowbrook,",
                "Berrinba, Marsden, Crestmead",
            ),
            zone("Rural", "Rochedale, Burbank, Priestdale, Sheldon, Mount Cotton, Thornlands, Victoria Point, Redland Bay, Cornubia"),
        )
}
