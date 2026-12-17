package com.remindme.app.audio

import android.content.Context
import android.media.AudioAttributes
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.io.File

/** Thin wrapper over Android TextToSpeech with optional pre-synthesis for instant playback. */
class TtsManager(ctx: Context, private val useCommunication: Boolean = false) {
    private val main = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var queued: (() -> Unit)? = null
    private var utteranceSeq = 0
    private var activeUtteranceId: String? = null
    private var onSpeakDone: (() -> Unit)? = null
    private var onSynthDone: ((Boolean) -> Unit)? = null
    private var synthFile: File? = null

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
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) {
                        if (utteranceId != activeUtteranceId) return
                        activeUtteranceId = null
                        val synthCb = onSynthDone
                        val speakCb = onSpeakDone
                        onSynthDone = null
                        onSpeakDone = null
                        if (synthCb != null) {
                            val ok = synthFile?.let { it.exists() && it.length() > 44L } == true
                            main.post { synthCb(ok) }
                        } else if (speakCb != null) {
                            main.post(speakCb)
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        if (utteranceId != activeUtteranceId) return
                        activeUtteranceId = null
                        val synthCb = onSynthDone
                        val speakCb = onSpeakDone
                        onSynthDone = null
                        onSpeakDone = null
                        if (synthCb != null) {
                            main.post { synthCb(false) }
                        } else if (speakCb != null) {
                            main.post(speakCb)
                        }
                    }

                    override fun onStop(utteranceId: String?, interrupted: Boolean) {
                        if (utteranceId == activeUtteranceId) {
                            activeUtteranceId = null
                            onSynthDone = null
                            onSpeakDone = null
                        }
                    }
                })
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

    /** Pre-renders [text] into [outFile] while ringing so playback starts instantaneously on answer. */
    fun preSynthesize(
        text: String,
        voiceName: String?,
        speed: Float,
        pitch: Float,
        outFile: File,
        onReady: (Boolean) -> Unit
    ) {
        val task: () -> Unit = {
            val t = tts
            if (t == null || failed || text.isBlank()) {
                main.post { onReady(false) }
            } else {
                configure(t, voiceName, speed, pitch)
                val uid = "synth_${++utteranceSeq}"
                activeUtteranceId = uid
                onSpeakDone = null
                onSynthDone = onReady
                synthFile = outFile
                val res = runCatching {
                    t.synthesizeToFile(text, Bundle(), outFile, uid)
                }.getOrDefault(TextToSpeech.ERROR)
                if (res == TextToSpeech.ERROR) {
                    activeUtteranceId = null
                    onSynthDone = null
                    main.post { onReady(false) }
                }
            }
        }
        if (ready || failed) task() else queued = task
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

    private fun configure(t: TextToSpeech, voiceName: String?, speed: Float, pitch: Float) {
        if (voiceName != null) {
            runCatching { t.voices?.firstOrNull { it.name == voiceName } }
                .getOrNull()?.let { t.voice = it }
        }
        t.setSpeechRate(speed)
        t.setPitch(pitch)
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
        configure(t, voiceName, speed, pitch)
        val uid = "remindme_${++utteranceSeq}"
        activeUtteranceId = uid
        onSynthDone = null
        synthFile = null
        onSpeakDone = onDone
        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume.coerceIn(0f, 1f))
        }
        val r = t.speak(text, TextToSpeech.QUEUE_FLUSH, params, uid)
        if (r == TextToSpeech.ERROR) {
            activeUtteranceId = null
            onSpeakDone = null
            main.post(onDone)
        }
    }

    fun stop() {
        queued = null
        activeUtteranceId = null
        onSpeakDone = null
        onSynthDone = null
        runCatching { tts?.stop() }
    }

    fun shutdown() {
        queued = null
        activeUtteranceId = null
        onSpeakDone = null
        onSynthDone = null
        runCatching { tts?.stop() }
        runCatching { tts?.shutdown() }
        tts = null
    }
}
