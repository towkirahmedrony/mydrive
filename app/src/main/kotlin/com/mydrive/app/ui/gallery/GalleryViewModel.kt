package com.mydrive.app.ui.gallery

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.mydrive.app.data.album.AlbumMutationResult
import com.mydrive.app.data.album.GalleryAlbumCatalog
import com.mydrive.app.data.media.MediaLibraryPaging
import com.mydrive.app.data.model.AlbumFolder
import com.mydrive.app.data.model.MediaItem
import com.mydrive.app.data.model.MediaType
import com.mydrive.app.data.repository.MediaRepository
import com.mydrive.app.ui.selection.BulkActionProgress
import com.mydrive.app.ui.selection.GallerySelectionController
import com.mydrive.app.ui.selection.MediaSelection
import com.mydrive.app.ui.selection.MediaSelectionActions
import com.mydrive.app.ui.util.dateGroupLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class GalleryFilter {
    ALL, PHOTOS, VIDEOS, FAVORITES
}

enum class BrowsingOrder {
    NEWEST_FIRST, OLDEST_FIRST
}

data class MediaGroup(
    val label: String,
    val items: List<MediaItem>
)

data class GalleryUiState(
    val filter: GalleryFilter,
    val query: String,
    val groups: List<MediaGroup>,
    val isLoading: Boolean = false,
    /** The persisted gallery is being read; nothing is known yet, so no spinner. */
    val isRestoring: Boolean = false,
    val isRefreshing: Boolean = false,
    val isLoadingMore: Boolean = false,
    val hasNextPage: Boolean = false,
    val needsPermission: Boolean = false,
    val permissionDenied: Boolean = false,
    val accessPartial: Boolean = false,
    val errorMessage: String? = null,
    val hasMedia: Boolean = false,
    val selectedIds: Set<String> = emptySet(),
    val selectionMode: Boolean = false,
    val bulkProgress: BulkActionProgress = BulkActionProgress(),
    val browsingOrder: BrowsingOrder = BrowsingOrder.NEWEST_FIRST,
    val gridColumns: Int = 3,
    val immersiveView: Boolean = false,
    val destinationAlbums: List<AlbumFolder> = emptyList(),
    val userMessage: String? = null
)

class GalleryViewModel(
    private val repository: MediaRepository,
    private val app: Application
) : ViewModel() {

    private val filter = MutableStateFlow(GalleryFilter.ALL)
    private val query = MutableStateFlow("")
    private val browsingOrder = MutableStateFlow(BrowsingOrder.NEWEST_FIRST)
    private val gridColumns = MutableStateFlow(3)
    private val immersiveView = MutableStateFlow(false)
    private val userMessage = MutableStateFlow<String?>(null)

    val selection = GallerySelectionController(
        repository = repository,
        app = app,
        scope = viewModelScope,
        visibleItems = { currentVisibleItems() }
    )

    private val actions = MediaSelectionActions(
        repository = repository,
        app = app,
        scope = viewModelScope,
        selection = selection,
        selectedItems = { selectedVisibleItems() },
        onMessage = { userMessage.value = it }
    )

    init {
        // Not forced: the repository already restored the last known gallery from
        // disk before this ViewModel existed, so opening Photos only *reconciles*
        // in the background. A forced pass here would bypass the launch throttle
        // and start a second device scan on top of the app-start one.
        refresh(force = false)
        viewModelScope.launch {
            combine(repository.media, filter, query, browsingOrder) { _, _, _, _ -> currentVisibleItems() }
                .collect { selection.published(it) }
        }
    }

    val uiState: StateFlow<GalleryUiState> = combine(
        combine(
            combine(repository.media, repository.loadState, filter, query, browsingOrder) { media, load, currentFilter, currentQuery, currentOrder ->
                val filtered = applyVisibleFilter(media, currentFilter, currentQuery)
                val grouped = MediaLibraryPaging.groupChronologically(filtered) { dateGroupLabel(it) }
                    .map { (label, items) -> MediaGroup(label, items) }
                val groups = if (currentOrder == BrowsingOrder.OLDEST_FIRST) {
                    grouped.reversed().map { group -> group.copy(items = group.items.reversed()) }
                } else {
                    grouped
                }
                GalleryUiState(
                    filter = currentFilter,
                    query = currentQuery,
                    groups = groups,
                    browsingOrder = currentOrder,
                    isLoading = load.isLoading,
                    isRestoring = load.isRestoring,
                    isRefreshing = load.isRefreshing,
                    isLoadingMore = load.isLoadingMore,
                    hasNextPage = load.hasNextPage,
                    needsPermission = load.needsPermission,
                    permissionDenied = load.permissionDenied,
                    accessPartial = load.accessPartial,
                    errorMessage = load.errorMessage,
                    hasMedia = media.isNotEmpty()
                )
            },
            selection.selection,
            selection.progress,
            gridColumns,
            immersiveView
        ) { base, rawSelection, progress, currentColumns, currentImmersive ->
            val pruned = MediaSelection.intersectVisible(
                rawSelection,
                MediaSelection.eligibleIdSet(base.groups.flatMap { it.items })
            )
            base.copy(
                selectedIds = pruned.selectedIds,
                selectionMode = pruned.mode,
                bulkProgress = progress,
                gridColumns = currentColumns,
                immersiveView = currentImmersive
            )
        },
        repository.albums,
        userMessage
    ) { base, albums, message ->
        base.copy(
            destinationAlbums = albums.filter { it.isUserAlbum },
            userMessage = message
        )
    }.flowOn(Dispatchers.Default).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = GalleryUiState(
            filter = GalleryFilter.ALL,
            query = "",
            groups = emptyList(),
            isLoading = repository.loadState.value.isLoading,
            isRestoring = repository.loadState.value.isRestoring,
            isRefreshing = repository.loadState.value.isRefreshing,
            isLoadingMore = repository.loadState.value.isLoadingMore,
            hasNextPage = repository.loadState.value.hasNextPage,
            needsPermission = repository.loadState.value.needsPermission,
            permissionDenied = repository.loadState.value.permissionDenied,
            accessPartial = repository.loadState.value.accessPartial
        )
    )

    fun setFilter(value: GalleryFilter) {
        filter.value = value
    }

    fun setQuery(value: String) {
        query.update { value }
    }

    fun zoomIn() {
        gridColumns.update { (it - 1).coerceAtLeast(2) }
    }

    fun zoomOut() {
        gridColumns.update { (it + 1).coerceAtMost(5) }
    }

    fun setBrowsingOrder(value: BrowsingOrder) {
        browsingOrder.value = value
    }

    fun toggleImmersiveView() {
        immersiveView.update { !it }
    }

    fun permissionPermissions(): Array<String> = repository.requiredPermissions()

    fun onPermissionResult() {
        repository.markPermissionAsked()
        refresh(force = true)
    }

    fun refresh(force: Boolean = true) {
        viewModelScope.launch {
            repository.refresh(force = force)
        }
    }

    fun loadMore() {
        val state = uiState.value
        if (!state.hasNextPage || state.isLoadingMore || state.isLoading || state.isRefreshing) return
        viewModelScope.launch {
            repository.appendNextPage()
        }
    }

    fun visibleItemIds(): List<String> {
        return uiState.value.groups.flatMap { group -> group.items.map { it.id } }
    }

    fun createAlbumFromSelection(name: String, moveFromSource: Boolean = false): String? {
        val ids = selection.selection.value.selectedIds.toList()
        val result = repository.createAlbum(name)
        if (result !is AlbumMutationResult.Created) {
            return GalleryAlbumCatalog.nameErrorMessage(result) ?: "Could not create album"
        }
        if (ids.isNotEmpty()) {
            repository.addMediaToAlbum(result.albumId, ids)
        }
        selection.clearSelection()
        userMessage.value = if (moveFromSource) {
            "Moved to \"${result.name}\""
        } else {
            "Album \"${result.name}\" created"
        }
        return null
    }

    fun transferSelectionToAlbum(destinationId: String, copy: Boolean) {
        val ids = selection.selection.value.selectedIds.toList()
        if (ids.isEmpty()) return
        val result = if (copy) {
            repository.addMediaToAlbum(destinationId, ids)
        } else {
            repository.moveMediaToAlbum(null, destinationId, ids)
        }
        val added = (result as? AlbumMutationResult.MembersChanged)?.added ?: 0
        if (added > 0) {
            selection.clearSelection()
            userMessage.value = if (copy) {
                if (added == 1) "Copied to album" else "$added items copied"
            } else {
                GalleryAlbumCatalog.moveToAlbumMessage(added)
            }
        } else {
            userMessage.value = if (copy) "Nothing copied" else "Nothing moved"
        }
    }

    fun hideSelected() = actions.hideSelected()

    fun copySelectedToClipboard() = actions.copySelectedToClipboard()

    fun exportSelectedPdf() = actions.exportSelectedPdf()

    fun printSelected() = actions.printSelected()

    fun moveSelectedToPrivateSpace() = actions.moveSelectedToPrivateSpace()

    fun showMessage(message: String) {
        userMessage.value = message
    }

    fun consumeUserMessage() {
        userMessage.value = null
    }

    private fun selectedVisibleItems(): List<MediaItem> {
        val ids = selection.selection.value.selectedIds
        if (ids.isEmpty()) return emptyList()
        return currentVisibleItems().filter { it.id in ids }
    }

    private fun currentVisibleItems(): List<MediaItem> {
        val items = applyVisibleFilter(repository.media.value, filter.value, query.value)
        return if (browsingOrder.value == BrowsingOrder.OLDEST_FIRST) items.reversed() else items
    }

    companion object {
        fun applyVisibleFilter(
            media: List<MediaItem>,
            currentFilter: GalleryFilter,
            currentQuery: String
        ): List<MediaItem> = media
            .filter { item ->
                when (currentFilter) {
                    GalleryFilter.ALL -> true
                    GalleryFilter.PHOTOS -> item.type == MediaType.PHOTO
                    GalleryFilter.VIDEOS -> item.type == MediaType.VIDEO
                    GalleryFilter.FAVORITES -> item.isFavorite
                }
            }
            .filter { item ->
                currentQuery.isBlank() || item.filename.contains(currentQuery, ignoreCase = true)
            }

        fun factory(repository: MediaRepository, app: Application): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return GalleryViewModel(repository, app) as T
                }
            }
    }
}
