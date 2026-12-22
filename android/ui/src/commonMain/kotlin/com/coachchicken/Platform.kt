package com.coachchicken

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.graphics.ImageBitmap

// What the shared screens need from the phone, one small piece each, implemented per platform (androidMain, iosMain).

/** Which way the screen is held still: the session and the win beat are sideways, the card is upright. */
enum class ScreenLock { LANDSCAPE, PORTRAIT }

/** While this is in the composition, the screen is locked to [lock] (either landscape direction); null follows the phone. */
@Composable
expect fun LockOrientation(lock: ScreenLock?)

/** The system back gesture or button closes the current page. (iOS has no system back; there it does nothing.) */
@Composable
expect fun PlatformBackHandler(onBack: () -> Unit)

/** Keeps the screen awake while [on]. */
@Composable
expect fun KeepScreenOn(on: Boolean)

/**
 * In a debug build, a function that saves a screenshot of the whole screen (3D view included), and the camera's own frame of the
 * moment, beside the pose logs, named with [label]; null in a release build or where it isn't built yet (iOS). For the session's
 * debug shots (core's DEBUG_SHOT_SECONDS), which the session's start screen turns on and off.
 */
@Composable
expect fun rememberDebugScreenshot(): ((label: String) -> Unit)?

/**
 * In a debug build, a function that keeps the camera's next frame (no screenshot) in the session's debug bundle, named [label]:
 * frames every couple of seconds to run other pose detectors on afterwards. Null in a release build, or where there is none.
 */
@Composable
expect fun rememberDebugCameraFrame(): ((label: String) -> Unit)?

/**
 * In a debug build, a function that saves the pose log ([log]) and every debug picture taken since the last call (the screen and
 * the camera's frame at each debug shot) as one zip named [name] beside the pose logs, and returns where it went (null if it
 * couldn't); null in a release build or where the pictures aren't taken (iOS).
 */
@Composable
expect fun rememberDebugBundleSaver(): (suspend (name: String, log: String) -> String?)?

/** A function that opens the share sheet with a picture of the card and a line of text. */
@Composable
expect fun rememberCardSharer(): suspend (ImageBitmap, String) -> Unit

/**
 * A function that saves [text] as a file called fileName where it can be picked up whole (the pose log, to attach to a Claude
 * Code chat: the share sheet only reaches the Claude app's chat) and returns where it went, or null if it couldn't.
 */
@Composable
expect fun rememberTextFileSaver(): suspend (fileName: String, text: String) -> String?

/**
 * Live phone orientation, steering the field behind the skeleton. See [WorldView]. The sensor runs while [listen] (the camera is
 * on), so it has settled before the view needs it; the view turns only while [enabled], from a straight ahead taken afresh each
 * time it starts ([ViewTurn]).
 */
@Composable
expect fun rememberWorldView(listen: Boolean, enabled: Boolean): State<WorldView>
