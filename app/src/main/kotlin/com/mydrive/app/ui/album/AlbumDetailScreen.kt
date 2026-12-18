package com.mydrive.app.ui.album

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mydrive.app.ui.components.AppDropdownMenu
import com.mydrive.app.ui.components.AppDropdownMenuDivider
import com.mydrive.app.ui.components.AppDropdownMenuItem
import com.mydrive.app.ui.components.HeaderIconButton
import com.mydrive.app.ui.components.MediaGrid
import com.mydrive.app.ui.components.SearchField
import com.mydrive.app.ui.selection.MediaSelection
import com.mydrive.app.ui.selection.MediaSelectionEffects
import com.mydrive.app.ui.selection.MediaSelectionProgress
import com.mydrive.app.ui.selection.MediaSelectionSheets
import com.mydrive.app.ui.selection.MediaSelectionSnackbarHost
import com.mydrive.app.ui.theme.SelectBlue
import com.mydrive.app.ui.theme.Spacing

@Composable
fun AlbumDetailScreen(
    viewModel: AlbumDetailViewModel,
    onBack: () -> Unit,
    onMediaClick: (String) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val title = state.album?.name ?: "Album"
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var menuOpen by rememberSaveable { mutableStateOf(false) }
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
    val snackbarHostState = remember { SnackbarHostState() }
    val selecting = state.selectionMode
    val visibleItems = remember(state.groups) { state.groups.flatMap { it.items } }
    val eligibleIds = remember(state.groups) {
        MediaSelection.eligibleIdSet(state.groups.flatMap { it.items })
    }
    val allSelected = eligibleIds.isNotEmpty() && state.selectedIds.containsAll(eligibleIds)
    val actionsEnabled = state.selectedIds.isNotEmpty() && !state.bulkProgress.inProgress

    MediaSelectionEffects(viewModel.selection, snackbarHostState)

    LaunchedEffect(state.albumDeleted) {
        if (state.albumDeleted) onBack()
    }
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
                AlbumSelectionTopBar(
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
                        .padding(horizontal = Spacing.xs, vertical = Spacing.xxs),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    HeaderIconButton(
                        icon = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "Back",
                        onClick = onBack
                    )
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = Spacing.xs)
                    )
                    HeaderIconButton(
                        icon = Icons.Outlined.CheckCircle,
                        contentDescription = "Select all",
                        onClick = viewModel.selection::selectAll
                    )
                    Box {
                        HeaderIconButton(
                            icon = Icons.Filled.MoreVert,
                            contentDescription = "Album options",
                            onClick = { menuOpen = true }
                        )
                        AppDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            AppDropdownMenuItem(
                                text = if (searchOpen) "Close search" else "Search in album",
                                onClick = {
                                    menuOpen = false
                                    searchOpen = !searchOpen
                                    if (!searchOpen) viewModel.setQuery("")
                                }
                            )
                            AppDropdownMenuDivider()
                            if (state.isUserAlbum) {
                                AppDropdownMenuItem(
                                    text = "Rename",
                                    onClick = {
                                        menuOpen = false
                                        viewModel.openRename()
                                    }
                                )
                                AppDropdownMenuDivider()
                                AppDropdownMenuItem(
                                    text = "Add photos/videos",
                                    onClick = {
                                        menuOpen = false
                                        viewModel.openAddMedia()
                                    }
                                )
                                AppDropdownMenuDivider()
                                AppDropdownMenuItem(
                                    text = "Delete album",
                                    destructive = true,
                                    onClick = {
                                        menuOpen = false
                                        viewModel.openDelete()
                                    }
                                )
                            }
                            if (state.groups.isNotEmpty() && state.isUserAlbum) {
                                AppDropdownMenuDivider()
                                AppDropdownMenuItem(
                                    text = "Organize",
                                    onClick = {
                                        menuOpen = false
                                        visibleItems.firstOrNull()?.id?.let { viewModel.selection.onItemLongClick(it) }
                                    }
                                )
                            }
                        }
                    }
                }
            }
            MediaSelectionProgress(state.bulkProgress)
            if (searchOpen && !selecting) {
                SearchField(
                    value = state.query,
                    onValueChange = viewModel::setQuery,
                    placeholder = "Search in album",
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Spacing.md, vertical = Spacing.xs)
                )
            }
            MediaGrid(
                groups = state.groups,
                onMediaClick = { id -> viewModel.selection.onItemClick(id, onMediaClick) },
                emptyTitle = if (state.query.isNotBlank()) "No matches" else title,
                emptyMessage = if (state.query.isNotBlank()) {
                    "No matches for that name."
                } else {
                    "Add photos and videos to this album. They will stay in Photos."
                },
                emptyActionLabel = if (state.query.isBlank() && state.isUserAlbum) "Add photos/videos" else null,
                onEmptyAction = if (state.query.isBlank() && state.isUserAlbum) viewModel::openAddMedia else null,
                contentPadding = PaddingValues(bottom = if (selecting) 96.dp else Spacing.lg),
                isLoadingMore = state.isLoadingMore,
                hasNextPage = state.hasNextPage,
                onLoadMore = viewModel::loadMore,
                selectedIds = state.selectedIds,
                selectionMode = selecting,
                onMediaLongClick = viewModel.selection::onItemLongClick,
                onMediaDragSelect = viewModel.selection::selectDuringDrag,
                columns = 4,
                showGroupHeaders = false,
                tileShape = RoundedCornerShape(2.dp),
                selectionBoxOnUnselected = false,
                dimSelection = false
            )
        }
        if (selecting) {
            AlbumSelectionBottomBar(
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
            isUserAlbum = state.isUserAlbum,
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
            onSetCover = {
                moreSheetOpen = false
                state.selectedIds.firstOrNull()?.let(viewModel::setCover)
            },
            onRemoveFromAlbum = {
                moreSheetOpen = false
                viewModel.requestRemoveSelected()
            },
            onSelectAll = {
                moreSheetOpen = false
                viewModel.selection.selectAll()
            },
            onDismiss = { moreSheetOpen = false }
        )
    }

    when (state.sheet) {
        AlbumSheet.RENAME -> AlbumNameDialog(
            title = "Rename album",
            confirmLabel = "Rename",
            value = state.renameValue,
            error = state.renameError,
            onValueChange = viewModel::setRenameValue,
            onConfirm = viewModel::confirmRename,
            onDismiss = viewModel::dismissSheet
        )
        AlbumSheet.DELETE -> DeleteAlbumDialog(
            albumName = title,
            onConfirm = viewModel::confirmDeleteAlbum,
            onDismiss = viewModel::dismissSheet
        )
        AlbumSheet.REMOVE_CONFIRM -> RemoveFromAlbumDialog(
            count = state.selectedIds.size,
            onConfirm = viewModel::confirmRemoveSelected,
            onDismiss = viewModel::dismissSheet
        )
        AlbumSheet.ADD_MEDIA -> AddMediaSheet(
            items = state.pickerItems,
            selectedIds = state.pickerSelectedIds,
            query = state.pickerQuery,
            onQueryChange = viewModel::setPickerQuery,
            onToggle = viewModel::togglePickerItem,
            onConfirm = viewModel::confirmAddMedia,
            onDismiss = viewModel::dismissSheet
        )
        AlbumSheet.MOVE_TO_ALBUM -> MoveToAlbumSheet(
            albums = state.destinationAlbums,
            onSelect = viewModel::confirmMoveToAlbum,
            onDismiss = viewModel::dismissSheet
        )
        AlbumSheet.HIDDEN -> Unit
    }
}

@Composable
private fun AlbumSelectionTopBar(
    selectedCount: Int,
    allSelected: Boolean,
    onToggleSelectAll: () -> Unit,
    onClose: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.xs),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .size(48.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onToggleSelectAll)
                .semantics { contentDescription = if (allSelected) "Deselect all" else "Select all" },
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(SelectBlue),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (allSelected) Icons.Outlined.Remove else Icons.Outlined.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Text(
            text = MediaSelection.countLabel(selectedCount),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = colors.onBackground
        )
        HeaderIconButton(
            icon = Icons.Outlined.Close,
            contentDescription = "Cancel selection",
            onClick = onClose,
            modifier = Modifier.align(Alignment.CenterEnd)
        )
    }
}

@Composable
private fun AlbumSelectionBottomBar(
    enabled: Boolean,
    onShare: () -> Unit,
    onMove: () -> Unit,
    onCreate: () -> Unit,
    onDelete: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = colors.surface,
        shadowElevation = 8.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            HorizontalDivider(thickness = 1.dp, color = colors.outlineVariant)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .padding(horizontal = Spacing.xxs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AlbumSelectionAction(
                    icon = Icons.Outlined.Share,
                    label = "Share",
                    enabled = enabled,
                    onClick = onShare,
                    modifier = Modifier.weight(1f)
                )
                AlbumSelectionAction(
                    icon = Icons.Outlined.FileOpen,
                    label = "Move/Copy",
                    enabled = enabled,
                    onClick = onMove,
                    modifier = Modifier.weight(1f)
                )
                AlbumSelectionAction(
                    icon = Icons.Outlined.Add,
                    label = "Create",
                    enabled = enabled,
                    onClick = onCreate,
                    modifier = Modifier.weight(1f)
                )
                AlbumSelectionAction(
                    icon = Icons.Outlined.Delete,
                    label = "Delete",
                    enabled = enabled,
                    onClick = onDelete,
                    modifier = Modifier.weight(1f)
                )
                AlbumSelectionAction(
                    icon = Icons.Filled.MoreVert,
                    label = "More",
                    enabled = true,
                    onClick = onMore,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun AlbumSelectionAction(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val tint = if (enabled) colors.onSurface else colors.onSurfaceVariant.copy(alpha = 0.4f)
    Column(
        modifier = modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { contentDescription = label },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(24.dp)
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tint,
            maxLines = 1
        )
    }
}
