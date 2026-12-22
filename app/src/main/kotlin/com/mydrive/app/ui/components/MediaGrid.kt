package com.mydrive.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mydrive.app.ui.theme.Copper
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import com.mydrive.app.data.media.ThumbnailLoader
import com.mydrive.app.data.model.AlbumFolder
import com.mydrive.app.data.model.BackupState
import com.mydrive.app.data.model.MediaItem
import com.mydrive.app.ui.gallery.MediaGroup
import com.mydrive.app.ui.theme.CardShape
import com.mydrive.app.ui.theme.Ink
import com.mydrive.app.ui.theme.MediaShape
import com.mydrive.app.ui.theme.Spacing
import com.mydrive.app.data.model.cacheVersion

private data class GridEntry(
    val key: String,
    val span: Int,
    val groupLabel: String? = null,
    val item: MediaItem? = null
)

@Composable
fun MediaGrid(
    groups: List<MediaGroup>,
    onMediaClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    emptyTitle: String = "No media yet",
    emptyMessage: String = "Your photos and videos will appear here.",
    emptyActionLabel: String? = null,
    onEmptyAction: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(bottom = Spacing.lg),
    header: (@Composable () -> Unit)? = null,
    showSkeleton: Boolean = false,
    isLoadingMore: Boolean = false,
    hasNextPage: Boolean = false,
    onLoadMore: (() -> Unit)? = null,
    selectedIds: Set<String> = emptySet(),
    selectionMode: Boolean = false,
    onMediaLongClick: ((String) -> Unit)? = null,
    /** Called for each media tile the finger passes over while dragging in selection mode. */
    onMediaDragSelect: ((String) -> Unit)? = null,
    columns: Int = 3,
    showGroupHeaders: Boolean = true,
    tileShape: Shape = MediaShape,
    selectionBoxOnUnselected: Boolean = true,
    dimSelection: Boolean = true
) {
    val colors = MaterialTheme.colorScheme
    val gridState = rememberSaveable(saver = LazyGridState.Saver) { LazyGridState() }
    val entries = remember(groups, columns, showGroupHeaders) {
        buildList {
            groups.forEach { group ->
                if (showGroupHeaders) {
                    add(GridEntry(key = "g-${group.label}", span = columns, groupLabel = group.label))
                }
                group.items.forEach { item ->
                    add(GridEntry(key = item.id, span = 1, item = item))
                }
            }
        }.distinctBy { it.key }
    }
    val mediaKeysList = remember(entries) {
        entries.asSequence().filter { it.item != null }.map { it.key }.toList()
    }
    val mediaKeyIndex = remember(mediaKeysList) {
        HashMap<String, Int>(mediaKeysList.size).apply {
            mediaKeysList.forEachIndexed { index, key -> put(key, index) }
        }
    }
    val currentSelectionMode by rememberUpdatedState(selectionMode)
    val currentOnDragSelect by rememberUpdatedState(onMediaDragSelect)
    val currentMediaKeyIndex by rememberUpdatedState(mediaKeyIndex)
    val currentMediaKeysList by rememberUpdatedState(mediaKeysList)
    // Drag-to-select: after a long press enters selection mode (or while already
    // in it), every tile between the anchor tile and the finger adds to the
    // selection, like Google Photos. The gesture is observed without consuming
    // events, so normal scrolling and taps keep working.
    val dragSelectModifier = if (onMediaDragSelect != null) {
        Modifier.pointerInput(gridState) {
            val touchSlop = viewConfiguration.touchSlop
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val start = down.position
                var dragging = false
                var anchorKey: String? = null
                val applied = HashSet<String>()
                fun keyAt(position: Offset): String? {
                    val index = currentMediaKeyIndex
                    return gridState.layoutInfo.visibleItemsInfo.firstOrNull { info ->
                        val itemKey = info.key as? String ?: return@firstOrNull false
                        itemKey in index &&
                            position.x >= info.offset.x &&
                            position.x <= info.offset.x + info.size.width &&
                            position.y >= info.offset.y &&
                            position.y <= info.offset.y + info.size.height
                    }?.key as? String
                }
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    val position = change.position
                    if (!currentSelectionMode) {
                        dragging = false
                        anchorKey = null
                        applied.clear()
                        continue
                    }
                    if (!dragging && (position - start).getDistance() <= touchSlop) continue
                    if (!dragging) {
                        dragging = true
                        anchorKey = keyAt(start) ?: keyAt(position)
                    }
                    val anchor = anchorKey ?: continue
                    val currentKey = keyAt(position) ?: continue
                    val index = currentMediaKeyIndex
                    val anchorIndex = index[anchor] ?: continue
                    val currentIndex = index[currentKey] ?: continue
                    val from = minOf(anchorIndex, currentIndex)
                    val to = maxOf(anchorIndex, currentIndex)
                    val keys = currentMediaKeysList
                    for (i in from..to) {
                        val key = keys.getOrNull(i) ?: continue
                        if (applied.add(key)) currentOnDragSelect?.invoke(key)
                    }
                }
            }
        }
    } else {
        Modifier
    }

    LaunchedEffect(gridState, hasNextPage, isLoadingMore, onLoadMore, entries.size) {
        if (onLoadMore == null || !hasNextPage) return@LaunchedEffect
        snapshotFlow {
            val info = gridState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            val total = info.totalItemsCount
            total > 0 && lastVisible >= total - 9
        }
            .distinctUntilChanged()
            .filter { it }
            .collect {
                if (hasNextPage && !isLoadingMore) onLoadMore()
            }
    }

    if (groups.isEmpty() && header == null && !showSkeleton) {
        EmptyState(
            title = emptyTitle,
            message = emptyMessage,
            icon = Icons.Outlined.PhotoLibrary,
            modifier = modifier.fillMaxSize(),
            actionLabel = emptyActionLabel,
            onAction = onEmptyAction
        )
        return
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        state = gridState,
        modifier = modifier.fillMaxSize().then(dragSelectModifier),
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        if (header != null) {
            item(key = "header", span = { GridItemSpan(columns) }, contentType = "header") {
                header()
            }
        }
        if (showSkeleton && groups.isEmpty()) {
            items(12, key = { "sk-$it" }, contentType = { "skeleton" }) {
                Box(
                    modifier = Modifier
                        .aspectRatio(1f)
                        .clip(MediaShape)
                        .background(colors.surfaceVariant)
                )
            }
        } else if (groups.isEmpty()) {
            item(key = "empty", span = { GridItemSpan(columns) }, contentType = "empty") {
                EmptyState(
                    title = emptyTitle,
                    message = emptyMessage,
                    icon = Icons.Outlined.PhotoLibrary,
                    actionLabel = emptyActionLabel,
                    onAction = onEmptyAction
                )
            }
        } else {
            items(
                items = entries,
                key = { it.key },
                span = { GridItemSpan(it.span) },
                contentType = { entry -> if (entry.item != null) "media" else "label" }
            ) { entry ->
                val item = entry.item
                if (item != null) {
                    MediaThumb(
                        item = item,
                        onClick = { onMediaClick(item.id) },
                        onLongClick = onMediaLongClick?.let { handler -> { handler(item.id) } },
                        selected = item.id in selectedIds,
                        selectionMode = selectionMode,
                        shape = tileShape,
                        selectionBoxOnUnselected = selectionBoxOnUnselected,
                        dimSelected = dimSelection
                    )
                } else {
                    Text(
                        text = entry.groupLabel.orEmpty(),
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(
                            start = Spacing.md,
                            end = Spacing.md,
                            top = Spacing.md,
                            bottom = Spacing.xs
                        )
                    )
                }
            }
            if (isLoadingMore || hasNextPage) {
                item(key = "paging-footer", span = { GridItemSpan(columns) }, contentType = "footer") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = Spacing.md),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isLoadingMore) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(24.dp),
                                color = Copper,
                                strokeWidth = 2.dp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AlbumCard(
    album: AlbumFolder,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    selectionMode: Boolean = false
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .clip(CardShape)
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(CardShape)
                .background(colors.surfaceVariant)
        ) {
            // Album cards ask for the same thumbnail-sized variant as the grid;
            // a cover never pulls a full-resolution original (a Cloudinary
            // delivery URL is requested as a small derivative and Drive media
            // through `variant=thumb`).
            MediaImage(
                uri = album.coverUri,
                seed = album.coverSeed,
                type = album.coverType,
                fallbackMediaId = album.coverRemoteMediaId,
                previewUri = album.coverPreviewUri,
                modifier = Modifier.fillMaxSize(),
                sizePx = ThumbnailLoader.PREVIEW_SIZE_PX,
                contentDescription = album.name,
                version = album.coverVersion
            )
            if (selectionMode && selected) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Ink.copy(alpha = 0.28f))
                )
                Icon(
                    Icons.Outlined.CheckCircle,
                    contentDescription = "Selected",
                    tint = Copper,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(Spacing.xs)
                        .size(22.dp)
                )
            }
        }
        Text(
            text = album.name,
            style = MaterialTheme.typography.titleSmall,
            color = colors.onBackground,
            modifier = Modifier.padding(top = Spacing.xs, start = Spacing.xs, end = Spacing.xs),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.xs, vertical = 2.dp)
        ) {
            Text(
                text = "${album.mediaCount} ${if (album.mediaCount == 1) "item" else "items"}",
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant
            )
        }
    }
}

fun compactBackupLabel(items: List<MediaItem>): Pair<Int, Int> {
    val syncing = items.count {
        it.backupState == BackupState.UPLOADING ||
            it.backupState == BackupState.PROCESSING ||
            it.backupState == BackupState.SENDING_TELEGRAM ||
            it.backupState == BackupState.REQUESTING_CLOUDINARY_AUTH ||
            it.backupState == BackupState.UPLOADING_TO_CLOUDINARY ||
            it.backupState == BackupState.FINALIZING_SUPABASE
    }
    val failed = items.count { it.backupState == BackupState.FAILED }
    return syncing to failed
}
