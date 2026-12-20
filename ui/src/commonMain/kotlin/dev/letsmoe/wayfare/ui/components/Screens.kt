package dev.letsmoe.wayfare.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.letsmoe.wayfare.ui.theme.SurfaceRaised
import dev.letsmoe.wayfare.ui.theme.TextPrimary

/**
 * The frame every page shares: the canvas colour, a [topBar], a scrolling list of cards and an
 * optional floating [bottomBar] (the primary button of the page, in a glass dock).
 */
@Composable
fun PageScaffold(
    topBar: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState? = null,
    bottomBar: (@Composable () -> Unit)? = null,
    listState: LazyListState = rememberLazyListState(),
    content: LazyListScope.() -> Unit,
) {
    Box(modifier.fillMaxSize().imePadding()) {
        Column(Modifier.fillMaxSize()) {
            topBar()
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding =
                    PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 8.dp,
                        bottom = if (bottomBar != null) BottomDockSpace else 32.dp,
                    ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content,
            )
        }
        if (bottomBar != null) {
            Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(12.dp)) {
                Box(Modifier.fillMaxWidth().glassSurface()) { bottomBar() }
            }
        }
        if (snackbarHostState != null) {
            WayfareSnackbarHost(
                snackbarHostState,
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = SnackbarLift),
            )
        }
    }
}

private val BottomDockSpace = 120.dp
private val SnackbarLift = 84.dp

/** Snackbars in the raised surface colour, so messages match the cards. */
@Composable
fun WayfareSnackbarHost(
    state: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    SnackbarHost(state, modifier) { data ->
        Snackbar(
            snackbarData = data,
            shape = MaterialTheme.shapes.large,
            containerColor = SurfaceRaised,
            contentColor = TextPrimary,
            actionColor = MaterialTheme.colorScheme.tertiary,
        )
    }
}
