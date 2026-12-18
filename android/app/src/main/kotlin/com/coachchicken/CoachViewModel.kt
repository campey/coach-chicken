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
    // heavy on the GPU (16 Dec, 26.24): 35-37 ms a frame, and the steadiest joints and truest 3D of the three (26.23); lite is the
    // fallback where the GPU can't run it ([PoseAnalyzer])
    override val defaultPoseModel = "heavy"
    override val defaultPoseDelegate = "gpu"
    override val defaultDebugCapture = BuildConfig.DEBUG
    override val defaultSaveLog = BuildConfig.DEBUG
}
