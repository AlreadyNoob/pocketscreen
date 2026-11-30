package dev.afkscreen

data class SnapshotRecord(
    val fileName: String,
    val capturedAtMs: Long,
    val byteCount: Long,
)

data class SnapshotRetentionPlan(
    val keep: List<SnapshotRecord>,
    val delete: List<SnapshotRecord>,
    val totalBytes: Long,
)

object SnapshotRetentionDomain {
    fun plan(
        records: List<SnapshotRecord>,
        maxCount: Int = 48,
        maxBytes: Long = 50L * 1024L * 1024L,
    ): SnapshotRetentionPlan {
        require(maxCount >= 0) { "Snapshot count limit cannot be negative." }
        require(maxBytes >= 0L) { "Snapshot storage limit cannot be negative." }
        require(records.all { it.byteCount >= 0L }) { "Snapshot sizes cannot be negative." }

        val ordered = records.sortedWith(compareBy<SnapshotRecord> { it.capturedAtMs }.thenBy { it.fileName })
        val keep = ordered.toMutableList()
        var totalBytes = keep.sumOf(SnapshotRecord::byteCount)
        val delete = mutableListOf<SnapshotRecord>()
        while (keep.size > maxCount || totalBytes > maxBytes) {
            val oldest = keep.removeAt(0)
            delete += oldest
            totalBytes -= oldest.byteCount
        }
        return SnapshotRetentionPlan(keep, delete, totalBytes)
    }
}
