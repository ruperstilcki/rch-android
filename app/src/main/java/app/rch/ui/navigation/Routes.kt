package app.rch.ui.navigation

import kotlinx.serialization.Serializable

// Bottom tabs (SPEC §12): Home · Activities · Start · Statistics · Medals
@Serializable data object HomeRoute
@Serializable data object ActivitiesRoute
@Serializable data object StatsRoute
@Serializable data object MedalsRoute

// Full screen, without the tab bar
@Serializable data object RecordRoute
@Serializable data object SettingsRoute
@Serializable data class ActivityDetailRoute(val id: String)
@Serializable data object ImportRoute
@Serializable data class ShareRoute(val subject: String)
