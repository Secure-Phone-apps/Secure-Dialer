package io.github.securephoneapps.securedialer

import android.content.Context
import android.os.SystemClock
import android.telecom.Call
import androidx.test.core.app.ApplicationProvider
import io.github.securephoneapps.securedialer.ui.theme.MotionTokens
import io.github.securephoneapps.securedialer.util.RichHapticEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RichHapticEngineTest {

    @Before
    fun setUp() {
        RichHapticEngine.resetCooldownsForTesting()
        RichHapticEngine.setHapticsEnabled(true)
    }

    @Test
    fun `verify all HapticStyle enum variants exist and perform gracefully`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertNotNull(context)

        for (style in RichHapticEngine.HapticStyle.values()) {
            // Must execute gracefully without throwing any runtime exception
            RichHapticEngine.performHaptic(context, style)
        }
    }

    @Test
    fun `verify HapticStyle key tick and click tactile execution`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)
        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.CLICK)
        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.HEAVY_CLICK)
        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.DOUBLE_TICK)
        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.SUCCESS)
        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.WARNING)
    }

    @Test
    fun `verify rapid key_tick cooldown throttles motor saturation while preserving higher-priority call haptics`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val t0 = SystemClock.elapsedRealtime()

        // First KEY_TICK is allowed
        assertFalse(RichHapticEngine.shouldThrottle(RichHapticEngine.HapticStyle.KEY_TICK, t0))
        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.KEY_TICK)

        // Duplicate KEY_TICK within 18ms window must be throttled
        assertTrue(RichHapticEngine.shouldThrottle(RichHapticEngine.HapticStyle.KEY_TICK, t0 + 5L))

        // Higher-priority SUCCESS (e.g., pressing Call immediately after typing a digit) must NEVER be swallowed
        assertFalse(RichHapticEngine.shouldThrottle(RichHapticEngine.HapticStyle.SUCCESS, t0 + 5L))

        // Duplicate SUCCESS within 35ms is throttled, but allowed after cooldown
        RichHapticEngine.performHaptic(context, RichHapticEngine.HapticStyle.SUCCESS)
        assertTrue(RichHapticEngine.shouldThrottle(RichHapticEngine.HapticStyle.SUCCESS, t0 + 15L))
        assertFalse(RichHapticEngine.shouldThrottle(RichHapticEngine.HapticStyle.SUCCESS, t0 + RichHapticEngine.MIN_PRIORITY_INTERVAL_MS))

        // After advancing system clock past KEY_TICK threshold, KEY_TICK fires again
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMillis(RichHapticEngine.MIN_PRIORITY_INTERVAL_MS + 1L))
        assertFalse(RichHapticEngine.shouldThrottle(RichHapticEngine.HapticStyle.KEY_TICK, SystemClock.elapsedRealtime()))
    }

    @Test
    fun `verify fallback durations and amplitudes follow calibrated tactile hierarchy`() {
        val keyTickDur = RichHapticEngine.getFallbackDuration(RichHapticEngine.HapticStyle.KEY_TICK)
        val clickDur = RichHapticEngine.getFallbackDuration(RichHapticEngine.HapticStyle.CLICK)
        val successDur = RichHapticEngine.getFallbackDuration(RichHapticEngine.HapticStyle.SUCCESS)
        val warningDur = RichHapticEngine.getFallbackDuration(RichHapticEngine.HapticStyle.WARNING)

        assertTrue(keyTickDur in 6L..12L)
        assertTrue(clickDur > keyTickDur)
        assertTrue(successDur > clickDur)
        assertTrue(warningDur in 35L..55L)

        val keyTickAmp = RichHapticEngine.getFallbackAmplitude(RichHapticEngine.HapticStyle.KEY_TICK)
        val clickAmp = RichHapticEngine.getFallbackAmplitude(RichHapticEngine.HapticStyle.CLICK)
        val warningAmp = RichHapticEngine.getFallbackAmplitude(RichHapticEngine.HapticStyle.WARNING)

        assertTrue(keyTickAmp in 1..80)
        assertTrue(clickAmp > keyTickAmp)
        assertTrue(warningAmp in clickAmp..255)
    }

    @Test
    fun `verify MotionTokens spring and scale invariants`() {
        assertTrue(MotionTokens.KEY_PRESS_SCALE in 0.88f..0.96f)
        assertTrue(MotionTokens.ACTION_PRESS_SCALE in 0.90f..0.97f)
        assertTrue(MotionTokens.FAB_PRESS_SCALE in 0.90f..0.97f)
        assertTrue(MotionTokens.NAV_SELECTED_SCALE in 1.05f..1.15f)
        assertTrue(MotionTokens.SWATCH_SELECTED_SCALE in 1.04f..1.12f)
        assertTrue(MotionTokens.FADE_EXIT_MS <= MotionTokens.FADE_ENTER_MS)
        assertTrue(MotionTokens.FADE_ENTER_MS <= 200)
        assertNotNull(MotionTokens.elevationSpring())
        assertNotNull(MotionTokens.searchBarEnter())
        assertNotNull(MotionTokens.searchBarExit())
        assertNotNull(MotionTokens.callStatusSpring())
        assertNotNull(MotionTokens.avatarCallStateSpring())
        assertNotNull(MotionTokens.callStatusEnter())
        assertNotNull(MotionTokens.callStatusExit())
        assertNotNull(MotionTokens.sheetRevealEnter())
        assertNotNull(MotionTokens.sheetRevealExit())
    }

    @Test
    fun `verify calibrated multi-pulse waveform envelopes and call-state transition haptics`() {
        assertNull(RichHapticEngine.getWaveformTiming(RichHapticEngine.HapticStyle.KEY_TICK))
        assertNull(RichHapticEngine.getWaveformTiming(RichHapticEngine.HapticStyle.CLICK))
        assertNull(RichHapticEngine.getWaveformTiming(RichHapticEngine.HapticStyle.HEAVY_CLICK))

        val (successTimings, successAmps) = RichHapticEngine.getWaveformTiming(RichHapticEngine.HapticStyle.SUCCESS)!!
        assertEquals(4, successTimings.size)
        assertEquals(4, successAmps.size)
        assertTrue("SUCCESS second pulse must be stronger (ascending)", successAmps[3] > successAmps[1])
        assertTrue("Inter-pulse gap >= 35ms prevents motor smearing", successTimings[2] >= 35L)

        val (warningTimings, warningAmps) = RichHapticEngine.getWaveformTiming(RichHapticEngine.HapticStyle.WARNING)!!
        assertEquals(4, warningTimings.size)
        assertTrue("WARNING inter-pulse pause >= 45ms", warningTimings[2] >= 45L)
        assertTrue(warningAmps[3] > warningAmps[1])

        val (doubleTimings, doubleAmps) = RichHapticEngine.getWaveformTiming(RichHapticEngine.HapticStyle.DOUBLE_TICK)!!
        assertEquals(4, doubleTimings.size)
        assertTrue(doubleAmps[3] > doubleAmps[1])

        // Automatic Telecom state transitions: Dialing -> Active -> Ended
        assertEquals(
            RichHapticEngine.HapticStyle.SUCCESS,
            RichHapticEngine.resolveCallStateTransitionHaptic(Call.STATE_DIALING, Call.STATE_ACTIVE)
        )
        assertEquals(
            RichHapticEngine.HapticStyle.SUCCESS,
            RichHapticEngine.resolveCallStateTransitionHaptic(Call.STATE_CONNECTING, Call.STATE_ACTIVE)
        )
        assertEquals(
            RichHapticEngine.HapticStyle.SUCCESS,
            RichHapticEngine.resolveCallStateTransitionHaptic(Call.STATE_RINGING, Call.STATE_ACTIVE)
        )
        assertEquals(
            RichHapticEngine.HapticStyle.WARNING,
            RichHapticEngine.resolveCallStateTransitionHaptic(Call.STATE_ACTIVE, Call.STATE_DISCONNECTED)
        )
        assertEquals(
            RichHapticEngine.HapticStyle.WARNING,
            RichHapticEngine.resolveCallStateTransitionHaptic(Call.STATE_DIALING, Call.STATE_DISCONNECTED)
        )
        assertNull(RichHapticEngine.resolveCallStateTransitionHaptic(Call.STATE_ACTIVE, Call.STATE_ACTIVE))
        assertNull(RichHapticEngine.resolveCallStateTransitionHaptic(Call.STATE_DISCONNECTED, Call.STATE_DISCONNECTED))
    }
}
