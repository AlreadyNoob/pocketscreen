package dev.afkscreen

import android.content.Context
import java.io.File
import java.io.IOException

object SnapshotStore {
    private const val DEFAULT_MAX_COUNT = 48
    private const val DEFAULT_MAX_BYTES = 50L * 1024L * 1024L

    fun save(
        context: Context,
        displayId: Int,
        jpeg: ByteArray,
        capturedAtMs: Long = System.currentTimeMillis(),
        maxCount: Int = DEFAULT_MAX_COUNT,
        maxBytes: Long = DEFAULT_MAX_BYTES,
    ): Result<File> = runCatching {
        require(displayId >= 0)
        require(jpeg.isNotEmpty()) { "Cached frame sample is empty." }
        val directory = File(context.filesDir, "afk-snapshots/$displayId")
        if (!directory.exists() && !directory.mkdirs()) {
            throw IOException("Could not create the private snapshot directory.")
        }
        val target = File(directory, "snapshot-$capturedAtMs.jpg")
        target.writeBytes(jpeg)
        val records = directory.listFiles()
            .orEmpty()
            .filter { it.isFile && it.extension.equals("jpg", ignoreCase = true) }
            .map { file ->
                SnapshotRecord(
                    fileName = file.name,
                    capturedAtMs = file.name.removePrefix("snapshot-").removeSuffix(".jpg").toLongOrNull() ?: file.lastModified(),
                    byteCount = file.length(),
                )
            }
        val plan = SnapshotRetentionDomain.plan(records, maxCount, maxBytes)
        plan.delete.forEach { record ->
            val file = File(directory, record.fileName)
            if (file.exists() && !file.delete()) throw IOException("Could not rotate old snapshot ${file.name}.")
        }
        target
    }

    fun list(context: Context, displayId: Int): List<File> =
        File(context.filesDir, "afk-snapshots/$displayId")
            .listFiles()
            .orEmpty()
            .filter { it.isFile && it.extension.equals("jpg", ignoreCase = true) }
            .sortedByDescending { it.lastModified() }

    fun deleteAll(context: Context, displayId: Int): Result<Unit> = runCatching {
        val directory = File(context.filesDir, "afk-snapshots/$displayId")
        directory.listFiles().orEmpty().forEach { file ->
            if (file.isFile && !file.delete()) throw IOException("Could not delete snapshot ${file.name}.")
        }
    }
}
