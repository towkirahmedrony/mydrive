package com.mydrive.app.ui.selection

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.print.PrintManager
import com.mydrive.app.data.model.MediaItem
import com.mydrive.app.data.model.MediaType
import com.mydrive.app.data.repository.MediaRepository
import com.mydrive.app.ui.album.AlbumPrintAdapter
import com.mydrive.app.ui.album.createSelectionPdfFile
import com.mydrive.app.ui.album.sharePdfFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Bulk actions for the selected media in Photos and Album screens:
 * Hide, Move to Private space, Copy to clipboard, PDF/PPT and Print.
 * One implementation shared by both screens.
 *
 * Hide and Move to Private space share the hide flow owned by
 * [GallerySelectionController]: encrypt into the Private Vault, hide from the My
 * Drive library, and remove the original file from the phone's storage.
 */
class MediaSelectionActions(
    private val repository: MediaRepository,
    private val app: Application,
    private val scope: CoroutineScope,
    private val selection: GallerySelectionController,
    private val selectedItems: () -> List<MediaItem>,
    private val onMessage: (String) -> Unit
) {

    fun hideSelected() {
        selection.requestHideSelected()
    }

    fun copySelectedToClipboard() {
        val items = selectedItems()
        if (items.isEmpty()) return
        val clipboard = app.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        if (clipboard == null) {
            onMessage("Clipboard is not available")
            return
        }
        val uris = items.mapNotNull { item ->
            runCatching { Uri.parse(item.uri) }.getOrNull()?.takeIf { it.scheme == "content" }
        }
        if (uris.isNotEmpty()) {
            val clip = ClipData.newUri(app.contentResolver, "My Drive media", uris.first())
            uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
            clipboard.setPrimaryClip(clip)
            onMessage(
                if (items.size == 1) "Copied to clipboard" else "${items.size} items copied to clipboard"
            )
        } else {
            clipboard.setPrimaryClip(
                ClipData.newPlainText("My Drive media", items.joinToString("\n") { it.filename })
            )
            onMessage("Copied to clipboard")
        }
    }

    fun exportSelectedPdf() {
        val items = selectedItems().filter { it.type == MediaType.PHOTO }
        if (items.isEmpty()) {
            onMessage("No photos to convert")
            return
        }
        scope.launch {
            val file = withContext(Dispatchers.IO) {
                runCatching { createSelectionPdfFile(app, items) }.getOrNull()
            }
            if (file == null) {
                onMessage("Could not create PDF")
                return@launch
            }
            if (!sharePdfFile(app, file)) {
                onMessage("Could not share PDF")
            }
        }
    }

    fun printSelected() {
        val items = selectedItems().filter { it.type == MediaType.PHOTO }
        if (items.isEmpty()) {
            onMessage("No photos to print")
            return
        }
        val printManager = app.getSystemService(Context.PRINT_SERVICE) as? PrintManager
        if (printManager == null) {
            onMessage("Printing is not available")
            return
        }
        printManager.print("My Drive photos", AlbumPrintAdapter(app, items), null)
    }

    fun moveSelectedToPrivateSpace() {
        selection.requestHideSelected()
    }
}
