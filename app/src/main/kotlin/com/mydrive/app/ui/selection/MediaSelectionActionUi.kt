package com.mydrive.app.ui.selection

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mydrive.app.ui.components.HeaderIconButton
import com.mydrive.app.ui.theme.SelectBlue
import com.mydrive.app.ui.theme.Spacing

@Composable
fun SelectionActionTopBar(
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
fun SelectionActionBottomBar(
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
                SelectionActionItem(
                    icon = Icons.Outlined.Share,
                    label = "Share",
                    enabled = enabled,
                    onClick = onShare,
                    modifier = Modifier.weight(1f)
                )
                SelectionActionItem(
                    icon = Icons.Outlined.FileOpen,
                    label = "Move/Copy",
                    enabled = enabled,
                    onClick = onMove,
                    modifier = Modifier.weight(1f)
                )
                SelectionActionItem(
                    icon = Icons.Outlined.Add,
                    label = "Create",
                    enabled = enabled,
                    onClick = onCreate,
                    modifier = Modifier.weight(1f)
                )
                SelectionActionItem(
                    icon = Icons.Outlined.Delete,
                    label = "Delete",
                    enabled = enabled,
                    onClick = onDelete,
                    modifier = Modifier.weight(1f)
                )
                SelectionActionItem(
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
private fun SelectionActionItem(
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
