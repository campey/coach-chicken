package com.coachchicken

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.coachchicken.core.ReminderCopy
import com.coachchicken.core.ReminderSlot
import com.coachchicken.core.completedSessionTimes
import com.coachchicken.core.currentStreak
import com.coachchicken.core.nextSlot
import com.coachchicken.core.shouldSend
import kotlinx.datetime.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn

/**
 * Whether reminders are on, kept in the app's private preferences. **On unless the person has turned them off** (or refused
 * the notification permission, which turns them off here too). [askedForPermission] makes sure the permission is only asked for once on its own.
 */
class ReminderSettings(context: Context) {
    private val prefs = context.getSharedPreferences("reminder", Context.MODE_PRIVATE)
    var enabled: Boolean
        get() = prefs.getBoolean("enabled", true)
        set(v) = prefs.edit().putBoolean("enabled", v).apply()
    var askedForPermission: Boolean
        get() = prefs.getBoolean("asked", false)
        set(v) = prefs.edit().putBoolean("asked", v).apply()
}

/**
 * The daily nudges, set with the system alarm clock service rather than a background job: an alarm is allowed to go off
 * while the phone is idle (a background job can be held back for hours until the app is opened).
 */
object Reminders {
    const val CHANNEL_ID = "daily_cluck"
    private const val REQ_NEXT = 100
    private const val REQ_TEST = 101

    fun notificationsAllowed(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun pending(context: Context, request: Int, slot: ReminderSlot, force: Boolean): PendingIntent =
        PendingIntent.getBroadcast(
            context, request, Intent(context, ReminderReceiver::class.java).putExtra("slot", slot.name).putExtra("force", force),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    /** Sets the alarm for the next nudge (morning, midday or streak saver, whichever comes next), or cancels it when reminders are off. */
    fun schedule(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java)
        if (!ReminderSettings(context).enabled) { am.cancel(pending(context, REQ_NEXT, ReminderSlot.MORNING, false)); return }
        val (slot, at) = nextSlot(Clock.System.now(), TimeZone.currentSystemDefault())
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toEpochMilliseconds(), pending(context, REQ_NEXT, slot, false))
    }

    /** A test: one nudge in a minute, whatever today's state, to check that it arrives with the phone locked. */
    fun scheduleTest(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java)
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + 60_000, pending(context, REQ_TEST, ReminderSlot.MIDDAY, true))
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Daily cluck", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "A daily nudge to do your plank"
            })
        }
    }

    /** Shows the nudge for [slot] unless today's plank is done (or the streak saver has no streak to save); [force] skips that check. */
    fun fire(context: Context, slot: ReminderSlot, force: Boolean) {
        val zone = TimeZone.currentSystemDefault()
        val today = Clock.System.todayIn(zone)
        val streak = currentStreak(completedSessionTimes(SessionStore(AndroidFiles(context)).readAll(), zone).keys, today)
        if (!force && !shouldSend(slot, streak)) return
        if (!notificationsAllowed(context)) return
        ensureChannel(context)
        val text = ReminderCopy.pick(slot, streak, today)
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setLargeIcon(chickenHeadBitmap(context, (64 * context.resources.displayMetrics.density).toInt()))
            .setContentTitle(text.title)
            .setContentText(text.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text.body))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        context.getSystemService(NotificationManager::class.java).notify(notificationId(slot), n)
    }

    /** Each slot has its own notification id, so one nudge replaces the last of the same slot and they can be taken down by id. */
    private fun notificationId(slot: ReminderSlot) = slot.ordinal + 1

    /** Takes down any nudges still showing: once today's plank is done they have nothing left to say. */
    fun clearShown(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        ReminderSlot.entries.forEach { nm.cancel(notificationId(it)) }
    }

}

/**
 * The chicken's head on his purple, as a circle: the picture on the right of a notification. (The full-length chicken was
 * drawn into a tall bitmap that the shade cropped, cutting him off.) The head shot is drawn on a 108-unit canvas for an
 * adaptive icon whose visible circle is the middle 72 units, so that part is what fills the bitmap.
 */
internal fun chickenHeadBitmap(context: Context, sizePx: Int): Bitmap? {
    val d = ContextCompat.getDrawable(context, R.drawable.ic_chicken_head) ?: return null
    val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val r = sizePx / 2f
    canvas.clipPath(android.graphics.Path().apply { addCircle(r, r, r, android.graphics.Path.Direction.CW) })
    canvas.drawColor(ContextCompat.getColor(context, R.color.ic_launcher_background))
    val s = sizePx / 72f
    d.setBounds((-18 * s).toInt(), (-18 * s).toInt(), (90 * s).toInt(), (90 * s).toInt())
    d.draw(canvas)
    return bmp
}

/** The alarm going off: show the nudge, then set the next one. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val slot = runCatching { ReminderSlot.valueOf(intent.getStringExtra("slot") ?: "") }.getOrDefault(ReminderSlot.MORNING)
        val force = intent.getBooleanExtra("force", false)
        if (ReminderSettings(context).enabled || force) Reminders.fire(context, slot, force)
        if (!force) Reminders.schedule(context)
    }
}

/** Alarms are forgotten when the phone restarts, the app updates or the clock changes: set the next one again. */
class ReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Reminders.schedule(context)
}
