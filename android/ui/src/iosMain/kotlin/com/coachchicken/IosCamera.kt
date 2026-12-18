package com.coachchicken

import com.coachchicken.core.Landmark
import platform.UIKit.UIView

/**
 * The camera and the pose detector on iOS, implemented in Swift (AVFoundation + MediaPipe Tasks for iOS, the same pose model
 * as Android, so the same 33 landmarks and the same tuned thresholds) and handed to [MainViewController].
 */
interface IosCamera {
    /**
     * Starts the [front] or back camera and returns the view showing its preview; each analysed frame's pose goes to [sink].
     * [model] is MediaPipe's pose model, "heavy" (as Android's), run on the GPU; if it can't load there, "lite" on the CPU.
     */
    fun start(front: Boolean, model: String, sink: PoseSink): UIView
    /** Stops the camera (the session's camera layer has gone). */
    fun stop()
}

/**
 * Where Swift delivers each analysed frame, from any thread: the normalised landmarks of the upright, unmirrored picture
 * (x right, y down, 0..1, like Android's), or null when no one is seen; and that picture's width / height.
 */
class PoseSink(private val onPose: (List<Landmark>?, Float) -> Unit, private val onTime: (Long) -> Unit = {}) {
    fun deliver(landmarks: List<Landmark>?, aspect: Float) = onPose(landmarks, aspect)
    /** How long the detector took on the frame about to be delivered, ms (the pose log's det_ms). */
    fun time(ms: Long) = onTime(ms)
}
