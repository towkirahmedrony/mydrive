package com.mydrive.app.ui.gallery

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.SnackbarHostState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mydrive.app.MyDriveApp
import com.mydrive.app.data.backup.BackupDiscoveryReason
import com.mydrive.app.ui.components.AppDropdownMenu
import com.mydrive.app.ui.components.AppDropdownMenuDivider
import com.mydrive.app.ui.components.AppDropdownMenuItem
import com.mydrive.app.ui.components.EmptyState
import com.mydrive.app.ui.components.HeaderIconButton
import com.mydrive.app.ui.components.MediaGrid
import com.mydrive.app.ui.components.SearchField
import com.mydrive.app.ui.album.AlbumDeleteDialog
import com.mydrive.app.ui.album.AlbumMoreSheet
import com.mydrive.app.ui.album.AlbumMoveCopySheet
import com.mydrive.app.ui.album.AlbumNameDialog
import com.mydrive.app.ui.album.AlbumShareSheet
import com.mydrive.app.ui.album.shareSelectedItems
import com.mydrive.app.ui.permission.MediaPermissionScreen
import com.mydrive.app.ui.selection.MediaSelectionEffects
import com.mydrive.app.ui.selection.MediaSelectionProgress
import com.mydrive.app.ui.selection.MediaSelectionSheets
import com.mydrive.app.ui.selection.MediaSelectionSnackbarHost
import com.mydrive.app.ui.selection.SelectionActionBottomBar
import com.mydrive.app.ui.selection.SelectionActionTopBar
import kotlinx.coroutines.launch
import com.mydrive.app.ui.theme.ChipShape
import com.mydrive.app.ui.theme.Copper
import com.mydrive.app.ui.theme.Spacing

@Composable
fun GalleryScreen(
    viewModel: GalleryViewModel,
    onMediaClick: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onSelectionModeChange: (Boolean) -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    var browsingOrderDialogOpen by rememberSaveable { mutableStateOf(false) }
    var createDialogOpen by rememberSaveable { mutableStateOf(false) }
    var createName by rememberSaveable { mutableStateOf("") }
    var createError by rememberSaveable { mutableStateOf<String?>(null) }
    var createFromMove by rememberSaveable { mutableStateOf(false) }
    var shareSheetOpen by rememberSaveable { mutableStateOf(false) }
    var shareCandidateIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var deleteDialogOpen by rememberSaveable { mutableStateOf(false) }
    var moveCopySheetOpen by rememberSaveable { mutableStateOf(false) }
    var copyMode by rememberSaveable { mutableStateOf(false) }
    var moreSheetOpen by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val colors = MaterialTheme.colorScheme
    val snackbarHostState = remember { SnackbarHostState() }
    val selecting = state.selectionMode
    LaunchedEffect(selecting) { onSelectionModeChange(selecting) }
    DisposableEffect(Unit) { onDispose { onSelectionModeChange(false) } }
    val visibleItems = remember(state.groups) { state.groups.flatMap { it.items } }
    val eligibleIds = remember(state.groups) {
        com.mydrive.app.ui.selection.MediaSelection.eligibleIdSet(state.groups.flatMap { it.items })
    }
    val allSelected = eligibleIds.isNotEmpty() && state.selectedIds.containsAll(eligibleIds)
    val actionsEnabled = state.selectedIds.isNotEmpty() && !state.bulkProgress.inProgress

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

    if ((state.needsPermission || state.permissionDenied) && !state.hasMedia && !state.isLoading) {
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

    MediaSelectionEffects(viewModel.selection, snackbarHostState)

    LaunchedEffect(state.userMessage) {
        val message = state.userMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.consumeUserMessage()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
    Column(modifier = Modifier.fillMaxSize()) {
        if (selecting) {
            SelectionActionTopBar(
                selectedCount = state.selectedIds.size,
                allSelected = allSelected,
                onToggleSelectAll = {
                    if (allSelected) viewModel.selection.clearSelection()
                    else viewModel.selection.selectAll()
                },
                onClose = viewModel.selection::clearSelection
            )
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.md, vertical = Spacing.sm),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Photos",
                    style = MaterialTheme.typography.headlineMedium,
                    color = colors.onBackground,
                    modifier = Modifier.weight(1f)
                )
                HeaderIconButton(
                    icon = if (searchOpen) Icons.Outlined.Close else Icons.Outlined.Search,
                    contentDescription = if (searchOpen) "Close search" else "Search",
                    onClick = {
                        searchOpen = !searchOpen
                        if (!searchOpen) viewModel.setQuery("")
                    }
                )
                Box {
                    HeaderIconButton(
                        icon = Icons.Filled.MoreVert,
                        contentDescription = "Photos options",
                        onClick = { menuOpen = true }
                    )
                    AppDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        AppDropdownMenuItem(
                            text = "Zoom in",
                            enabled = state.gridColumns > 2,
                            onClick = {
                                menuOpen = false
                                viewModel.zoomIn()
                            }
                        )
                        AppDropdownMenuDivider()
                        AppDropdownMenuItem(
                            text = "Zoom out",
                            enabled = state.gridColumns < 5,
                            onClick = {
                                menuOpen = false
                                viewModel.zoomOut()
                            }
                        )
                        AppDropdownMenuDivider()
                        AppDropdownMenuItem(
                            text = "Browsing order",
                            onClick = {
                                menuOpen = false
                                browsingOrderDialogOpen = true
                            }
                        )
                        AppDropdownMenuDivider()
                        AppDropdownMenuItem(
                            text = if (state.immersiveView) "Group view" else "Immersive view",
                            onClick = {
                                menuOpen = false
                                viewModel.toggleImmersiveView()
                            }
                        )
                        AppDropdownMenuDivider()
                        AppDropdownMenuItem(
                            text = "Settings",
                            onClick = {
                                menuOpen = false
                                onOpenSettings()
                            }
                        )
                    }
                }
            }
        }

        if ((state.isLoading || state.isRefreshing) && state.hasMedia && !state.bulkProgress.inProgress) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = Copper,
                trackColor = colors.surfaceVariant
            )
        }
        MediaSelectionProgress(state.bulkProgress)

        if (searchOpen && !selecting) {
            SearchField(
                value = state.query,
                onValueChange = viewModel::setQuery,
                placeholder = "Search photos and videos",
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.md, vertical = Spacing.xs)
            )
        }

        FilterRow(
            selected = state.filter,
            onSelect = viewModel::setFilter,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.md, vertical = Spacing.xs)
        )

        when {
            // Existing content, or a catalog still being restored, always wins over
            // a loading state. Only a launch with genuinely nothing to show may
            // block the gallery behind a skeleton.
            state.isLoading && !state.hasMedia && !state.isRestoring -> {
                MediaGrid(
                    groups = emptyList(),
                    onMediaClick = onMediaClick,
                    emptyTitle = "No photos or videos yet",
                    emptyMessage = "Your photos and videos will appear here.",
                    contentPadding = PaddingValues(bottom = Spacing.lg),
                    showSkeleton = true,
                    columns = state.gridColumns,
                    showGroupHeaders = !state.immersiveView
                )
            }
            state.errorMessage != null && !state.hasMedia -> {
                EmptyState(
                    title = "Couldn't load media",
                    message = state.errorMessage ?: "Please try again."
                )
            }
            else -> {
                val emptyTitle = when (state.filter) {
                    GalleryFilter.FAVORITES -> "No favorites yet"
                    GalleryFilter.PHOTOS -> "No photos yet"
                    GalleryFilter.VIDEOS -> "No videos yet"
                    GalleryFilter.ALL -> "No photos or videos yet"
                }
                val emptyMessage = when {
                    state.filter == GalleryFilter.FAVORITES -> "Your favorite photos and videos will appear here."
                    state.query.isNotBlank() -> "No matches for that name."
                    else -> "Your photos and videos will appear here."
                }
                MediaGrid(
                    groups = state.groups,
                    onMediaClick = { id -> viewModel.selection.onItemClick(id, onMediaClick) },
                    emptyTitle = emptyTitle,
                    emptyMessage = emptyMessage,
                    contentPadding = PaddingValues(bottom = if (selecting) 112.dp else Spacing.lg),
                    isLoadingMore = state.isLoadingMore,
                    hasNextPage = state.hasNextPage,
                    onLoadMore = viewModel::loadMore,
                    selectedIds = state.selectedIds,
                    selectionMode = selecting,
                    onMediaLongClick = viewModel.selection::onItemLongClick,
                    onMediaDragSelect = viewModel.selection::selectDuringDrag,
                    columns = state.gridColumns,
                    showGroupHeaders = !state.immersiveView
                )
            }
        }
    }
        if (selecting) {
            SelectionActionBottomBar(
                enabled = actionsEnabled,
                onShare = {
                    shareCandidateIds = state.selectedIds
                    shareSheetOpen = true
                },
                onMove = { moveCopySheetOpen = true },
                onCreate = {
                    createFromMove = false
                    createName = ""
                    createError = null
                    createDialogOpen = true
                },
                onDelete = { deleteDialogOpen = true },
                onMore = { moreSheetOpen = true },
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
        MediaSelectionSnackbarHost(
            snackbarHostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }
    MediaSelectionSheets(viewModel.selection, visibleItems)

    if (createDialogOpen) {
        AlbumNameDialog(
            title = "Create album",
            confirmLabel = "Create",
            value = createName,
            error = createError,
            onValueChange = {
                createName = it
                createError = null
            },
            onConfirm = {
                val error = viewModel.createAlbumFromSelection(createName, createFromMove)
                if (error != null) createError = error else createDialogOpen = false
            },
            onDismiss = { createDialogOpen = false }
        )
    }

    if (deleteDialogOpen) {
        AlbumDeleteDialog(
            count = state.selectedIds.size,
            onConfirm = {
                deleteDialogOpen = false
                if (viewModel.selection.selection.value.selectedIds.isNotEmpty()) {
                    viewModel.selection.requestDeleteSelected()
                    viewModel.selection.confirmDeleteSelected()
                }
            },
            onDismiss = { deleteDialogOpen = false }
        )
    }

    if (shareSheetOpen) {
        AlbumShareSheet(
            selectedCount = state.selectedIds.size,
            candidates = visibleItems.filter { it.id in shareCandidateIds },
            selectedIds = state.selectedIds,
            onToggle = viewModel.selection::toggle,
            onShare = {
                val items = visibleItems.filter { it.id in state.selectedIds }
                val error = shareSelectedItems(context, items)
                if (error != null) {
                    viewModel.showMessage(error)
                } else {
                    shareSheetOpen = false
                    shareCandidateIds = emptySet()
                }
            },
            onDismiss = {
                shareSheetOpen = false
                shareCandidateIds = emptySet()
            }
        )
    }

    if (moveCopySheetOpen) {
        AlbumMoveCopySheet(
            albums = state.destinationAlbums,
            copyMode = copyMode,
            onCopyModeChange = { copyMode = it },
            onNewAlbum = {
                moveCopySheetOpen = false
                createFromMove = !copyMode
                createName = ""
                createError = null
                createDialogOpen = true
            },
            onSelectAlbum = { destinationId ->
                moveCopySheetOpen = false
                viewModel.transferSelectionToAlbum(destinationId, copy = copyMode)
            },
            onOtherAlbums = {
                moveCopySheetOpen = false
                if (copyMode) viewModel.selection.requestCopySelected()
                else viewModel.selection.requestMoveSelected()
            },
            onDismiss = { moveCopySheetOpen = false }
        )
    }

    if (moreSheetOpen) {
        AlbumMoreSheet(
            isUserAlbum = false,
            singleSelected = state.selectedIds.size == 1,
            onHide = {
                moreSheetOpen = false
                viewModel.hideSelected()
            },
            onPrivate = {
                moreSheetOpen = false
                viewModel.moveSelectedToPrivateSpace()
            },
            onClipboard = {
                moreSheetOpen = false
                viewModel.copySelectedToClipboard()
            },
            onPdf = {
                moreSheetOpen = false
                viewModel.exportSelectedPdf()
            },
            onPrint = {
                moreSheetOpen = false
                viewModel.printSelected()
            },
            onSetCover = {},
            onRemoveFromAlbum = {},
            onSelectAll = {
                moreSheetOpen = false
                viewModel.selection.selectAll()
            },
            onDismiss = { moreSheetOpen = false }
        )
    }

    if (browsingOrderDialogOpen) {
        AlertDialog(
            onDismissRequest = { browsingOrderDialogOpen = false },
            title = { Text("Browsing order", style = MaterialTheme.typography.titleMedium) },
            text = {
                Column {
                    BrowsingOrder.entries.forEach { order ->
                        val label = if (order == BrowsingOrder.NEWEST_FIRST) "Newest first" else "Oldest first"
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.setBrowsingOrder(order)
                                    browsingOrderDialogOpen = false
                                }
                                .padding(vertical = Spacing.xs)
                        ) {
                            RadioButton(
                                selected = state.browsingOrder == order,
                                onClick = {
                                    viewModel.setBrowsingOrder(order)
                                    browsingOrderDialogOpen = false
                                }
                            )
                            Text(
                                text = label,
                                modifier = Modifier.padding(start = Spacing.xs)
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { browsingOrderDialogOpen = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun FilterRow(
    selected: GalleryFilter,
    onSelect: (GalleryFilter) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs)
    ) {
        GalleryFilter.entries.forEach { filter ->
            val active = filter == selected
            val label = when (filter) {
                GalleryFilter.ALL -> "All"
                GalleryFilter.PHOTOS -> "Photos"
                GalleryFilter.VIDEOS -> "Videos"
                GalleryFilter.FAVORITES -> "Favorites"
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (active) colors.onPrimary else colors.onSurface,
                modifier = Modifier
                    .clip(ChipShape)
                    .background(if (active) Copper else colors.surfaceVariant)
                    .border(1.dp, if (active) Copper else colors.outlineVariant, ChipShape)
                    .clickable { onSelect(filter) }
                    .padding(horizontal = Spacing.md, vertical = Spacing.xs)
                    .semantics { contentDescription = label }
            )
        }
    }
}
