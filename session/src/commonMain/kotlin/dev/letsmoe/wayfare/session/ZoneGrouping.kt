package dev.letsmoe.wayfare.session

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sqrt

/** A zone made of several regions, such as a handful of suburbs. */
public data class ZoneGroup(
    val id: String,
    val name: String,
    val regionIds: List<String>,
)

/**
 * Merging fine regions (suburbs) into zones: neither a city's 200 suburbs nor its 5 councils make
 * a good game, but 25 groups of neighbouring suburbs do. [automatic] makes a first grouping;
 * players then move single regions between zones and rename them.
 */
public object ZoneGrouping {
    /** Regions whose boxes come this close count as neighbours. Outlines are simplified, so borders do not quite touch. */
    private const val NEIGHBOUR_METERS = 150.0
    private const val METERS_PER_DEGREE = 111_195.0

    private class Shape(
        val region: Region,
        val x: Double,
        val y: Double,
        val area: Double,
        val box: DoubleArray,
    )

    /** Regions merged so far, with their total area and area-weighted centre kept up to date. */
    private class Cluster(
        first: Shape,
    ) {
        val members = mutableListOf(first)
        var area = first.area
        var x = first.x
        var y = first.y

        fun absorb(other: Cluster) {
            val total = area + other.area
            x = (x * area + other.x * other.area) / total
            y = (y * area + other.y * other.area) / total
            area = total
            members += other.members
        }
    }

    /**
     * Groups [regions] into at most [count] zones of similar size. Repeatedly the smallest zone
     * joins a neighbour, the one whose merge stays most compact, so zones grow from adjacent
     * regions. Each zone is named after its biggest region.
     */
    public fun automatic(
        regions: List<Region>,
        count: Int,
    ): List<ZoneGroup> {
        if (regions.isEmpty()) return emptyList()
        val shapes = shapesOf(regions)
        val clusters = shapes.map { Cluster(it) }.toMutableList()
        val clusterOf = shapes.indices.associate { shapes[it].region.id to clusters[it] }.toMutableMap()
        val neighbours = neighboursOf(shapes)
        while (clusters.size > maxOf(1, count)) {
            val smallest = clusters.minBy { it.area }
            val adjacent =
                smallest.members
                    .flatMap { neighbours.getValue(it.region.id) }
                    .map { clusterOf.getValue(it) }
                    .filter { it !== smallest }
                    .distinct()
            val candidates = adjacent.ifEmpty { clusters.filter { it !== smallest } }
            val partner = candidates.minBy { hypot(it.x - smallest.x, it.y - smallest.y) * sqrt(it.area + smallest.area) }
            smallest.members.forEach { clusterOf[it.region.id] = partner }
            partner.absorb(smallest)
            clusters.remove(smallest)
        }
        return clusters
            .map { cluster ->
                cluster.members
                    .maxBy { it.area }
                    .region.name to cluster.members.map { it.region.id }
            }.sortedBy { it.first }
            .mapIndexed { index, (name, ids) -> ZoneGroup("g${index + 1}", name, ids.sorted()) }
    }

    /**
     * The zones of [groups] as regions: each the union of its regions' rings (even-odd, as they do
     * not overlap). Empty zones are left out.
     */
    public fun zones(
        groups: List<ZoneGroup>,
        regions: List<Region>,
    ): List<Region> {
        val byId = regions.associateBy { it.id }
        return groups.mapNotNull { group ->
            val rings = group.regionIds.mapNotNull { byId[it] }.flatMap { it.rings }
            if (rings.isEmpty()) null else Region(group.id, group.name, rings)
        }
    }

    /** Whether [groups] were made for [regions]: they name every region exactly once. */
    public fun fits(
        groups: List<ZoneGroup>,
        regions: List<Region>,
    ): Boolean = groups.flatMap { it.regionIds }.sorted() == regions.map { it.id }.sorted()

    /** [regionId] moved to the zone [toGroup]; a zone left without regions disappears. */
    public fun move(
        groups: List<ZoneGroup>,
        regionId: String,
        toGroup: String,
    ): List<ZoneGroup> =
        groups
            .map { group ->
                when {
                    group.id == toGroup && regionId !in group.regionIds -> group.copy(regionIds = group.regionIds + regionId)
                    group.id != toGroup -> group.copy(regionIds = group.regionIds - regionId)
                    else -> group
                }
            }.filter { it.regionIds.isNotEmpty() }

    /** [regionId] taken out of its zone into a new zone of its own, named [name]. */
    public fun split(
        groups: List<ZoneGroup>,
        regionId: String,
        name: String,
    ): List<ZoneGroup> {
        val id = "g" + ((groups.mapNotNull { it.id.removePrefix("g").toIntOrNull() }.maxOrNull() ?: 0) + 1)
        return move(groups + ZoneGroup(id, name, emptyList()), regionId, id)
    }

    public fun rename(
        groups: List<ZoneGroup>,
        groupId: String,
        name: String,
    ): List<ZoneGroup> = groups.map { if (it.id == groupId) it.copy(name = name) else it }

    private fun shapesOf(regions: List<Region>): List<Shape> {
        val all = regions.flatMap { region -> region.rings.flatten() }
        val scale = cos(all.map { it.latitude }.average() * PI / 180)
        return regions.map { region ->
            val points = region.rings.flatten()
            val xs = points.map { it.longitude * METERS_PER_DEGREE * scale }
            val ys = points.map { it.latitude * METERS_PER_DEGREE }
            // Shoelace per ring, with holes subtracted by the even-odd sum's sign being ignored: close enough for sizing.
            val area =
                region.rings
                    .sumOf { ring ->
                        var twice = 0.0
                        for (i in ring.indices) {
                            val a = ring[i]
                            val b = ring[(i + 1) % ring.size]
                            twice += a.longitude * scale * b.latitude - b.longitude * scale * a.latitude
                        }
                        abs(twice) / 2 * METERS_PER_DEGREE * METERS_PER_DEGREE
                    }.coerceAtLeast(1.0)
            Shape(region, xs.average(), ys.average(), area, doubleArrayOf(xs.min(), ys.min(), xs.max(), ys.max()))
        }
    }

    private fun neighboursOf(shapes: List<Shape>): Map<String, Set<String>> =
        shapes.associate { shape ->
            shape.region.id to
                shapes
                    .filter { other ->
                        other !== shape &&
                            other.box[0] <= shape.box[2] + NEIGHBOUR_METERS && other.box[2] >= shape.box[0] - NEIGHBOUR_METERS &&
                            other.box[1] <= shape.box[3] + NEIGHBOUR_METERS && other.box[3] >= shape.box[1] - NEIGHBOUR_METERS
                    }.map { it.region.id }
                    .toSet()
        }
}
