package com.mydrive.app.ui.selection

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.print.PrintManager
import com.mydrive.app.MyDriveApp
import com.mydrive.app.data.local.VaultItemEntity
import com.mydrive.app.data.media.FullImageLoader
import com.mydrive.app.data.model.MediaItem
import com.mydrive.app.data.model.MediaType
import com.mydrive.app.data.model.cacheVersion
import com.mydrive.app.data.repository.MediaRepository
import com.mydrive.app.data.repository.RemoveFromLibraryResult
import com.mydrive.app.data.vault.VaultCrypto
import com.mydrive.app.ui.album.AlbumPrintAdapter
import com.mydrive.app.ui.album.createSelectionPdfFile
import com.mydrive.app.ui.album.sharePdfFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.UUID

/**
 * Bulk actions for the selected media in Photos and Album screens:
 * Hide, Move to Private space, Copy to clipboard, PDF/PPT and Print.
 * One implementation shared by both screens.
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
        val ids = selection.selection.value.selectedIds.toList()
        if (ids.isEmpty()) return
        scope.launch {
            var hidden = 0
            ids.forEach { id ->
                if (repository.hideFromMyDrive(id) == RemoveFromLibraryResult.Success) hidden++
            }
            selection.clearSelection()
            onMessage(
                when {
                    hidden == 0 -> "Could not hide selected items"
                    hidden == ids.size && ids.size == 1 -> "Hidden from library"
                    hidden == ids.size -> "$hidden items hidden"
                    else -> "$hidden hidden, ${ids.size - hidden} failed"
                }
            )
        }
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
        val items = selectedItems()
        if (items.isEmpty()) return
        scope.launch {
            var moved = 0
            items.forEach { item ->
                val ok = withContext(Dispatchers.IO) {
                    runCatching { moveItemToPrivateSpace(item) }.getOrDefault(false)
                }
                if (ok) moved++
            }
            selection.clearSelection()
            onMessage(
                when (moved) {
                    0 -> "Could not move to Private space"
                    1 -> "Moved to Private space"
                    else -> "$moved items moved to Private space"
                }
            )
        }
    }

    private suspend fun moveItemToPrivateSpace(item: MediaItem): Boolean {
        val app = app as? MyDriveApp ?: return false
        val localId = item.mediaStoreId.takeIf { it > 0L }
            ?: -(kotlin.math.abs(item.id.hashCode()).toLong() + 1L)
        val existing = app.vaultDao.findActiveByLocalMediaId(localId)
        if (existing != null) return false
        val stream = openStreamForVault(item, app) ?: return false
        val vaultItemId = UUID.randomUUID().toString()
        val result = stream.use { app.vaultCrypto.encryptToVault(vaultItemId, it) }
        if (result !is VaultCrypto.VaultWriteResult.Success) return false
        val now = System.currentTimeMillis()
        val entity = VaultItemEntity(
            vaultItemId = vaultItemId,
            remoteMediaId = item.remoteMediaId,
            localMediaId = localId,
            encryptedFileName = result.fileName,
            encryptedFileSize = result.ciphertextBytes,
            encryptedSha256 = result.ciphertextSha256,
            originalMimeType = item.mimeType.ifBlank {
                if (item.type == MediaType.VIDEO) "video/*" else "image/*"
            },
            originalFileName = item.filename,
            originalFileSize = item.fileSizeBytes,
            vaultStatus = VaultItemEntity.STATUS_READY,
            createdAt = now,
            updatedAt = now,
            hiddenAt = now,
            restoredAt = null,
            originalRemoved = false
        )
        val inserted = runCatching { app.vaultDao.upsert(entity) }.isSuccess
        if (!inserted) {
            app.vaultCrypto.deleteVaultCopy(vaultItemId)
            return false
        }
        repository.hideFromMyDrive(item.id)
        return true
    }

    private suspend fun openStreamForVault(item: MediaItem, app: MyDriveApp): InputStream? {
        val uri = runCatching { Uri.parse(item.uri) }.getOrNull()
        if (uri != null && (uri.scheme == "content" || uri.scheme == "file")) {
            val stream = runCatching { app.contentResolver.openInputStream(uri) }.getOrNull()
            if (stream != null) return stream
        }
        val bitmap = FullImageLoader.load(
            context = app,
            uriString = item.displayUri,
            maxDimPx = 2048,
            fallbackMediaId = item.remoteMediaId,
            previewUri = item.thumbnailUrl,
            sessionProvider = app.sessionProvider,
            version = item.cacheVersion
        ) ?: return null
        val output = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 92, output)
        return ByteArrayInputStream(output.toByteArray())
    }
}
