package dev.afkscreen

data class FrameFingerprint(val luminance: List<Int>) {
    init {
        require(luminance.size == PIXELS_PER_FINGERPRINT) {
            "A frame fingerprint must contain $PIXELS_PER_FINGERPRINT samples."
        }
        require(luminance.all { it in 0..255 }) {
            "Frame fingerprint samples must be 8-bit luminance values."
        }
    }

    companion object {
        const val SIDE = 32
        const val PIXELS_PER_FINGERPRINT = SIDE * SIDE
    }
}

object FrozenFrameDomain {
    fun hasMeaningfulChange(
        previous: FrameFingerprint,
        current: FrameFingerprint,
        luminanceTolerance: Int = 12,
        changedPixelThreshold: Int = 8,
    ): Boolean {
        require(luminanceTolerance >= 0)
        require(changedPixelThreshold in 1..FrameFingerprint.PIXELS_PER_FINGERPRINT)
        var changedPixels = 0
        for (index in previous.luminance.indices) {
            if (kotlin.math.abs(previous.luminance[index] - current.luminance[index]) > luminanceTolerance) {
                changedPixels++
                if (changedPixels >= changedPixelThreshold) return true
            }
        }
        return false
    }

    fun shouldAlertFrozen(
        enabled: Boolean,
        lastChangedAtMs: Long?,
        nowMs: Long,
        frozenForMs: Long,
        lastAlertAtMs: Long?,
        cooldownMs: Long,
    ): Boolean {
        if (!enabled || frozenForMs <= 0 || cooldownMs < 0) return false
        val changedAt = lastChangedAtMs ?: return false
        if (nowMs < changedAt || nowMs - changedAt < frozenForMs) return false
        val alertedAt = lastAlertAtMs ?: return true
        return nowMs >= alertedAt && nowMs - alertedAt >= cooldownMs
    }
}
