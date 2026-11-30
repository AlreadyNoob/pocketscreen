package dev.afkscreen

import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.util.lerp
import kotlin.math.roundToInt

@Composable
internal fun SessionSummary(
    session: ActiveDisplay,
    uptimeMinutes: Long,
    catalog: AppCatalogViewModel,
    modifier: Modifier = Modifier,
    actions: @Composable () -> Unit = {},
) {
    val status = sessionDisplayStatus(session.displayAlive, session.hostedApps.map { it.state })
    val statusColor = when (status) {
        SessionDisplayStatus.RUNNING -> semanticStatusColor(AppColors.success, AppColors.successLight)
        SessionDisplayStatus.APP_CLOSED -> MaterialTheme.colorScheme.onSurfaceVariant
        SessionDisplayStatus.DISPLAY_LOST -> MaterialTheme.colorScheme.error
    }
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            Modifier.padding(bottom = AfkSpacing.x2),
            verticalArrangement = Arrangement.spacedBy(AfkSpacing.x2),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AfkSpacing.x2),
            ) {
                AppIcon(session.app.packageName, catalog, size = AfkSizes.sessionAppIcon)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(AfkSpacing.x1)) {
                    Text(
                        session.app.label,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AfkSpacing.x1),
                    ) {
                        AfkStatusDot(statusColor)
                        Text(
                            if (status == SessionDisplayStatus.RUNNING) {
                                "${status.label()} · ${formatSessionUptime(uptimeMinutes)}"
                            } else {
                                status.label()
                            },
                            style = AfkType.secondary,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Text(
                "Display ${session.displayId}\n${session.width}×${session.height} · ${session.density} dpi",
                style = AfkType.mono,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        actions()
    }
}

internal const val PREVIEW_MORPH_STIFFNESS = 260f

private enum class PreviewMorphSlot { Preview, Summary }

private fun smoothStep(x: Float): Float {
    val t = x.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

@Composable
internal fun PreviewMorphLayout(
    progress: () -> Float,
    aspectRatio: Float,
    modifier: Modifier = Modifier,
    preview: @Composable () -> Unit,
    summary: @Composable () -> Unit,
) {
    Layout(
        content = {
            Box(Modifier.layoutId(PreviewMorphSlot.Preview), propagateMinConstraints = true) { preview() }
            Box(Modifier.layoutId(PreviewMorphSlot.Summary), propagateMinConstraints = true) { summary() }
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val p = progress().coerceIn(0f, 1f)
        val previewMeasurable = measurables.first { it.layoutId == PreviewMorphSlot.Preview }
        val summaryMeasurable = measurables.first { it.layoutId == PreviewMorphSlot.Summary }

        val width = constraints.maxWidth
        val sideGap = AfkSpacing.x3.roundToPx()
        val stackGap = AfkSpacing.x3.roundToPx()
        val thumbWidth = minOf(
            AfkSizes.previewThumbWidth.roundToPx(),
            (AfkSizes.previewThumbMaxHeight.roundToPx() * aspectRatio).roundToInt(),
            width,
        )
        val expandedAreaHeight = AfkSizes.previewExpandedHeight.roundToPx().toFloat()
        val maxFrameHeight = AfkSizes.previewMaxHeight.roundToPx().toFloat()

        val thumbHeight = minOf(
            AfkSizes.previewThumbMaxHeight.roundToPx().toFloat(),
            thumbWidth / aspectRatio,
        )
        val bigHeight = minOf(maxFrameHeight, width / aspectRatio)
        val bigWidth = bigHeight * aspectRatio

        val previewWidth = lerp(thumbWidth.toFloat(), bigWidth, p).roundToInt().coerceAtLeast(1)
        val previewHeight = lerp(thumbHeight, bigHeight, p).roundToInt().coerceAtLeast(1)
        val previewX = lerp(0f, (width - bigWidth) / 2f, p)
        val previewY = lerp(0f, (expandedAreaHeight - bigHeight) / 2f, p)
        val previewAreaHeight = lerp(thumbHeight, expandedAreaHeight, p)

        val sideWidth = (width - thumbWidth - sideGap).coerceAtLeast(0)
        val sideSummaryHeight = summaryMeasurable.maxIntrinsicHeight(sideWidth)
        val belowSummaryHeight = summaryMeasurable.maxIntrinsicHeight(width)

        val reserve = smoothStep(p / 0.75f)
        val totalHeight = (
            maxOf(previewAreaHeight, sideSummaryHeight * (1f - reserve)) +
                reserve * (stackGap + belowSummaryHeight)
            ).roundToInt()

        val detailsBesidePreview = p < 0.5f
        val summaryPlaceable = summaryMeasurable.measure(
            if (detailsBesidePreview) {
                Constraints(minWidth = sideWidth, maxWidth = sideWidth, minHeight = thumbHeight.roundToInt())
            } else {
                Constraints.fixedWidth(width)
            },
        )
        val previewPlaceable = previewMeasurable.measure(Constraints.fixed(previewWidth, previewHeight))

        layout(width, totalHeight) {
            previewPlaceable.place(previewX.roundToInt(), previewY.roundToInt())
            if (detailsBesidePreview) {
                val summaryAlpha = 1f - smoothStep(p / 0.35f)
                summaryPlaceable.placeWithLayer(previewWidth + previewX.roundToInt() + sideGap, 0) {
                    alpha = summaryAlpha
                }
            } else {
                val summaryAlpha = smoothStep((p - 0.75f) / 0.25f)
                summaryPlaceable.placeWithLayer(0, totalHeight - summaryPlaceable.height) {
                    alpha = summaryAlpha
                }
            }
        }
    }
}

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
internal fun LiveDisplayPreview(
    displayId: Int,
    enabled: Boolean,
    saverEnabled: Boolean,
    expanded: Boolean,
    image: ImageBitmap?,
    previewMessage: String,
    onClick: () -> Unit,
    onExpandChange: (Boolean) -> Unit,
) {
    val hasFrame = image != null
    val badge = when {
        saverEnabled -> "Saver"
        !enabled -> "Paused"
        previewMessage == "Preview unavailable" -> "Reconnecting"
        previewMessage.isNotEmpty() && hasFrame -> "Connecting"
        hasFrame -> "Live"
        else -> "Connecting"
    }
    Box(
        Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(AfkRadii.small))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .border(
                BorderStroke(
                    AfkBorders.hairlineWidth,
                    MaterialTheme.colorScheme.onSurface.copy(alpha = AfkBorders.previewAlpha),
                ),
                RoundedCornerShape(AfkRadii.small),
            )
            .combinedClickable(
                onClick = { onExpandChange(!expanded) },
                onDoubleClick = {
                    onExpandChange(false)
                    onClick()
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        image?.let { frame ->
            Image(
                bitmap = frame,
                contentDescription = "Live preview of virtual display $displayId. Tap to enlarge; double-tap to open viewer.",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
            )
        }
        if (!hasFrame) {
            Text(
                previewMessage,
                Modifier.padding(horizontal = AfkSpacing.x2),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Row(
            Modifier.align(Alignment.BottomStart)
                .padding(AfkSpacing.x2)
                .background(
                    androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.55f),
                    RoundedCornerShape(AfkRadii.small),
                )
                .padding(horizontal = AfkSpacing.x2, vertical = AfkSpacing.x1),
            horizontalArrangement = Arrangement.spacedBy(AfkSpacing.x1),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(AfkSizes.previewLiveDot)
                    .background(
                        if (hasFrame) semanticStatusColor(AppColors.success, AppColors.successLight)
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        androidx.compose.foundation.shape.CircleShape,
                    ),
            )
            Text(
                badge,
                style = MaterialTheme.typography.labelSmall,
                color = androidx.compose.ui.graphics.Color.White,
            )
        }
    }
}
