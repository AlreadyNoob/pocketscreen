package dev.afkscreen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FrozenFrameAndSnapshotTest {
    @Test
    fun fingerprintIgnoresSmallNoiseButDetectsChangesAcrossEnoughPixels() {
        val baseline = FrameFingerprint(List(FrameFingerprint.PIXELS_PER_FINGERPRINT) { 100 })
        val tinyNoise = FrameFingerprint(List(FrameFingerprint.PIXELS_PER_FINGERPRINT) { 108 })
        val changed = FrameFingerprint(List(FrameFingerprint.PIXELS_PER_FINGERPRINT) { index ->
            if (index < 8) 120 else 100
        })

        assertFalse(FrozenFrameDomain.hasMeaningfulChange(baseline, tinyNoise))
        assertTrue(FrozenFrameDomain.hasMeaningfulChange(baseline, changed))
    }

    @Test
    fun frozenAlertRequiresDurationAndHonorsCooldown() {
        assertFalse(FrozenFrameDomain.shouldAlertFrozen(true, 1_000, 10_999, 10_000, null, 60_000))
        assertTrue(FrozenFrameDomain.shouldAlertFrozen(true, 1_000, 11_000, 10_000, null, 60_000))
        assertFalse(FrozenFrameDomain.shouldAlertFrozen(true, 1_000, 20_000, 10_000, 11_000, 60_000))
        assertTrue(FrozenFrameDomain.shouldAlertFrozen(true, 1_000, 71_000, 10_000, 11_000, 60_000))
    }

    @Test
    fun retentionDeletesOldestUntilBothCountAndByteLimitsAreSatisfied() {
        val records = listOf(
            SnapshotRecord("older", 1, 60),
            SnapshotRecord("middle", 2, 60),
            SnapshotRecord("newer", 3, 60),
        )

        val plan = SnapshotRetentionDomain.plan(records, maxCount = 2, maxBytes = 120)

        assertEquals(listOf("older"), plan.delete.map { it.fileName })
        assertEquals(listOf("middle", "newer"), plan.keep.map { it.fileName })
        assertEquals(120, plan.totalBytes)
    }

    @Test
    fun snapshotImageValidationRejectsIncompleteOrNonJpegData() {
        assertTrue(SnapshotImageDomain.isJpeg(byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0x00, 0xff.toByte(), 0xd9.toByte())))
        assertFalse(SnapshotImageDomain.isJpeg(byteArrayOf()))
        assertFalse(SnapshotImageDomain.isJpeg(byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47)))
        assertFalse(SnapshotImageDomain.isJpeg(byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0x00, 0x00)))
    }
}
