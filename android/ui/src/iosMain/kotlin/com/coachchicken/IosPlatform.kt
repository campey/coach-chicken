package com.coachchicken

import com.coachchicken.core.ReminderCopy
import com.coachchicken.core.ReminderSlot
import com.coachchicken.core.completedSessionTimes
import com.coachchicken.core.currentStreak
import com.coachchicken.core.shouldSend
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import kotlinx.datetime.Clock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.todayIn
import platform.AVFAudio.AVAudioPlayer
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryAmbient
import platform.AVFAudio.setActive
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSBundle
import platform.Foundation.NSData
import platform.Foundation.NSDateComponents
import platform.Foundation.NSFileManager
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUserDefaults
import platform.Foundation.NSUserDomainMask
import platform.Foundation.create
import platform.Foundation.stringWithContentsOfFile
import platform.Foundation.writeToFile
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNAuthorizationStatusAuthorized
import platform.UserNotifications.UNAuthorizationStatusProvisional
import platform.UserNotifications.UNCalendarNotificationTrigger
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNNotificationSound
import platform.UserNotifications.UNTimeIntervalNotificationTrigger
import platform.UserNotifications.UNUserNotificationCenter
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.posix.memcpy

/** The app's private files on iOS: its Application Support folder (backed up by iCloud with the phone). */
class IosFiles : TextFiles {
    private val root: String = (NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true).first() as String) + "/AuraFarm"

    private fun full(path: String) = "$root/$path"

    @OptIn(ExperimentalForeignApi::class)
    private fun ensureFolderOf(path: String) {
        val folder = full(path).substringBeforeLast('/')
        NSFileManager.defaultManager.createDirectoryAtPath(folder, withIntermediateDirectories = true, attributes = null, error = null)
    }

    @OptIn(ExperimentalForeignApi::class)
    override fun read(path: String): String? = NSString.stringWithContentsOfFile(full(path), encoding = NSUTF8StringEncoding, error = null)

    @OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
    override fun write(path: String, text: String) {
        ensureFolderOf(path)
        NSString.create(string = text).writeToFile(full(path), atomically = true, encoding = NSUTF8StringEncoding, error = null)
    }

    override fun append(path: String, text: String) = write(path, (read(path) ?: "") + text) // the files are small

    @OptIn(ExperimentalForeignApi::class)
    override fun list(dir: String): List<String> =
        NSFileManager.defaultManager.contentsOfDirectoryAtPath(full(dir), error = null)?.map { it as String }?.sorted() ?: emptyList()
}

/** The chicken's sounds through AVAudioPlayer, from the same WAV files as Android (bundled into the app). Fails silently. */
@OptIn(ExperimentalForeignApi::class)
class IosSounds : Sounds {
    init {
        AVAudioSession.sharedInstance().setCategory(AVAudioSessionCategoryAmbient, error = null) // mixes with music, honours the mute switch
        AVAudioSession.sharedInstance().setActive(true, error = null)
    }

    private fun player(name: String, loop: Boolean = false, volume: Float = 1f): AVAudioPlayer? {
        val url = NSBundle.mainBundle.URLForResource(name, withExtension = "wav") ?: return null
        return AVAudioPlayer(contentsOfURL = url, error = null).apply {
            numberOfLoops = if (loop) -1 else 0
            this.volume = volume
            prepareToPlay()
        }
    }

    private val quiet = player("cluck_quiet_loop", loop = true, volume = 0.5f)
    private val loud = player("cluck_loud")
    private val squawk = player("squawk")
    private val warning = player("bwaaak")

    private fun AVAudioPlayer?.restart() { this?.currentTime = 0.0; this?.play() }

    override fun startQuietLoop() = quiet.restart()
    override fun stopQuietLoop() { quiet?.stop() }
    override fun loudCluck() = loud.restart()
    override fun squawk() = squawk.restart()
    override fun startWarning() = warning.restart()
    override fun stopWarning() { warning?.stop() }
    override fun release() { listOf(quiet, loud, squawk, warning).forEach { it?.stop() } }
}

/**
 * Reminders as iOS local notifications. iOS doesn't wake an app to decide whether to nudge, so the next two days of slots are
 * scheduled ahead whenever the app opens or a plank counts, with the same rules as Android (shouldSend, ReminderCopy):
 * today's are skipped once today's plank is in, and the streak saver only when there is a streak to save.
 */
class IosReminders(private val files: TextFiles) : ReminderHost {
    private val defaults = NSUserDefaults.standardUserDefaults
    private val center get() = UNUserNotificationCenter.currentNotificationCenter()
    private var allowed = false

    init { refreshAllowed() }

    private fun refreshAllowed() {
        center.getNotificationSettingsWithCompletionHandler { s ->
            val ok = s?.authorizationStatus == UNAuthorizationStatusAuthorized || s?.authorizationStatus == UNAuthorizationStatusProvisional
            dispatch_async(dispatch_get_main_queue()) { allowed = ok }
        }
    }

    override var enabled: Boolean
        get() = if (defaults.objectForKey("reminders.enabled") == null) true else defaults.boolForKey("reminders.enabled")
        set(v) = defaults.setBool(v, forKey = "reminders.enabled")

    override var askedForPermission: Boolean
        get() = defaults.boolForKey("reminders.asked")
        set(v) = defaults.setBool(v, forKey = "reminders.asked")

    override fun notificationsAllowed(): Boolean = allowed

    override fun askPermission(onResult: (Boolean) -> Unit) {
        center.requestAuthorizationWithOptions(UNAuthorizationOptionAlert or UNAuthorizationOptionSound) { granted, _ ->
            dispatch_async(dispatch_get_main_queue()) { allowed = granted; onResult(granted) }
        }
    }

    override fun schedule() {
        center.removeAllPendingNotificationRequests()
        if (!enabled) return
        val zone = TimeZone.currentSystemDefault()
        val today = Clock.System.todayIn(zone)
        val done = completedSessionTimes(SessionStore(files).readAll(), zone)
        val streak = currentStreak(done.keys, today)
        val now = Clock.System.now()
        for (dayOffset in 0..1) {
            val date = today.plus(dayOffset, DateTimeUnit.DAY)
            // tomorrow, today's plank hasn't happened yet: judge it as not done (the streak carries over if it's done today)
            val dayStreak = if (dayOffset == 0) streak else streak.copy(doneToday = false)
            for (slot in ReminderSlot.entries) {
                val at = LocalDateTime(date, slot.time)
                if (at.toInstant(zone) <= now || !shouldSend(slot, dayStreak)) continue
                val text = ReminderCopy.pick(slot, dayStreak, date)
                val content = UNMutableNotificationContent().apply {
                    setTitle(text.title)
                    setBody(text.body)
                    setSound(UNNotificationSound.defaultSound())
                }
                val when_ = NSDateComponents().apply { year = at.year.convert(); month = at.monthNumber.convert(); day = at.dayOfMonth.convert(); hour = at.hour.convert(); minute = at.minute.convert() }
                val trigger = UNCalendarNotificationTrigger.triggerWithDateMatchingComponents(when_, repeats = false)
                center.addNotificationRequest(UNNotificationRequest.requestWithIdentifier("${date}-${slot.name}", content, trigger), withCompletionHandler = null)
            }
        }
    }

    override fun scheduleTest() {
        val text = ReminderCopy.pick(ReminderSlot.MIDDAY, currentStreak(emptySet(), Clock.System.todayIn(TimeZone.currentSystemDefault())), Clock.System.todayIn(TimeZone.currentSystemDefault()))
        val content = UNMutableNotificationContent().apply { setTitle(text.title); setBody(text.body); setSound(UNNotificationSound.defaultSound()) }
        val trigger = UNTimeIntervalNotificationTrigger.triggerWithTimeInterval(60.0, repeats = false)
        center.addNotificationRequest(UNNotificationRequest.requestWithIdentifier("test", content, trigger), withCompletionHandler = null)
    }

    /** Today's plank is in: take down what is showing and drop today's remaining nudges. */
    fun planked() {
        center.removeAllDeliveredNotifications()
        schedule()
    }
}

/** The phone pieces the shared session needs, on iOS. */
class IosCoachPlatform(override val files: TextFiles, private val reminders: IosReminders) : CoachPlatform {
    override val sounds: Sounds = IosSounds()
    override fun elapsedRealtimeMs(): Long = (NSProcessInfo.processInfo.systemUptime * 1000).toLong()
    override val appVersion: String = NSBundle.mainBundle.infoDictionary?.get("CFBundleShortVersionString") as? String ?: "dev"
    override fun clearShownReminders() = reminders.planked()
    // heavy on the GPU, as Android (26.26): its 3D held a sag's bend at the hips where lite's needed correcting; lite is the fallback
    override val defaultPoseModel = "heavy"
    override val defaultPoseDelegate = "gpu"
}

/** An NSData's bytes. */
@OptIn(ExperimentalForeignApi::class)
internal fun NSData.toByteArray(): ByteArray {
    val out = ByteArray(length.toInt())
    if (out.isNotEmpty()) out.usePinned { memcpy(it.addressOf(0), bytes, length) }
    return out
}

/** A ByteArray as NSData. */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
internal fun ByteArray.toNSData(): NSData = if (isEmpty()) NSData() else usePinned { NSData.create(bytes = it.addressOf(0), length = size.convert()) }
