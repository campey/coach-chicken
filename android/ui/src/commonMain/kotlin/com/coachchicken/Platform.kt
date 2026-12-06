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
 * In a debug build, saves a screenshot of the whole screen (3D view included) to the phone's pictures, named with [label]; does
 * nothing in a release build or where it isn't built yet (iOS). For the plank's debug shots (core's DEBUG_SHOT_SECONDS).
 */
@Composable
expect fun rememberDebugScreenshot(): (label: String) -> Unit

/** A function that opens the share sheet with a picture of the card and a line of text. */
@Composable
expect fun rememberCardSharer(): suspend (ImageBitmap, String) -> Unit

/**
 * A function that saves [text] as a file called fileName, in a subfolder called folder, where it can be picked up whole (the pose log, to attach to a Claude
 * Code chat: the share sheet only reaches the Claude app's chat) and returns where it went, or null if it couldn't.
 */
@Composable
expect fun rememberTextFileSaver(): suspend (folder: String, fileName: String, text: String) -> String?

/** Live phone orientation, steering the field behind the skeleton. See [WorldView]. */
@Composable
expect fun rememberWorldView(enabled: Boolean): State<WorldView>
