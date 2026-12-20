package dev.letsmoe.wayfare.ui.map

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.letsmoe.wayfare.session.model.LatLon
import org.maplibre.compose.camera.CameraFit
import org.maplibre.compose.camera.CameraUpdate
import org.maplibre.compose.interaction.ClickResult
import org.maplibre.compose.interaction.MapInteractions
import org.maplibre.compose.map.MapState
import org.maplibre.compose.map.MapUiOptions
import org.maplibre.compose.map.MaplibreMap
import org.maplibre.compose.map.rememberMapState
import org.maplibre.compose.overlay.MapOverlay
import org.maplibre.compose.overlay.include
import org.maplibre.compose.style.BaseStyle
import org.maplibre.compose.util.DpPadding
import org.maplibre.spatialk.geojson.BoundingBox
import org.maplibre.spatialk.geojson.Position

/**
 * OpenFreeMap's dark vector style, to match the app. The same server also offers `liberty`, `bright`
 * and `positron`. It needs no key; the tiles are OpenStreetMap data, attributed by the map's own
 * attribution button (see [MapOverlay.AttributionOnly]).
 */
const val MAP_STYLE_URL = "https://tiles.openfreemap.org/styles/dark"

private const val FALLBACK_ZOOM = 13.0
private val FitPadding = 48.dp

/**
 * A map showing [scene]. This is the only composable in the app that touches MapLibre; the rest
 * of the app describes what to draw as a [MapScene].
 *
 * @param interactive false for a preview that scrolls with the page: no gestures reach the map, but
 *   the attribution button stays usable.
 * @param fitKey the camera frames the whole scene again whenever this changes (not on every change
 *   of the scene, so a moving player does not fight the player's own panning).
 * @param fallbackCenter where to look when the scene is empty.
 * @param onTap called with the tapped position, for choosing a point.
 * @param onStroke if set, one finger dragged across the map draws a line and two fingers move it;
 *   this gets the line's points once the finger lifts (see [StrokeOverlay]).
 */
@Composable
fun GameMap(
    scene: MapScene,
    modifier: Modifier = Modifier,
    interactive: Boolean = true,
    fitKey: Any? = Unit,
    fallbackCenter: LatLon? = null,
    onTap: ((LatLon) -> Unit)? = null,
    onStroke: ((List<LatLon>) -> Unit)? = null,
) {
    val state = rememberMapState(baseStyle = BaseStyle.Uri(MAP_STYLE_URL)) { SceneLayers(scene) }
    FitCamera(state, scene, fitKey, fallbackCenter)

    val currentOnTap by rememberUpdatedState(onTap)
    val interactions =
        remember {
            MapInteractions {
                callbacks {
                    click {
                        onEvent { event ->
                            val tap = currentOnTap
                            val position = event.position
                            if (tap != null && position != null) {
                                tap(latLonOf(position.latitude, position.longitude))
                                ClickResult.Consume
                            } else {
                                ClickResult.Pass
                            }
                        }
                    }
                }
            }
        }
    Box(modifier.fillMaxSize()) {
        MaplibreMap(
            modifier = Modifier.fillMaxSize(),
            state = state,
            interactions = interactions,
            uiOptions = if (interactive) MapUiOptions.Standard else MapUiOptions.None,
            // Attribution has to stay reachable on every map: OpenStreetMap's licence requires it.
            overlay = { include(if (interactive) MapOverlay.Default else MapOverlay.AttributionOnly) },
        )
        if (onStroke != null) {
            StrokeOverlay(
                toPosition = { fraction -> state.viewport?.visibleRegion?.positionAt(fraction) },
                onStroke = onStroke,
                onMove = { from, to, spread ->
                    val region = state.viewport?.visibleRegion
                    if (region != null) {
                        state.setCameraPosition(state.cameraPosition.movedByFingers(from, to, spread) { region.positionAt(it) })
                    }
                },
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}

/** Moves the camera over the scene at first and each time [key] changes. */
@Composable
private fun FitCamera(
    state: MapState,
    scene: MapScene,
    key: Any?,
    fallbackCenter: LatLon?,
) {
    val currentScene by rememberUpdatedState(scene)
    val currentFallback by rememberUpdatedState(fallbackCenter)
    val firstFit = remember { mutableStateOf(true) }
    LaunchedEffect(key) {
        val bounds = currentScene.bounds()?.atLeastCityBlock()
        val fallback = currentFallback
        // The very first fit jumps; later ones fly, so changing the radius feels continuous.
        val animate = !firstFit.value
        firstFit.value = false
        if (bounds != null) {
            val box = BoundingBox(bounds.west, bounds.south, bounds.east, bounds.north)
            val fit = CameraFit(fitPadding = DpPadding(FitPadding, FitPadding, FitPadding, FitPadding))
            if (animate) state.animateCameraToBounds(box, fit) else state.fitCameraToBounds(box, fit)
        } else if (fallback != null) {
            state.animateCamera(CameraUpdate(Position(fallback.longitude, fallback.latitude), FALLBACK_ZOOM))
        }
    }
}
