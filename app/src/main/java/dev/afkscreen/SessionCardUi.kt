package dev.afkscreen

import android.graphics.BitmapFactory
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import dev.afkscreen.AfkButton as Button
import dev.afkscreen.AfkButtonVariant
import dev.afkscreen.AfkCard
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

// A canceled effect must finish disabling its stream before a replacement effect enables it.
private val previewStreamLocks = ConcurrentHashMap<Int, Mutex>()

@Composable
internal fun SessionPanel(
    session: ActiveDisplay,
    previewExpanded: Boolean,
    onPreviewExpandedChange: (Boolean) -> Unit,
    previewActive: Boolean,
    uptimeMinutes: Long,
    catalog: AppCatalogViewModel,
    onOpen: () -> Unit,
    onRestart: () -> Unit,
    onScreenshot: () -> Unit,
    onStop: () -> Unit,
    onResize: () -> Unit,
    onToggleExpand: () -> Unit,
    onAddApp: () -> Unit,
    onToggleSaver: (Boolean) -> Unit,
    onCloseApp: (HostedApp) -> Unit,
    onForceStopApp: (HostedApp) -> Unit,
    onBringToFront: (HostedApp) -> Unit,
    onRestartApp: (HostedApp) -> Unit,
    onToggleMute: (HostedApp) -> Unit,
    onOpenHistory: () -> Unit,
    onShowResources: () -> Unit,
    onDimScreen: () -> Unit,
) {
    var sessionActionsExpanded by remember(session.displayId) { mutableStateOf(false) }
    var appActionsPackage by remember(session.displayId) { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    var previewImage by remember(session.displayId) { mutableStateOf<ImageBitmap?>(null) }
    var previewMessage by remember(session.displayId) { mutableStateOf("Waiting for display…") }
    var lastLoggedPreviewFailure by remember(session.displayId) { mutableStateOf<String?>(null) }
    val backendState by ShizukuBridge.state.collectAsState()
    val previewStreamLock = remember(session.displayId) {
        previewStreamLocks.computeIfAbsent(session.displayId) { Mutex() }
    }

    LaunchedEffect(
        session.displayId,
        previewActive,
        session.displayAlive,
        session.width,
        session.height,
        backendState,
        session.saverEnabled,
        session.guardSaverEnabled,
    ) {
        previewStreamLock.withLock {
            val saverActive = session.saverEnabled || session.guardSaverEnabled
            if (saverActive && session.displayAlive) {
                previewMessage = if (session.guardSaverEnabled && !session.saverEnabled) {
                    "AFK guard Saver · preview paused"
                } else {
                    "Saver on · preview paused"
                }
                ShizukuBridge.getDisplayPreviewFrame(session.displayId).getOrNull()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { bytes ->
                        val decoded = withContext(Dispatchers.Default) {
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        }
                        if (decoded != null) previewImage = decoded.asImageBitmap()
                    }
                return@LaunchedEffect
            }
            if (!previewActive || !session.displayAlive) {
                previewMessage = "Preview paused"
                return@LaunchedEffect
            }
            if (backendState != ShizukuBridge.State.Ready) {
                previewMessage = "Waiting for ${ShizukuBridge.backendLabel}…"
                return@LaunchedEffect
            }
            while (isActive) {
                var previewEnableAttempted = false
                try {
                    previewEnableAttempted = true
                    ShizukuBridge.setDisplayPreviewEnabled(session.displayId, true).getOrThrow()
                    previewMessage = "Waiting for display…"
                    while (isActive) {
                        val bytes = ShizukuBridge.getDisplayPreviewFrame(session.displayId).getOrThrow()
                        if (bytes.isNotEmpty()) {
                            val decoded = withContext(Dispatchers.Default) {
                                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            } ?: throw IllegalStateException("The live preview frame could not be decoded.")
                            previewImage = decoded.asImageBitmap()
                            previewMessage = ""
                            lastLoggedPreviewFailure = null
                        }
                        delay(1_000)
                    }
                } catch (cancellation: kotlinx.coroutines.CancellationException) {
                    throw cancellation
                } catch (error: Exception) {
                    previewMessage = "Preview unavailable"
                    val detail = error.message ?: error::class.simpleName ?: "Unknown error"
                    if (detail != lastLoggedPreviewFailure) {
                        ServiceEventLog.append(
                            context,
                            "Preview failed for display ${session.displayId}: $detail",
                        )
                        lastLoggedPreviewFailure = detail
                    }
                } finally {
                    if (previewEnableAttempted) {
                        withContext(NonCancellable) {
                            val result = ShizukuBridge.setDisplayPreviewEnabled(session.displayId, false)
                            result.exceptionOrNull()?.let { error ->
                                ServiceEventLog.append(
                                    context,
                                    "Preview cleanup failed for display ${session.displayId}: " +
                                        (error.message ?: error::class.simpleName ?: "Unknown error"),
                                )
                            }
                        }
                    }
                }
                delay(1_000)
            }
        }
    }

    val previewAspectRatio =
        (session.width.toFloat() / session.height.coerceAtLeast(1)).coerceAtLeast(0.05f)
    val animationsEnabled = !LocalView.current.isInEditMode &&
        android.provider.Settings.Global.getFloat(
            LocalContext.current.contentResolver,
            android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        ) != 0f
    val morph = remember(session.displayId) { Animatable(if (previewExpanded) 1f else 0f) }
    LaunchedEffect(previewExpanded) {
        if (animationsEnabled) {
            morph.animateTo(
                targetValue = if (previewExpanded) 1f else 0f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = PREVIEW_MORPH_STIFFNESS,
                    visibilityThreshold = 0.0005f,
                ),
            )
        } else {
            morph.snapTo(if (previewExpanded) 1f else 0f)
        }
    }
    val dividerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = AfkBorders.innerDividerAlpha)
    AfkCard(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(AfkRadii.card))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(bounded = true, radius = 1_000.dp),
                onClick = { onPreviewExpandedChange(!previewExpanded) },
            ),
        contentPadding = PaddingValues(0.dp),
    ) {
        Column(Modifier.fillMaxWidth()) {
            PreviewMorphLayout(
                progress = { morph.value },
                aspectRatio = previewAspectRatio,
                modifier = Modifier.fillMaxWidth().padding(AfkSpacing.cardPadding),
                preview = {
                    LiveDisplayPreview(
                        displayId = session.displayId,
                        enabled = previewActive && session.displayAlive,
                        saverEnabled = session.saverEnabled || session.guardSaverEnabled,
                        expanded = previewExpanded,
                        image = previewImage,
                        previewMessage = previewMessage,
                        onClick = onOpen,
                        onExpandChange = onPreviewExpandedChange,
                    )
                },
                summary = {
                    SessionSummary(
                        session = session,
                        uptimeMinutes = uptimeMinutes,
                        catalog = catalog,
                        actions = {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(AfkSpacing.x1),
                            ) {
                                Button(
                                    onClick = onOpen,
                                    modifier = Modifier.weight(1f),
                                    variant = AfkButtonVariant.TONAL,
                                    contentPadding = PaddingValues(horizontal = AfkSpacing.x3),
                                ) {
                                    Text("Open viewer", maxLines = 1)
                                }
                                AfkIconButton(
                                    icon = R.drawable.ic_screenshot,
                                    contentDescription = "Take screenshot",
                                    onClick = onScreenshot,
                                )
                                AfkMenuBox(
                                    expanded = sessionActionsExpanded,
                                    onDismissRequest = { sessionActionsExpanded = false },
                                    anchor = {
                                        AfkIconButton(
                                            icon = R.drawable.ic_more_vertical,
                                            contentDescription = "Session actions",
                                            onClick = { sessionActionsExpanded = true },
                                        )
                                    },
                                    menuContent = {
                                        DropdownMenuItem(
                                            text = { Text("Resize") },
                                            onClick = {
                                                sessionActionsExpanded = false
                                                onResize()
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Restart app") },
                                            onClick = {
                                                sessionActionsExpanded = false
                                                onRestart()
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Add app") },
                                            onClick = {
                                                sessionActionsExpanded = false
                                                onAddApp()
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("AFK history") },
                                            onClick = {
                                                sessionActionsExpanded = false
                                                onOpenHistory()
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Resource usage") },
                                            onClick = {
                                                sessionActionsExpanded = false
                                                onShowResources()
                                            },
                                        )
                                        HorizontalDivider()
                                        DropdownMenuItem(
                                            text = { Text("Stop session", color = MaterialTheme.colorScheme.error) },
                                            onClick = {
                                                sessionActionsExpanded = false
                                                onStop()
                                            },
                                        )
                                    },
                                )
                            }
                        },
                    )
                },
            )
            HorizontalDivider(color = dividerColor)
            AfkSwitchRow(
                title = "Saver",
                checked = session.saverEnabled || session.guardSaverEnabled,
                onCheckedChange = onToggleSaver,
                value = when {
                    session.saverEnabled -> "On · ${formatSaverInterval(session.outputIntervalMs)}"
                    session.guardSaverEnabled -> "On · AFK guard"
                    else -> "Off"
                },
            )
            HorizontalDivider(color = dividerColor)
            val chevronRotation by animateFloatAsState(
                targetValue = if (session.expanded) 180f else 0f,
                animationSpec = if (animationsEnabled) tween(AfkMotion.layoutMillis) else tween(0),
                label = "hosted-apps-chevron",
            )
            Row(
                Modifier.fillMaxWidth()
                    .clickable(role = Role.Button, onClick = onToggleExpand)
                    .defaultMinSize(minHeight = AfkSizes.listRowMinHeight)
                    .padding(horizontal = AfkSpacing.x4, vertical = AfkSpacing.x2),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AfkSpacing.x2),
            ) {
                Text("Apps", style = MaterialTheme.typography.titleSmall)
                Text(
                    "${session.hostedApps.size}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                AfkIcon(
                    R.drawable.ic_chevron_down,
                    contentDescription = if (session.expanded) "Hide apps" else "Show apps",
                    modifier = Modifier.graphicsLayer { rotationZ = chevronRotation },
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    size = AfkSizes.chevron,
                )
            }
            if (session.expanded) {
                HorizontalDivider(color = dividerColor)
                if (session.hostedApps.isEmpty()) {
                    Text(
                        "No apps on this display.",
                        Modifier.padding(horizontal = AfkSpacing.x4, vertical = AfkSpacing.x3),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                session.hostedApps.forEach { app ->
                    AfkListRow(
                        title = app.label,
                        supporting = hostedAppStateLabel(app.state),
                        leading = { AppIcon(app.packageName, catalog) },
                        trailing = {
                            AfkMenuBox(
                                expanded = appActionsPackage == app.packageName,
                                onDismissRequest = { appActionsPackage = null },
                                anchor = {
                                    AfkIconButton(
                                        icon = R.drawable.ic_more_vertical,
                                        contentDescription = "Actions for ${app.label}",
                                        onClick = { appActionsPackage = app.packageName },
                                    )
                                },
                                menuContent = {
                                    DropdownMenuItem(
                                        text = { Text("Dim screen") },
                                        onClick = {
                                            appActionsPackage = null
                                            onDimScreen()
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Front") },
                                        enabled = app.taskId >= 0,
                                        onClick = {
                                            appActionsPackage = null
                                            onBringToFront(app)
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Close") },
                                        enabled = app.taskId >= 0,
                                        onClick = {
                                            appActionsPackage = null
                                            onCloseApp(app)
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Restart") },
                                        onClick = {
                                            appActionsPackage = null
                                            onRestartApp(app)
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(if (app.muted) "Unmute" else "Mute") },
                                        onClick = {
                                            appActionsPackage = null
                                            onToggleMute(app)
                                        },
                                    )
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = { Text("Force stop", color = MaterialTheme.colorScheme.error) },
                                        onClick = {
                                            appActionsPackage = null
                                            onForceStopApp(app)
                                        },
                                    )
                                },
                            )
                        },
                    )
                }
            }
        }
    }
}
