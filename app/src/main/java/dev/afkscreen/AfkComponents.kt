package dev.afkscreen

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog as MaterialAlertDialog
import androidx.compose.material3.Button as MaterialButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card as MaterialCard
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilterChip as MaterialFilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField as MaterialOutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.foundation.text.KeyboardOptions
import androidx.annotation.DrawableRes
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.window.DialogProperties

enum class AfkButtonVariant { SOLID, FILLED, TONAL, TEXT, DESTRUCTIVE }

@Composable
fun AfkButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    variant: AfkButtonVariant = AfkButtonVariant.TONAL,
    leadingIcon: @Composable (() -> Unit)? = null,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    val scheme = androidx.compose.material3.MaterialTheme.colorScheme
    val colors = when (variant) {
        AfkButtonVariant.SOLID, AfkButtonVariant.FILLED -> ButtonDefaults.buttonColors(
            containerColor = scheme.primary,
            contentColor = scheme.onPrimary,
            disabledContainerColor = scheme.surfaceContainerHigh,
            disabledContentColor = scheme.onSurfaceVariant,
        )
        AfkButtonVariant.TONAL -> ButtonDefaults.buttonColors(
            containerColor = scheme.accentTonalFill,
            contentColor = scheme.accentTonalContent,
            disabledContainerColor = scheme.surfaceContainerHigh,
            disabledContentColor = scheme.onSurfaceVariant,
        )
        AfkButtonVariant.TEXT -> ButtonDefaults.textButtonColors(
            contentColor = scheme.accentText,
            disabledContentColor = scheme.onSurfaceVariant,
        )
        AfkButtonVariant.DESTRUCTIVE -> ButtonDefaults.buttonColors(
            containerColor = scheme.errorContainer,
            contentColor = scheme.onErrorContainer,
            disabledContainerColor = scheme.surfaceContainerHigh,
            disabledContentColor = scheme.onSurfaceVariant,
        )
    }
    MaterialButton(
        onClick = onClick,
        modifier = modifier.defaultMinSize(minHeight = AfkSizes.buttonHeight),
        enabled = enabled,
        shape = RoundedCornerShape(AfkRadii.small),
        colors = colors,
        contentPadding = contentPadding,
        elevation = ButtonDefaults.buttonElevation(
            defaultElevation = AfkElevation.flat,
            pressedElevation = AfkElevation.flat,
            focusedElevation = AfkElevation.flat,
            hoveredElevation = AfkElevation.flat,
            disabledElevation = AfkElevation.flat,
        ),
        content = {
            if (leadingIcon != null) {
                Box(
                    Modifier.size(AfkSizes.icon),
                    contentAlignment = Alignment.Center,
                ) {
                    leadingIcon()
                }
                Spacer(Modifier.width(AfkSpacing.x2))
            }
            content()
        },
    )
}

@Composable
fun AfkCard(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(AfkSpacing.cardInner),
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    val scheme = androidx.compose.material3.MaterialTheme.colorScheme
    MaterialCard(
        modifier = modifier,
        shape = RoundedCornerShape(AfkRadii.card),
        colors = CardDefaults.cardColors(containerColor = scheme.surfaceContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = AfkElevation.flat),
        border = BorderStroke(AfkBorders.hairlineWidth, scheme.onSurface.copy(alpha = AfkBorders.hairlineAlpha)),
        content = {
            Column(
                Modifier.fillMaxWidth().padding(contentPadding),
                content = content,
            )
        },
    )
}

@Composable
fun AfkChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = androidx.compose.material3.MaterialTheme.colorScheme
    MaterialFilterChip(
        selected = selected,
        onClick = onClick,
        modifier = modifier.defaultMinSize(minHeight = AfkSizes.buttonHeight),
        label = label,
        shape = RoundedCornerShape(AfkRadii.small),
        border = if (selected) null else BorderStroke(AfkBorders.hairlineWidth, scheme.outlineVariant),
        colors = FilterChipDefaults.filterChipColors(
            containerColor = Color.Transparent,
            labelColor = scheme.onSurfaceVariant,
            selectedContainerColor = scheme.surfaceContainerHigh,
            selectedLabelColor = scheme.accentText,
        ),
    )
}

@Composable
fun AfkAssistChip(
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) = AfkChip(selected = false, onClick = onClick, label = label, modifier = modifier)

@Composable
fun AfkTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: @Composable (() -> Unit)? = null,
    singleLine: Boolean = false,
    leadingIcon: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    supportingText: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    filled: Boolean = false,
) {
    val scheme = androidx.compose.material3.MaterialTheme.colorScheme
    MaterialOutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        label = label,
        singleLine = singleLine,
        leadingIcon = leadingIcon,
        placeholder = placeholder,
        keyboardOptions = keyboardOptions,
        supportingText = supportingText,
        isError = isError,
        shape = RoundedCornerShape(if (filled) AfkRadii.medium else AfkRadii.small),
        trailingIcon = if (value.isNotEmpty()) {
            {
                IconButton(onClick = { onValueChange("") }) {
                    AfkIcon(R.drawable.ic_close, "Clear text")
                }
            }
        } else {
            null
        },
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = if (filled) Color.Transparent else scheme.primary,
            unfocusedBorderColor = if (filled) Color.Transparent else scheme.outlineVariant,
            focusedLabelColor = scheme.onSurface,
            unfocusedLabelColor = scheme.onSurfaceVariant,
            cursorColor = scheme.primary,
            focusedTextColor = scheme.onSurface,
            unfocusedTextColor = scheme.onSurface,
            focusedContainerColor = if (filled) scheme.surfaceContainer else Color.Transparent,
            unfocusedContainerColor = if (filled) scheme.surfaceContainer else Color.Transparent,
        ),
    )
}

@Composable
fun AfkSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "Search",
    leadingIcon: @Composable (() -> Unit)? = null,
) {
    val scheme = androidx.compose.material3.MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth()
            .defaultMinSize(minHeight = AfkSizes.searchFieldHeight)
            .clip(RoundedCornerShape(AfkRadii.medium))
            .background(scheme.surfaceContainer)
            .padding(horizontal = AfkSpacing.x4),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(AfkSpacing.x2),
    ) {
        leadingIcon?.invoke()
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.weight(1f),
            singleLine = true,
            textStyle = TextStyle(
                color = scheme.onSurface,
                fontSize = androidx.compose.material3.MaterialTheme.typography.bodyMedium.fontSize,
            ),
            decorationBox = { innerTextField ->
                Box {
                    if (value.isEmpty()) {
                        Text(placeholder, color = scheme.onSurfaceVariant)
                    }
                    innerTextField()
                }
            },
        )
        if (value.isNotEmpty()) {
            IconButton(onClick = { onValueChange("") }) {
                AfkIcon(R.drawable.ic_close, "Clear search")
            }
        }
    }
}

enum class AfkBannerSeverity { INFO, WARNING, ERROR }

@Composable
fun AfkStatusDot(
    color: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .size(AfkSizes.statusDot)
            .background(color, CircleShape),
    )
}

@Composable
fun AfkBanner(
    message: String,
    severity: AfkBannerSeverity = AfkBannerSeverity.INFO,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val scheme = androidx.compose.material3.MaterialTheme.colorScheme
    val foreground = when (severity) {
        AfkBannerSeverity.INFO -> scheme.onSurface
        AfkBannerSeverity.WARNING -> scheme.onSurface
        AfkBannerSeverity.ERROR -> scheme.onErrorContainer
    }
    val dot = when (severity) {
        AfkBannerSeverity.INFO -> scheme.primary
        AfkBannerSeverity.WARNING -> semanticStatusColor(AppColors.warning, AppColors.warningLight)
        AfkBannerSeverity.ERROR -> scheme.error
    }
    val container = when (severity) {
        AfkBannerSeverity.INFO -> scheme.surfaceContainerHigh
        AfkBannerSeverity.WARNING -> scheme.surfaceContainerHigh
        AfkBannerSeverity.ERROR -> scheme.errorContainer
    }
    androidx.compose.material3.Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(AfkRadii.medium),
        color = container,
        border = BorderStroke(AfkBorders.hairlineWidth, scheme.onSurface.copy(alpha = AfkBorders.hairlineAlpha)),
    ) {
        Row(
            Modifier.fillMaxWidth().defaultMinSize(minHeight = AfkSizes.bannerMinHeight).padding(
                horizontal = AfkSpacing.x3,
                vertical = AfkSpacing.x2,
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(AfkSpacing.x2),
        ) {
            AfkStatusDot(dot)
            Text(message, Modifier.weight(1f), color = foreground)
            if (actionLabel != null && onAction != null) {
                AfkButton(onClick = onAction, variant = AfkButtonVariant.TEXT) {
                    Text(actionLabel)
                }
            }
        }
    }
}

@Composable
fun AfkSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
) {
    Text(
        title,
        modifier.semantics { heading() },
        style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
        color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Corner pattern for a row inside a segmented group: 20 dp outer corners, 6 dp inner corners. */
fun segmentShape(index: Int, count: Int): Shape {
    val outer = AfkRadii.card
    val inner = AfkRadii.segmentedInner
    return when {
        count <= 1 -> RoundedCornerShape(outer)
        index <= 0 -> RoundedCornerShape(topStart = outer, topEnd = outer, bottomStart = inner, bottomEnd = inner)
        index >= count - 1 -> RoundedCornerShape(topStart = inner, topEnd = inner, bottomStart = outer, bottomEnd = outer)
        else -> RoundedCornerShape(inner)
    }
}

/** A plain column of rows separated by a 2 dp gap. Rows draw their own surface and corners. */
@Composable
fun AfkSegmentedGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(AfkSpacing.segmentGap),
        content = content,
    )
}

@Composable
fun AfkIcon(
    @DrawableRes icon: Int,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
    size: androidx.compose.ui.unit.Dp = AfkSizes.icon,
) {
    Icon(painterResource(icon), contentDescription, modifier.size(size), tint = tint)
}

@Composable
fun AfkIconButton(
    @DrawableRes icon: Int,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = LocalContentColor.current,
) {
    IconButton(onClick = onClick, modifier = modifier, enabled = enabled) {
        AfkIcon(icon, contentDescription, tint = tint)
    }
}

private fun Modifier.segmentSurface(shape: Shape?, color: Color): Modifier =
    if (shape == null) this else this.clip(shape).background(color)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AfkSegmentedRow(
    title: String,
    supporting: String? = null,
    leading: @Composable (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(AfkRadii.card),
    supportingMono: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(
        horizontal = AfkSpacing.rowHorizontal,
        vertical = AfkSpacing.rowVertical,
    ),
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    val clickable = when {
        onClick != null && onLongClick != null ->
            Modifier.combinedClickable(role = Role.Button, onClick = onClick, onLongClick = onLongClick)
        onClick != null -> Modifier.clickable(role = Role.Button, onClick = onClick)
        else -> Modifier
    }
    Row(
        modifier.fillMaxWidth()
            .clip(shape)
            .background(scheme.surfaceContainer)
            .then(clickable)
            .defaultMinSize(minHeight = AfkSizes.listRowMinHeight)
            .padding(contentPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AfkSpacing.x3),
    ) {
        leading?.invoke()
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (supporting != null) {
                Text(
                    supporting,
                    color = scheme.onSurfaceVariant,
                    style = if (supportingMono) AfkType.mono else MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        trailing()
    }
}

/** Switch row. Pass a [shape] to draw the segmented surface; leave it null inside a card. */
@Composable
fun AfkSwitchRow(
    title: String,
    supporting: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape? = null,
    value: String? = null,
    enabled: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth()
            .segmentSurface(shape, scheme.surfaceContainer)
            .defaultMinSize(minHeight = AfkSizes.listRowMinHeight)
            .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = AfkSpacing.rowHorizontal, vertical = AfkSpacing.x1),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AfkSpacing.x3),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (supporting != null) {
                Text(
                    supporting,
                    color = scheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        if (value != null) {
            Text(value, color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = scheme.onPrimary,
                checkedTrackColor = scheme.primary,
                uncheckedThumbColor = scheme.onSurfaceVariant,
                uncheckedTrackColor = AppColors.offTrack,
                uncheckedBorderColor = Color.Transparent,
                disabledCheckedThumbColor = scheme.onPrimary,
                disabledCheckedTrackColor = scheme.primary.copy(alpha = 0.38f),
                disabledUncheckedThumbColor = scheme.onSurfaceVariant,
                disabledUncheckedTrackColor = AppColors.offTrack,
                disabledUncheckedBorderColor = Color.Transparent,
            ),
        )
    }
}

/** Title on the left, current value on the right. Opens a picker through [onClick]. */
@Composable
fun AfkValueRow(
    title: String,
    value: String,
    modifier: Modifier = Modifier,
    shape: Shape? = null,
    supporting: String? = null,
    showChevron: Boolean = true,
    onClick: () -> Unit,
    trailing: @Composable (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth()
            .segmentSurface(shape, scheme.surfaceContainer)
            .defaultMinSize(minHeight = AfkSizes.listRowMinHeight)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = AfkSpacing.rowHorizontal, vertical = AfkSpacing.rowVertical),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AfkSpacing.x3),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (supporting != null) {
                Text(
                    supporting,
                    color = scheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        Text(
            value,
            color = scheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 160.dp),
        )
        if (showChevron) {
            AfkIcon(
                R.drawable.ic_chevron_down,
                null,
                Modifier.rotate(-90f),
                tint = scheme.onSurfaceVariant,
                size = AfkSizes.chevron,
            )
        }
        trailing?.invoke()
    }
}

@Composable
fun AfkListRow(
    title: String,
    supporting: String? = null,
    leading: @Composable (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = {},
    modifier: Modifier = Modifier,
    shape: Shape? = null,
) {
    val rowModifier = if (onClick != null) {
        modifier.clickable(role = Role.Button, onClick = onClick)
    } else {
        modifier
    }
    Row(
        rowModifier.fillMaxWidth()
            .segmentSurface(shape, MaterialTheme.colorScheme.surfaceContainer)
            .defaultMinSize(minHeight = AfkSizes.listRowMinHeight)
            .padding(horizontal = AfkSpacing.rowHorizontal, vertical = AfkSpacing.rowVertical),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AfkSpacing.x3),
    ) {
        leading?.invoke()
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (supporting != null) {
                Text(
                    supporting,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        trailing()
    }
}

/**
 * Inline control for three options or fewer: one rounded container, the selected
 * segment raised and drawn in the accent text colour. No check mark, labels never truncate.
 */
@Composable
fun AfkSegmentedControl(
    options: List<String>,
    selected: String,
    onSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth()
            .clip(RoundedCornerShape(AfkRadii.small))
            .background(scheme.surfaceContainerHigh)
            .padding(AfkSpacing.segmentGap),
        horizontalArrangement = Arrangement.spacedBy(AfkSpacing.segmentGap),
    ) {
        options.forEach { option ->
            val isSelected = option == selected
            Box(
                Modifier.weight(1f)
                    .defaultMinSize(minHeight = AfkSizes.buttonHeight)
                    .clip(RoundedCornerShape(AfkRadii.segmentedInner))
                    .background(if (isSelected) scheme.surfaceContainer else Color.Transparent)
                    .selectable(selected = isSelected, role = Role.RadioButton, onClick = { onSelected(option) })
                    .padding(horizontal = AfkSpacing.x2, vertical = AfkSpacing.x2),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    option,
                    color = if (isSelected) scheme.accentText else scheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                    maxLines = 2,
                )
            }
        }
    }
}

/** Underlined text tabs: selected is accent text with a 2 dp underline, others are secondary. */
@Composable
fun AfkTabs(
    options: List<String>,
    selected: String,
    onSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = AfkSpacing.x4),
            horizontalArrangement = Arrangement.spacedBy(AfkSpacing.tabGap),
        ) {
            options.forEach { option ->
                val isSelected = option == selected
                Column(
                    Modifier.width(IntrinsicSize.Max)
                        .selectable(selected = isSelected, role = Role.Tab, onClick = { onSelected(option) }),
                ) {
                    Text(
                        option,
                        modifier = Modifier.padding(vertical = AfkSpacing.x2),
                        color = if (isSelected) scheme.accentText else scheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                        maxLines = 1,
                    )
                    Box(
                        Modifier.fillMaxWidth().height(2.dp)
                            .background(if (isSelected) scheme.primary else Color.Transparent),
                    )
                }
            }
        }
        HorizontalDivider(
            thickness = AfkBorders.hairlineWidth,
            color = scheme.onSurface.copy(alpha = AfkBorders.hairlineAlpha),
        )
    }
}

@Composable
fun AfkEmptyState(
    title: String,
    message: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = AfkSpacing.x4, vertical = AfkSpacing.x4),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(AfkSpacing.x2),
    ) {
        Text(title, style = androidx.compose.material3.MaterialTheme.typography.titleLarge)
        Text(message, color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant)
        if (actionLabel != null && onAction != null) {
            AfkButton(onClick = onAction, variant = AfkButtonVariant.SOLID) {
                Text(actionLabel)
            }
        }
    }
}

@Composable
fun AfkLoadingRow(modifier: Modifier = Modifier) {
    val placeholder = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerHigh
    Row(
        modifier.fillMaxWidth().defaultMinSize(minHeight = AfkSizes.listRowMinHeight).padding(horizontal = AfkSpacing.x3),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(AfkSpacing.x3),
    ) {
        Spacer(
            Modifier.size(AfkSizes.appIcon)
                .background(placeholder, RoundedCornerShape(AfkRadii.small)),
        )
        Column(
            Modifier.weight(1f),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(AfkSpacing.x1),
        ) {
            Spacer(
                Modifier.fillMaxWidth(0.64f).height(AfkSizes.loadingLineHeight)
                    .background(placeholder, RoundedCornerShape(AfkRadii.small)),
            )
            Spacer(
                Modifier.fillMaxWidth(0.42f).height(AfkSizes.loadingLineHeight)
                    .background(placeholder, RoundedCornerShape(AfkRadii.small)),
            )
        }

        @Composable
        fun AfkPlaceholderRow(modifier: Modifier = Modifier) = AfkLoadingRow(modifier)
    }
}

@Composable
fun AfkMenuBox(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    anchor: @Composable () -> Unit,
    menuContent: @Composable ColumnScope.() -> Unit,
) {
    Box(modifier) {
        anchor()
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = onDismissRequest,
            content = menuContent,
        )
    }
}

@Composable
fun AfkAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: @Composable (() -> Unit)? = null,
    title: @Composable (() -> Unit)? = null,
    text: @Composable (() -> Unit)? = null,
    properties: DialogProperties = DialogProperties(),
) {
    val scheme = androidx.compose.material3.MaterialTheme.colorScheme
    MaterialAlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = confirmButton,
        modifier = modifier,
        dismissButton = dismissButton,
        title = title,
        text = text,
        shape = RoundedCornerShape(AfkRadii.large),
        containerColor = scheme.surfaceContainerHigh,
        titleContentColor = scheme.onSurface,
        textContentColor = scheme.onSurfaceVariant,
        tonalElevation = AfkElevation.flat,
        properties = properties,
    )
}
