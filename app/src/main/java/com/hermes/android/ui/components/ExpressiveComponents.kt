package com.hermes.android.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hermes.android.protocol.model.SkinPayload
import com.hermes.android.ui.theme.BuiltinSkins
import com.hermes.android.ui.theme.LocalUiDesignStyle
import com.hermes.android.ui.theme.UiDesignStyle

private val OneUiDividerInset = 20.dp
private val OneUiDividerThickness = 1.dp
private val OneUiTrackWidth = 42.dp
private val OneUiTrackHeight = 24.dp
private val OneUiThumbRadius = 9.dp
private val OneUiThumbInset = 12.dp

/**
 * Material 3 Expressive / One UI adaptive grouped container inspired by `sameerasw/essentials`.
 *
 * - In [UiDesignStyle.EXPRESSIVE]: clips children inside a 24dp outer rounded container with crisp
 *   2dp tonal gaps between stacked items (no noisy outer borders).
 * - In [UiDesignStyle.ONE_UI]: wraps children in a unified 24dp tonal surface card and draws clean
 *   inset hairline dividers between siblings automatically.
 */
@Composable
fun ExpressiveCardGroup(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 24.dp,
    spacing: Dp = 2.dp,
    containerColor: Color = Color.Transparent,
    content: @Composable ColumnScope.() -> Unit,
) {
    val design = LocalUiDesignStyle.current
    val cs = MaterialTheme.colorScheme
    if (design == UiDesignStyle.ONE_UI && spacing <= 3.dp) {
        val cardBg = if (containerColor == Color.Transparent) cs.surfaceContainer else containerColor
        val dividerColor = cs.outlineVariant.copy(alpha = 0.65f)
        val arrangement = remember { InsetDividerArrangement() }
        Column(
            modifier = modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(cornerRadius))
                .background(cardBg)
                .drawWithContent {
                    drawContent()
                    val inset = OneUiDividerInset.toPx()
                    val stroke = OneUiDividerThickness.toPx()
                    arrangement.dividerOffsets.forEach { y ->
                        drawLine(
                            color = dividerColor,
                            start = Offset(inset, y.toFloat()),
                            end = Offset(size.width - inset, y.toFloat()),
                            strokeWidth = stroke,
                        )
                    }
                },
            verticalArrangement = arrangement,
            content = content,
        )
    } else {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(cornerRadius))
                .background(containerColor),
            verticalArrangement = Arrangement.spacedBy(spacing),
            content = content,
        )
    }
}

private class InsetDividerArrangement : Arrangement.Vertical {
    var dividerOffsets by mutableStateOf(IntArray(0))
        private set

    override fun Density.arrange(
        totalSize: Int,
        sizes: IntArray,
        outPositions: IntArray,
    ) {
        val found = ArrayList<Int>(sizes.size)
        var y = 0
        var placedAny = false
        for (index in sizes.indices) {
            val size = sizes[index]
            if (size == 0) {
                outPositions[index] = y
                continue
            }
            if (placedAny) found.add(y)
            outPositions[index] = y
            y += size
            placedAny = true
        }
        val next = found.toIntArray()
        if (!next.contentEquals(dividerOffsets)) {
            dividerOffsets = next
        }
    }
}

/**
 * Individual item tile designed to sit inside an [ExpressiveCardGroup].
 * Uses subtle `4.dp` inner corners in Expressive mode (outer corners are clipped by the 24dp group)
 * and merges seamlessly in One UI mode.
 */
@Composable
fun ExpressiveGroupItemSurface(
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainer,
    content: @Composable () -> Unit,
) {
    val design = LocalUiDesignStyle.current
    val itemShape = if (design == UiDesignStyle.ONE_UI) RoundedCornerShape(0.dp) else RoundedCornerShape(4.dp)
    Surface(
        color = containerColor,
        shape = itemShape,
        modifier = modifier.fillMaxWidth(),
        content = content,
    )
}

/**
 * Design-aware switch: standard Material 3 Switch in Expressive mode, spring-animated One UI pill
 * switch in One UI mode — with gated tactile haptic feedback on every toggle.
 */
@Composable
fun ExpressiveSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val view = LocalView.current
    val hapticsEnabled = LocalDiaktorHapticsEnabled.current
    val design = LocalUiDesignStyle.current
    val wrappedChange: ((Boolean) -> Unit)? = onCheckedChange?.let { cb ->
        { next ->
            DiaktorHaptics.toggle(view, checked = next, enabled = hapticsEnabled)
            cb(next)
        }
    }
    if (design != UiDesignStyle.ONE_UI) {
        Switch(
            checked = checked,
            onCheckedChange = wrappedChange,
            enabled = enabled,
            modifier = modifier,
        )
    } else {
        OneUiSpringSwitch(
            checked = checked,
            onCheckedChange = wrappedChange,
            enabled = enabled,
            modifier = modifier,
        )
    }
}

@Composable
private fun OneUiSpringSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val trackColor by animateColorAsState(
        targetValue = if (checked) cs.primary else cs.outline.copy(alpha = 0.65f),
        label = "one_ui_switch_track",
    )
    val thumbColor by animateColorAsState(
        targetValue = if (checked) cs.onPrimary else cs.surfaceContainerLowest,
        label = "one_ui_switch_thumb_color",
    )
    val thumbCenterX by animateDpAsState(
        targetValue = if (checked) OneUiTrackWidth - OneUiThumbInset else OneUiThumbInset,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "one_ui_switch_thumb_x",
    )
    val interactionSource = remember { MutableInteractionSource() }
    val toggleModifier = if (onCheckedChange != null) {
        Modifier.toggleable(
            value = checked,
            onValueChange = onCheckedChange,
            enabled = enabled,
            role = Role.Switch,
            interactionSource = interactionSource,
            indication = ripple(bounded = false, radius = OneUiTrackWidth / 2 + 4.dp),
        )
    } else {
        Modifier
    }
    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .then(toggleModifier)
            .alpha(if (enabled) 1f else 0.4f),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(OneUiTrackWidth, OneUiTrackHeight)) {
            drawRoundRect(
                color = trackColor,
                cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
            )
            drawCircle(
                color = thumbColor,
                radius = OneUiThumbRadius.toPx(),
                center = Offset(thumbCenterX.toPx(), size.height / 2f),
            )
        }
    }
}

/**
 * Navigation row for Settings index and Hub lists inside an [ExpressiveCardGroup].
 */
@Composable
fun ExpressiveNavigationRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badgeText: String? = null,
    enabled: Boolean = true,
    onDisabledClick: (() -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    val view = LocalView.current
    val hapticsEnabled = LocalDiaktorHapticsEnabled.current
    ExpressiveGroupItemSurface {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .clickable {
                    if (enabled) {
                        DiaktorHaptics.click(view, hapticsEnabled)
                        onClick()
                    } else if (onDisabledClick != null) {
                        DiaktorHaptics.reject(view, hapticsEnabled)
                        onDisabledClick()
                    }
                }
                .padding(horizontal = 16.dp, vertical = 14.dp)
                .alpha(if (enabled) 1f else 0.52f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(cs.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = cs.onPrimaryContainer,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!badgeText.isNullOrBlank()) {
                Surface(
                    color = cs.secondaryContainer,
                    shape = CircleShape,
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = cs.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/**
 * Toggle row inside an [ExpressiveCardGroup] with optional leading icon badge and disabled-tap
 * explanation callback (never silently drops taps on locked settings).
 */
@Composable
fun ExpressiveToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    switchModifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    onDisabledClick: (() -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    val view = LocalView.current
    val hapticsEnabled = LocalDiaktorHapticsEnabled.current
    ExpressiveGroupItemSurface {
        val rowModifier = if (enabled) {
            modifier
                .then(switchModifier)
                .fillMaxWidth()
                .heightIn(min = 60.dp)
                .toggleable(
                    value = checked,
                    role = Role.Switch,
                    onValueChange = { next ->
                        DiaktorHaptics.toggle(view, checked = next, enabled = hapticsEnabled)
                        onCheckedChange(next)
                    },
                )
        } else {
            modifier
                .then(switchModifier)
                .fillMaxWidth()
                .heightIn(min = 60.dp)
                .clickable(enabled = onDisabledClick != null) {
                    DiaktorHaptics.reject(view, hapticsEnabled)
                    onDisabledClick?.invoke()
                }
        }
        Row(
            modifier = rowModifier
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .alpha(if (enabled) 1f else 0.55f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (icon != null) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (checked) cs.primaryContainer else cs.surfaceContainerHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (checked) cs.onPrimaryContainer else cs.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = cs.onSurface,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
            }
            ExpressiveSwitch(
                checked = checked,
                onCheckedChange = null,
                enabled = enabled,
            )
        }
    }
}

/**
 * Connected Material 3 Expressive segmented pill selector with spring color/shape morphing and
 * haptic feedback on selection.
 */
@Composable
fun <T> ExpressiveSegmentedPillRow(
    items: List<T>,
    selectedItem: T,
    onSelect: (T) -> Unit,
    labelOf: (T) -> String,
    modifier: Modifier = Modifier,
    itemTag: ((T) -> String)? = null,
) {
    val cs = MaterialTheme.colorScheme
    val view = LocalView.current
    val hapticsEnabled = LocalDiaktorHapticsEnabled.current
    Surface(
        color = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(18.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEachIndexed { idx, item ->
                val selected = item == selectedItem
                val bg by animateColorAsState(
                    targetValue = if (selected) cs.primaryContainer else Color.Transparent,
                    label = "seg_pill_bg_$idx",
                )
                val fg by animateColorAsState(
                    targetValue = if (selected) cs.onPrimaryContainer else cs.onSurfaceVariant,
                    label = "seg_pill_fg_$idx",
                )
                val corner = if (selected) 14.dp else 10.dp
                val tagMod = itemTag?.let { Modifier.then(Modifier) } ?: Modifier
                Surface(
                    color = bg,
                    shape = RoundedCornerShape(corner),
                    border = if (selected) BorderStroke(1.dp, cs.primary.copy(alpha = 0.45f)) else null,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(corner))
                        .selectable(
                            selected = selected,
                            role = Role.Tab,
                            onClick = {
                                if (!selected) {
                                    DiaktorHaptics.tick(view, hapticsEnabled)
                                    onSelect(item)
                                }
                            },
                        )
                        .then(
                            if (itemTag != null) {
                                Modifier.testTag(itemTag(item))
                            } else {
                                tagMod
                            }
                        ),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = labelOf(item),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                            color = fg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Tactile 3-tone theme swatch tile showing each theme's canvas + primary accent + secondary accent
 * in a crisp circular split badge so every palette is scannable at a glance.
 */
@Composable
fun ThemeSwatchCard(
    skin: SkinPayload,
    selected: Boolean,
    isDarkPreview: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val view = LocalView.current
    val hapticsEnabled = LocalDiaktorHapticsEnabled.current
    val paletteMap = if (!isDarkPreview && skin.lightColors.isNotEmpty()) skin.lightColors else skin.colors
    val parsedRawCanvas = parseHexColor(
        paletteMap["background"] ?: paletteMap["status_bar_bg"],
        fallback = if (isDarkPreview) Color(0xFF14161F) else Color(0xFFFAF9F6),
    )
    val canvasColor = if (!isDarkPreview && com.hermes.android.ui.theme.SkinToColorScheme.relativeLuminance(parsedRawCanvas) < 0.45f) {
        Color(0xFFFAF9F6)
    } else {
        parsedRawCanvas
    }
    val accentColor = parseHexColor(
        paletteMap["ui_accent"] ?: paletteMap["banner_accent"],
        fallback = cs.primary,
    )
    val secondaryColor = parseHexColor(
        paletteMap["ui_label"] ?: paletteMap["banner_title"] ?: paletteMap["shell_dollar"],
        fallback = cs.secondary,
    )
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.0f else 0.985f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "theme_swatch_scale",
    )

    Surface(
        color = if (selected) cs.primaryContainer else cs.surfaceContainer,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(
            width = if (selected) 1.75.dp else 1.dp,
            color = if (selected) cs.primary else cs.outlineVariant.copy(alpha = 0.65f),
        ),
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(16.dp))
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = {
                    DiaktorHaptics.tick(view, hapticsEnabled)
                    onClick()
                },
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            // 3-tone Material Kolor style split circle: top half = canvas, bottom-left = accent, bottom-right = secondary
            Canvas(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape),
            ) {
                val w = size.width
                val h = size.height
                drawRect(color = canvasColor, topLeft = Offset.Zero, size = Size(w, h / 2f))
                drawRect(color = accentColor, topLeft = Offset(0f, h / 2f), size = Size(w / 2f, h / 2f))
                drawRect(color = secondaryColor, topLeft = Offset(w / 2f, h / 2f), size = Size(w / 2f, h / 2f))
                drawCircle(
                    color = cs.outline.copy(alpha = 0.35f),
                    radius = size.minDimension / 2f - 0.75.dp.toPx(),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx()),
                )
            }
            Text(
                text = BuiltinSkins.displayLabel(skin.name),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = if (selected) cs.onPrimaryContainer else cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun parseHexColor(hex: String?, fallback: Color): Color {
    if (hex.isNullOrBlank()) return fallback
    return runCatching {
        Color(android.graphics.Color.parseColor(hex))
    }.getOrDefault(fallback)
}

/**
 * Polished ModalBottomSheet with 28dp rounded top corners, soft top edge feathering under the
 * drag handle (inspired by `sameerasw/essentials`), and clean navigation-bar inset spacing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExpressiveBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    content: @Composable ColumnScope.() -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = containerColor,
        dragHandle = null,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        modifier = modifier.statusBarsPadding(),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .padding(
                        PaddingValues(
                            top = 36.dp,
                            bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 12.dp,
                        )
                    ),
                content = content,
            )
            // Soft progressive top feathering under the drag handle
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                containerColor,
                                containerColor.copy(alpha = 0.85f),
                                Color.Transparent,
                            ),
                        )
                    )
                    .align(Alignment.TopCenter),
                contentAlignment = Alignment.TopCenter,
            ) {
                BottomSheetDefaults.DragHandle(
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                )
            }
        }
    }
}

/**
 * Unified Material 3 pull-to-refresh container with tactile haptic trigger and reduced-motion gate.
 * Automatically suppresses continuous refresh spinner animations when [com.hermes.android.ui.theme.LocalReducedMotion]
 * is enabled (respecting user accessibility settings and keeping Robolectric idle assertions deterministic).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiaktorPullToRefreshBox(
    isLoading: Boolean = false,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val view = androidx.compose.ui.platform.LocalView.current
    val hapticsEnabled = LocalDiaktorHapticsEnabled.current
    val reducedMotion = com.hermes.android.ui.theme.LocalReducedMotion.current
    var localPulling by remember { mutableStateOf(false) }

    LaunchedEffect(localPulling) {
        if (localPulling) {
            kotlinx.coroutines.delay(450L)
            localPulling = false
        }
    }

    PullToRefreshBox(
        isRefreshing = (isLoading || localPulling) && !reducedMotion,
        onRefresh = {
            DiaktorHaptics.tick(view, hapticsEnabled)
            if (!reducedMotion) localPulling = true
            onRefresh()
        },
        modifier = modifier,
        content = content,
    )
}
