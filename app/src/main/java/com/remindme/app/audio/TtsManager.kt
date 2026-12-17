package com.remindme.app.audio

import android.content.Context
import android.media.AudioAttributes
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice

/** Thin wrapper over Android TextToSpeech. Voices come from whatever engine is installed. */
class TtsManager(ctx: Context, private val useCommunication: Boolean = false) {
    private val main = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var queued: (() -> Unit)? = null
    private var utteranceSeq = 0
    private var activeUtteranceId: String? = null

    @Volatile
    var ready = false
        private set

    @Volatile
    var failed = false
        private set

    init {
        tts = TextToSpeech(ctx.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val usage = if (useCommunication) {
                    AudioAttributes.USAGE_VOICE_COMMUNICATION
                } else {
                    AudioAttributes.USAGE_MEDIA
                }
                tts?.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(usage)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                ready = true
                main.post {
                    queued?.invoke()
                    queued = null
                }
            } else {
                failed = true
                main.post {
                    queued?.invoke()
                    queued = null
                }
            }
        }
    }

    fun voices(): List<Voice> = try {
        tts?.voices?.sortedWith(compareBy({ it.locale.displayName }, { it.name })) ?: emptyList()
    } catch (e: Exception) {
        emptyList()
    }

    fun speak(
        text: String,
        voiceName: String?,
        speed: Float,
        pitch: Float,
        volume: Float = 1f,
        onDone: () -> Unit
    ) {
        if (ready || failed) doSpeak(text, voiceName, speed, pitch, volume, onDone)
        else queued = { doSpeak(text, voiceName, speed, pitch, volume, onDone) }
    }

    private fun doSpeak(
        text: String,
        voiceName: String?,
        speed: Float,
        pitch: Float,
        volume: Float,
        onDone: () -> Unit
    ) {
        val t = tts
        if (t == null || failed) {
            main.post(onDone)
            return
        }
        if (voiceName != null) {
            runCatching { t.voices?.firstOrNull { it.name == voiceName } }
                .getOrNull()?.let { t.voice = it }
        }
        t.setSpeechRate(speed)
        t.setPitch(pitch)
        val uid = "remindme_${++utteranceSeq}"
        activeUtteranceId = uid
        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                if (utteranceId != activeUtteranceId) return
                activeUtteranceId = null
                main.post(onDone)
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                if (utteranceId != activeUtteranceId) return
                activeUtteranceId = null
                main.post(onDone)
            }

            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                if (utteranceId == activeUtteranceId) {
                    activeUtteranceId = null
                }
            }
        })
        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume.coerceIn(0f, 1f))
        }
        val r = t.speak(text, TextToSpeech.QUEUE_FLUSH, params, uid)
        if (r == TextToSpeech.ERROR) {
            activeUtteranceId = null
            main.post(onDone)
        }
    }

    fun stop() {
        queued = null
        activeUtteranceId = null
        runCatching { tts?.stop() }
    }

    fun shutdown() {
        queued = null
        activeUtteranceId = null
        runCatching { tts?.stop() }
        runCatching { tts?.shutdown() }
        tts = null
    }
}
