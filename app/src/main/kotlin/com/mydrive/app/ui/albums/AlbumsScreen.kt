package com.mydrive.app.ui.albums

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mydrive.app.MyDriveApp
import com.mydrive.app.data.album.AlbumSort
import com.mydrive.app.data.album.GalleryAlbumCatalog
import com.mydrive.app.data.backup.BackupDiscoveryReason
import com.mydrive.app.ui.album.AlbumNameDialog
import com.mydrive.app.ui.components.AlbumCard
import com.mydrive.app.ui.components.AppDropdownMenu
import com.mydrive.app.ui.components.AppDropdownMenuDivider
import com.mydrive.app.ui.components.AppDropdownMenuItem
import com.mydrive.app.ui.components.EmptyState
import com.mydrive.app.ui.components.HeaderIconButton
import com.mydrive.app.ui.components.SearchField
import com.mydrive.app.ui.permission.MediaPermissionScreen
import kotlinx.coroutines.launch
import com.mydrive.app.ui.theme.CardShape
import com.mydrive.app.ui.theme.Copper
import com.mydrive.app.ui.theme.Spacing
import com.mydrive.app.ui.util.formatFileSize

private fun albumGridColumnCount(screenWidthDp: Int): Int = when {
    screenWidthDp >= 900 -> 6
    screenWidthDp >= 720 -> 5
    screenWidthDp >= 600 -> 4
    else -> 3
}

@Composable
fun AlbumsScreen(
    viewModel: AlbumsViewModel,
    onAlbumClick: (String) -> Unit,
    onTrashClick: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var sortOpen by rememberSaveable { mutableStateOf(false) }
    var showDeleteConfirm by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = state.selectionMode) { viewModel.exitSelectionMode() }
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val colors = MaterialTheme.colorScheme
    val gridState = rememberSaveable(saver = LazyGridState.Saver) { LazyGridState() }
    val columnCount = albumGridColumnCount(LocalConfiguration.current.screenWidthDp)

    val permissionScope = rememberCoroutineScope()
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.onPermissionResult()
        val app = context.applicationContext as? MyDriveApp
        if (app != null && app.mediaRepository.hasMediaReadPermission()) {
            permissionScope.launch {
                app.automaticBackupCoordinator.request(BackupDiscoveryReason.PERMISSION_GRANTED)
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refresh(force = false)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if ((state.needsPermission || state.permissionDenied) && !state.hasAlbums && !state.isLoading) {
        MediaPermissionScreen(
            denied = state.permissionDenied,
            onAllowAccess = {
                permissionLauncher.launch(viewModel.permissionPermissions())
            },
            onOpenSettings = {
                val intent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", context.packageName, null)
                )
                context.startActivity(intent)
            }
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.md, vertical = Spacing.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (state.selectionMode) {
                HeaderIconButton(
                    icon = Icons.Outlined.Close,
                    contentDescription = "Close selection",
                    onClick = { viewModel.exitSelectionMode() }
                )
                Text(
                    text = "${state.selectedAlbumIds.size} selected",
                    style = MaterialTheme.typography.headlineMedium,
                    color = colors.onBackground,
                    modifier = Modifier.weight(1f)
                )
            } else {
                Text(
                    text = "Albums",
                    style = MaterialTheme.typography.headlineMedium,
                    color = colors.onBackground,
                    modifier = Modifier.weight(1f)
                )
                HeaderIconButton(
                    icon = if (searchOpen) Icons.Outlined.Close else Icons.Outlined.Search,
                    contentDescription = if (searchOpen) "Close search" else "Search albums",
                    onClick = {
                        searchOpen = !searchOpen
                        if (!searchOpen) viewModel.setQuery("")
                    }
                )
                HeaderIconButton(
                    icon = Icons.Outlined.Add,
                    contentDescription = "New album",
                    onClick = { viewModel.openCreateAlbum() }
                )
                Box {
                    HeaderIconButton(
                        icon = Icons.Filled.MoreVert,
                        contentDescription = "Sort albums",
                        onClick = { sortOpen = true }
                    )
                    AppDropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }) {
                        AppDropdownMenuItem(
                            text = "Recently updated",
                            showSelectedCheck = state.sort == AlbumSort.RECENTLY_UPDATED,
                            onClick = {
                                sortOpen = false
                                viewModel.setSort(AlbumSort.RECENTLY_UPDATED)
                            }
                        )
                        AppDropdownMenuDivider()
                        AppDropdownMenuItem(
                            text = "Name",
                            showSelectedCheck = state.sort == AlbumSort.NAME,
                            onClick = {
                                sortOpen = false
                                viewModel.setSort(AlbumSort.NAME)
                            }
                        )
                        AppDropdownMenuDivider()
                        AppDropdownMenuItem(
                            text = "Item count",
                            showSelectedCheck = state.sort == AlbumSort.ITEM_COUNT,
                            onClick = {
                                sortOpen = false
                                viewModel.setSort(AlbumSort.ITEM_COUNT)
                            }
                        )
                        AppDropdownMenuDivider()
                        AppDropdownMenuItem(
                            text = "Select",
                            onClick = {
                                sortOpen = false
                                searchOpen = false
                                viewModel.enterSelectionMode()
                            }
                        )
                        AppDropdownMenuDivider()
                        AppDropdownMenuItem(
                            text = "Settings",
                            onClick = {
                                sortOpen = false
                                onOpenSettings()
                            }
                        )
                    }
                }
            }
        }

        if ((state.isLoading || state.isRefreshing) && state.albums.isNotEmpty()) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = Copper,
                trackColor = colors.surfaceVariant
            )
        }

        if (searchOpen && !state.selectionMode) {
            SearchField(
                value = state.query,
                onValueChange = viewModel::setQuery,
                placeholder = "Search albums",
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.md, vertical = Spacing.xs)
            )
        }

        LazyVerticalGrid(
            columns = GridCells.Fixed(columnCount),
            state = gridState,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(
                start = Spacing.md,
                end = Spacing.md,
                top = Spacing.xxs,
                bottom = Spacing.lg
            ),
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm)
        ) {
            when {
                state.isLoading && !state.isRestoring &&
                    state.albums.isEmpty() && state.query.isBlank() -> {
                    item(key = "empty-loading", span = { GridItemSpan(maxLineSpan) }, contentType = "empty") {
                        EmptyState(
                            title = "No albums yet",
                            message = "Create an album or wait for folders from your device to appear.",
                            icon = Icons.Outlined.PhotoLibrary,
                            actionLabel = "New album",
                            onAction = viewModel::openCreateAlbum
                        )
                    }
                }
                state.errorMessage != null && state.albums.isEmpty() -> {
                    item(key = "empty-error", span = { GridItemSpan(maxLineSpan) }, contentType = "empty") {
                        EmptyState(
                            title = "Couldn't load albums",
                            message = state.errorMessage ?: "Please try again.",
                            icon = Icons.Outlined.PhotoLibrary
                        )
                    }
                }
                state.albums.isEmpty() -> {
                    item(key = "empty-albums", span = { GridItemSpan(maxLineSpan) }, contentType = "empty") {
                        EmptyState(
                            title = "No albums found",
                            message = if (state.query.isNotBlank()) {
                                "No matches for that name."
                            } else {
                                "Create an album to organize photos and videos."
                            },
                            icon = Icons.Outlined.PhotoLibrary,
                            actionLabel = if (state.query.isBlank()) "New album" else null,
                            onAction = if (state.query.isBlank()) viewModel::openCreateAlbum else null
                        )
                    }
                }
                else -> {
                    items(
                        items = state.albums,
                        key = { album -> "album-${album.id}" },
                        contentType = { "album" }
                    ) { album ->
                        AlbumCard(
                            album = album,
                            onClick = {
                                if (state.selectionMode) {
                                    viewModel.toggleAlbumSelection(album.id)
                                } else {
                                    onAlbumClick(album.id)
                                }
                            },
                            selected = album.id in state.selectedAlbumIds,
                            selectionMode = state.selectionMode
                        )
                    }
                }
            }
            if (state.query.isBlank() && !state.selectionMode) {
                item(key = "trash-section", span = { GridItemSpan(maxLineSpan) }, contentType = "trash") {
                    TrashSection(
                        count = state.trashCount,
                        sizeBytes = state.trashSizeBytes,
                        onClick = onTrashClick,
                        modifier = Modifier.padding(top = Spacing.sm)
                    )
                }
            }
        }

        if (state.selectionMode) {
            val deleteEnabled = state.selectedAlbumIds.isNotEmpty()
            val deleteColor = if (deleteEnabled) colors.error else colors.onSurfaceVariant
            Surface(color = colors.surface, modifier = Modifier.fillMaxWidth()) {
                Column {
                    HorizontalDivider(thickness = 1.dp, color = colors.outlineVariant)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = Spacing.md, vertical = Spacing.md),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .clickable(enabled = deleteEnabled) { showDeleteConfirm = true }
                                .padding(horizontal = Spacing.lg, vertical = Spacing.xs)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = null,
                                tint = deleteColor,
                                modifier = Modifier.size(24.dp)
                            )
                            Text(
                                text = "Delete",
                                style = MaterialTheme.typography.labelLarge,
                                color = deleteColor,
                                modifier = Modifier.padding(top = Spacing.xxs)
                            )
                        }
                    }
                }
            }
        }
    }

    if (showDeleteConfirm) {
        val count = state.selectedAlbumIds.size
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = {
                Text(
                    text = if (count == 1) "Delete 1 album?" else "Delete $count albums?",
                    style = MaterialTheme.typography.titleMedium
                )
            },
            text = { Text(GalleryAlbumCatalog.deleteAlbumBody()) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        viewModel.deleteSelectedAlbums()
                    }
                ) {
                    Text("Delete", color = colors.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (state.showCreateDialog) {
        AlbumNameDialog(
            title = "New album",
            confirmLabel = "Create",
            value = state.createName,
            error = state.createError,
            onValueChange = viewModel::setCreateName,
            onConfirm = {
                val createdId = viewModel.confirmCreateAlbum()
                if (createdId != null) onAlbumClick(createdId)
            },
            onDismiss = viewModel::dismissCreateAlbum
        )
    }
}

@Composable
private fun TrashSection(
    count: Int,
    sizeBytes: Long,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val subtitle = buildString {
        append(if (count == 1) "1 item" else "$count items")
        if (sizeBytes > 0L) {
            append(", ")
            append(formatFileSize(sizeBytes))
        }
    }
    Column(modifier = modifier.fillMaxWidth()) {
        HorizontalDivider(
            thickness = 1.dp,
            color = colors.outlineVariant
        )
        Row(
            modifier = Modifier
                .padding(top = Spacing.sm)
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clip(CardShape)
                .background(colors.surfaceVariant)
                .border(1.dp, colors.outlineVariant, CardShape)
                .clickable(onClick = onClick)
                .padding(horizontal = Spacing.sm, vertical = Spacing.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.background),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = null,
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = Spacing.md)
            ) {
                Text(
                    text = "Trash",
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.onBackground
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant
                )
            }
        }
    }
}
