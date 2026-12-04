package com.example.mindnotes2

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import com.example.mindnotes2.data.local.AppDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Centralized helper for reminder notifications and exact alarms.
 */
object ReminderScheduler {

    const val CHANNEL_ID = "mindnotes_reminders"
    const val EXTRA_NOTE_ID = "extra_note_id"
    const val EXTRA_TITLE = "extra_title"
    const val EXTRA_CONTENT = "extra_content"
    const val EXTRA_OPEN_NOTE_ID = "extra_open_note_id"
    const val ACTION_SNOOZE_10M = "com.example.mindnotes2.ACTION_SNOOZE_10M"
    const val EXTRA_OPEN_RESCHEDULE_DIALOG = "extra_open_reschedule_dialog"

    // The low 30 bits hold the note id and the two high bits select the intent kind.
    // This gives each intent type its own non-overlapping request-code range, so a
    // snooze/reschedule intent can never overwrite an unrelated notification intent.
    private const val REQUEST_CODE_NOTE_MASK = 0x3FFFFFFF
    private const val REQUEST_CODE_CONTENT = 0x00000000
    private const val REQUEST_CODE_SNOOZE = 0x40000000
    private const val REQUEST_CODE_RESCHEDULE = Int.MIN_VALUE // 0x80000000

    fun contentRequestCode(noteId: Long): Int =
        REQUEST_CODE_CONTENT or (noteId.toInt() and REQUEST_CODE_NOTE_MASK)

    fun snoozeRequestCode(noteId: Long): Int =
        REQUEST_CODE_SNOOZE or (noteId.toInt() and REQUEST_CODE_NOTE_MASK)

    fun rescheduleRequestCode(noteId: Long): Int =
        REQUEST_CODE_RESCHEDULE or (noteId.toInt() and REQUEST_CODE_NOTE_MASK)

    private val reminderFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    /**
     * Notification-specific preview formatting with support for the "-- " shorthand.
     */
    private fun formatChecklistPreview(text: String): String =
        text.lines().joinToString("\n") { line ->
            when {
                line.startsWith("- [ ] ") || line.startsWith("-- ") || line.startsWith("☐ ") ->
                    "\u2610 " + line.removePrefix("- [ ] ").removePrefix("-- ").removePrefix("☐ ")
                line.startsWith("- [x] ") || line.startsWith("- [X] ") ->
                    "\u2611 " + line.removePrefix("- [x] ").removePrefix("- [X] ")
                else -> line
            }
        }

    /**
     * Creates the high-importance notification channel used by all reminders.
     * Safe to call multiple times; Android keeps the existing channel configuration.
     */
    fun createNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return

        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val channel = NotificationChannel(
            CHANNEL_ID,
            "Нагадування MindNotes",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Нагадування про нотатки та заплановані справи"
            enableVibration(true)
            val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            setSound(soundUri, audioAttributes)
        }

        notificationManager.createNotificationChannel(channel)
    }

    /**
     * Schedules a reminder alarm for the supplied note id.
     * Invalid or past datetimes are ignored.
     */
    fun scheduleReminder(
        context: Context,
        noteId: Long,
        title: String,
        content: String,
        reminderDatetime: String
    ) {
        val triggerAtMillis = try {
            LocalDateTime.parse(reminderDatetime, reminderFormatter)
                .atZone(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
        } catch (_: Exception) {
            return
        }

        if (triggerAtMillis <= System.currentTimeMillis()) return

        val intent = Intent(context, ReminderReceiver::class.java).apply {
            putExtra(EXTRA_NOTE_ID, noteId)
            putExtra(EXTRA_TITLE, title)
            putExtra(EXTRA_CONTENT, formatChecklistPreview(content))
        }

        val pendingIntent = PendingIntent.getBroadcast(
            context,
            noteId.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val canScheduleExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            alarmManager.canScheduleExactAlarms()

        if (canScheduleExact) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerAtMillis,
                        pendingIntent
                    )
                } else {
                    alarmManager.setExact(
                        AlarmManager.RTC_WAKEUP,
                        triggerAtMillis,
                        pendingIntent
                    )
                }
                return
            } catch (_: SecurityException) {
                // Exact alarms may be restricted even when canScheduleExactAlarms()
                // reports otherwise. Fall through to the inexact variant.
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerAtMillis,
                pendingIntent
            )
        } else {
            alarmManager.set(
                AlarmManager.RTC_WAKEUP,
                triggerAtMillis,
                pendingIntent
            )
        }
    }

    /**
     * Cancels the alarm associated with [noteId] (if any).
     */
    fun cancelReminder(context: Context, noteId: Long) {
        val intent = Intent(context, ReminderReceiver::class.java)
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            noteId.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.cancel(pendingIntent)
        pendingIntent.cancel()
    }
}

/**
 * Receives a scheduled reminder and posts a high-priority notification.
 */
class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        if (intent?.action == ReminderScheduler.ACTION_SNOOZE_10M) {
            val appContext = context?.applicationContext ?: return
            val noteId = intent.getLongExtra(ReminderScheduler.EXTRA_NOTE_ID, 0L)
            val title = intent.getStringExtra(ReminderScheduler.EXTRA_TITLE).orEmpty()
            val content = intent.getStringExtra(ReminderScheduler.EXTRA_CONTENT).orEmpty()

            val notificationManager =
                appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.cancel(noteId.toInt())

            val newDatetime = LocalDateTime.now()
                .plusMinutes(10)
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
            val pendingResult = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val noteDao = AppDatabase.getInstance(appContext).noteDao()
                    val note = noteDao.getNoteById(noteId) ?: return@launch
                    noteDao.update(
                        note.copy(
                            hasReminder = true,
                            reminderDatetime = newDatetime
                        )
                    )
                    ReminderScheduler.scheduleReminder(
                        context = appContext,
                        noteId = noteId,
                        title = title,
                        content = content,
                        reminderDatetime = newDatetime
                    )
                } finally {
                    pendingResult.finish()
                }
            }
            return
        }

        val appContext = context?.applicationContext ?: return
        ReminderScheduler.createNotificationChannel(appContext)

        val noteId = intent?.getLongExtra(ReminderScheduler.EXTRA_NOTE_ID, 0L) ?: 0L
        val title = intent?.getStringExtra(ReminderScheduler.EXTRA_TITLE).orEmpty()
        val content = formatChecklistPreview(
            intent?.getStringExtra(ReminderScheduler.EXTRA_CONTENT).orEmpty()
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            appContext.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val contentIntent = PendingIntent.getActivity(
            appContext,
            ReminderScheduler.contentRequestCode(noteId),
            Intent(appContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(ReminderScheduler.EXTRA_NOTE_ID, noteId)
                putExtra(ReminderScheduler.EXTRA_OPEN_NOTE_ID, noteId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val snoozeIntent = Intent(appContext, ReminderReceiver::class.java).apply {
            action = ReminderScheduler.ACTION_SNOOZE_10M
            putExtra(ReminderScheduler.EXTRA_NOTE_ID, noteId)
            putExtra(ReminderScheduler.EXTRA_TITLE, title)
            putExtra(ReminderScheduler.EXTRA_CONTENT, content)
        }
        val snoozePendingIntent = PendingIntent.getBroadcast(
            appContext,
            ReminderScheduler.snoozeRequestCode(noteId),
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val rescheduleIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(ReminderScheduler.EXTRA_OPEN_NOTE_ID, noteId)
            putExtra(ReminderScheduler.EXTRA_OPEN_RESCHEDULE_DIALOG, true)
        }
        val reschedulePendingIntent = PendingIntent.getActivity(
            appContext,
            ReminderScheduler.rescheduleRequestCode(noteId),
            rescheduleIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val preview = content.ifBlank { title }.take(180)

        val notification = NotificationCompat.Builder(appContext, ReminderScheduler.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title.ifBlank { "Нагадування MindNotes" })
            .setContentText(preview)
            .setStyle(NotificationCompat.BigTextStyle().bigText(content))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .addAction(
                android.R.drawable.ic_menu_recent_history,
                "+10 хв",
                snoozePendingIntent
            )
            .addAction(
                android.R.drawable.ic_menu_edit,
                "Інший час",
                reschedulePendingIntent
            )
            .build()

        val notificationManager =
            appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.notify(noteId.toInt(), notification)
    }
}

/**
 * Re-schedules all stored reminders after the device reboots.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        val appContext = context?.applicationContext ?: return

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val notes = AppDatabase.getInstance(appContext).noteDao().getAllNotes().first()
                notes.forEach { note ->
                    val reminderDatetime = note.reminderDatetime
                    if (note.hasReminder && !reminderDatetime.isNullOrBlank()) {
                        ReminderScheduler.scheduleReminder(
                            context = appContext,
                            noteId = note.id,
                            title = note.title,
                            content = note.structuredContent.ifBlank { note.rawText },
                            reminderDatetime = reminderDatetime
                        )
                    }
                }
            } catch (_: Exception) {
                // Nothing else to do after a failed reschedule attempt.
            } finally {
                pendingResult.finish()
            }
        }
    }
}
