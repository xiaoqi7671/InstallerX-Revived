// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 InstallerX Revived contributors
package com.rosan.installer.ui.family.md3.installer.queue

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.rosan.installer.R
import com.rosan.installer.domain.session.model.ForegroundRequest
import com.rosan.installer.domain.session.model.ForegroundRequestType
import com.rosan.installer.ui.feature.queue.ForegroundQueueHost
import kotlin.math.roundToInt

private const val QUEUE_PAGE_SIZE = 6

/**
 * MD3 floating queue shell.
 *
 * Single mode keeps the existing installer dialog card and adds side arrows plus the floating
 * multi-select pill. Multi-select mode replaces the dialog card with detached queue cards,
 * pages them with the same arrows when needed, and moves the pill to the left while the three
 * round action buttons fade in on the right.
 */
@Composable
fun ForegroundQueueDialogShell(
    host: ForegroundQueueHost,
    multiExpanded: Boolean,
    onMultiExpandedChange: (Boolean) -> Unit,
    onDismissRequest: () -> Unit,
    card: @Composable () -> Unit,
) {
    val requests = host.state.requests
    val activeId = host.state.activeRequestId
    val scheme = MaterialTheme.colorScheme

    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    var singleMode by remember { mutableStateOf(false) }
    var multiPage by remember { mutableIntStateOf(0) }

    val requestIds = requests.map { it.id }
    LaunchedEffect(requestIds) {
        val valid = requestIds.toSet()
        selectedIds = selectedIds.intersect(valid)
        val maxPage = ((requests.size + QUEUE_PAGE_SIZE - 1) / QUEUE_PAGE_SIZE - 1).coerceAtLeast(0)
        if (multiPage > maxPage) multiPage = maxPage
    }

    val total = requests.size
    val pageCount = ((total + QUEUE_PAGE_SIZE - 1) / QUEUE_PAGE_SIZE).coerceAtLeast(1)
    val page = multiPage.coerceIn(0, pageCount - 1)
    val activeIndex = requests.indexOfFirst { it.id == activeId }.let { if (it >= 0) it else 0 }
    val selectedTotal = requests.count { it.id in selectedIds }
    val installSelected = requests.count { it.type == ForegroundRequestType.INSTALL && it.id in selectedIds }
    val uninstallSelected = requests.count { it.type == ForegroundRequestType.UNINSTALL && it.id in selectedIds }
    val showArrows = if (multiExpanded) pageCount > 1 else total > 1

    fun toggleMultiExpanded() {
        val next = !multiExpanded
        if (next) {
            multiPage = activeIndex / QUEUE_PAGE_SIZE
        } else {
            singleMode = false
        }
        onMultiExpandedChange(next)
    }

    fun toggleSelection(id: String) {
        selectedIds = if (singleMode) {
            if (id in selectedIds) emptySet() else setOf(id)
        } else if (id in selectedIds) {
            selectedIds - id
        } else {
            selectedIds + id
        }
    }

    fun selectAll() {
        singleMode = false
        selectedIds = requestIds.toSet()
    }

    fun invertSelection() {
        singleMode = false
        selectedIds = requestIds.toSet() - selectedIds
    }

    fun toggleSingleMode() {
        singleMode = !singleMode
        if (singleMode && selectedIds.size > 1) {
            val keep = activeId?.takeIf { it in requestIds } ?: selectedIds.firstOrNull()
            selectedIds = keep?.let { setOf(it) } ?: emptySet()
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(multiExpanded) {
                detectTapGestures {
                    if (multiExpanded) onMultiExpandedChange(false) else onDismissRequest()
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val availableWidth = maxWidth
        val contentWidth = if (showArrows) {
            (availableWidth.value - 92f).coerceAtLeast(0f).coerceAtMost(340f).dp
        } else {
            (availableWidth.value - 28f).coerceAtLeast(0f).coerceAtMost(340f).dp
        }
        val rowWidth = contentWidth + if (showArrows) 80.dp else 0.dp
        val arrowOffset = if (showArrows) 36.dp else 0.dp
        val contentInset = (
            (availableWidth.value - rowWidth.value) / 2f + arrowOffset.value
            ).coerceAtLeast(8f).dp

        Column(
            modifier = Modifier.pointerInput(Unit) { detectTapGestures { } },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (!multiExpanded) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (showArrows) {
                        QueueArrow(
                            icon = Icons.Rounded.ChevronLeft,
                            contentDescription = stringResource(R.string.queue_previous_request),
                            enabled = true,
                            onClick = {
                                val next = (activeIndex - 1 + total) % total
                                host.actions.onSelectRequest(requests[next].id)
                            },
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                    Box(modifier = Modifier.width(contentWidth)) {
                        card()
                    }
                    if (showArrows) {
                        Spacer(Modifier.width(4.dp))
                        QueueArrow(
                            icon = Icons.Rounded.ChevronRight,
                            contentDescription = stringResource(R.string.queue_next_request),
                            enabled = true,
                            onClick = {
                                val next = (activeIndex + 1) % total
                                host.actions.onSelectRequest(requests[next].id)
                            },
                        )
                    }
                }
                Spacer(Modifier.height(18.dp))
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (showArrows) {
                        QueueArrow(
                            icon = Icons.Rounded.ChevronLeft,
                            contentDescription = stringResource(R.string.queue_previous_page),
                            enabled = page > 0,
                            onClick = { multiPage = (page - 1).coerceAtLeast(0) },
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                    Column(modifier = Modifier.width(contentWidth)) {
                        QueueHeader(
                            total = total,
                            page = page,
                            pageCount = pageCount,
                            selectedCount = selectedTotal,
                        )
                        Spacer(Modifier.height(8.dp))
                        QueueGrid(
                            items = requests.subList(
                                (page * QUEUE_PAGE_SIZE).coerceAtMost(total),
                                ((page + 1) * QUEUE_PAGE_SIZE).coerceAtMost(total),
                            ),
                            selectedIds = selectedIds,
                            onToggle = ::toggleSelection,
                        )
                        Spacer(Modifier.height(13.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Button(
                                onClick = {
                                    host.actions.onBatchExecute(ForegroundRequestType.INSTALL, selectedIds)
                                },
                                enabled = installSelected > 0,
                                modifier = Modifier.weight(1f).height(44.dp),
                                shape = RoundedCornerShape(22.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.queue_install_selected, installSelected),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                            Button(
                                onClick = {
                                    host.actions.onBatchExecute(ForegroundRequestType.UNINSTALL, selectedIds)
                                },
                                enabled = uninstallSelected > 0,
                                modifier = Modifier.weight(1f).height(44.dp),
                                shape = RoundedCornerShape(22.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = scheme.error,
                                    contentColor = scheme.onError,
                                ),
                                contentPadding = PaddingValues(horizontal = 10.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.queue_uninstall_selected, uninstallSelected),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                        }
                    }
                    if (showArrows) {
                        Spacer(Modifier.width(4.dp))
                        QueueArrow(
                            icon = Icons.Rounded.ChevronRight,
                            contentDescription = stringResource(R.string.queue_next_page),
                            enabled = page < pageCount - 1,
                            onClick = { multiPage = (page + 1).coerceAtMost(pageCount - 1) },
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
            }

            QueueDock(
                expanded = multiExpanded,
                selectedTotal = selectedTotal,
                total = total,
                singleMode = singleMode,
                contentInset = contentInset,
                onToggleExpanded = ::toggleMultiExpanded,
                onSelectAll = ::selectAll,
                onInvert = ::invertSelection,
                onToggleSingleMode = ::toggleSingleMode,
            )
        }
    }
}

@Composable
private fun QueueHeader(
    total: Int,
    page: Int,
    pageCount: Int,
    selectedCount: Int,
) {
    val scheme = MaterialTheme.colorScheme
    val pagePrefix = if (pageCount > 1) {
        stringResource(R.string.queue_page_indicator, page + 1, pageCount) + " · "
    } else {
        ""
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.queue_all_requests, total),
            style = MaterialTheme.typography.labelMedium,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
        )
        Text(
            text = pagePrefix + stringResource(R.string.queue_selected_count, selectedCount),
            style = MaterialTheme.typography.labelMedium,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun QueueGrid(
    items: List<ForegroundRequest>,
    selectedIds: Set<String>,
    onToggle: (String) -> Unit,
) {
    // Keep the two-column grid stable even on the last odd page.
    val rows = items.chunked(2)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rowItems.forEach { item ->
                    QueueMiniCard(
                        request = item,
                        selected = item.id in selectedIds,
                        onClick = { onToggle(item.id) },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (rowItems.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QueueMiniCard(
    request: ForegroundRequest,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val contentColor = if (selected) scheme.onPrimaryContainer else scheme.onSurface
    val kindLabel = stringResource(
        if (request.type == ForegroundRequestType.UNINSTALL) R.string.uninstall else R.string.install,
    )
    val detailText = request.detail?.takeIf { it.isNotBlank() }?.let { "$kindLabel · $it" } ?: kindLabel
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 56.dp),
        shape = RoundedCornerShape(16.dp),
        color = if (selected) scheme.primaryContainer else scheme.surfaceContainerLowest,
        contentColor = contentColor,
        tonalElevation = if (selected) 0.dp else 1.dp,
        shadowElevation = 2.dp,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) scheme.primary else scheme.outlineVariant,
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RequestIcon(request = request, size = 34.dp)
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = request.label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = detailText,
                    style = MaterialTheme.typography.labelSmall,
                    color = contentColor.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(6.dp))
            MiniCheckbox(checked = selected)
        }
    }
}

@Composable
private fun MiniCheckbox(checked: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(20.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(if (checked) scheme.primary else Color.Transparent)
            .border(
                width = 1.5.dp,
                color = if (checked) scheme.primary else scheme.outline,
                shape = RoundedCornerShape(5.dp),
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (checked) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = scheme.onPrimary,
            )
        }
    }
}

@Composable
private fun RequestIcon(request: ForegroundRequest, size: Dp) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val bitmap: ImageBitmap? = remember(request.icon, request.packageName) {
        request.icon?.asImageBitmap() ?: runCatching {
            val pkg = request.packageName ?: return@runCatching null
            context.packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap()
        }.getOrNull()
    }
    val seedColor = listOf(scheme.primary, scheme.tertiary, scheme.secondary)[
        (request.id.hashCode() and Int.MAX_VALUE) % 3
    ]
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(10.dp))
            .background(
                Brush.linearGradient(
                    listOf(seedColor, seedColor.copy(alpha = 0.72f)),
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Text(
                text = request.label.firstOrNull()?.uppercase() ?: "?",
                color = scheme.onPrimary,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QueueArrow(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(32.dp),
        shape = CircleShape,
        color = scheme.surfaceContainerHigh,
        contentColor = if (enabled) scheme.onSurface else scheme.onSurface.copy(alpha = 0.38f),
        tonalElevation = 2.dp,
        shadowElevation = 3.dp,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QueueDock(
    expanded: Boolean,
    selectedTotal: Int,
    total: Int,
    singleMode: Boolean,
    contentInset: Dp,
    onToggleExpanded: () -> Unit,
    onSelectAll: () -> Unit,
    onInvert: () -> Unit,
    onToggleSingleMode: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val density = LocalDensity.current
    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth().height(48.dp),
    ) {
        val maxWidthPx = constraints.maxWidth
        var pillWidthPx by remember { mutableIntStateOf(0) }
        val leftPx = with(density) { contentInset.toPx() }
        val centerPx = ((maxWidthPx - pillWidthPx) / 2f).coerceAtLeast(leftPx)
        val targetX = if (expanded) leftPx else centerPx
        val animatedX by animateFloatAsState(
            targetValue = targetX,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMediumLow,
            ),
            label = "queue_pill_move",
        )

        Surface(
            onClick = onToggleExpanded,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .offset { IntOffset(animatedX.roundToInt(), 0) }
                .onSizeChanged { pillWidthPx = it.width },
            shape = CircleShape,
            color = if (expanded) scheme.primaryContainer else scheme.surfaceContainerHigh,
            contentColor = if (expanded) scheme.onPrimaryContainer else scheme.onSurface,
            tonalElevation = 2.dp,
            shadowElevation = 5.dp,
        ) {
            Row(
                modifier = Modifier.height(44.dp).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PillCheckbox(selectedTotal = selectedTotal, total = total, expanded = expanded)
                Text(
                    text = stringResource(R.string.queue_multi_select),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }

        AnimatedVisibility(
            visible = expanded,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = contentInset),
            enter = fadeIn(tween(180)) + scaleIn(
                initialScale = 0.8f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            ),
            exit = fadeOut(tween(120)) + scaleOut(targetScale = 0.8f, animationSpec = tween(120)),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                QueueBall(
                    icon = Icons.Rounded.DoneAll,
                    contentDescription = stringResource(R.string.queue_select_all),
                    active = false,
                    onClick = onSelectAll,
                )
                QueueBall(
                    icon = Icons.Rounded.SwapHoriz,
                    contentDescription = stringResource(R.string.queue_invert_selection),
                    active = false,
                    onClick = onInvert,
                )
                QueueBall(
                    icon = Icons.Rounded.TouchApp,
                    contentDescription = stringResource(R.string.queue_single_mode),
                    active = singleMode,
                    onClick = onToggleSingleMode,
                )
            }
        }
    }
}

/**
 * The pill's leading checkbox must always mirror the live selection:
 * empty = unchecked, partial = indeterminate, all = checked.
 */
@Composable
private fun PillCheckbox(selectedTotal: Int, total: Int, expanded: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val checked = total > 0 && selectedTotal == total
    val indeterminate = selectedTotal > 0 && selectedTotal < total
    val filled = checked || indeterminate
    val boxColor = when {
        filled -> scheme.primary
        expanded -> scheme.surfaceContainerLowest
        else -> Color.Transparent
    }
    val borderColor = if (filled) scheme.primary else scheme.outline
    Box(
        modifier = Modifier
            .size(18.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(boxColor)
            .border(1.5.dp, borderColor, RoundedCornerShape(4.dp)),
        contentAlignment = Alignment.Center,
    ) {
        when {
            checked -> Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = scheme.onPrimary,
            )
            indeterminate -> Icon(
                imageVector = Icons.Rounded.Remove,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = scheme.onPrimary,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QueueBall(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = Modifier.size(44.dp),
        shape = CircleShape,
        color = if (active) scheme.primary else scheme.surfaceContainerHigh,
        contentColor = if (active) scheme.onPrimary else scheme.onSurfaceVariant,
        tonalElevation = 2.dp,
        shadowElevation = 4.dp,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}
