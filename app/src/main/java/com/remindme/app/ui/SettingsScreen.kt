package com.remindme.app.ui

import android.app.NotificationManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

@Composable
fun SettingsScreen(vm: MainViewModel) {
    val ctx = LocalContext.current
    val theme by vm.theme.collectAsState()
    val is24h by vm.is24h.collectAsState()
    val snoozeMins by vm.snoozeMinutes.collectAsState()

    // Re-read system state whenever the user comes back from a system settings page.
    var tick by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    val resumeCount = tick // read so this screen recomposes (and re-checks permissions) on resume
    if (resumeCount < 0) return

    val nm = ctx.getSystemService(NotificationManager::class.java)
    val notifOn = nm.areNotificationsEnabled()
    val fullScreenOk = Build.VERSION.SDK_INT < 34 || nm.canUseFullScreenIntent()
    val ignoringBattery = ctx.getSystemService(PowerManager::class.java)
        .isIgnoringBatteryOptimizations(ctx.packageName)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)
    ) {
        Row(
            modifier = Modifier.padding(top = 20.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Settings",
                fontSize = 24.sp,
                fontWeight = FontWeight.SemiBold
            )
            if (theme == AppTheme.MURUGAR) {
                Spacer(Modifier.width(8.dp))
                MurugarVelBadge(20.dp)
            }
        }

        Heading("Theme")
        AppTheme.entries.forEach { t ->
            Row(
                Modifier.fillMaxWidth().clickable { vm.setTheme(t) }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(selected = theme == t, onClick = { vm.setTheme(t) })
                if (t == AppTheme.MURUGAR) {
                    MurugarMedallion(28.dp)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(t.label, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.width(4.dp))
                            MurugarVelBadge(16.dp)
                        }
                        Text(
                            "Obsidian & temple gold with Murugar Vel",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    Text(t.label, modifier = Modifier.weight(1f))
                }
                Spacer(
                    Modifier.size(18.dp).clip(CircleShape)
                        .background(schemeFor(t).primary)
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
        Spacer(Modifier.height(12.dp))

        Heading("Default snooze")
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(5, 10, 15, 30).forEach { m ->
                FilterChip(
                    selected = snoozeMins == m,
                    onClick = { vm.setSnoozeMinutes(m) },
                    label = { Text("$m min") }
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
        Spacer(Modifier.height(12.dp))

        Heading("Time format")
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Use 24-hour time", modifier = Modifier.weight(1f))
            Switch(checked = is24h, onCheckedChange = { vm.set24h(it) })
        }

        Spacer(Modifier.height(12.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
        Spacer(Modifier.height(12.dp))

        Heading("Reliability")
        Text(
            "Reminders use Android's alarm-clock scheduling, which fires on time even in battery " +
                "saver. Android may still stop apps on some phones, so check the items below.",
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        StatusRow(
            "Notifications",
            if (notifOn) "Allowed" else "Blocked — reminders will not show",
            actionLabel = if (notifOn) null else "Open",
        ) {
            ctx.startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
            )
        }
        StatusRow(
            "Full-screen call reminders",
            if (fullScreenOk) "Allowed" else "Not allowed — call reminders will appear as a notification only",
            actionLabel = if (fullScreenOk) null else "Allow"
        ) {
            if (Build.VERSION.SDK_INT >= 34) {
                ctx.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                        Uri.parse("package:${ctx.packageName}")
                    )
                )
            }
        }
        StatusRow(
            "Battery optimisation",
            if (ignoringBattery) "Unrestricted" else "Optimised (some phones may delay reminders)",
            actionLabel = "Review"
        ) {
            ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }

        Spacer(Modifier.height(24.dp))
        Text(
            "OM 1.1.0",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Heading(text: String) {
    Text(
        text,
        modifier = Modifier.padding(bottom = 8.dp),
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        color = MaterialTheme.colorScheme.primary
    )
}

@Composable
private fun StatusRow(
    title: String,
    status: String,
    actionLabel: String?,
    onAction: () -> Unit
) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(status, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (actionLabel != null) TextButton(onClick = onAction) { Text(actionLabel) }
    }
}
