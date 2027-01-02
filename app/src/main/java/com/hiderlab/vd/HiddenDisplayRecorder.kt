package com.hiderlab.vd

import android.content.Context
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.view.Display
import android.view.Surface
import java.io.File

class HiddenDisplayRecorder(
    private val context: Context,
    private val optimizer: SmartOptimizer
) {
    private var recorder: MediaRecorder? = null
    private var recordingDisplayId: Int? = null
    private var mirrorDisplay: VirtualDisplay? = null

    fun startRecordingHiddenDisplay(
        targetDisplayId: Int,
        width: Int,
        height: Int,
        fps: Int = 30,
        outputFile: File,
        onAttachSurface: (displayId: Int, surface: Surface) -> Unit
    ): Result<Unit> {
        if (targetDisplayId == Display.DEFAULT_DISPLAY || targetDisplayId <= 0) {
            return Result.failure(
                SecurityException("Refused: recorder strictly allows hidden virtual displays only.")
            )
        }

        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val display = dm.getDisplay(targetDisplayId)
            ?: return Result.failure(IllegalArgumentException("Display $targetDisplayId not found."))

        val isPublicPhysical = (display.flags and Display.FLAG_PRIVATE) == 0 &&
            display.name.contains("Built-in", ignoreCase = true)
        if (isPublicPhysical) {
            return Result.failure(
                SecurityException("Refused: target display is a physical built-in screen.")
            )
        }

        stopRecording()

        return runCatching {
            val mediaRecorder = MediaRecorder(context).apply {
                setVideoSource(MediaRecorder.VideoSource.SURFACE)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setVideoEncoder(MediaRecorder.VideoEncoder.H264)
                setVideoSize(width, height)
                setVideoFrameRate(fps)
                setVideoEncodingBitRate(6_000_000)
                setOutputFile(outputFile.absolutePath)
                prepare()
            }

            recordingDisplayId = targetDisplayId
            optimizer.setRecordingActive(targetDisplayId, true)

            onAttachSurface(targetDisplayId, mediaRecorder.surface)
            mediaRecorder.start()
            recorder = mediaRecorder
        }.onFailure {
            stopRecording()
        }
    }

    fun stopRecording() {
        val activeId = recordingDisplayId
        recordingDisplayId = null

        runCatching { recorder?.stop() }
        runCatching { recorder?.release() }
        recorder = null

        mirrorDisplay?.release()
        mirrorDisplay = null

        if (activeId != null) {
            optimizer.setRecordingActive(activeId, false)
        }
    }
}
