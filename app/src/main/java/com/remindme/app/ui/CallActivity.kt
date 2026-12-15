package com.remindme.app.ui

import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import com.remindme.app.RemindMeApp
import com.remindme.app.audio.AudioPlayer
import com.remindme.app.audio.TtsManager
import com.remindme.app.data.Reminder
import com.remindme.app.data.Repeat
import com.remindme.app.data.SettingsStore
import com.remindme.app.data.Status
import com.remindme.app.sched.Notifier
import kotlinx.coroutines.launch
import java.io.File

/**
 * In-app simulated incoming call. It is NOT a telephone call and never touches call audio.
 * Voice-type reminders open this screen already "answered" and start speaking immediately.
 */
class CallActivity : ComponentActivity() {
    companion object {
        const val EXTRA_ID = "id"
        const val EXTRA_TRIGGER = "trigger"
        const val EXTRA_AUTO = "auto"
        private const val RING_TIMEOUT_MS = 60_000L
    }

    private enum class Phase { LOADING, RINGING, ANSWERED }

    private val repo get() = (application as RemindMeApp).repo
    private var reminder by mutableStateOf<Reminder?>(null)
    private var phase by mutableStateOf(Phase.LOADING)
    private var playing by mutableStateOf(false)
    private var note by mutableStateOf<String?>(null)

    private val player = AudioPlayer()
    private var tts: TtsManager? = null
    private var ringtone: Ringtone? = null
    private var focus: AudioFocusRequest? = null
    private val handler = Handler(Looper.getMainLooper())
    private val timeout = Runnable { finishCall(Status.MISSED) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val settingsStore = remember { SettingsStore(this@CallActivity) }
            val is24h by settingsStore.is24h.collectAsState(initial = false)
            MaterialTheme(colorScheme = schemeFor(AppTheme.MIDNIGHT)) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    CallContent(is24h)
                }
            }
        }
        load()
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        stopEverything()
        load()
    }

    private fun load() {
        val id = intent.getLongExtra(EXTRA_ID, -1L)
        val auto = intent.getBooleanExtra(EXTRA_AUTO, false)
        lifecycleScope.launch {
            val r = repo.get(id)
            if (r == null || r.status != Status.ACTIVE) {
                finish()
                return@launch
            }
            reminder = r
            note = null
            if (auto) answer() else startRinging(r)
        }
    }

    private fun inPhoneCall(): Boolean {
        val m = getSystemService(AudioManager::class.java).mode
        return m == AudioManager.MODE_IN_CALL || m == AudioManager.MODE_IN_COMMUNICATION ||
            m == AudioManager.MODE_RINGTONE
    }

    private fun startRinging(r: Reminder) {
        phase = Phase.RINGING
        handler.removeCallbacks(timeout)
        handler.postDelayed(timeout, RING_TIMEOUT_MS)
        // Stay silent if the user is on a real call; the screen is still shown.
        if (inPhoneCall()) {
            note = "A phone call is in progress. Ringtone muted."
            return
        }
        val uri = Notifier.usableUri(this, r.ringtoneUri)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        ringtone = RingtoneManager.getRingtone(this, uri)?.apply {
            if (Build.VERSION.SDK_INT >= 28) {
                audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                isLooping = true
            } else {
                @Suppress("DEPRECATION")
                streamType = AudioManager.STREAM_RING
            }
            play()
        }
    }

    private fun stopRinging() {
        handler.removeCallbacks(timeout)
        runCatching { ringtone?.stop() }
        ringtone = null
    }

    private fun answer() {
        stopRinging()
        reminder?.let { Notifier.cancel(this, it.id) }
        phase = Phase.ANSWERED
        play()
    }

    private fun requestFocus(): Boolean {
        val am = getSystemService(AudioManager::class.java)
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setOnAudioFocusChangeListener { change ->
                if (change == AudioManager.AUDIOFOCUS_LOSS ||
                    change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT
                ) runOnUiThread { stopPlayback() }
            }
            .build()
        focus = req
        return am.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun abandonFocus() {
        focus?.let { getSystemService(AudioManager::class.java).abandonAudioFocusRequest(it) }
        focus = null
    }

    private fun play() {
        val r = reminder ?: return
        stopPlayback()
        note = null
        if (inPhoneCall()) {
            note = "A phone call is in progress, so audio was not played."
            return
        }
        if (!requestFocus()) {
            note = "Another app is using audio right now. Tap Replay to try again."
            return
        }
        val path = r.recordingPath
        if (path != null && File(path).exists()) {
            playing = true
            player.play(path) { onFinished() }
        } else if (r.speechText.isNotBlank()) {
            playing = true
            val t = tts ?: TtsManager(this).also { tts = it }
            t.speak(r.speechText, r.voiceName, r.speechSpeed, r.speechPitch) {
                if (t.failed) note = "Text-to-speech is not available on this device."
                onFinished()
            }
        } else {
            note = if (path != null) "The recorded message file is missing."
            else "This reminder has no message."
            abandonFocus()
        }
    }

    private fun onFinished() {
        playing = false
        abandonFocus()
    }

    private fun stopPlayback() {
        player.stop()
        tts?.stop()
        playing = false
        abandonFocus()
    }

    private fun stopEverything() {
        stopRinging()
        stopPlayback()
    }

    /** Ends the call. Repeating reminders keep their schedule; one-off ones get [status]. */
    private fun finishCall(status: String) {
        stopEverything()
        val r = reminder
        if (r == null) {
            finish()
            return
        }
        Notifier.cancel(this, r.id)
        lifecycleScope.launch {
            if (r.repeatType == Repeat.NEVER) repo.setStatus(r.id, status)
            finish()
        }
    }

    override fun onDestroy() {
        stopEverything()
        tts?.shutdown()
        tts = null
        super.onDestroy()
    }

    @Composable
    private fun CallContent(is24h: Boolean) {
        val r = reminder
        BackHandler { finishCall(Status.DISMISSED) }
        Column(
            Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 32.dp, vertical = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("Remind Me", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Text(
                if (phase == Phase.RINGING) "Incoming reminder" else "Reminder",
                fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(48.dp))
            Pulse(active = phase == Phase.RINGING || playing)
            Spacer(Modifier.height(48.dp))
            Text(
                r?.title ?: "",
                fontSize = 28.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onBackground
            )
            if (r != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "${fmtDate(r.triggerAt)} · ${fmtTime(r.triggerAt, is24h)}",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (r.description.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        r.description, textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            note?.let {
                Spacer(Modifier.height(16.dp))
                Text(it, fontSize = 13.sp, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.weight(1f))

            if (phase == Phase.RINGING) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    Button(
                        onClick = { finishCall(Status.DISMISSED) },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC62828))
                    ) { Text("Dismiss", color = Color.White) }
                    Button(
                        onClick = { answer() },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32))
                    ) { Text("Answer", color = Color.White) }
                }
            } else if (phase == Phase.ANSWERED) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (playing) {
                        OutlinedButton(
                            onClick = { stopPlayback() }, modifier = Modifier.weight(1f)
                        ) { Text("Stop") }
                    } else {
                        OutlinedButton(
                            onClick = { play() }, modifier = Modifier.weight(1f)
                        ) { Text("Replay") }
                    }
                    Button(
                        onClick = { finishCall(Status.COMPLETED) }, modifier = Modifier.weight(1f)
                    ) { Text("Done") }
                }
            }
        }
    }

    @Composable
    private fun Pulse(active: Boolean) {
        val t = rememberInfiniteTransition(label = "pulse")
        val s by t.animateFloat(
            1f, 1.6f,
            infiniteRepeatable(tween(1200), RepeatMode.Restart), label = "scale"
        )
        val a by t.animateFloat(
            0.5f, 0f,
            infiniteRepeatable(tween(1200), RepeatMode.Restart), label = "alpha"
        )
        Box(Modifier.size(140.dp), contentAlignment = Alignment.Center) {
            if (active) {
                Box(
                    Modifier.size(96.dp).scale(s).alpha(a).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                )
            }
            Box(
                Modifier.size(96.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center
            ) {
                Text("⏰", fontSize = 40.sp)
            }
        }
    }
}
