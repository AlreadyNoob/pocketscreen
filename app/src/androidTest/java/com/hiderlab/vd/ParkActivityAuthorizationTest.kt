package com.hiderlab.vd

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ParkActivityAuthorizationTest {
    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun launchTokenIsSingleUseAndInvalidAttemptsDoNotConsumeIt() {
        val displayId = 381
        val token = ParkActivity.issueLaunchToken(context, displayId)

        assertFalse(ParkActivity.consumeLaunchToken(context, displayId, displayId, "invalid"))
        assertFalse(ParkActivity.consumeLaunchToken(context, displayId + 1, displayId + 1, token))
        assertFalse(ParkActivity.consumeLaunchToken(context, displayId, displayId + 1, token))
        assertTrue(ParkActivity.consumeLaunchToken(context, displayId, displayId, token))
        assertFalse(ParkActivity.consumeLaunchToken(context, displayId, displayId, token))
    }

    @Test
    fun revokedLaunchTokenCannotAuthorizeParking() {
        val displayId = 382
        val token = ParkActivity.issueLaunchToken(context, displayId)

        ParkActivity.revokeLaunchToken(context, displayId)

        assertFalse(ParkActivity.consumeLaunchToken(context, displayId, displayId, token))
    }

    @Test
    fun launchTokenExpiresAfterOneMinute() {
        val validAtBoundaryDisplayId = 383
        val validAtBoundary = ParkActivity.issueLaunchToken(
            context,
            validAtBoundaryDisplayId,
            nowMillis = 1_000L,
        )
        assertTrue(
            ParkActivity.consumeLaunchToken(
                context,
                validAtBoundaryDisplayId,
                validAtBoundaryDisplayId,
                validAtBoundary,
                nowMillis = 61_000L,
            ),
        )

        val expiredDisplayId = 384
        val expired = ParkActivity.issueLaunchToken(context, expiredDisplayId, nowMillis = 1_000L)
        assertFalse(
            ParkActivity.consumeLaunchToken(
                context,
                expiredDisplayId,
                expiredDisplayId,
                expired,
                nowMillis = 61_001L,
            ),
        )
    }
}
