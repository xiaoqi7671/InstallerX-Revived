// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 InstallerX Revived contributors
package com.rosan.installer.ui.family.miuix.installer.queue

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.TouchApp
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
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
import com.rosan.installer.ui.theme.miuixSheetCardColor
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardColors
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

private const val MIUIX_QUEUE_PAGE_SIZE = 6

/**
 * Miuix queue shell rendered inside the installer bottom sheet.
 *
 * Single mode keeps the current sheet content (with side arrows to switch requests) and adds the
 * floating multi-select pill. Expanded mode switches the sheet body to the paginated queue cards,
 * moves the pill to the left, and reveals the select-all / invert / single-mode balls on the right.
 */
@Composable
fun ForegroundQueueMiuixShell(
    host: ForegroundQueueHost?,
    enabled: Boolean,
    multiExpanded: Boolean,
    onMultiExpandedChange: (Boolean) -> Unit,
    content: @Composable () -> Unit,
) {
    if (!enabled || host == null) {
        content()
        return
    }

    val requests = host.state.requests
    val activeId = host.state.activeRequestId
    val scheme = MiuixTheme.colorScheme

    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    var singleMode by remember { mutableStateOf(false) }
    var multiPage by remember { mutableIntStateOf(0) }

    val requestIds = requests.map { it.id }
    LaunchedEffect(requestIds) {
        val valid = requestIds.toSet()
        selectedIds = selectedIds.intersect(valid)
        val maxPage = ((requests.size + MIUIX_QUEUE_PAGE_SIZE - 1) / MIUIX_QUEUE_PAGE_SIZE - 1)
            .coerceAtLeast(0)
        if (multiPage > maxPage) multiPage = maxPage
    }

    val total = requests.size
    val pageCount = ((total + MIUIX_QUEUE_PAGE_SIZE - 1) / MIUIX_QUEUE_PAGE_SIZE).coerceAtLeast(1)
    val page = multiPage.coerceIn(0, pageCount - 1)
    val activeIndex = requests.indexOfFirst { it.id == activeId }.let { if (it >= 0) it else 0 }
    val selectedTotal = requests.count { it.id in selectedIds }
    val installSelected = requests.count { it.type == ForegroundRequestType.INSTALL && it.id in selectedIds }
    val uninstallSelected = requests.count { it.type == ForegroundRequestType.UNINSTALL && it.id in selectedIds }
    val showArrows = if (multiExpanded) pageCount > 1 else total > 1

    fun toggleMultiExpanded() {
        val next = !multiExpanded
        if (next) {
            multiPage = activeIndex / MIUIX_QUEUE_PAGE_SIZE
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

    Column(modifier = Modifier.fillMaxWidth()) {
        if (!multiExpanded) {
            Box(modifier = Modifier.fillMaxWidth()) {
                content()
                if (showArrows) {
                    MiuixQueueArrow(
                        icon = Icons.Rounded.ChevronLeft,
                        contentDescription = stringResource(R.string.queue_previous_request),
                        enabled = true,
                        modifier = Modifier.align(Alignment.CenterStart),
                        onClick = {
                            val next = (activeIndex - 1 + total) % total
                            host.actions.onSelectRequest(requests[next].id)
                        },
                    )
                    MiuixQueueArrow(
                        icon = Icons.Rounded.ChevronRight,
                        contentDescription = stringResource(R.string.queue_next_request),
                        enabled = true,
                        modifier = Modifier.align(Alignment.CenterEnd),
                        onClick = {
                            val next = (activeIndex + 1) % total
                            host.actions.onSelectRequest(requests[next].id)
                        },
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
        } else {
            val pageItems = requests.subList(
                (page * MIUIX_QUEUE_PAGE_SIZE).coerceAtMost(total),
                ((page + 1) * MIUIX_QUEUE_PAGE_SIZE).coerceAtMost(total),
            )
            MiuixQueueHeader(
                total = total,
                page = page,
                pageCount = pageCount,
                selectedCount = selectedTotal,
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (showArrows) {
                    MiuixQueueArrow(
                        icon = Icons.Rounded.ChevronLeft,
                        contentDescription = stringResource(R.string.queue_previous_page),
                        enabled = page > 0,
                        onClick = { multiPage = (page - 1).coerceAtLeast(0) },
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    MiuixQueueGrid(
                        items = pageItems,
                        selectedIds = selectedIds,
                        onToggle = ::toggleSelection,
                    )
                }
                if (showArrows) {
                    MiuixQueueArrow(
                        icon = Icons.Rounded.ChevronRight,
                        contentDescription = stringResource(R.string.queue_next_page),
                        enabled = page < pageCount - 1,
                        onClick = { multiPage = (page + 1).coerceAtMost(pageCount - 1) },
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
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
                    cornerRadius = 22.dp,
                    minWidth = 0.dp,
                    minHeight = 44.dp,
                    colors = ButtonDefaults.buttonColors(
                        color = scheme.primary,
                        contentColor = scheme.onPrimary,
                    ),
                    insideMargin = PaddingValues(horizontal = 8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.queue_install_selected, installSelected),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MiuixTheme.textStyles.subtitle,
                    )
                }
                Button(
                    onClick = {
                        host.actions.onBatchExecute(ForegroundRequestType.UNINSTALL, selectedIds)
                    },
                    enabled = uninstallSelected > 0,
                    modifier = Modifier.weight(1f).height(44.dp),
                    cornerRadius = 22.dp,
                    minWidth = 0.dp,
                    minHeight = 44.dp,
                    colors = ButtonDefaults.buttonColors(
                        color = scheme.error,
                        contentColor = scheme.onError,
                    ),
                    insideMargin = PaddingValues(horizontal = 8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.queue_uninstall_selected, uninstallSelected),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MiuixTheme.textStyles.subtitle,
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            MiuixQueueDock(
                expanded = true,
                singleMode = singleMode,
                onToggleExpanded = ::toggleMultiExpanded,
                onSelectAll = ::selectAll,
                onInvert = ::invertSelection,
                onToggleSingleMode = ::toggleSingleMode,
            )
        }

        if (!multiExpanded) {
            val dockInset = if (showArrows) 36.dp else 0.dp
            MiuixQueueDock(
                expanded = false,
                singleMode = singleMode,
                onToggleExpanded = ::toggleMultiExpanded,
                onSelectAll = ::selectAll,
                onInvert = ::invertSelection,
                onToggleSingleMode = ::toggleSingleMode,
            )
        }
    }
}

@Composable
private fun MiuixQueueHeader(
    total: Int,
    page: Int,
    pageCount: Int,
    selectedCount: Int,
) {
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
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
        )
        Text(
            text = pagePrefix + stringResource(R.string.queue_selected_count, selectedCount),
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
        )
    }
}

@Composable
private fun MiuixQueueGrid(
    items: List<ForegroundRequest>,
    selectedIds: Set<String>,
    onToggle: (String) -> Unit,
) {
    val rows = items.chunked(2)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rowItems.forEach { item ->
                    MiuixQueueMiniCard(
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

@Composable
private fun MiuixQueueMiniCard(
    request: ForegroundRequest,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MiuixTheme.colorScheme
    val cardShape = RoundedCornerShape(16.dp)
    val contentColor = scheme.onSurface
    val kindLabel = stringResource(
        if (request.type == ForegroundRequestType.UNINSTALL) R.string.uninstall else R.string.install,
    )
    val detailText = request.detail?.takeIf { it.isNotBlank() }?.let { "$kindLabel · $it" } ?: kindLabel
    val cardColor = if (selected) scheme.primary.copy(alpha = 0.14f) else miuixSheetCardColor()
    val borderColor = if (selected) scheme.primary else scheme.secondaryVariant.copy(alpha = 0.35f)

    Card(
        modifier = modifier
            .heightIn(min = 58.dp)
            .clip(cardShape)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = borderColor,
                shape = cardShape,
            )
            .clickable(onClick = onClick),
        cornerRadius = 16.dp,
        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
        colors = CardColors(
            color = cardColor,
            contentColor = contentColor,
        ),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MiuixRequestIcon(request = request, size = 34.dp)
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = request.label,
                    style = MiuixTheme.textStyles.body2,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = detailText,
                    style = MiuixTheme.textStyles.footnote1,
                    color = scheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(6.dp))
            MiuixMiniCheckbox(checked = selected)
        }
    }
}

@Composable
private fun MiuixMiniCheckbox(checked: Boolean) {
    val scheme = MiuixTheme.colorScheme
    val shape = RoundedCornerShape(5.dp)
    Box(
        modifier = Modifier
            .size(20.dp)
            .clip(shape)
            .background(if (checked) scheme.primary else Color.Transparent)
            .border(
                width = 1.5.dp,
                color = if (checked) scheme.primary else scheme.secondaryVariant,
                shape = shape,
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
private fun MiuixRequestIcon(request: ForegroundRequest, size: Dp) {
    val context = LocalContext.current
    val scheme = MiuixTheme.colorScheme
    val bitmap: ImageBitmap? = remember(request.icon, request.packageName) {
        request.icon?.asImageBitmap() ?: runCatching {
            val pkg = request.packageName ?: return@runCatching null
            context.packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap()
        }.getOrNull()
    }
    val seedColor = listOf(scheme.primary, scheme.secondary, scheme.secondaryVariant)[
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
                style = MiuixTheme.textStyles.body2,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun MiuixQueueArrow(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    Box(
        modifier = modifier
            .size(32.dp)
            .shadow(3.dp, CircleShape, clip = false)
            .clip(CircleShape)
            .background(scheme.surfaceContainerHigh)
            .border(
                width = 1.dp,
                color = scheme.secondaryVariant.copy(alpha = 0.35f),
                shape = CircleShape,
            )
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(20.dp),
            tint = if (enabled) scheme.onSurface else scheme.onSurface.copy(alpha = 0.38f),
        )
    }
}

@Composable
private fun MiuixQueueDock(
    expanded: Boolean,
    singleMode: Boolean,
    onToggleExpanded: () -> Unit,
    onSelectAll: () -> Unit,
    onInvert: () -> Unit,
    onToggleSingleMode: () -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth().height(48.dp),
    ) {
        val maxWidthPx = constraints.maxWidth
        var pillWidthPx by remember { mutableIntStateOf(0) }
        val centerPx = ((maxWidthPx - pillWidthPx) / 2f).coerceAtLeast(0f)
        val targetX = if (expanded) 0f else centerPx
        val animatedX by animateFloatAsState(
            targetValue = targetX,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMediumLow,
            ),
            label = "miuix_queue_pill_move",
        )

        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .offset { IntOffset(animatedX.roundToInt(), 0) }
                .onSizeChanged { pillWidthPx = it.width }
                .shadow(5.dp, CircleShape, clip = false)
                .clip(CircleShape)
                .background(if (expanded) scheme.primary else scheme.surfaceContainerHigh)
                .clickable(onClick = onToggleExpanded),
        ) {
            Row(
                modifier = Modifier.height(44.dp).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MiuixPillCheckbox(expanded = expanded)
                Text(
                    text = stringResource(R.string.queue_multi_select),
                    style = MiuixTheme.textStyles.subtitle,
                    color = if (expanded) scheme.onPrimary else scheme.onSurface,
                )
            }
        }

        AnimatedVisibility(
            visible = expanded,
            modifier = Modifier.align(Alignment.CenterEnd),
            enter = fadeIn(tween(180)) + scaleIn(
                initialScale = 0.8f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            ),
            exit = fadeOut(tween(120)) + scaleOut(targetScale = 0.8f, animationSpec = tween(120)),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MiuixQueueBall(
                    icon = Icons.Rounded.DoneAll,
                    contentDescription = stringResource(R.string.queue_select_all),
                    active = false,
                    onClick = onSelectAll,
                )
                MiuixQueueBall(
                    icon = Icons.Rounded.SwapHoriz,
                    contentDescription = stringResource(R.string.queue_invert_selection),
                    active = false,
                    onClick = onInvert,
                )
                MiuixQueueBall(
                    icon = Icons.Rounded.TouchApp,
                    contentDescription = stringResource(R.string.queue_single_mode),
                    active = singleMode,
                    onClick = onToggleSingleMode,
                )
            }
        }
    }
}

@Composable
private fun MiuixPillCheckbox(expanded: Boolean) {
    val scheme = MiuixTheme.colorScheme
    val shape = RoundedCornerShape(4.dp)
    val borderColor = if (expanded) scheme.onPrimary else scheme.secondaryVariant
    Box(
        modifier = Modifier
            .size(18.dp)
            .clip(shape)
            .background(if (expanded) scheme.onPrimary else Color.Transparent)
            .border(1.5.dp, borderColor, shape),
        contentAlignment = Alignment.Center,
    ) {
        if (expanded) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = scheme.primary,
            )
        }
    }
}

@Composable
private fun MiuixQueueBall(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    Box(
        modifier = Modifier
            .size(40.dp)
            .shadow(4.dp, CircleShape, clip = false)
            .clip(CircleShape)
            .background(if (active) scheme.primary else scheme.surfaceContainerHigh)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(20.dp),
            tint = if (active) scheme.onPrimary else scheme.onSurfaceVariantSummary,
        )
    }
}
