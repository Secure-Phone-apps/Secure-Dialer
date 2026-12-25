/*
 * Copyright (C) 2026 Secure-Phone-apps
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

package io.github.securephoneapps.securedialer.util

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.net.toUri
import io.github.securephoneapps.securedialer.CallManager
import io.github.securephoneapps.securedialer.R
import java.util.Locale

object FakeCallVoicePlayer {

    private const val TAG = "FakeCallVoicePlayer"
    private const val UTTERANCE_PREFIX = "FAKE_CALL_"
    private val SENTENCE_SPLIT_REGEX = Regex("(?<=[.!?])\\s+|(?<=[。！？])\\s*")

    private val mainHandler = Handler(Looper.getMainLooper())

    private var mediaPlayer: MediaPlayer? = null
    private var textToSpeech: TextToSpeech? = null
    @Volatile
    private var isPlaying = false
    private var currentVoiceType: String = "NONE"
    @Volatile
    private var isMuted = false
    private var isSpeaker = false
    private var appContext: Context? = null
    private var savedAudioMode: Int? = null
    private var savedSpeakerOn: Boolean? = null
    private var didModifyAudioRouting = false
    private var audioFocusRequest: AudioFocusRequest? = null

    private var playbackGeneration = 0L
    private var ttsScriptChunks: List<String> = emptyList()
    private var ttsCurrentChunkIndex = 0
    private var ttsPausedByMute = false
    private var ttsReady = false
    private var activeTtsCallback: (() -> Unit)? = null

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

        val generation = synchronized(this) {
            playbackGeneration += 1L
            currentVoiceType = voiceType
            isSpeaker = isSpeakerOn
            isPlaying = true
            playbackGeneration
        }

        val audioManager = appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        applyAudioRouting(audioManager, isSpeakerOn)

        when (voiceType) {
            "CUSTOM" -> {
                if (!customAudioUri.isNullOrEmpty()) {
                    playCustomAudio(appCtx, customAudioUri, generation, onPlaybackCompleted)
                }
            }
            "OFFICE", "FAMILY", "FRIEND" -> {
                playScriptTts(appCtx, voiceType, generation, onPlaybackCompleted)
            }
        }
    }

    private fun playCustomAudio(
        context: Context,
        audioUriString: String,
        generation: Long,
        onPlaybackCompleted: (() -> Unit)?
    ) {
        var player: MediaPlayer? = null
        try {
            val uri = audioUriString.toUri()
            player = MediaPlayer().apply {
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
                setOnPreparedListener { mp ->
                    val shouldStart = synchronized(this@FakeCallVoicePlayer) {
                        generation == playbackGeneration && mediaPlayer === mp
                    }
                    if (!shouldStart) {
                        try {
                            mp.release()
                        } catch (e: Exception) {
                            DebugLog.w(TAG, "Failed to release stale prepared MediaPlayer", e)
                        }
                        return@setOnPreparedListener
                    }
                    try {
                        val volume = if (isMuted) 0f else 1f
                        mp.setVolume(volume, volume)
                        mp.start()
                    } catch (e: Exception) {
                        DebugLog.w(TAG, "Failed to start prepared MediaPlayer", e)
                        finishPlayback(context, generation, onPlaybackCompleted)
                    }
                }
                setOnCompletionListener {
                    finishPlayback(context, generation, onPlaybackCompleted)
                }
                setOnErrorListener { _, what, extra ->
                    DebugLog.w(TAG, "MediaPlayer playback error what=$what extra=$extra")
                    finishPlayback(context, generation, onPlaybackCompleted)
                    true
                }
            }
            val registered = synchronized(this) {
                if (generation != playbackGeneration) {
                    false
                } else {
                    mediaPlayer = player
                    true
                }
            }
            if (!registered) {
                try {
                    player.release()
                } catch (e: Exception) {
                    DebugLog.w(TAG, "Failed to release superseded MediaPlayer", e)
                }
                return
            }
            player.prepareAsync()
        } catch (e: Exception) {
            DebugLog.w(TAG, "Failed to prepare custom audio playback", e)
            try {
                player?.release()
            } catch (releaseEx: Exception) {
                DebugLog.w(TAG, "Failed to release failed MediaPlayer", releaseEx)
            }
            synchronized(this) {
                if (mediaPlayer === player) {
                    mediaPlayer = null
                }
            }
            finishPlayback(context, generation, onPlaybackCompleted)
        }
    }

    private fun playScriptTts(
        context: Context,
        voiceType: String,
        generation: Long,
        onPlaybackCompleted: (() -> Unit)?
    ) {
        val script = getScript(context, voiceType).ifEmpty { getScript(voiceType) }
        val chunks = splitScriptIntoChunks(script)
        if (chunks.isEmpty()) {
            finishPlayback(context, generation, onPlaybackCompleted)
            return
        }

        synchronized(this) {
            if (generation != playbackGeneration) return
            ttsScriptChunks = chunks
            ttsCurrentChunkIndex = 0
            ttsPausedByMute = false
            ttsReady = false
            activeTtsCallback = onPlaybackCompleted
        }

        val tts = TextToSpeech(context.applicationContext) { status ->
            val currentTts = synchronized(this@FakeCallVoicePlayer) {
                if (generation != playbackGeneration) {
                    null
                } else {
                    textToSpeech
                }
            }
            if (currentTts == null) {
                return@TextToSpeech
            }
            if (status != TextToSpeech.SUCCESS) {
                DebugLog.w(TAG, "TextToSpeech init failed status=$status")
                finishPlayback(context, generation, onPlaybackCompleted)
                return@TextToSpeech
            }

            try {
                val appLocale = LocaleHelper.getActiveLocale(context)
                val langResult = currentTts.setLanguage(appLocale)
                if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                    currentTts.language = Locale.US
                }
                currentTts.setPitch(1.0f)
                currentTts.setSpeechRate(1.0f)

                currentTts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        val idx = parseChunkIndex(utteranceId, generation) ?: return
                        synchronized(this@FakeCallVoicePlayer) {
                            if (generation == playbackGeneration) {
                                ttsCurrentChunkIndex = idx
                                isPlaying = true
                            }
                        }
                    }

                    override fun onDone(utteranceId: String?) {
                        val shouldFinish = synchronized(this@FakeCallVoicePlayer) {
                            if (generation != playbackGeneration || ttsPausedByMute) {
                                false
                            } else {
                                val idx = parseChunkIndex(utteranceId, generation)
                                if (idx == null || idx >= ttsScriptChunks.lastIndex) {
                                    true
                                } else {
                                    ttsCurrentChunkIndex = idx + 1
                                    false
                                }
                            }
                        }
                        if (shouldFinish) {
                            finishPlayback(context, generation, activeTtsCallback)
                        }
                    }

                    override fun onStop(utteranceId: String?, interrupted: Boolean) {
                        val isPausedByMute = synchronized(this@FakeCallVoicePlayer) {
                            generation == playbackGeneration && ttsPausedByMute
                        }
                        if (isPausedByMute) {
                            return
                        }
                        super.onStop(utteranceId, interrupted)
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        handleTtsError(context, generation)
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        DebugLog.w(TAG, "TTS utterance error code=$errorCode")
                        handleTtsError(context, generation)
                    }
                })

                val shouldSpeakImmediately = synchronized(this@FakeCallVoicePlayer) {
                    if (generation != playbackGeneration) {
                        false
                    } else {
                        ttsReady = true
                        if (isMuted) {
                            ttsPausedByMute = true
                            false
                        } else {
                            ttsPausedByMute = false
                            true
                        }
                    }
                }
                if (shouldSpeakImmediately) {
                    speakTtsChunksFrom(currentTts, startIndex = 0, generation = generation)
                }
            } catch (e: Exception) {
                DebugLog.w(TAG, "Failed to start TTS playback", e)
                finishPlayback(context, generation, onPlaybackCompleted)
            }
        }

        val accepted = synchronized(this) {
            if (generation != playbackGeneration) {
                false
            } else {
                textToSpeech = tts
                true
            }
        }
        if (!accepted) {
            try {
                tts.stop()
                tts.shutdown()
            } catch (e: Exception) {
                DebugLog.w(TAG, "Failed to shutdown stale TextToSpeech", e)
            }
        }
    }

    private fun handleTtsError(context: Context, generation: Long) {
        val callback = synchronized(this) {
            if (generation != playbackGeneration || ttsPausedByMute) {
                return
            }
            activeTtsCallback
        }
        finishPlayback(context, generation, callback)
    }

    private fun speakTtsChunksFrom(tts: TextToSpeech, startIndex: Int, generation: Long) {
        val chunksSnapshot = synchronized(this) {
            if (generation != playbackGeneration || ttsPausedByMute) {
                return
            }
            ttsScriptChunks
        }
        if (chunksSnapshot.isEmpty()) return
        val safeStart = startIndex.coerceIn(0, chunksSnapshot.lastIndex)
        val params = Bundle().apply {
            putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_VOICE_CALL)
        }
        for (i in safeStart until chunksSnapshot.size) {
            val queueMode = if (i == safeStart) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            tts.speak(chunksSnapshot[i], queueMode, params, "$UTTERANCE_PREFIX${generation}_$i")
        }
    }

    private fun parseChunkIndex(utteranceId: String?, expectedGeneration: Long): Int? {
        if (utteranceId.isNullOrEmpty()) return null
        val prefix = "$UTTERANCE_PREFIX${expectedGeneration}_"
        if (!utteranceId.startsWith(prefix)) return null
        return utteranceId.removePrefix(prefix).toIntOrNull()
    }

    private fun splitScriptIntoChunks(script: String): List<String> {
        val trimmed = script.trim()
        if (trimmed.isEmpty()) return emptyList()
        val chunks = trimmed.split(SENTENCE_SPLIT_REGEX)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        return if (chunks.isNotEmpty()) chunks else listOf(trimmed)
    }

    private fun finishPlayback(
        context: Context?,
        generation: Long,
        onPlaybackCompleted: (() -> Unit)?
    ) {
        val playerToRelease: MediaPlayer?
        val ttsToShutdown: TextToSpeech?
        val callback: (() -> Unit)?
        synchronized(this) {
            if (generation != playbackGeneration) return
            playbackGeneration += 1L
            playerToRelease = mediaPlayer
            mediaPlayer = null
            ttsToShutdown = textToSpeech
            textToSpeech = null
            ttsScriptChunks = emptyList()
            ttsCurrentChunkIndex = 0
            ttsPausedByMute = false
            ttsReady = false
            callback = onPlaybackCompleted ?: activeTtsCallback
            activeTtsCallback = null
            isPlaying = false
        }
        releaseMediaPlayerSafely(playerToRelease)
        shutdownTtsSafely(ttsToShutdown)
        restoreAudioRouting(context)
        if (callback != null) {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                callback()
            } else {
                mainHandler.post { callback() }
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
        val playerSnapshot: MediaPlayer?
        val ttsToPause: TextToSpeech?
        var ttsToResume: TextToSpeech? = null
        var resumeIndex = 0
        var resumeGen = 0L

        synchronized(this) {
            isMuted = muted
            playerSnapshot = mediaPlayer
            val isTtsVoice = currentVoiceType in listOf("OFFICE", "FAMILY", "FRIEND")
            if (muted) {
                if (isTtsVoice && isPlaying && textToSpeech != null) {
                    ttsPausedByMute = true
                    ttsToPause = textToSpeech
                } else {
                    ttsToPause = null
                }
            } else {
                ttsToPause = null
                if (isTtsVoice && isPlaying && ttsPausedByMute) {
                    ttsPausedByMute = false
                    if (ttsReady && textToSpeech != null) {
                        ttsToResume = textToSpeech
                        resumeIndex = ttsCurrentChunkIndex
                        resumeGen = playbackGeneration
                    }
                }
            }
        }

        playerSnapshot?.let {
            try {
                if (muted) {
                    it.setVolume(0f, 0f)
                } else {
                    it.setVolume(1f, 1f)
                }
            } catch (e: Exception) {
                DebugLog.w(TAG, "Failed to update MediaPlayer volume on mute toggle", e)
            }
        }

        ttsToPause?.let {
            try {
                it.stop()
            } catch (e: Exception) {
                DebugLog.w(TAG, "Failed to pause TTS on mute", e)
            }
        }

        ttsToResume?.let { tts ->
            try {
                speakTtsChunksFrom(tts, resumeIndex, resumeGen)
            } catch (e: Exception) {
                DebugLog.w(TAG, "Failed to resume TTS on unmute", e)
                finishPlayback(appContext, resumeGen, null)
            }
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
        } catch (e: Exception) {
            DebugLog.w(TAG, "Failed to apply fake-call audio routing", e)
        }
    }

    private fun requestVoiceAudioFocus(audioManager: AudioManager) {
        try {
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
        } catch (e: Exception) {
            DebugLog.w(TAG, "Failed to request fake-call audio focus", e)
        }
    }

    private fun restoreAudioRouting(context: Context?) {
        val ctx = context?.applicationContext ?: appContext ?: return
        val audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return

        try {
            audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        } catch (e: Exception) {
            DebugLog.w(TAG, "Failed to abandon fake-call audio focus", e)
        }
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
            } catch (e: Exception) {
                DebugLog.w(TAG, "Failed to restore audio routing after fake call", e)
            }
        }
    }

    fun stop() {
        stop(appContext)
    }

    fun stop(context: Context?) {
        stopInternal(context = context ?: appContext, restoreAudioRouting = true)
    }

    private fun stopInternal(context: Context?, restoreAudioRouting: Boolean) {
        val playerToRelease: MediaPlayer?
        val ttsToShutdown: TextToSpeech?
        synchronized(this) {
            playbackGeneration += 1L
            playerToRelease = mediaPlayer
            mediaPlayer = null
            ttsToShutdown = textToSpeech
            textToSpeech = null
            ttsScriptChunks = emptyList()
            ttsCurrentChunkIndex = 0
            ttsPausedByMute = false
            ttsReady = false
            activeTtsCallback = null
            isPlaying = false
            isMuted = false
            currentVoiceType = "NONE"
        }

        releaseMediaPlayerSafely(playerToRelease)
        shutdownTtsSafely(ttsToShutdown)

        if (restoreAudioRouting) {
            restoreAudioRouting(context)
        }
    }

    private fun releaseMediaPlayerSafely(player: MediaPlayer?) {
        if (player == null) return
        try {
            try {
                if (player.isPlaying) player.stop()
            } catch (_: IllegalStateException) {
                // Player may be mid-prepareAsync; reset() safely aborts it.
            }
            player.reset()
            player.release()
        } catch (e: Exception) {
            DebugLog.w(TAG, "Failed to release MediaPlayer", e)
        }
    }

    private fun shutdownTtsSafely(tts: TextToSpeech?) {
        if (tts == null) return
        try {
            tts.stop()
            tts.shutdown()
        } catch (e: Exception) {
            DebugLog.w(TAG, "Failed to shutdown TextToSpeech", e)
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
