# OM (Android)

Minimal reminder app with an in-app "call reminder": at the scheduled time an incoming-call style
screen appears; answering plays your recorded message or speaks typed text with a chosen TTS voice.
Free and offline. No premium, billing or promo codes.

## Build the APK

### Option A: GitHub Actions (no local setup)
1. Push to GitHub (`main` branch).
2. Open the **Actions** tab or **Releases** page to download `OM.apk` (release) and `OM-debug.apk`.

The release APK is signed with the debug key unless you add repository secrets
`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`. A debug-signed APK installs
fine but should not be published to Play.

### Option B: Android Studio
Open the folder, let it sync, then Build > Build APK(s). (Needs JDK 17, Android SDK 35.)

### Option C: command line
`gradle assembleDebug` (Gradle 8.10+, JDK 17, ANDROID_HOME set). Output: `app/build/outputs/apk/`.

To install: copy the APK to the phone and open it (allow "install unknown apps").

## Version
1.4.0 (versionCode 5), applicationId `com.remindme.app`, minSdk 26, targetSdk 35.

## Permissions
| Permission | Why |
|---|---|
| POST_NOTIFICATIONS | Show reminders (Android 13+) |
| RECORD_AUDIO | Record voice messages |
| MODIFY_AUDIO_SETTINGS | Switch call reminder playback between Receiver (earpiece) and Speaker |
| WAKE_LOCK | Wake the device reliably when a scheduled reminder fires |
| FOREGROUND_SERVICE / FOREGROUND_SERVICE_PHONE_CALL / MANAGE_OWN_CALLS | Keep CallStyle incoming & active call reminders running cleanly over the lock screen |
| USE_FULL_SCREEN_INTENT | Show the call screen over the lock screen (Android 14+ lets the user revoke it; Home & Settings prompt to allow it) |
| RECEIVE_BOOT_COMPLETED | Re-create alarms after reboot, time/zone change, app update |

Alarms use `AlarmManager.setAlarmClock()`, which fires on time in Doze and needs no exact-alarm
permission. Side effect: Android shows an alarm icon in the status bar while a reminder is pending.
Delivery is still not guaranteed on phones with aggressive battery managers; Settings > Reliability
links to the relevant system screens.

## Implemented
- Home (overdue / today / upcoming / completed), Calendar (up to 5 years ahead, dots on days with
  reminders), History (search, status/type/date filters, delete), Settings.
- Create/edit/delete (with confirmation): title, description, date (today/tomorrow/picker, past
  blocked, max +5 years), time (12/24h), repeat (daily/weekly/monthly/yearly), type, per-reminder sound.
- Per-reminder sound: system sounds picker (with built-in preview), imported audio, default;
  falls back to default if the file is gone.
- Voice recording (record/pause/resume/stop/play/re-record/remove) to private M4A files; a file is only
  deleted when no other reminder uses it.
- Typed message with TTS: installed voices listed from the device engine, speed, pitch, preview,
  link to install voice data.
- Call screen: ringing animation, Answer/Dismiss, playback, Replay/Stop, audio focus, muted if a real
  phone call is active, 60 s ring timeout marks it Missed.
- Five themes (Light, Dark, Midnight, Ocean, Sage), persisted.
- Alarms rescheduled after reboot, time or time-zone change, app update.

## Not implemented (deliberately left out or deferred)
- Premium, Play Billing, promo codes (removed at your request).
- "Custom recurring schedule" (only daily/weekly/monthly/yearly).
- A separate recordings library and renaming recordings (each reminder owns its recording).
- Male/female filter for voices (Android does not expose gender; voices are listed by name/locale).
- Foreground service for playback (the call screen plays audio while it is open).
- Database migrations (schema version 1).

## Test checklist (run on a real phone)
1. Normal reminder 2 min ahead fires with notification.
2. Reminder for tomorrow, for next year, and for exactly 5 years ahead; 5 years + 1 day is blocked.
3. Edit title/date/time/sound; old alarm no longer fires, new one does.
4. Record, play, re-record, remove; attach different recordings to two reminders; delete one and
   confirm the other still plays.
5. Typed Voice reminder: preview several voices; tap the notification, message is spoken.
6. Call reminder with screen off and locked: screen appears, Answer plays, Replay/Stop/Done work.
7. Dismiss marks it Dismissed (History); ignoring for 60 s marks it Missed.
8. Switch all five themes; restart app; theme and reminders persist.
9. Reboot the phone; a pending reminder still fires.
10. Deny notification permission: Settings shows "Blocked". Deny mic: recording shows a message.
11. Daily repeating reminder: fires again next day; edit and delete it; no duplicates.
12. Revoke full-screen permission (Android 14+): call reminder shows as a heads-up notification.
