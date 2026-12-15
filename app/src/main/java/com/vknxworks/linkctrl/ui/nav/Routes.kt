package com.vknxworks.linkctrl.ui.nav

import kotlinx.serialization.Serializable

// Tabs
@Serializable data object DevicesRoute
@Serializable data object RemoteRoute

// Opened from the profile picture: the You page, and Settings from there
@Serializable data object YouRoute
@Serializable data object SettingsRoute
@Serializable data object NotificationAppsRoute
@Serializable data object AddressesRoute
@Serializable data object TouchpadSettingsRoute

// A device and what you can do with it
@Serializable data class DeviceRoute(val id: String)
@Serializable data class PluginsRoute(val id: String)
@Serializable data class TouchpadRoute(val id: String, val presenter: Boolean = false)
@Serializable data class CommandsRoute(val id: String)
@Serializable data class VolumeRoute(val id: String)
