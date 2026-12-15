package com.remindme.app.audio

import android.media.AudioAttributes
import android.media.MediaPlayer

class AudioPlayer {
    private var mp: MediaPlayer? = null

    val isPlaying get() = runCatching { mp?.isPlaying == true }.getOrDefault(false)

    fun play(path: String, onDone: () -> Unit) {
        stop()
        val p = MediaPlayer()
        try {
            p.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            p.setDataSource(path)
            p.setOnCompletionListener {
                stop()
                onDone()
            }
            p.setOnErrorListener { _, _, _ ->
                stop()
                onDone()
                true
            }
            p.prepare()
            p.start()
            mp = p
        } catch (e: Exception) {
            runCatching { p.release() }
            mp = null
            onDone()
        }
    }

    fun stop() {
        val p = mp
        mp = null
        if (p != null) {
            runCatching { p.stop() }
            runCatching { p.release() }
        }
    }
}
