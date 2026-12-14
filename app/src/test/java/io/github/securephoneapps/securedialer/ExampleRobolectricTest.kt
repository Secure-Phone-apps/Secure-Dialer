package io.github.securephoneapps.securedialer

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("Secure Dialer", appName)
  }

  @Test
  fun `verify CallManager initial state`() {
    assertNull(CallManager.currentCall.value)
    assertEquals(android.telecom.Call.STATE_DISCONNECTED, CallManager.callState.value)
    assertEquals("", CallManager.callerNumber.value)
    assertEquals("", CallManager.callerName.value)
  }

  @Test
  fun `verify CallManager updates correctly when cleared`() {
    CallManager.updateCall(null)
    assertNull(CallManager.currentCall.value)
    assertEquals(android.telecom.Call.STATE_DISCONNECTED, CallManager.callState.value)
    assertEquals("", CallManager.callerNumber.value)
  }

  @Test
  fun `verify dynamic island setting persistence and defaults`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val prefs = context.getSharedPreferences("dialer_prefs", Context.MODE_PRIVATE)

    prefs.edit().putBoolean("is_dynamic_island_enabled", true).putBoolean("is_dynamic_island_speaker_only", true).commit()
    assertEquals(true, prefs.getBoolean("is_dynamic_island_enabled", false))
    assertEquals(true, prefs.getBoolean("is_dynamic_island_speaker_only", false))

    prefs.edit().putBoolean("is_dynamic_island_speaker_only", false).commit()
    assertEquals(false, prefs.getBoolean("is_dynamic_island_speaker_only", true))
  }
}
