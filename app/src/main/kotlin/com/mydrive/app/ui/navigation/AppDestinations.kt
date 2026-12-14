package com.mydrive.app.ui.navigation

import android.net.Uri

sealed class AppDestination(val route: String) {
    data object Photos : AppDestination("photos")
    data object Albums : AppDestination("albums")
    data object Favorites : AppDestination("favorites")
    data object Sync : AppDestination("sync")
    data object Settings : AppDestination("settings")
    data object MediaViewer : AppDestination("viewer/{mediaId}?albumId={albumId}") {
        fun create(mediaId: String, albumId: String? = null): String {
            val encodedId = Uri.encode(mediaId)
            return if (albumId.isNullOrBlank()) {
                "viewer/$encodedId"
            } else {
                "viewer/$encodedId?albumId=${Uri.encode(albumId)}"
            }
        }
    }
    data object PhotoEditor : AppDestination("editor/{mediaId}") {
        fun create(mediaId: String): String = "editor/${Uri.encode(mediaId)}"
    }
    data object AlbumDetail : AppDestination("album/{albumId}") {
        fun create(albumId: String) = "album/${Uri.encode(albumId)}"
    }
    data object Trash : AppDestination("trash")
    data object TrashViewer : AppDestination("trash-viewer/{mediaId}") {
        fun create(mediaId: String) = "trash-viewer/${Uri.encode(mediaId)}"
    }
    data object TelegramSettings : AppDestination("settings/telegram")

    /**
     * Sign-in reached from the guest gallery. Storage and backup need an account;
     * browsing the device photos does not.
     */
    data object SignIn : AppDestination("signin")
    data object DeveloperConsole : AppDestination("settings/developer-console")

    /**
     * Private Vault entry point, reached from Settings. It is deliberately NOT in
     * [bottomDestinations] or [galleryDestinations]: hidden media must not be
     * discoverable from the normal Photos/Albums navigation.
     */
    data object HiddenPhotos : AppDestination("settings/hidden-photos")

    /**
     * Dedicated Vault Settings screen, opened from inside the unlocked Vault. It is
     * a separate route so the media gallery never hosts security/PIN configuration.
     */
    data object VaultSettings : AppDestination("settings/hidden-photos/settings")
}

val bottomDestinations = listOf(
    AppDestination.Photos,
    AppDestination.Albums,
    AppDestination.Settings
)

val galleryDestinations = listOf(
    AppDestination.Photos,
    AppDestination.Albums
)
