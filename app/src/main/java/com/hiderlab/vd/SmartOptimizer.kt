package com.hiderlab.vd

import android.os.Handler
import android.os.Looper

enum class DisplayPowerState {
    ACTIVE,
    IDLE_DIM,
    OPTIMIZED,
    RECORDING_LOCKED
}

class SmartOptimizer(
    private val gracePeriodMs: Long = 8_000L,
    private val onStateChanged: (displayId: Int, newState: DisplayPowerState) -> Unit
) {
    private val handler = Handler(Looper.getMainLooper())
    private val pendingDowngrades = mutableMapOf<Int, Runnable>()

    private val viewerAttached = mutableSetOf<Int>()
    private val recordingDisplays = mutableSetOf<Int>()
    private val macroActiveDisplays = mutableSetOf<Int>()
    private val currentStates = mutableMapOf<Int, DisplayPowerState>()

    fun setViewerVisible(displayId: Int, visible: Boolean) {
        if (visible) {
            viewerAttached.add(displayId)
            cancelPendingDowngrade(displayId)
            updateState(displayId, DisplayPowerState.ACTIVE)
        } else {
            viewerAttached.remove(displayId)
            evaluateHiddenState(displayId)
        }
    }

    fun setRecordingActive(displayId: Int, active: Boolean) {
        if (active) recordingDisplays.add(displayId) else recordingDisplays.remove(displayId)
        evaluateHiddenState(displayId)
    }

    fun setMacroActive(displayId: Int, active: Boolean) {
        if (active) macroActiveDisplays.add(displayId) else macroActiveDisplays.remove(displayId)
        evaluateHiddenState(displayId)
    }

    private fun evaluateHiddenState(displayId: Int) {
        if (displayId in viewerAttached) {
            updateState(displayId, DisplayPowerState.ACTIVE)
            return
        }
        if (displayId in recordingDisplays) {
            cancelPendingDowngrade(displayId)
            updateState(displayId, DisplayPowerState.RECORDING_LOCKED)
            return
        }
        if (displayId in macroActiveDisplays) {
            cancelPendingDowngrade(displayId)
            updateState(displayId, DisplayPowerState.IDLE_DIM)
            return
        }
        if (currentStates[displayId] != DisplayPowerState.OPTIMIZED) {
            updateState(displayId, DisplayPowerState.IDLE_DIM)
            cancelPendingDowngrade(displayId)
            val task = Runnable {
                if (displayId !in viewerAttached &&
                    displayId !in recordingDisplays &&
                    displayId !in macroActiveDisplays
                ) {
                    updateState(displayId, DisplayPowerState.OPTIMIZED)
                }
            }
            pendingDowngrades[displayId] = task
            handler.postDelayed(task, gracePeriodMs)
        }
    }

    private fun cancelPendingDowngrade(displayId: Int) {
        pendingDowngrades.remove(displayId)?.let { handler.removeCallbacks(it) }
    }

    private fun updateState(displayId: Int, newState: DisplayPowerState) {
        if (currentStates[displayId] == newState) return
        currentStates[displayId] = newState
        onStateChanged(displayId, newState)
    }

    fun release(displayId: Int) {
        cancelPendingDowngrade(displayId)
        viewerAttached.remove(displayId)
        recordingDisplays.remove(displayId)
        macroActiveDisplays.remove(displayId)
        currentStates.remove(displayId)
    }
}
