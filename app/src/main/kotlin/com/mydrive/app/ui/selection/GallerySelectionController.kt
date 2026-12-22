package com.mydrive.app.ui.selection

import android.app.Application
import android.content.Context
import android.content.IntentSender
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import com.mydrive.app.MyDriveApp
import com.mydrive.app.data.local.VaultItemEntity
import com.mydrive.app.data.media.FullImageLoader
import com.mydrive.app.data.model.MediaItem
import com.mydrive.app.data.model.MediaType
import com.mydrive.app.data.model.cacheVersion
import com.mydrive.app.data.repository.DeleteMediaResult
import com.mydrive.app.data.repository.MediaRepository
import com.mydrive.app.data.repository.RemoveFromLibraryResult
import com.mydrive.app.data.vault.VaultCrypto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.UUID

data class GalleryDeleteConfirmation(
    val intentSender: IntentSender,
    val alreadyPerformedOnApproval: Boolean,
    val currentId: String,
    val remainingIds: List<String>,
    /** True when the confirmation belongs to the Hide flow instead of Delete. */
    val hide: Boolean = false
)

data class GalleryManageMediaRequest(
    val currentId: String,
    val remainingIds: List<String>
)

sealed class GallerySelectionSheet {
    data object Hidden : GallerySelectionSheet()
    data class TrashConfirm(val ids: List<String>) : GallerySelectionSheet()
}

/**
 * Shared Photos/Albums multi-select coordinator.
 *
 * Tracks selection by stable media id and routes bulk Delete/Move through the
 * existing repository trash and move architecture. One instance per screen.
 */
class GallerySelectionController(
    private val repository: MediaRepository,
    app: Application,
    private val scope: CoroutineScope,
    private val visibleItems: () -> List<MediaItem>
) {
    private val application: Application = app
    private val context: Context = app.applicationContext

    private val _selection = MutableStateFlow(MediaSelectionState())
    val selection: StateFlow<MediaSelectionState> = _selection

    private val _progress = MutableStateFlow(BulkActionProgress())
    val progress: StateFlow<BulkActionProgress> = _progress

    private val _sheet = MutableStateFlow<GallerySelectionSheet>(GallerySelectionSheet.Hidden)
    val sheet: StateFlow<GallerySelectionSheet> = _sheet

    private val _confirmation = MutableStateFlow<GalleryDeleteConfirmation?>(null)
    val confirmation: StateFlow<GalleryDeleteConfirmation?> = _confirmation

    private val _manageMedia = MutableStateFlow<GalleryManageMediaRequest?>(null)
    val manageMedia: StateFlow<GalleryManageMediaRequest?> = _manageMedia

    private val _userMessage = MutableStateFlow<String?>(null)
    val userMessage: StateFlow<String?> = _userMessage

    private val _pendingMove = MutableStateFlow(false)
    val pendingMove: StateFlow<Boolean> = _pendingMove

    private val _pendingCopy = MutableStateFlow(false)
    val pendingCopy: StateFlow<Boolean> = _pendingCopy

    private var manageMediaRetryId: String? = null
    private var trashCounts = BulkItemCounts()
    private var trashSucceeded = ArrayList<String>()
    private var hideCounts = BulkItemCounts()
    private var hideSucceeded = ArrayList<String>()

    /** Vault records created by the current hide run, so a failed hide can be rolled back. */
    private val hideCreatedVaultItems = HashMap<String, String>()

    /** Vault record backing each pending hide, used to mark the original removed. */
    private val hideVaultItemIds = HashMap<String, String>()

    /** Local items in the current hide run whose device file awaits system confirmation. */
    private val hidePendingItems = LinkedHashMap<String, MediaItem>()

    /** Ids still queued behind the open system confirmation. */
    private var hideConfirmRemainingIds: List<String> = emptyList()

    fun published(visible: List<MediaItem>): MediaSelectionState {
        val eligible = MediaSelection.eligibleIdSet(visible)
        val next = MediaSelection.intersectVisible(_selection.value, eligible)
        if (next != _selection.value) _selection.value = next
        return next
    }

    fun onItemClick(id: String, openViewer: (String) -> Unit) {
        if (_selection.value.mode) {
            toggle(id)
        } else {
            openViewer(id)
        }
    }

    fun onItemLongClick(id: String) {
        val eligible = MediaSelection.eligibleIdSet(visibleItems())
        _selection.value = if (_selection.value.mode) {
            MediaSelection.toggle(_selection.value, id, eligible)
        } else {
            MediaSelection.enter(id, eligible)
        }
    }

    fun toggle(id: String) {
        val eligible = MediaSelection.eligibleIdSet(visibleItems())
        _selection.value = MediaSelection.toggle(_selection.value, id, eligible)
    }

    /** Adds the tile under a drag gesture to the selection; never deselects. */
    fun selectDuringDrag(id: String) {
        val eligible = MediaSelection.eligibleIdSet(visibleItems())
        _selection.value = MediaSelection.add(_selection.value, id, eligible)
    }

    fun selectAll() {
        _selection.value = MediaSelection.selectAll(MediaSelection.eligibleIds(visibleItems()))
    }

    fun clearSelection() {
        _selection.value = MediaSelection.exit()
        _sheet.value = GallerySelectionSheet.Hidden
        _pendingMove.value = false
        _pendingCopy.value = false
    }

    fun requestDeleteSelected() {
        val ids = _selection.value.selectedIds.toList()
        if (ids.isEmpty() || _progress.value.inProgress) return
        _sheet.value = GallerySelectionSheet.TrashConfirm(ids)
    }

    fun dismissSheet() {
        _sheet.value = GallerySelectionSheet.Hidden
    }

    fun confirmDeleteSelected() {
        val ids = when (val sheet = _sheet.value) {
            is GallerySelectionSheet.TrashConfirm -> sheet.ids
            GallerySelectionSheet.Hidden -> emptyList()
        }
        _sheet.value = GallerySelectionSheet.Hidden
        if (ids.isEmpty()) return
        trashCounts = BulkItemCounts()
        trashSucceeded = ArrayList()
        manageMediaRetryId = null
        runTrash(ids)
    }

    fun requestMoveSelected() {
        if (_selection.value.selectedIds.isEmpty() || _progress.value.inProgress) return
        _pendingMove.value = true
    }

    fun cancelPendingMove() {
        _pendingMove.value = false
    }

    fun requestCopySelected() {
        if (_selection.value.selectedIds.isEmpty() || _progress.value.inProgress) return
        _pendingCopy.value = true
    }

    fun cancelPendingCopy() {
        _pendingCopy.value = false
    }

    fun copyToDestination(destUri: Uri) {
        _pendingCopy.value = false
        val ids = _selection.value.selectedIds.toList()
        if (ids.isEmpty()) return
        scope.launch {
            val succeededIds = ArrayList<String>()
            var failed = 0
            withContext(Dispatchers.IO) {
                ids.forEachIndexed { index, id ->
                    _progress.value = BulkActionProgress(
                        inProgress = true,
                        kind = BulkActionKind.COPY,
                        processed = index,
                        total = ids.size
                    )
                    val ok = repository.copyMedia(context, id, destUri, refreshAfter = false)
                    if (ok) succeededIds.add(id) else failed++
                }
                repository.refresh(force = true)
            }
            _progress.value = BulkActionProgress()
            if (succeededIds.isNotEmpty()) {
                _selection.value = MediaSelection.minus(_selection.value, succeededIds)
            }
            if (_selection.value.selectedIds.isEmpty()) clearSelection()
            _userMessage.value = when {
                failed == 0 -> if (succeededIds.size == 1) "Copied successfully" else "${succeededIds.size} items copied"
                succeededIds.isEmpty() -> if (failed == 1) "Copy failed" else "$failed items could not be copied"
                else -> "${succeededIds.size} copied, $failed failed"
            }
        }
    }

    fun moveToDestination(destUri: Uri) {
        _pendingMove.value = false
        val ids = _selection.value.selectedIds.toList()
        if (ids.isEmpty()) return
        scope.launch {
            val succeededIds = ArrayList<String>()
            var failed = 0
            withContext(Dispatchers.IO) {
                ids.forEachIndexed { index, id ->
                    _progress.value = BulkActionProgress(
                        inProgress = true,
                        kind = BulkActionKind.MOVE,
                        processed = index,
                        total = ids.size
                    )
                    val ok = repository.moveMedia(context, id, destUri, refreshAfter = false)
                    if (ok) succeededIds.add(id) else failed++
                }
                repository.refresh(force = true)
            }
            val counts = BulkItemCounts(succeeded = succeededIds.size, failed = failed)
            _progress.value = BulkActionProgress()
            if (succeededIds.isNotEmpty()) {
                _selection.value = MediaSelection.minus(_selection.value, succeededIds)
            }
            if (_selection.value.selectedIds.isEmpty()) clearSelection()
            _userMessage.value = MediaSelection.moveResultMessage(counts)
        }
    }

    fun onSystemConfirmationResult(approved: Boolean) {
        val request = _confirmation.value ?: return
        _confirmation.value = null
        if (request.hide) {
            handleHideConfirmation(request, approved)
            return
        }
        if (!approved) {
            trashCounts = recordTrashFailure(trashCounts)
            finishOrContinue(skipId = request.currentId, remaining = request.remainingIds)
            return
        }
        if (request.alreadyPerformedOnApproval) {
            scope.launch {
                val snapshot = repository.mediaById(request.currentId)
                val finalized = repository.finalizeLocalDelete(request.currentId, refreshAfter = false)
                if (finalized) {
                    repository.moveCloudToTrash(request.currentId, snapshot, refreshAfter = false)
                    trashCounts = recordTrashSuccess(trashCounts, RemoveFromLibraryResult.Success)
                    trashSucceeded.add(request.currentId)
                } else {
                    trashCounts = recordTrashFailure(trashCounts)
                }
                finishOrContinue(skipId = request.currentId, remaining = request.remainingIds)
            }
        } else {
            runTrash(listOf(request.currentId) + request.remainingIds)
        }
    }

    fun manageMediaIntent() = repository.manageMediaRequestIntent()

    fun onManageMediaAccessResult() {
        val request = _manageMedia.value ?: return
        _manageMedia.value = null
        repository.markManageMediaAsked()
        if (repository.canManageMedia()) {
            runTrash(listOf(request.currentId) + request.remainingIds)
        } else {
            trashCounts = recordTrashFailure(trashCounts)
            finishOrContinue(skipId = request.currentId, remaining = request.remainingIds)
        }
    }

    fun consumeUserMessage() {
        _userMessage.value = null
    }

    // ── Hide ─────────────────────────────────────────────────────────────────

    /**
     * Hides the selected media.
     *
     * A hidden photo is not merely removed from the My Drive library: an encrypted
     * copy is stored in the Private Vault, and the original is deleted from the
     * phone's MediaStore, so it is gone from the phone's storage and from every
     * other gallery app. Android may ask the user to confirm the file deletion; the
     * hide is rolled back if that confirmation is denied.
     */
    fun requestHideSelected() {
        val ids = _selection.value.selectedIds.toList()
        if (ids.isEmpty() || _progress.value.inProgress) return
        hideCounts = BulkItemCounts()
        hideSucceeded = ArrayList()
        hideCreatedVaultItems.clear()
        hideVaultItemIds.clear()
        hidePendingItems.clear()
        hideConfirmRemainingIds = emptyList()
        runHide(ids)
    }

    private fun runHide(ids: List<String>) {
        if (ids.isEmpty()) {
            completeHide()
            return
        }
        scope.launch { processHideQueue(ids) }
    }

    private sealed interface HidePrep {
        /** The item has no file on this phone; hiding the library entry is the whole hide. */
        data object NotLocal : HidePrep
        data object Failed : HidePrep
        data class LocalItem(val item: MediaItem) : HidePrep
    }

    /**
     * Hides every id in [ids]. Library hide and the encrypted vault copy happen
     * first for each item. Files the app may not delete directly are collected and
     * removed through ONE system delete request, so the allow dialog shows once
     * for the whole selection instead of once per photo.
     */
    private suspend fun processHideQueue(ids: List<String>) {
        val pendingConsent = ArrayList<String>()
        for ((index, id) in ids.withIndex()) {
            val processed = hideCounts.total
            _progress.value = BulkActionProgress(
                inProgress = true,
                kind = BulkActionKind.HIDE,
                processed = processed + index,
                total = processed + ids.size
            )
            val item = visibleItems().firstOrNull { it.id == id }
                ?: repository.deviceMediaById(id)
                ?: repository.mediaById(id)
            when (val prep = prepareHide(id, item)) {
                HidePrep.NotLocal -> completeHiddenItem(id)
                HidePrep.Failed -> hideCounts = hideCounts.copy(failed = hideCounts.failed + 1)
                is HidePrep.LocalItem -> {
                    when (val delete = repository.deleteMediaFromDevice(context, prep.item)) {
                        DeleteMediaResult.Success -> completeHiddenItem(id)
                        is DeleteMediaResult.RequiresSystemConfirmation -> {
                            hidePendingItems[id] = prep.item
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                // Android 11+: one delete request for the whole selection.
                                pendingConsent.add(id)
                            } else {
                                // Android 10: the system gives one confirmation per file.
                                _confirmation.value = GalleryDeleteConfirmation(
                                    intentSender = delete.intentSender,
                                    alreadyPerformedOnApproval = delete.alreadyPerformedOnApproval,
                                    currentId = id,
                                    remainingIds = emptyList(),
                                    hide = true
                                )
                                hideConfirmRemainingIds = ids.drop(index + 1)
                                return
                            }
                        }
                        DeleteMediaResult.RequiresManageMedia,
                        DeleteMediaResult.NotFound,
                        DeleteMediaResult.PermissionDenied,
                        DeleteMediaResult.Failed -> {
                            hidePendingItems.remove(id)
                            rollbackHide(id)
                            hideCounts = hideCounts.copy(failed = hideCounts.failed + 1)
                        }
                    }
                }
            }
        }
        if (pendingConsent.isNotEmpty()) {
            val items = pendingConsent.mapNotNull { hidePendingItems[it] }
            val sender = repository.createDeviceDeleteRequest(context, items)
            if (sender == null) {
                pendingConsent.forEach { id ->
                    hidePendingItems.remove(id)
                    rollbackHide(id)
                    hideCounts = hideCounts.copy(failed = hideCounts.failed + 1)
                }
                completeHide()
                return
            }
            _confirmation.value = GalleryDeleteConfirmation(
                intentSender = sender,
                alreadyPerformedOnApproval = true,
                currentId = pendingConsent.first(),
                remainingIds = pendingConsent.drop(1),
                hide = true
            )
            hideConfirmRemainingIds = emptyList()
            return
        }
        completeHide()
    }

    private suspend fun prepareHide(id: String, item: MediaItem?): HidePrep {
        val app = application as? MyDriveApp
        // Hides in the library locally first. This works with no account or offline.
        val result = repository.hideFromMyDrive(id)
        if (result != RemoveFromLibraryResult.Success) return HidePrep.Failed
        val localItem = listOfNotNull(item, repository.deviceMediaById(id))
            .firstOrNull { isLocalContentItem(it) }
            ?: return HidePrep.NotLocal
        val prepared = withContext(Dispatchers.IO) { ensureVaultCopy(app, localItem) }
        if (!prepared.ok) {
            rollbackHide(id)
            return HidePrep.Failed
        }
        prepared.createdVaultItemId?.let { hideCreatedVaultItems[id] = it }
        prepared.vaultItemId?.let { hideVaultItemIds[id] = it }
        return HidePrep.LocalItem(localItem)
    }

    private suspend fun completeHiddenItem(id: String) {
        val app = application as? MyDriveApp
        markVaultOriginalRemoved(app, hideVaultItemIds[id])
        hidePendingItems.remove(id)
        hideCounts = hideCounts.copy(succeeded = hideCounts.succeeded + 1)
        hideSucceeded.add(id)
    }

    private fun handleHideConfirmation(request: GalleryDeleteConfirmation, approved: Boolean) {
        val coveredIds = listOf(request.currentId) + request.remainingIds
        val remainingAfter = hideConfirmRemainingIds
        hideConfirmRemainingIds = emptyList()
        scope.launch {
            if (!approved) {
                coveredIds.forEach { id ->
                    hidePendingItems.remove(id)
                    rollbackHide(id)
                    hideCounts = hideCounts.copy(failed = hideCounts.failed + 1)
                }
                finishHideOrContinue(remainingAfter)
                return@launch
            }
            if (request.alreadyPerformedOnApproval) {
                // Android 11+: the system deleted the files when the user allowed it.
                coveredIds.forEach { id -> completeHiddenItem(id) }
                finishHideOrContinue(remainingAfter)
                return@launch
            }
            // The system granted access for these files; delete them now.
            coveredIds.forEach { id ->
                val item = hidePendingItems[id]
                when (val delete = if (item != null) repository.deleteMediaFromDevice(context, item) else DeleteMediaResult.Failed) {
                    DeleteMediaResult.Success -> completeHiddenItem(id)
                    is DeleteMediaResult.RequiresSystemConfirmation -> {
                        hidePendingItems.remove(id)
                        rollbackHide(id)
                        hideCounts = hideCounts.copy(failed = hideCounts.failed + 1)
                    }
                    else -> {
                        hidePendingItems.remove(id)
                        rollbackHide(id)
                        hideCounts = hideCounts.copy(failed = hideCounts.failed + 1)
                    }
                }
            }
            finishHideOrContinue(remainingAfter)
        }
    }

    private fun finishHideOrContinue(remaining: List<String>) {
        if (remaining.isEmpty()) {
            completeHide()
        } else {
            runHide(remaining)
        }
    }

    private fun completeHide() {
        scope.launch {
            repository.refresh(force = true)
            _progress.value = BulkActionProgress()
            if (hideSucceeded.isNotEmpty()) {
                _selection.value = MediaSelection.minus(_selection.value, hideSucceeded)
            }
            if (_selection.value.selectedIds.isEmpty()) {
                _selection.value = MediaSelection.exit()
            }
            _userMessage.value = when {
                hideCounts.failed == 0 && hideCounts.succeeded == 1 ->
                    "Hidden from gallery and phone storage"
                hideCounts.failed == 0 ->
                    "${hideCounts.succeeded} items hidden from gallery and phone storage"
                hideCounts.succeeded == 0 -> "Could not hide selected items"
                else -> "${hideCounts.succeeded} hidden, ${hideCounts.failed} failed"
            }
            hideCounts = BulkItemCounts()
            hideSucceeded = ArrayList()
            hideCreatedVaultItems.clear()
            hideVaultItemIds.clear()
            hidePendingItems.clear()
            hideConfirmRemainingIds = emptyList()
        }
    }

    /** Reverts a failed or denied hide so the photo stays visible and on the phone. */
    private suspend fun rollbackHide(id: String) {
        val app = application as? MyDriveApp
        val created = hideCreatedVaultItems.remove(id)
        hideVaultItemIds.remove(id)
        if (app != null && created != null) {
            runCatching { app.vaultDao.delete(created) }
            runCatching { app.vaultCrypto.deleteVaultCopy(created) }
        }
        repository.unhideFromMyDrive(id)
    }

    private fun isLocalContentItem(item: MediaItem): Boolean {
        if (!item.originLocal && item.mediaStoreId <= 0L) return false
        val uri = runCatching { Uri.parse(item.uri) }.getOrNull() ?: return false
        return uri.scheme == "content" && !uri.authority.isNullOrBlank()
    }

    private fun vaultLocalId(item: MediaItem): Long =
        item.mediaStoreId.takeIf { it > 0L }
            ?: -(kotlin.math.abs(item.id.hashCode()).toLong() + 1L)

    private data class VaultPrepResult(
        val ok: Boolean,
        val vaultItemId: String? = null,
        /** Set only when this call created the vault record (safe to roll back). */
        val createdVaultItemId: String? = null
    )

    private suspend fun ensureVaultCopy(app: MyDriveApp?, item: MediaItem): VaultPrepResult {
        if (app == null) return VaultPrepResult(false)
        val localId = vaultLocalId(item)
        val existing = runCatching { app.vaultDao.findActiveByLocalMediaId(localId) }.getOrNull()
        if (existing != null) {
            return VaultPrepResult(ok = true, vaultItemId = existing.vaultItemId)
        }
        val stream = openStreamForVault(item, app) ?: return VaultPrepResult(false)
        val vaultItemId = UUID.randomUUID().toString()
        val result = runCatching {
            stream.use { app.vaultCrypto.encryptToVault(vaultItemId, it) }
        }.getOrNull()
        if (result !is VaultCrypto.VaultWriteResult.Success) return VaultPrepResult(false)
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
            runCatching { app.vaultCrypto.deleteVaultCopy(vaultItemId) }
            return VaultPrepResult(false)
        }
        return VaultPrepResult(ok = true, vaultItemId = vaultItemId, createdVaultItemId = vaultItemId)
    }

    private suspend fun markVaultOriginalRemoved(app: MyDriveApp?, vaultItemId: String?) {
        if (app == null || vaultItemId.isNullOrBlank()) return
        runCatching {
            app.vaultDao.updateStatus(
                vaultItemId = vaultItemId,
                status = VaultItemEntity.STATUS_READY,
                updatedAt = System.currentTimeMillis(),
                originalRemoved = true
            )
        }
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

    private fun runTrash(ids: List<String>) {
        if (ids.isEmpty()) {
            completeTrash()
            return
        }
        scope.launch { processTrashQueue(ids) }
    }

    private suspend fun processTrashQueue(ids: List<String>) {
        var remaining = ids
        while (remaining.isNotEmpty()) {
            val id = remaining.first()
            val rest = remaining.drop(1)
            val processed = trashCounts.total
            val total = processed + remaining.size
            _progress.value = BulkActionProgress(
                inProgress = true,
                kind = BulkActionKind.DELETE,
                processed = processed,
                total = total
            )
            val item = visibleItems().firstOrNull { it.id == id } ?: repository.mediaById(id)
            when (trashAttemptFor(item)) {
                TrashAttempt.CLOUD_ONLY -> {
                    val cloud = repository.moveCloudToTrash(id, item, refreshAfter = false)
                    trashCounts = recordTrashSuccess(trashCounts, cloud)
                    trashSucceeded.add(id)
                    remaining = rest
                }
                TrashAttempt.LOCAL_THEN_CLOUD -> {
                    when (val decision = interpretLocalTrash(repository.deleteMediaWithResult(context, id))) {
                        LocalTrashDecision.Finalize -> {
                            val snapshot = item ?: repository.mediaById(id)
                            repository.finalizeLocalDelete(id, refreshAfter = false)
                            val cloud = repository.moveCloudToTrash(id, snapshot, refreshAfter = false)
                            trashCounts = recordTrashSuccess(trashCounts, cloud)
                            trashSucceeded.add(id)
                            remaining = rest
                        }
                        LocalTrashDecision.CloudOnly -> {
                            val cloud = repository.moveCloudToTrash(id, item, refreshAfter = false)
                            trashCounts = recordTrashSuccess(trashCounts, cloud)
                            trashSucceeded.add(id)
                            remaining = rest
                        }
                        is LocalTrashDecision.PauseSystem -> {
                            _confirmation.value = GalleryDeleteConfirmation(
                                intentSender = decision.intentSender,
                                alreadyPerformedOnApproval = decision.alreadyPerformedOnApproval,
                                currentId = id,
                                remainingIds = rest
                            )
                            return
                        }
                        LocalTrashDecision.PauseManageMedia -> {
                            if (manageMediaRetryId == id) {
                                manageMediaRetryId = null
                                trashCounts = recordTrashFailure(trashCounts)
                                remaining = rest
                            } else {
                                manageMediaRetryId = id
                                _manageMedia.value = GalleryManageMediaRequest(id, rest)
                                return
                            }
                        }
                        LocalTrashDecision.Fail -> {
                            trashCounts = recordTrashFailure(trashCounts)
                            remaining = rest
                        }
                    }
                }
            }
        }
        completeTrash()
    }

    private fun finishOrContinue(skipId: String, remaining: List<String>) {
        _selection.value = MediaSelection.minus(_selection.value, listOf(skipId))
        if (remaining.isEmpty()) {
            completeTrash()
        } else {
            runTrash(remaining)
        }
    }

    private fun completeTrash() {
        scope.launch {
            repository.refresh(force = true)
            _progress.value = BulkActionProgress()
            if (trashSucceeded.isNotEmpty()) {
                _selection.value = MediaSelection.minus(_selection.value, trashSucceeded)
            }
            if (_selection.value.selectedIds.isEmpty()) {
                _selection.value = MediaSelection.exit()
            }
            _userMessage.value = MediaSelection.trashResultMessage(trashCounts)
            trashCounts = BulkItemCounts()
            trashSucceeded = ArrayList()
            manageMediaRetryId = null
        }
    }
}
