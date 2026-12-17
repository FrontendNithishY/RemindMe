package com.remindme.app.ui

import android.media.AudioAttributes
import android.media.AudioDeviceInfo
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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import com.remindme.app.R
import com.remindme.app.RemindMeApp
import com.remindme.app.audio.AudioPlayer
import com.remindme.app.audio.TtsManager
import com.remindme.app.data.Reminder
import com.remindme.app.data.Repeat
import com.remindme.app.data.SettingsStore
import com.remindme.app.data.Status
import com.remindme.app.sched.Notifier
import com.remindme.app.sched.ReminderScheduler
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.ceil

/**
 * In-app simulated incoming call. Defaults to Receiver (earpiece) audio routing with optional
 * Speaker toggle, honors per-reminder volume, and loops the reminder message with a 3.5 s pause
 * until the user ends the call.
 */
class CallActivity : ComponentActivity() {
    companion object {
        const val EXTRA_ID = "id"
        const val EXTRA_TRIGGER = "trigger"
        const val EXTRA_AUTO = "auto"
        private const val RING_TIMEOUT_MS = 60_000L
        private const val REPEAT_DELAY_MS = 3_500L
    }

    private enum class Phase { LOADING, RINGING, ANSWERED }

    private val repo get() = (application as RemindMeApp).repo
    private var reminder by mutableStateOf<Reminder?>(null)
    private var phase by mutableStateOf(Phase.LOADING)
    private var playing by mutableStateOf(false)
    private var waitingNextRepeat by mutableStateOf(false)
    private var useSpeaker by mutableStateOf(false)
    private var ownCommunicationMode = false
    private var savedVoiceVolume: Int? = null
    private var activeGain = 1f
    private var shouldLoopPlayback = false
    private var note by mutableStateOf<String?>(null)

    private val player = AudioPlayer()
    private var tts: TtsManager? = null
    private var ringtone: Ringtone? = null
    private var focus: AudioFocusRequest? = null
    private val handler = Handler(Looper.getMainLooper())
    private val timeout = Runnable { finishCall(Status.MISSED) }
    private val repeatRunnable = Runnable {
        waitingNextRepeat = false
        if (phase == Phase.ANSWERED && shouldLoopPlayback && !isFinishing && !isDestroyed) {
            playOnce()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val settingsStore = remember { SettingsStore(this@CallActivity) }
            val theme by settingsStore.theme.collectAsState(initial = AppTheme.LIGHT)
            val is24h by settingsStore.is24h.collectAsState(initial = false)
            val defaultSnooze by settingsStore.snoozeMinutes.collectAsState(initial = 5)
            val callTheme = if (theme == AppTheme.MURUGAR || !theme.isLight) theme else AppTheme.MIDNIGHT

            MaterialTheme(colorScheme = schemeFor(callTheme)) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    CallContent(
                        is24h = is24h,
                        defaultSnooze = defaultSnooze,
                        isMurugar = theme == AppTheme.MURUGAR
                    )
                }
            }
        }
        load()
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        stopEverything()
        useSpeaker = false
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

    private fun inRealPhoneCall(): Boolean {
        val m = getSystemService(AudioManager::class.java).mode
        if (m == AudioManager.MODE_IN_CALL || m == AudioManager.MODE_RINGTONE) return true
        return m == AudioManager.MODE_IN_COMMUNICATION && !ownCommunicationMode
    }

    private fun applyAudioRoute(speaker: Boolean) {
        val am = getSystemService(AudioManager::class.java)
        runCatching {
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            ownCommunicationMode = true
            volumeControlStream = AudioManager.STREAM_VOICE_CALL
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val targetType = if (speaker) {
                    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                } else {
                    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
                }
                val dev = am.availableCommunicationDevices.firstOrNull { it.type == targetType }
                if (dev != null) {
                    am.setCommunicationDevice(dev)
                    if (note?.startsWith("Earpiece not available") == true) note = null
                } else if (!speaker) {
                    note = "Earpiece not available on this device; using default audio."
                }
            } else {
                @Suppress("DEPRECATION")
                am.isSpeakerphoneOn = speaker
            }
        }
    }

    /** Applies the reminder's configured volume once per call and restores it on exit. */
    private fun applyCallVolume(targetVolume: Float): Float {
        val clamped = targetVolume.coerceIn(0.1f, 1f)
        val am = getSystemService(AudioManager::class.java)
        if (savedVoiceVolume == null) {
            savedVoiceVolume = runCatching { am.getStreamVolume(AudioManager.STREAM_VOICE_CALL) }.getOrNull()
        }
        return runCatching {
            val max = am.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL).coerceAtLeast(1)
            val min = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                am.getStreamMinVolume(AudioManager.STREAM_VOICE_CALL).coerceAtLeast(1)
            } else {
                1
            }.coerceAtMost(max)
            val desired = ceil(max * clamped).toInt().coerceIn(min, max)
            am.setStreamVolume(AudioManager.STREAM_VOICE_CALL, desired, 0)
            val actual = am.getStreamVolume(AudioManager.STREAM_VOICE_CALL)
            if (actual > 0) {
                val streamRatio = actual.toFloat() / max.toFloat()
                (clamped / streamRatio).coerceIn(0.1f, 1f)
            } else {
                clamped
            }
        }.getOrDefault(clamped)
    }

    private fun releaseAudioRoute() {
        val am = getSystemService(AudioManager::class.java)
        savedVoiceVolume?.let { prev ->
            runCatching { am.setStreamVolume(AudioManager.STREAM_VOICE_CALL, prev, 0) }
        }
        savedVoiceVolume = null
        if (!ownCommunicationMode) return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                am.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                am.isSpeakerphoneOn = false
            }
            am.mode = AudioManager.MODE_NORMAL
        }
        ownCommunicationMode = false
        volumeControlStream = AudioManager.USE_DEFAULT_STREAM_TYPE
    }

    private fun setAudioOutput(speaker: Boolean) {
        useSpeaker = speaker
        if (phase == Phase.ANSWERED) {
            applyAudioRoute(speaker)
        }
    }

    private fun startRinging(r: Reminder) {
        phase = Phase.RINGING
        handler.removeCallbacks(timeout)
        handler.postDelayed(timeout, RING_TIMEOUT_MS)
        // Stay silent if the user is on a real call; the screen is still shown.
        if (inRealPhoneCall()) {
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
                volume = r.volume.coerceIn(0.1f, 1f)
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
        startPlaybackLoop()
    }

    private fun snoozeCall(minutes: Int) {
        stopEverything()
        val r = reminder
        if (r == null) {
            finish()
            return
        }
        lifecycleScope.launch {
            ReminderScheduler.applySnooze(this@CallActivity, repo, r, minutes)
            finish()
        }
    }

    private fun requestFocus(): Boolean {
        if (focus != null) return true
        val am = getSystemService(AudioManager::class.java)
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setOnAudioFocusChangeListener { change ->
                if (change == AudioManager.AUDIOFOCUS_LOSS ||
                    change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT
                ) runOnUiThread { stopPlayback() }
            }
            .build()
        return if (am.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            focus = req
            true
        } else {
            false
        }
    }

    private fun abandonFocus() {
        focus?.let { getSystemService(AudioManager::class.java).abandonAudioFocusRequest(it) }
        focus = null
    }

    private fun startPlaybackLoop() {
        shouldLoopPlayback = true
        playOnce()
    }

    private fun playOnce() {
        val r = reminder ?: return
        handler.removeCallbacks(repeatRunnable)
        waitingNextRepeat = false
        player.stop()
        tts?.stop()
        playing = false
        note = null

        if (inRealPhoneCall()) {
            shouldLoopPlayback = false
            note = "A phone call is in progress, so audio was not played."
            return
        }
        applyAudioRoute(useSpeaker)
        if (savedVoiceVolume == null) {
            activeGain = applyCallVolume(r.volume)
        }
        if (!requestFocus()) {
            shouldLoopPlayback = false
            note = "Another app is using audio right now. Tap Replay to try again."
            return
        }

        val path = r.recordingPath
        if (path != null && File(path).exists()) {
            playing = true
            player.play(path, useCommunication = true, volume = activeGain) {
                onUtteranceFinished(hadError = false)
            }
        } else if (r.speechText.isNotBlank()) {
            playing = true
            val t = tts ?: TtsManager(this, useCommunication = true).also { tts = it }
            t.speak(r.speechText, r.voiceName, r.speechSpeed, r.speechPitch, activeGain) {
                if (t.failed) {
                    note = "Text-to-speech is not available on this device."
                    onUtteranceFinished(hadError = true)
                } else {
                    onUtteranceFinished(hadError = false)
                }
            }
        } else {
            shouldLoopPlayback = false
            note = if (path != null) "The recorded message file is missing."
            else "This reminder has no message."
            abandonFocus()
        }
    }

    private fun onUtteranceFinished(hadError: Boolean) {
        playing = false
        if (!hadError && phase == Phase.ANSWERED && shouldLoopPlayback && !isFinishing && !isDestroyed) {
            waitingNextRepeat = true
            handler.removeCallbacks(repeatRunnable)
            handler.postDelayed(repeatRunnable, REPEAT_DELAY_MS)
        } else {
            shouldLoopPlayback = false
            waitingNextRepeat = false
            abandonFocus()
        }
    }

    private fun stopPlayback() {
        shouldLoopPlayback = false
        waitingNextRepeat = false
        handler.removeCallbacks(repeatRunnable)
        player.stop()
        tts?.stop()
        playing = false
        abandonFocus()
    }

    private fun stopEverything() {
        stopRinging()
        stopPlayback()
        releaseAudioRoute()
    }

    /** Ends the call. Repeating reminders with remaining occurrences keep their schedule. */
    private fun finishCall(status: String) {
        stopEverything()
        val r = reminder
        if (r == null) {
            finish()
            return
        }
        Notifier.cancel(this, r.id)
        lifecycleScope.launch {
            val now = System.currentTimeMillis()
            val isFinalOccurrence = r.repeatType == Repeat.NEVER ||
                (r.repeatLimit > 0 && r.repeatCount >= r.repeatLimit)
            if (isFinalOccurrence) {
                repo.update(r.copy(status = status, snoozeTriggerAt = null, updatedAt = now))
            } else {
                repo.update(r.copy(snoozeTriggerAt = null, updatedAt = now))
            }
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
    private fun CallContent(is24h: Boolean, defaultSnooze: Int, isMurugar: Boolean) {
        val r = reminder
        var showSnoozeDialog by remember { mutableStateOf(false) }
        val loopActive = playing || waitingNextRepeat

        BackHandler { finishCall(Status.DISMISSED) }
        Column(
            Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 32.dp, vertical = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isMurugar) {
                    MurugarVelBadge(18.dp)
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    stringResource(R.string.app_name),
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                if (phase == Phase.RINGING) "Incoming reminder" else "Reminder",
                fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(36.dp))
            Pulse(active = phase == Phase.RINGING || loopActive, isMurugar = isMurugar)
            Spacer(Modifier.height(36.dp))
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
                if (r.repeatType != Repeat.NEVER && r.repeatLimit > 0) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Repeat ${r.repeatCount}/${r.repeatLimit}",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (r.description.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        r.description, textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (phase == Phase.ANSWERED && loopActive) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (waitingNextRepeat) "Repeating in 3.5s…" else "Repeating until call ends",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            note?.let {
                Spacer(Modifier.height(16.dp))
                Text(it, fontSize = 13.sp, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.weight(1f))

            if (phase == Phase.RINGING || phase == Phase.ANSWERED) {
                AudioRouteSelector(
                    useSpeaker = useSpeaker,
                    onSelect = { setAudioOutput(it) }
                )
                Spacer(Modifier.height(22.dp))
            }

            if (phase == Phase.RINGING) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircleCallButton(
                        iconRes = R.drawable.ic_call_end,
                        contentDescription = "Decline",
                        containerColor = Color(0xFFE51919),
                        size = 68.dp,
                        iconSize = 32.dp,
                        onClick = { finishCall(Status.DISMISSED) }
                    )
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircleCallButton(
                            iconRes = R.drawable.ic_snooze,
                            contentDescription = "Snooze $defaultSnooze minutes",
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            iconTint = MaterialTheme.colorScheme.onSecondaryContainer,
                            size = 54.dp,
                            iconSize = 24.dp,
                            onClick = { snoozeCall(defaultSnooze) }
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "${defaultSnooze}m",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    CircleCallButton(
                        iconRes = R.drawable.ic_call_accept,
                        contentDescription = "Answer",
                        containerColor = Color(0xFF0B9E3A),
                        size = 68.dp,
                        iconSize = 32.dp,
                        onClick = { answer() }
                    )
                }
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = {
                    stopRinging()
                    showSnoozeDialog = true
                }) {
                    Text("More snooze times")
                }
            } else if (phase == Phase.ANSWERED) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (loopActive) {
                        OutlinedButton(
                            onClick = { stopPlayback() }, modifier = Modifier.weight(1f)
                        ) { Text("Stop") }
                    } else {
                        OutlinedButton(
                            onClick = { startPlaybackLoop() }, modifier = Modifier.weight(1f)
                        ) { Text("Replay") }
                    }
                    FilledTonalButton(
                        onClick = { showSnoozeDialog = true }, modifier = Modifier.weight(1f)
                    ) { Text("Snooze") }
                    CircleCallButton(
                        iconRes = R.drawable.ic_call_end,
                        contentDescription = "End call",
                        containerColor = Color(0xFFE51919),
                        size = 56.dp,
                        iconSize = 26.dp,
                        onClick = { finishCall(Status.COMPLETED) }
                    )
                }
            }
        }

        if (showSnoozeDialog && r != null) {
            SnoozeDialog(
                reminderTitle = r.title,
                defaultMinutes = defaultSnooze,
                onDismiss = { showSnoozeDialog = false },
                onSnooze = { mins ->
                    showSnoozeDialog = false
                    snoozeCall(mins)
                }
            )
        }
    }

    @Composable
    private fun CircleCallButton(
        iconRes: Int,
        contentDescription: String,
        containerColor: Color,
        iconTint: Color = Color.White,
        size: Dp,
        iconSize: Dp,
        onClick: () -> Unit
    ) {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = containerColor,
            modifier = Modifier.size(size)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = contentDescription,
                    tint = iconTint,
                    modifier = Modifier.size(iconSize)
                )
            }
        }
    }

    @Composable
    private fun AudioRouteSelector(useSpeaker: Boolean, onSelect: (Boolean) -> Unit) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                AudioRouteOption(
                    label = "Receiver",
                    iconRes = R.drawable.ic_earpiece,
                    selected = !useSpeaker,
                    onClick = { onSelect(false) },
                    modifier = Modifier.weight(1f)
                )
                AudioRouteOption(
                    label = "Speaker",
                    iconRes = R.drawable.ic_speaker,
                    selected = useSpeaker,
                    onClick = { onSelect(true) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }

    @Composable
    private fun AudioRouteOption(
        label: String,
        iconRes: Int,
        selected: Boolean,
        onClick: () -> Unit,
        modifier: Modifier = Modifier
    ) {
        val bg = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
        val fg = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
        Row(
            modifier = modifier
                .clip(RoundedCornerShape(24.dp))
                .background(bg)
                .clickable(onClick = onClick)
                .padding(vertical = 10.dp, horizontal = 12.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = label,
                tint = fg,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                label,
                color = fg,
                fontSize = 14.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
            )
        }
    }

    @Composable
    private fun Pulse(active: Boolean, isMurugar: Boolean) {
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
            if (isMurugar) {
                MurugarMedallion(104.dp)
            } else {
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
}
