package dev.letsmoe.wayfare.ui.navigation

import kotlinx.serialization.Serializable

/** The screens of the app. A route with fields carries what its screen needs to open. */
@Serializable
data object HomeRoute

/** The three pages of creating a game share this graph, and with it one view model. */
@Serializable
data object NewGameGraph

@Serializable
data object NewGameGameRoute

@Serializable
data object NewGameSetupRoute

@Serializable
data object NewGameTeamsRoute

/** The join flow; [invite] is filled in when the app was opened from an invite link. */
@Serializable
data class JoinRoute(
    val invite: String? = null,
)

@Serializable
data class GameRoute(
    val gameId: String,
)

@Serializable
data object SettingsRoute

@Serializable
data object BatteryGuideRoute

@Serializable
data object AboutRoute
