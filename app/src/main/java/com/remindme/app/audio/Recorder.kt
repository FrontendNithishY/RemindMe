package com.remindme.app.audio

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import java.io.File

/** Records AAC/M4A into app-private storage. Supports pause/resume (API 24+, we need 26). */
class Recorder(private val ctx: Context) {
    private var mr: MediaRecorder? = null
    private var file: File? = null

    val isActive get() = mr != null

    fun start(): File {
        val dir = File(ctx.filesDir, "recordings").apply { mkdirs() }
        val f = File(dir, "rec_${System.currentTimeMillis()}.m4a")
        val r = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(ctx)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioEncodingBitRate(96_000)
            r.setAudioSamplingRate(44_100)
            r.setOutputFile(f.absolutePath)
            r.prepare()
            r.start()
        } catch (e: Exception) {
            runCatching { r.release() }
            f.delete()
            throw e
        }
        mr = r
        file = f
        return f
    }

    fun pause() {
        runCatching { mr?.pause() }
    }

    fun resume() {
        runCatching { mr?.resume() }
    }

    /** Returns the finished file, or null if the recording was too short / failed. */
    fun stop(): File? {
        val f = file
        var ok = true
        try {
            mr?.stop()
        } catch (e: RuntimeException) {
            ok = false
        }
        runCatching { mr?.release() }
        mr = null
        file = null
        if (!ok) {
            f?.delete()
            return null
        }
        return f
    }

    /** Stops and discards. */
    fun cancel() {
        val f = file
        runCatching { mr?.stop() }
        runCatching { mr?.release() }
        mr = null
        file = null
        f?.delete()
    }
}
