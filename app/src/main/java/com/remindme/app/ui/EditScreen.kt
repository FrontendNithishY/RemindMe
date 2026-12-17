package com.remindme.app.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.remindme.app.audio.AudioPlayer
import com.remindme.app.audio.Recorder
import com.remindme.app.audio.TtsManager
import com.remindme.app.data.Reminder
import com.remindme.app.data.Repeat
import com.remindme.app.data.Status
import com.remindme.app.data.Type
import com.remindme.app.sched.Notifier
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

private enum class Source { RECORDED, TYPED }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditScreen(
    existing: Reminder?,
    is24h: Boolean,
    onSave: (Reminder, String?, List<String>) -> Unit,
    onCancel: (List<String>) -> Unit,
    onDelete: (Reminder) -> Unit
) {
    val ctx = LocalContext.current
    val zone = remember { ZoneId.systemDefault() }
    val today = remember { LocalDate.now() }
    val maxDate = remember { today.plusYears(5) }

    val initDt = remember {
        existing?.let { LocalDateTime.ofInstant(Instant.ofEpochMilli(it.triggerAt), zone) }
            ?: LocalDateTime.now().plusHours(1).withMinute(0).withSecond(0).withNano(0)
    }

    var title by remember { mutableStateOf(existing?.title ?: "") }
    var desc by remember { mutableStateOf(existing?.description ?: "") }
    var date by remember { mutableStateOf(initDt.toLocalDate()) }
    var hour by remember { mutableIntStateOf(initDt.hour) }
    var minute by remember { mutableIntStateOf(initDt.minute) }
    var type by remember { mutableStateOf(existing?.type ?: Type.NORMAL) }
    var repeat by remember { mutableStateOf(existing?.repeatType ?: Repeat.NEVER) }
    var repeatLimit by remember { mutableIntStateOf(existing?.repeatLimit ?: 0) }
    var customRepeatMode by remember {
        mutableStateOf((existing?.repeatLimit ?: 0) > 0 && existing?.repeatLimit !in listOf(2, 3, 5, 10))
    }
    var customRepeatText by remember {
        mutableStateOf(
            if ((existing?.repeatLimit ?: 0) > 0 && existing?.repeatLimit !in listOf(2, 3, 5, 10))
                existing!!.repeatLimit.toString()
            else ""
        )
    }
    var ringtoneUri by remember { mutableStateOf(existing?.ringtoneUri) }
    var recordingPath by remember { mutableStateOf(existing?.recordingPath) }
    var source by remember {
        mutableStateOf(
            if (existing != null && existing.recordingPath == null && existing.speechText.isNotBlank())
                Source.TYPED else Source.RECORDED
        )
    }
    var speechText by remember { mutableStateOf(existing?.speechText ?: "") }
    var voiceName by remember { mutableStateOf(existing?.voiceName) }
    var speechLang by remember { mutableStateOf(existing?.speechLang) }
    var speed by remember { mutableFloatStateOf(existing?.speechSpeed ?: 1f) }
    var pitch by remember { mutableFloatStateOf(existing?.speechPitch ?: 1f) }
    var volume by remember { mutableFloatStateOf((existing?.volume ?: 1f).coerceIn(0.1f, 1f)) }

    var error by remember { mutableStateOf<String?>(null) }
    var showDate by remember { mutableStateOf(false) }
    var showTime by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }
    var showVoices by remember { mutableStateOf(false) }

    // Recordings made during this editing session; the ViewModel deletes the unused ones.
    val drafts = remember { mutableStateListOf<String>() }
    val recorder = remember { Recorder(ctx) }
    val player = remember { AudioPlayer() }
    val tts = remember { TtsManager(ctx) }
    var previewTone by remember { mutableStateOf<Ringtone?>(null) }
    var recState by remember { mutableIntStateOf(0) } // 0 idle, 1 recording, 2 paused
    var seconds by remember { mutableIntStateOf(0) }
    var playingRec by remember { mutableStateOf(false) }
    var voices by remember { mutableStateOf<List<Voice>>(emptyList()) }
    var ttsFailed by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            recorder.cancel()
            player.stop()
            tts.shutdown()
            runCatching { previewTone?.stop() }
        }
    }
    LaunchedEffect(recState) {
        while (recState == 1) {
            delay(1000)
            seconds++
        }
    }
    LaunchedEffect(Unit) {
        while (!tts.ready && !tts.failed) delay(200)
        ttsFailed = tts.failed
        voices = tts.voices().filter {
            !it.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
        }
    }

    fun startRecording() {
        player.stop()
        playingRec = false
        try {
            recorder.start()
            recState = 1
            seconds = 0
            error = null
        } catch (e: Exception) {
            recState = 0
            error = "Could not start recording."
        }
    }

    fun stopRecording() {
        val f = recorder.stop()
        recState = 0
        if (f == null) {
            error = "Recording was too short. Try again."
        } else {
            drafts.add(f.absolutePath)
            recordingPath = f.absolutePath
            error = null
        }
    }

    val micPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startRecording() else error = "Microphone permission is needed to record."
    }

    fun requestRecording() {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO)
            == PackageManager.PERMISSION_GRANTED
        ) startRecording() else micPermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    val ringtonePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val u = res.data?.let {
                IntentCompat.getParcelableExtra(
                    it, RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java
                )
            }
            ringtoneUri = u?.toString() // null (silent / default) falls back to the default sound
        }
    }
    val audioImport = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                ctx.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            ringtoneUri = uri.toString()
        }
    }

    val cancel = { onCancel(drafts.toList()) }
    BackHandler(onBack = cancel)

    fun trySave() {
        if (title.isBlank()) {
            error = "Enter a title."
            return
        }
        val trigger = LocalDateTime.of(date, LocalTime.of(hour, minute))
            .atZone(zone).toInstant().toEpochMilli()
        if (trigger <= System.currentTimeMillis()) {
            error = "Choose a date and time in the future."
            return
        }
        if (date.isAfter(maxDate)) {
            error = "Reminders can be scheduled up to five years ahead."
            return
        }
        val finalRepeatLimit = if (repeat == Repeat.NEVER) {
            0
        } else if (customRepeatMode) {
            val parsed = customRepeatText.toIntOrNull()
            if (parsed == null || parsed <= 0) {
                error = "Enter a repeat count of 1 or more, or select Forever."
                return
            }
            parsed.coerceIn(1, 999)
        } else {
            repeatLimit
        }
        if (recState != 0) stopRecording()
        val isMessage = type != Type.NORMAL
        if (isMessage && source == Source.RECORDED && recordingPath == null) {
            error = "Record a message, or switch to typed text."
            return
        }
        if (isMessage && source == Source.TYPED && speechText.isBlank()) {
            error = "Type the message to be spoken."
            return
        }
        val finalRecording = if (isMessage && source == Source.RECORDED) recordingPath else null
        val finalRepeatCount = if (
            existing == null ||
            existing.repeatType != repeat ||
            existing.status != Status.ACTIVE ||
            (finalRepeatLimit in 1..existing.repeatCount)
        ) 0 else existing.repeatCount

        val base = existing ?: Reminder(title = "", triggerAt = 0)
        val r = base.copy(
            title = title.trim(),
            description = desc.trim(),
            triggerAt = trigger,
            type = type,
            ringtoneUri = ringtoneUri,
            recordingPath = finalRecording,
            speechText = speechText.trim(),
            voiceName = voiceName,
            speechLang = speechLang,
            speechSpeed = speed,
            speechPitch = pitch,
            volume = volume,
            repeatType = repeat,
            repeatLimit = finalRepeatLimit,
            repeatCount = finalRepeatCount,
            snoozeTriggerAt = null,
            status = Status.ACTIVE
        )
        onSave(r, existing?.recordingPath, drafts.toList())
    }

    Column(
        Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = cancel) { Text("Cancel") }
            Text(
                if (existing == null) "New reminder" else "Edit reminder",
                modifier = Modifier.weight(1f),
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            TextButton(onClick = { trySave() }) { Text("Save") }
        }

        if (existing != null && existing.isSnoozed()) {
            existing.snoozeTriggerAt?.let { snoozeAt ->
                Text(
                    "Snoozed until ${fmtDate(snoozeAt)} · ${fmtTime(snoozeAt, is24h)}",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 4.dp, bottom = 4.dp)
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = title, onValueChange = { title = it },
            modifier = Modifier.fillMaxWidth(), label = { Text("Title") }, singleLine = true
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = desc, onValueChange = { desc = it },
            modifier = Modifier.fillMaxWidth(), label = { Text("Description (optional)") },
            minLines = 2
        )

        Label("Date")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(date == today, { date = today }, { Text("Today") })
            FilterChip(date == today.plusDays(1), { date = today.plusDays(1) }, { Text("Tomorrow") })
        }
        OutlinedButton(onClick = { showDate = true }, modifier = Modifier.fillMaxWidth()) {
            Text(date.format(DateTimeFormatter.ofPattern("EEE, d MMM yyyy")))
        }

        Label("Time")
        OutlinedButton(onClick = { showTime = true }, modifier = Modifier.fillMaxWidth()) {
            Text(
                LocalTime.of(hour, minute)
                    .format(DateTimeFormatter.ofPattern(if (is24h) "HH:mm" else "h:mm a"))
            )
        }

        Label("Repeat")
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                Repeat.NEVER to "Never", Repeat.DAILY to "Daily", Repeat.WEEKLY to "Weekly",
                Repeat.MONTHLY to "Monthly", Repeat.YEARLY to "Yearly"
            ).forEach { (k, v) -> FilterChip(repeat == k, { repeat = k }, { Text(v) }) }
        }

        if (repeat != Repeat.NEVER) {
            Label("Number of repeats")
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = !customRepeatMode && repeatLimit == 0,
                    onClick = { customRepeatMode = false; repeatLimit = 0 },
                    label = { Text("Forever") }
                )
                listOf(2, 3, 5, 10).forEach { n ->
                    FilterChip(
                        selected = !customRepeatMode && repeatLimit == n,
                        onClick = { customRepeatMode = false; repeatLimit = n },
                        label = { Text("${n}×") }
                    )
                }
                FilterChip(
                    selected = customRepeatMode,
                    onClick = {
                        customRepeatMode = true
                        if (customRepeatText.isBlank()) {
                            val seed = if (repeatLimit > 0) repeatLimit else 4
                            customRepeatText = seed.toString()
                            repeatLimit = seed
                        }
                    },
                    label = { Text("Custom") }
                )
            }
            if (customRepeatMode) {
                Spacer(Modifier.height(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(onClick = {
                        val next = ((customRepeatText.toIntOrNull() ?: 2) - 1).coerceIn(1, 999)
                        customRepeatText = next.toString()
                        repeatLimit = next
                    }) { Text("−") }
                    OutlinedTextField(
                        value = customRepeatText,
                        onValueChange = { s ->
                            val digits = s.filter { it.isDigit() }.take(3)
                            customRepeatText = digits
                            digits.toIntOrNull()?.let { if (it > 0) repeatLimit = it }
                        },
                        modifier = Modifier.width(100.dp),
                        singleLine = true,
                        label = { Text("Times") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                    OutlinedButton(onClick = {
                        val next = ((customRepeatText.toIntOrNull() ?: 1) + 1).coerceIn(1, 999)
                        customRepeatText = next.toString()
                        repeatLimit = next
                    }) { Text("+") }
                }
            }
            val effectivePreview = if (customRepeatMode) (customRepeatText.toIntOrNull() ?: 0) else repeatLimit
            val progressNote = if (existing != null && existing.repeatType == repeat && existing.repeatCount > 0) {
                " (${existing.repeatCount} completed)"
            } else ""
            Text(
                if (effectivePreview <= 0 && !customRepeatMode) "Repeats indefinitely$progressNote"
                else if (effectivePreview > 0) "Triggers $effectivePreview time${if (effectivePreview == 1) "" else "s"} total$progressNote"
                else "Enter how many times to trigger (1 - 999)",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        Label("Type")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(Type.NORMAL to "Notification", Type.VOICE to "Voice", Type.CALL to "Call")
                .forEach { (k, v) -> FilterChip(type == k, { type = k }, { Text(v) }) }
        }
        Text(
            when (type) {
                Type.CALL -> "Shows an incoming-call style screen. Answer to hear your message. " +
                    "This is an in-app screen, not a real phone call."
                Type.VOICE -> "A notification that plays your message when you tap it."
                else -> "A standard notification."
            },
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp)
        )
        if (type == Type.CALL) {
            LockScreenCallBanner(modifier = Modifier.padding(top = 8.dp))
        }

        Label("Sound")
        val ringLabel = remember(ringtoneUri) {
            val u = ringtoneUri
            if (u == null) "Default"
            else runCatching { RingtoneManager.getRingtone(ctx, Uri.parse(u)).getTitle(ctx) }
                .getOrNull() ?: "Custom sound"
        }
        val ringMissing = ringtoneUri != null && Notifier.usableUri(ctx, ringtoneUri) == null
        Text(
            if (ringMissing) "$ringLabel (unavailable — default will be used)" else ringLabel,
            modifier = Modifier.padding(bottom = 4.dp)
        )
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(onClick = {
                val i = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                    putExtra(
                        RingtoneManager.EXTRA_RINGTONE_TYPE,
                        RingtoneManager.TYPE_NOTIFICATION or RingtoneManager.TYPE_ALARM
                    )
                    putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                    putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                    putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Reminder sound")
                    putExtra(
                        RingtoneManager.EXTRA_RINGTONE_EXISTING_URI,
                        ringtoneUri?.let { Uri.parse(it) }
                    )
                }
                ringtonePicker.launch(i)
            }) { Text("System sounds") }
            OutlinedButton(onClick = { audioImport.launch(arrayOf("audio/*")) }) {
                Text("Import audio")
            }
            OutlinedButton(onClick = {
                val playing = previewTone
                if (playing != null) {
                    runCatching { playing.stop() }
                    previewTone = null
                } else {
                    val uri = Notifier.usableUri(ctx, ringtoneUri)
                        ?: android.provider.Settings.System.DEFAULT_NOTIFICATION_URI
                    previewTone = RingtoneManager.getRingtone(ctx, uri)?.also {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) it.volume = volume
                        it.play()
                    }
                }
            }) { Text(if (previewTone != null) "Stop preview" else "Preview") }
            if (ringtoneUri != null) {
                TextButton(onClick = { ringtoneUri = null }) { Text("Use default") }
            }
        }

        Label("Volume")
        Text("${(volume * 100).roundToInt()}%", fontSize = 13.sp)
        Slider(
            value = volume,
            onValueChange = {
                volume = it
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    runCatching { previewTone?.volume = it }
                }
            },
            valueRange = 0.1f..1.0f
        )
        if (type == Type.NORMAL) {
            Text(
                "Applies to sound preview; normal notifications follow device notification volume.",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (type != Type.NORMAL) {
            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
            Label("Message")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(source == Source.RECORDED, { source = Source.RECORDED }, { Text("My recording") })
                FilterChip(source == Source.TYPED, { source = Source.TYPED }, { Text("Typed text") })
            }

            if (source == Source.RECORDED) {
                Spacer(Modifier.height(8.dp))
                val hasFile = recordingPath != null && java.io.File(recordingPath!!).exists()
                Text(
                    when {
                        recState == 1 -> "Recording… ${seconds / 60}:${"%02d".format(seconds % 60)}"
                        recState == 2 -> "Paused"
                        hasFile -> "Recording attached"
                        recordingPath != null -> "Recording file is missing — record again"
                        else -> "No recording yet"
                    }
                )
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    when (recState) {
                        0 -> {
                            Button(onClick = { requestRecording() }) {
                                Text(if (recordingPath == null) "Record" else "Re-record")
                            }
                            if (hasFile) {
                                OutlinedButton(onClick = {
                                    if (playingRec) {
                                        player.stop()
                                        playingRec = false
                                    } else {
                                        playingRec = true
                                        player.play(recordingPath!!, volume = volume) { playingRec = false }
                                    }
                                }) { Text(if (playingRec) "Stop" else "Play") }
                            }
                            if (recordingPath != null) {
                                TextButton(onClick = {
                                    player.stop()
                                    playingRec = false
                                    recordingPath = null
                                }) { Text("Remove") }
                            }
                        }
                        1 -> {
                            OutlinedButton(onClick = { recorder.pause(); recState = 2 }) { Text("Pause") }
                            Button(onClick = { stopRecording() }) { Text("Stop") }
                        }
                        else -> {
                            OutlinedButton(onClick = { recorder.resume(); recState = 1 }) { Text("Resume") }
                            Button(onClick = { stopRecording() }) { Text("Stop") }
                        }
                    }
                }
            } else {
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = speechText, onValueChange = { speechText = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Message to speak") }, minLines = 3
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Voice: " + (voices.firstOrNull { it.name == voiceName }
                        ?.let { "${it.locale.displayName} · ${it.name}" } ?: "Engine default"),
                    fontSize = 14.sp
                )
                if (ttsFailed || voices.isEmpty()) {
                    Text(
                        if (ttsFailed) "No text-to-speech engine is available on this device."
                        else "No installed voices found. You may need to install voice data.",
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(onClick = { showVoices = true }, enabled = voices.isNotEmpty()) {
                        Text("Choose voice")
                    }
                    Button(onClick = {
                        tts.speak(
                            speechText.ifBlank { "This is how your reminder will sound." },
                            voiceName, speed, pitch, volume
                        ) {}
                    }) { Text("Preview voice") }
                    TextButton(onClick = {
                        try {
                            ctx.startActivity(
                                Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        } catch (e: Exception) {
                            error = "Could not open voice data settings on this device."
                        }
                    }) { Text("Install voice data") }
                }
                Text("Speed ${"%.1f".format(speed)}×", fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                Slider(value = speed, onValueChange = { speed = it }, valueRange = 0.5f..2f)
                Text("Pitch ${"%.1f".format(pitch)}", fontSize = 13.sp)
                Slider(value = pitch, onValueChange = { pitch = it }, valueRange = 0.5f..2f)
            }
        }

        error?.let {
            Text(
                it, color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 16.dp)
            )
        }

        Spacer(Modifier.height(24.dp))
        Button(onClick = { trySave() }, modifier = Modifier.fillMaxWidth()) {
            Text(if (existing == null) "Save reminder" else "Save changes")
        }
        if (existing != null) {
            TextButton(
                onClick = { showDelete = true },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Delete reminder", color = MaterialTheme.colorScheme.error) }
        }
        Spacer(Modifier.height(32.dp))
    }

    if (showDate) {
        val initial = if (date.isBefore(today)) today else date
        val state = rememberDatePickerState(
            initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            yearRange = today.year..maxDate.year,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                    val d = Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate()
                    return !d.isBefore(today) && !d.isAfter(maxDate)
                }

                override fun isSelectableYear(year: Int) = year in today.year..maxDate.year
            }
        )
        DatePickerDialog(
            onDismissRequest = { showDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let {
                        date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()
                    }
                    showDate = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showDate = false }) { Text("Cancel") } }
        ) { DatePicker(state = state) }
    }

    if (showTime) {
        val state = rememberTimePickerState(hour, minute, is24h)
        AlertDialog(
            onDismissRequest = { showTime = false },
            confirmButton = {
                TextButton(onClick = {
                    hour = state.hour
                    minute = state.minute
                    showTime = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showTime = false }) { Text("Cancel") } },
            text = { TimePicker(state = state) }
        )
    }

    if (showVoices) {
        AlertDialog(
            onDismissRequest = { showVoices = false },
            confirmButton = { TextButton(onClick = { showVoices = false }) { Text("Close") } },
            title = { Text("Choose voice") },
            text = {
                LazyColumn(Modifier.heightIn(max = 400.dp)) {
                    item {
                        VoiceRow("Engine default", voiceName == null) {
                            voiceName = null
                            speechLang = null
                            showVoices = false
                        }
                    }
                    items(voices.size) { i ->
                        val v = voices[i]
                        VoiceRow("${v.locale.displayName} · ${v.name}", v.name == voiceName) {
                            voiceName = v.name
                            speechLang = v.locale.toLanguageTag()
                            showVoices = false
                        }
                    }
                }
            }
        )
    }

    if (showDelete && existing != null) {
        AlertDialog(
            onDismissRequest = { showDelete = false },
            title = { Text("Delete reminder?") },
            text = { Text("\"${existing.title}\" will be permanently deleted.") },
            confirmButton = {
                TextButton(onClick = {
                    showDelete = false
                    onDelete(existing)
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { showDelete = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun Label(text: String) {
    Text(
        text,
        modifier = Modifier.padding(top = 20.dp, bottom = 6.dp),
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        color = MaterialTheme.colorScheme.primary
    )
}

@Composable
private fun VoiceRow(text: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp),
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
    )
}
