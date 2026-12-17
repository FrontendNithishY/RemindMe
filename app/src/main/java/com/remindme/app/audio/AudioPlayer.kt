package com.remindme.app.audio

import android.media.AudioAttributes
import android.media.MediaPlayer

class AudioPlayer {
    private var mp: MediaPlayer? = null
    private var sessionId = 0

    val isPlaying get() = runCatching { mp?.isPlaying == true }.getOrDefault(false)

    fun play(
        path: String,
        useCommunication: Boolean = false,
        volume: Float = 1f,
        onDone: () -> Unit
    ) {
        stop()
        val token = ++sessionId
        val p = MediaPlayer()
        try {
            val usage = if (useCommunication) {
                AudioAttributes.USAGE_VOICE_COMMUNICATION
            } else {
                AudioAttributes.USAGE_MEDIA
            }
            p.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(usage)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            p.setDataSource(path)
            p.setOnCompletionListener {
                if (token != sessionId) return@setOnCompletionListener
                stop()
                onDone()
            }
            p.setOnErrorListener { _, _, _ ->
                if (token != sessionId) return@setOnErrorListener true
                stop()
                onDone()
                true
            }
            p.prepare()
            val v = volume.coerceIn(0f, 1f)
            p.setVolume(v, v)
            p.start()
            mp = p
        } catch (e: Exception) {
            runCatching { p.release() }
            mp = null
            if (token == sessionId) onDone()
        }
    }

    fun stop() {
        sessionId++
        val p = mp
        mp = null
        if (p != null) {
            runCatching { p.stop() }
            runCatching { p.release() }
        }
    }
}
