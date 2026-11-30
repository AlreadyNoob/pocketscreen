package dev.afkscreen

import android.graphics.BitmapFactory
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale

class AfkHistoryActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val displayId = intent.getIntExtra(EXTRA_DISPLAY_ID, -1)
        val appearance = readAppearanceSettings()
        enableAfkEdgeToEdge(appearance)
        setContent {
            AFKScreenTheme(appearance) {
                var snapshots by remember(displayId) {
                    mutableStateOf(SnapshotStore.list(this, displayId))
                }
                var selectedSnapshot by remember { mutableStateOf<java.io.File?>(null) }
                var snapshotMessage by remember { mutableStateOf<String?>(null) }
                val report = remember(displayId) { AfkReportStore.read(this, displayId) }
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(AfkSpacing.x4),
                    verticalArrangement = Arrangement.spacedBy(AfkSpacing.x3),
                ) {
                    Text("AFK history", style = MaterialTheme.typography.headlineSmall)
                    Text("Display $displayId", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    AfkSectionHeader("Session report")
                    if (report == null) {
                        Text(
                            "No report has been recorded for this display yet.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        val reportRows = listOf(
                            "Uptime" to formatSessionUptime(report.uptimeMs / 60_000),
                            "Restarts · crashes" to "${report.restarts} · ${report.crashes}",
                            "Longest stable" to formatSessionUptime(report.longestStableMs / 60_000),
                            "Guard events · network outages" to "${report.guardEvents} · ${report.networkOutages}",
                            "Battery" to "${report.batteryStart?.let { "$it%" } ?: "—"} → " +
                                (report.batteryEnd?.let { "$it%" } ?: "—"),
                            "Maximum battery temperature" to
                                (report.maxTemperatureC?.let { "%.1f °C".format(it) } ?: "—"),
                        )
                        AfkSegmentedGroup {
                            reportRows.forEachIndexed { index, (title, value) ->
                                AfkSegmentedRow(
                                    title = title,
                                    supporting = value,
                                    shape = segmentShape(index, reportRows.size),
                                )
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AfkSpacing.x2)) {
                        AfkButton(
                            enabled = snapshots.isNotEmpty(),
                            onClick = {
                                SnapshotStore.deleteAll(this@AfkHistoryActivity, displayId)
                                    .onSuccess {
                                        snapshots = emptyList()
                                        snapshotMessage = null
                                    }
                                    .onFailure {
                                        ServiceEventLog.append(
                                            this@AfkHistoryActivity,
                                            "Could not delete snapshots for display $displayId: ${it.message}",
                                        )
                                        snapshotMessage = "Snapshots could not be deleted."
                                    }
                            },
                            variant = AfkButtonVariant.DESTRUCTIVE,
                        ) { Text("Delete all snapshots") }
                        AfkButton(onClick = { finish() }, variant = AfkButtonVariant.TONAL) { Text("Close") }
                    }
                    snapshotMessage?.let {
                        AfkBanner(it, severity = AfkBannerSeverity.ERROR)
                    }
                    AfkSectionHeader("Snapshots")
                    if (snapshots.isEmpty()) {
                        AfkEmptyState(
                            title = "No snapshots yet",
                            message = "Snapshots saved during a session will appear here.",
                        )
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(AfkSizes.historyGridCellWidth),
                            modifier = Modifier.fillMaxWidth().heightIn(max = AfkSizes.historyGridMaxHeight),
                            horizontalArrangement = Arrangement.spacedBy(AfkSpacing.x2),
                            verticalArrangement = Arrangement.spacedBy(AfkSpacing.x2),
                        ) {
                            items(snapshots, key = { it.name }) { file ->
                                val image = remember(file.path, file.lastModified()) {
                                    BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap()
                                }
                                if (image != null) {
                                    Column(
                                        Modifier.fillMaxWidth().clickable { selectedSnapshot = file },
                                        verticalArrangement = Arrangement.spacedBy(AfkSpacing.x1),
                                    ) {
                                        Image(
                                            bitmap = image,
                                            contentDescription = "Open saved snapshot",
                                            modifier = Modifier.fillMaxWidth()
                                                .height(AfkSizes.historyThumbnailHeight)
                                                .clip(RoundedCornerShape(AfkRadii.small))
                                                .background(MaterialTheme.colorScheme.surfaceContainer),
                                            contentScale = ContentScale.Crop,
                                        )
                                        Text(
                                            file.name.removePrefix("snapshot-").removeSuffix(".jpg"),
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    selectedSnapshot?.let { file ->
                        val image = remember(file.path, file.lastModified()) {
                            BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap()
                        }
                        AfkAlertDialog(
                            onDismissRequest = { selectedSnapshot = null },
                            title = { Text("Snapshot") },
                            text = {
                                if (image != null) {
                                    Image(
                                        bitmap = image,
                                        contentDescription = "Saved AFK snapshot",
                                        modifier = Modifier.fillMaxWidth()
                                            .heightIn(max = AfkSizes.historyPreviewMaxHeight),
                                        contentScale = ContentScale.Fit,
                                    )
                                } else {
                                    Text("This snapshot is unavailable.")
                                }
                            },
                            confirmButton = {
                                AfkButton(
                                    onClick = { selectedSnapshot = null },
                                    variant = AfkButtonVariant.TONAL,
                                ) { Text("Close preview") }
                            },
                        )
                    }
                }
            }
        }
    }

    companion object {
        const val EXTRA_DISPLAY_ID = "display_id"
    }
}
