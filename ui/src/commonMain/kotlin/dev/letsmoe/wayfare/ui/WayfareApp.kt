package dev.letsmoe.wayfare.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.navigation
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import dev.letsmoe.wayfare.session.Wayfare
import dev.letsmoe.wayfare.ui.navigation.AboutRoute
import dev.letsmoe.wayfare.ui.navigation.BatteryGuideRoute
import dev.letsmoe.wayfare.ui.navigation.GameRoute
import dev.letsmoe.wayfare.ui.navigation.HomeRoute
import dev.letsmoe.wayfare.ui.navigation.JoinRoute
import dev.letsmoe.wayfare.ui.navigation.NewGameGameRoute
import dev.letsmoe.wayfare.ui.navigation.NewGameGraph
import dev.letsmoe.wayfare.ui.navigation.NewGameSetupRoute
import dev.letsmoe.wayfare.ui.navigation.NewGameTeamsRoute
import dev.letsmoe.wayfare.ui.navigation.SettingsRoute
import dev.letsmoe.wayfare.ui.platform.Platform
import dev.letsmoe.wayfare.ui.screens.firstrun.FirstRunScreen
import dev.letsmoe.wayfare.ui.screens.game.GamePage
import dev.letsmoe.wayfare.ui.screens.home.HomeScreen
import dev.letsmoe.wayfare.ui.screens.join.JoinScreen
import dev.letsmoe.wayfare.ui.screens.join.JoinViewModel
import dev.letsmoe.wayfare.ui.screens.newgame.NewGameGamePage
import dev.letsmoe.wayfare.ui.screens.newgame.NewGameSetupPage
import dev.letsmoe.wayfare.ui.screens.newgame.NewGameTeamsPage
import dev.letsmoe.wayfare.ui.screens.newgame.NewGameViewModel
import dev.letsmoe.wayfare.ui.screens.settings.AboutScreen
import dev.letsmoe.wayfare.ui.screens.settings.BatteryGuideScreen
import dev.letsmoe.wayfare.ui.screens.settings.SettingsScreen
import dev.letsmoe.wayfare.ui.theme.Canvas
import dev.letsmoe.wayfare.ui.theme.WayfareTheme
import kotlinx.coroutines.launch

/**
 * The whole app. The Android activity calls this and nothing else.
 *
 * @param wayfare the app core.
 * @param platform what only the phone can do (see [Platform]).
 * @param initialInvite an invite link the app was opened with, if any. Once the player has a name,
 *   it opens the join screen with the invite filled in.
 */
@Composable
fun WayfareApp(
    wayfare: Wayfare,
    platform: Platform,
    initialInvite: String? = null,
) {
    WayfareTheme {
        Box(Modifier.fillMaxSize().background(Canvas)) {
            val profile by wayfare.profile.collectAsState()
            if (profile.name.isBlank()) {
                FirstRun(wayfare)
            } else {
                AppNavigation(wayfare, platform, initialInvite)
            }
        }
    }
}

@Composable
private fun FirstRun(wayfare: Wayfare) {
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    FirstRunScreen(
        saving = saving,
        onSave = { name ->
            saving = true
            scope.launch {
                wayfare.setName(name)
                saving = false
            }
        },
    )
}

@Composable
private fun AppNavigation(
    wayfare: Wayfare,
    platform: Platform,
    initialInvite: String?,
) {
    val navController = rememberNavController()
    OpenInvite(navController, initialInvite)
    NavHost(navController, startDestination = HomeRoute) {
        composable<HomeRoute> {
            HomeScreen(
                wayfare = wayfare,
                onOpenGame = { navController.navigate(GameRoute(it)) },
                onNewGame = { navController.navigate(NewGameGraph) },
                onJoin = { navController.navigate(JoinRoute()) },
                onSettings = { navController.navigate(SettingsRoute) },
            )
        }
        newGameGraph(navController, wayfare, platform)
        composable<JoinRoute> { entry ->
            val route = entry.toRoute<JoinRoute>()
            val viewModel = viewModel { JoinViewModel(wayfare, platform, route.invite) }
            JoinScreen(
                viewModel = viewModel,
                onBack = { navController.popBackStack() },
                onJoined = { navController.openGame(it) },
            )
        }
        composable<GameRoute> { entry ->
            GamePage(entry.toRoute<GameRoute>().gameId, wayfare, platform, onBack = { navController.popBackStack() })
        }
        composable<SettingsRoute> {
            SettingsScreen(
                wayfare = wayfare,
                onBack = { navController.popBackStack() },
                onBatteryGuide = { navController.navigate(BatteryGuideRoute) },
                onAbout = { navController.navigate(AboutRoute) },
            )
        }
        composable<BatteryGuideRoute> { BatteryGuideScreen(platform, onBack = { navController.popBackStack() }) }
        composable<AboutRoute> { AboutScreen(platform, onBack = { navController.popBackStack() }) }
    }
}

/**
 * Sends the player to the join screen when the app was opened from an invite. It runs once per
 * invite, and only after the player has a name, because [AppNavigation] is not shown before that.
 */
@Composable
private fun OpenInvite(
    navController: NavHostController,
    invite: String?,
) {
    var handled by remember(invite) { mutableStateOf(false) }
    LaunchedEffect(invite, handled) {
        if (invite != null && !handled) {
            handled = true
            navController.navigate(JoinRoute(invite))
        }
    }
}

/** The three pages of creating a game; see [NewGameGraph]. */
private fun NavGraphBuilder.newGameGraph(
    navController: NavHostController,
    wayfare: Wayfare,
    platform: Platform,
) {
    navigation<NewGameGraph>(startDestination = NewGameGameRoute) {
        composable<NewGameGameRoute> { entry ->
            NewGameGamePage(
                viewModel = entry.newGameViewModel(navController, wayfare, platform),
                onBack = { navController.popBackStack() },
                onPicked = { navController.navigate(NewGameSetupRoute) },
            )
        }
        composable<NewGameSetupRoute> { entry ->
            val here by platform.currentLocation.collectAsState()
            NewGameSetupPage(
                viewModel = entry.newGameViewModel(navController, wayfare, platform),
                myLocation = here,
                onBack = { navController.popBackStack() },
                onContinue = { navController.navigate(NewGameTeamsRoute) },
            )
        }
        composable<NewGameTeamsRoute> { entry ->
            NewGameTeamsPage(
                viewModel = entry.newGameViewModel(navController, wayfare, platform),
                onBack = { navController.popBackStack() },
                onCreated = { navController.openGame(it) },
            )
        }
    }
}

/** The view model the three new-game pages share, kept alive by their navigation graph. */
@Composable
private fun NavBackStackEntry.newGameViewModel(
    navController: NavHostController,
    wayfare: Wayfare,
    platform: Platform,
): NewGameViewModel {
    val graphEntry = remember(this) { navController.getBackStackEntry(NewGameGraph) }
    return viewModel(viewModelStoreOwner = graphEntry) { NewGameViewModel(wayfare, platform) }
}

/** Opens a game and drops the screen that made it from the back stack, so Back returns home. */
private fun NavHostController.openGame(gameId: String) {
    navigate(GameRoute(gameId)) { popUpTo(HomeRoute) { inclusive = false } }
}
