/*
 * Copyright (C) 2026 MovStore
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.example.util

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.example.CallManager
import com.example.R
import java.util.Locale

object FakeCallVoicePlayer {

    private var mediaPlayer: MediaPlayer? = null
    private var textToSpeech: TextToSpeech? = null
    private var isPlaying = false
    private var currentVoiceType: String = "NONE"
    private var isMuted = false
    private var isSpeaker = false
    private var appContext: Context? = null
    private var savedAudioMode: Int? = null
    private var savedSpeakerOn: Boolean? = null
    private var didModifyAudioRouting = false
    private var audioFocusRequest: AudioFocusRequest? = null

    fun isVoicePlaying(): Boolean = isPlaying

    fun playVoice(
        context: Context,
        voiceType: String,
        customAudioUri: String? = null,
        isSpeakerOn: Boolean = false,
        onPlaybackCompleted: (() -> Unit)? = null
    ) {
        val appCtx = context.applicationContext
        appContext = appCtx
        stopInternal(context = appCtx, restoreAudioRouting = false)

        if (voiceType !in listOf("CUSTOM", "OFFICE", "FAMILY", "FRIEND")) {
            stopInternal(context = appCtx, restoreAudioRouting = true)
            return
        }

        if (voiceType == "CUSTOM" && customAudioUri.isNullOrEmpty()) {
            stopInternal(context = appCtx, restoreAudioRouting = true)
            return
        }

        currentVoiceType = voiceType
        isSpeaker = isSpeakerOn
        isPlaying = true

        val audioManager = appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        applyAudioRouting(audioManager, isSpeakerOn)

        when (voiceType) {
            "CUSTOM" -> {
                if (!customAudioUri.isNullOrEmpty()) {
                    playCustomAudio(appCtx, customAudioUri, onPlaybackCompleted)
                }
            }
            "OFFICE", "FAMILY", "FRIEND" -> {
                playScriptTts(appCtx, voiceType, onPlaybackCompleted)
            }
        }
    }

    private fun playCustomAudio(
        context: Context,
        audioUriString: String,
        onPlaybackCompleted: (() -> Unit)?
    ) {
        try {
            val uri = Uri.parse(audioUriString)
            mediaPlayer = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .build()
                )
                if (uri.scheme == "file" && !uri.path.isNullOrEmpty()) {
                    setDataSource(uri.path)
                } else {
                    setDataSource(context, uri)
                }
                prepare()
                setOnCompletionListener {
                    this@FakeCallVoicePlayer.isPlaying = false
                    restoreAudioRouting(context)
                    onPlaybackCompleted?.invoke()
                }
                start()
            }
        } catch (_: Exception) {
            this@FakeCallVoicePlayer.isPlaying = false
            restoreAudioRouting(context)
        }
    }

    private fun playScriptTts(
        context: Context,
        voiceType: String,
        onPlaybackCompleted: (() -> Unit)?
    ) {
        val script = getScript(context, voiceType).ifEmpty { getScript(voiceType) }
        textToSpeech = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                textToSpeech?.let { tts ->
                    val appLocale = LocaleHelper.getActiveLocale(context)
                    val langResult = tts.setLanguage(appLocale)
                    if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                        tts.language = Locale.US
                    }
                    tts.setPitch(1.0f)
                    tts.setSpeechRate(1.0f)

                    tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            isPlaying = true
                        }

                        override fun onDone(utteranceId: String?) {
                            isPlaying = false
                            restoreAudioRouting(context)
                            onPlaybackCompleted?.invoke()
                        }

                        override fun onError(utteranceId: String?) {
                            isPlaying = false
                            restoreAudioRouting(context)
                        }
                    })

                    val params = Bundle().apply {
                        putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_VOICE_CALL)
                    }

                    tts.speak(script, TextToSpeech.QUEUE_FLUSH, params, "FAKE_CALL_SPEECH")
                }
            } else {
                isPlaying = false
                restoreAudioRouting(context)
            }
        }
    }

    fun setSpeaker(context: Context, speakerOn: Boolean) {
        appContext = context.applicationContext
        isSpeaker = speakerOn
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        applyAudioRouting(audioManager, speakerOn)
    }

    fun setMute(muted: Boolean) {
        isMuted = muted
        mediaPlayer?.let {
            if (muted) {
                it.setVolume(0f, 0f)
            } else {
                it.setVolume(1f, 1f)
            }
        }
        if (muted) {
            textToSpeech?.stop()
        }
    }

    private fun applyAudioRouting(audioManager: AudioManager?, speakerOn: Boolean) {
        if (audioManager == null) return
        try {
            if (!didModifyAudioRouting) {
                savedAudioMode = audioManager.mode
                @Suppress("DEPRECATION")
                savedSpeakerOn = audioManager.isSpeakerphoneOn
                requestVoiceAudioFocus(audioManager)
                didModifyAudioRouting = true
            }
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            @Suppress("DEPRECATION")
            audioManager.isSpeakerphoneOn = speakerOn
        } catch (_: Exception) {}
    }

    private fun requestVoiceAudioFocus(audioManager: AudioManager) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .build()
                audioFocusRequest = req
                audioManager.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                audioManager.requestAudioFocus(
                    null,
                    AudioManager.STREAM_VOICE_CALL,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
                )
            }
        } catch (_: Exception) {}
    }

    private fun restoreAudioRouting(context: Context?) {
        val ctx = context?.applicationContext ?: appContext ?: return
        val audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
            } else {
                @Suppress("DEPRECATION")
                audioManager.abandonAudioFocus(null)
            }
        } catch (_: Exception) {}
        audioFocusRequest = null

        val shouldRestore = didModifyAudioRouting
        val previousSpeaker = savedSpeakerOn ?: false
        val previousMode = savedAudioMode
            ?.takeIf { it != AudioManager.MODE_IN_COMMUNICATION }
            ?: AudioManager.MODE_NORMAL

        didModifyAudioRouting = false
        savedAudioMode = null
        savedSpeakerOn = null

        if (shouldRestore && !CallManager.hasLiveSystemCall()) {
            try {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = previousSpeaker
                audioManager.mode = previousMode
            } catch (_: Exception) {}
        }
    }

    fun stop() {
        stop(appContext)
    }

    fun stop(context: Context?) {
        stopInternal(context = context ?: appContext, restoreAudioRouting = true)
    }

    private fun stopInternal(context: Context?, restoreAudioRouting: Boolean) {
        try {
            mediaPlayer?.let {
                if (it.isPlaying) it.stop()
                it.reset()
                it.release()
            }
        } catch (_: Exception) {}
        mediaPlayer = null

        try {
            textToSpeech?.stop()
            textToSpeech?.shutdown()
        } catch (_: Exception) {}
        textToSpeech = null

        isPlaying = false
        isMuted = false
        if (restoreAudioRouting) {
            restoreAudioRouting(context)
        }
    }

    fun getScript(context: Context, voiceType: String): String {
        return when (voiceType) {
            "OFFICE" -> context.getString(R.string.fake_call_script_office)
            "FAMILY" -> context.getString(R.string.fake_call_script_family)
            "FRIEND" -> context.getString(R.string.fake_call_script_friend)
            else -> ""
        }
    }

    fun getScript(voiceType: String): String {
        return when (voiceType) {
            "OFFICE" -> "Hey, sorry to disturb you, but we have a critical situation at the office right now. We really need you to step out and join the conference line immediately. Can you excuse yourself and call me back right away?"
            "FAMILY" -> "Hey! I am so glad I caught you. Something just came up at home and we need your help right now. Could you please wrap things up and head over as soon as possible?"
            "FRIEND" -> "Hey, are you still stuck there? I figured you might need an escape excuse. Just nod, pretend this is urgent, and get out of there. Call me back once you are free!"
            else -> ""
        }
    }
}
