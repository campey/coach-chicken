package com.coachchicken

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope

/** Android's home for the shared [CoachController]: it lives as long as the activity's view model, across rotations. */
class CoachViewModel(app: Application) : AndroidViewModel(app) {
    val coach = CoachController(viewModelScope, AndroidCoachPlatform(app))

    override fun onCleared() = coach.release()
}

/** The phone pieces the shared session needs, on Android. */
class AndroidCoachPlatform(private val app: Application) : CoachPlatform {
    override val files: TextFiles = AndroidFiles(app)
    override val sounds: Sounds = SoundPlayer(app)
    override fun elapsedRealtimeMs(): Long = SystemClock.elapsedRealtime()
    override val appVersion: String = BuildConfig.VERSION_NAME
    override fun clearShownReminders() = Reminders.clearShown(app)
}
