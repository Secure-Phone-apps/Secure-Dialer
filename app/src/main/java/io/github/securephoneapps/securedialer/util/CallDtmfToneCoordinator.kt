/*
 * Copyright (C) 2026 Secure-Phone-apps
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.securephoneapps.securedialer.util

import android.media.AudioManager
import android.media.ToneGenerator
import android.telecom.Call
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class CallDtmfToneCoordinator(
    private val scope: CoroutineScope
) {
    private val toneGeneratorLock = Any()
    private var localToneGenerator: ToneGenerator? = null
    private var dtmfJob: Job? = null

    @Volatile
    private var isDtmfPlaying: Boolean = false

    fun hasActiveToneGenerator(): Boolean = synchronized(toneGeneratorLock) {
        localToneGenerator != null
    }

    fun releaseToneGenerator() {
        synchronized(toneGeneratorLock) {
            val tg = localToneGenerator ?: return
            localToneGenerator = null
            try { tg.stopTone() } catch (_: Exception) {}
            try { tg.release() } catch (_: Exception) {}
        }
    }

    private fun getToneType(key: Char): Int {
        return when (key) {
            '0' -> ToneGenerator.TONE_DTMF_0
            '1' -> ToneGenerator.TONE_DTMF_1
            '2' -> ToneGenerator.TONE_DTMF_2
            '3' -> ToneGenerator.TONE_DTMF_3
            '4' -> ToneGenerator.TONE_DTMF_4
            '5' -> ToneGenerator.TONE_DTMF_5
            '6' -> ToneGenerator.TONE_DTMF_6
            '7' -> ToneGenerator.TONE_DTMF_7
            '8' -> ToneGenerator.TONE_DTMF_8
            '9' -> ToneGenerator.TONE_DTMF_9
            '*' -> ToneGenerator.TONE_DTMF_S
            '#' -> ToneGenerator.TONE_DTMF_P
            'A', 'a' -> ToneGenerator.TONE_DTMF_A
            'B', 'b' -> ToneGenerator.TONE_DTMF_B
            'C', 'c' -> ToneGenerator.TONE_DTMF_C
            'D', 'd' -> ToneGenerator.TONE_DTMF_D
            else -> -1
        }
    }

    fun playDtmf(key: Char, currentCall: Call?) {
        val call = currentCall ?: return
        dtmfJob?.cancel()
        if (call.compatState() == Call.STATE_ACTIVE) {
            try {
                call.playDtmfTone(key)
                isDtmfPlaying = true
            } catch (_: Exception) {}
        }

        // Play local acoustic tone so the caller hears crisp audio feedback across all OEM ROMs
        synchronized(toneGeneratorLock) {
            try {
                if (localToneGenerator == null) {
                    localToneGenerator = ToneGenerator(AudioManager.STREAM_VOICE_CALL, 75)
                }
                val tone = getToneType(key)
                if (tone != -1) {
                    localToneGenerator?.startTone(tone, 150)
                }
            } catch (_: Exception) {}
        }

        dtmfJob = scope.launch(Dispatchers.Default) {
            delay(150)
            if (isDtmfPlaying) {
                try { call.stopDtmfTone() } catch (_: Exception) {}
                isDtmfPlaying = false
            }
        }
    }

    fun stopDtmf(currentCall: Call?) {
        dtmfJob?.cancel()
        if (isDtmfPlaying) {
            try { currentCall?.stopDtmfTone() } catch (_: Exception) {}
            isDtmfPlaying = false
        }
        synchronized(toneGeneratorLock) {
            try { localToneGenerator?.stopTone() } catch (_: Exception) {}
        }
    }
}
