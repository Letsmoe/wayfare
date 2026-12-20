package dev.letsmoe.wayfare.ui.map

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.letsmoe.wayfare.session.model.LatLon
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.maplibre.compose.expressions.dsl.asString
import org.maplibre.compose.expressions.dsl.const
import org.maplibre.compose.expressions.dsl.convertToColor
import org.maplibre.compose.expressions.dsl.dp
import org.maplibre.compose.expressions.dsl.feature
import org.maplibre.compose.expressions.dsl.format
import org.maplibre.compose.expressions.dsl.span
import org.maplibre.compose.expressions.dsl.textOffset
import org.maplibre.compose.expressions.value.SymbolAnchor
import org.maplibre.compose.layers.CircleLayer
import org.maplibre.compose.layers.FillLayer
import org.maplibre.compose.layers.LineLayer
import org.maplibre.compose.layers.SymbolLayer
import org.maplibre.compose.sources.GeoJsonData
import org.maplibre.compose.sources.rememberGeoJsonSource
import org.maplibre.compose.util.MaplibreComposable

private const val FILL_OPACITY = 0.22f
private const val SHAPE_LABEL_MIN_ZOOM = 11f
private val GlyphFont = listOf("Noto Sans Regular")
private val LabelHalo = Color(0xFF141416)

/** The layers that draw a [MapScene] on top of the base style: areas, outlines, dots and names. */
@Composable
@MaplibreComposable
internal fun SceneLayers(scene: MapScene) {
    val shapes = rememberGeoJsonSource(GeoJsonData.JsonString(remember(scene.shapes) { shapesJson(scene) }))
    val outlines = rememberGeoJsonSource(GeoJsonData.JsonString(remember(scene.shapes) { outlinesJson(scene) }))
    val dots = rememberGeoJsonSource(GeoJsonData.JsonString(remember(scene.points) { pointsJson(scene, PointStyle.Dot) }))
    val markers = rememberGeoJsonSource(GeoJsonData.JsonString(remember(scene.points) { pointsJson(scene, PointStyle.Marker) }))
    val people = rememberGeoJsonSource(GeoJsonData.JsonString(remember(scene.points) { pointsJson(scene, PointStyle.Person) }))
    val me = rememberGeoJsonSource(GeoJsonData.JsonString(remember(scene.points) { pointsJson(scene, PointStyle.Me) }))
    val color = feature["color"].convertToColor()

    FillLayer(id = "wf-shape-fill", source = shapes, color = color, opacity = const(FILL_OPACITY), antialias = const(false))
    LineLayer(id = "wf-shape-outline", source = outlines, color = color, width = const(2.dp), opacity = const(0.9f))
    SymbolLayer(
        id = "wf-shape-label",
        source = shapes,
        minZoom = SHAPE_LABEL_MIN_ZOOM,
        textField = format(span(feature["label"].asString(const("")))),
        textFont = const(GlyphFont),
        textSize = const(12.sp),
        textColor = const(Color.White),
        textHaloColor = const(LabelHalo),
        textHaloWidth = const(1.5.dp),
    )

    CircleLayer(
        id = "wf-dot",
        source = dots,
        color = color,
        radius = const(3.dp),
        strokeColor = const(LabelHalo),
        strokeWidth = const(1.dp),
    )
    PointLayers("marker", markers, radius = 6, color = color)
    PointLayers("person", people, radius = 7, color = color)
    PointLayers("me", me, radius = 8, color = color)
}

@Composable
@MaplibreComposable
private fun PointLayers(
    name: String,
    source: org.maplibre.compose.sources.GeoJsonSource,
    radius: Int,
    color: org.maplibre.compose.expressions.ast.Expression<org.maplibre.compose.expressions.value.ColorValue>,
) {
    CircleLayer(
        id = "wf-$name-dot",
        source = source,
        color = color,
        radius = const(radius.dp),
        strokeColor = const(Color.White),
        strokeWidth = const(2.dp),
    )
    SymbolLayer(
        id = "wf-$name-label",
        source = source,
        textField = format(span(feature["label"].asString(const("")))),
        textFont = const(GlyphFont),
        textSize = const(12.sp),
        textColor = const(Color.White),
        textHaloColor = const(LabelHalo),
        textHaloWidth = const(1.5.dp),
        textAnchor = const(SymbolAnchor.Top),
        textOffset = textOffset(0.em, (radius / 6.0f + 0.4f).em),
    )
}

private fun shapesJson(scene: MapScene): String =
    featureCollection(
        scene.shapes.map { shape ->
            feature(shape.color, shape.label, polygon(shape.rings))
        },
    )

private fun outlinesJson(scene: MapScene): String =
    featureCollection(
        scene.shapes.flatMap { shape ->
            shape.rings.map { ring -> feature(shape.color, null, lineString(ring)) }
        },
    )

private fun pointsJson(
    scene: MapScene,
    style: PointStyle,
): String =
    featureCollection(
        scene.points.filter { it.style == style }.map { point ->
            feature(point.color, point.label, pointGeometry(point.position))
        },
    )

private fun featureCollection(features: List<JsonObject>): String =
    buildJsonObject {
        put("type", "FeatureCollection")
        put("features", JsonArray(features))
    }.toString()

private fun feature(
    color: Color,
    label: String?,
    geometry: JsonObject,
): JsonObject =
    buildJsonObject {
        put("type", "Feature")
        putJsonObject("properties") {
            put("color", hexOf(color))
            if (label != null) put("label", label)
        }
        put("geometry", geometry)
    }

private fun pointGeometry(position: LatLon): JsonObject =
    buildJsonObject {
        put("type", "Point")
        put("coordinates", coordinates(position))
    }

private fun lineString(ring: List<LatLon>): JsonObject =
    buildJsonObject {
        put("type", "LineString")
        put("coordinates", JsonArray(closed(ring).map(::coordinates)))
    }

private fun polygon(rings: List<List<LatLon>>): JsonObject =
    buildJsonObject {
        put("type", "Polygon")
        put("coordinates", JsonArray(rings.map { ring -> JsonArray(closed(ring).map(::coordinates)) }))
    }

/** GeoJSON rings must end where they start. */
private fun closed(ring: List<LatLon>): List<LatLon> = if (ring.isEmpty() || ring.first() == ring.last()) ring else ring + ring.first()

private fun coordinates(position: LatLon): JsonArray =
    buildJsonArray {
        add(JsonPrimitive(position.longitude))
        add(JsonPrimitive(position.latitude))
    }

private fun hexOf(color: Color): String {
    val rgb = (color.red * 255).toInt() shl 16 or ((color.green * 255).toInt() shl 8) or (color.blue * 255).toInt()
    return "#" + rgb.toString(16).padStart(6, '0')
}
