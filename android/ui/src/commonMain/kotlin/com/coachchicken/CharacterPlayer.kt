package com.coachchicken

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.coachchicken.core.CharacterFrame
import com.coachchicken.core.HumanJoint
import com.coachchicken.core.Landmark
import com.coachchicken.core.Vec3

/**
 * Whether this phone draws the player as the rigged 3D character (issue #14, docs/CHARACTERS.md). While it is false (the iPhone,
 * until its Filament renderer lands) the session draws the 2D bones; once both phones draw the character the bones are removed.
 */
expect val drawsCharacter: Boolean

/**
 * The player as the rigged 3D character, posed like [landmarks] (they need the detector's world positions), laid over the player
 * as seen in the camera frame (the modifier's box must be that frame, [aspect] wide to 1 high), and levelled by
 * [screenUp] (gravity in the screen's axes, read every frame; null: as the camera saw it). [front]: the front camera's frames,
 * whose axes differ (see cameraUpInModel); mirroring the picture to match the preview is the caller's. [tint] multiplies the
 * character's colour: the grade's, as the bones had (gold for a perfect plank, yellow within tolerance, grey otherwise). [orbit]
 * (read every frame, 0..1) is how much the camera drifts around the player (see orbitAngles): 0 while the camera's picture shows,
 * up to 1 once the player is in the field. [planking]: the pose is a plank, so its floor comes from the body (elbows and toes, feet
 * past the picture's edge rebuilt along the legs: core's groundPlank). The view may be larger than the camera's picture: [pictureView]
 * (read every frame) is the view's left, right, top and bottom edges in the picture's units (heights; the picture spans 0..aspect
 * across and 0..1 down), so legs running past the picture's edge are still drawn. Draws nothing in previews
 * and screenshot tests (no GPU there).
 */
@Composable
expect fun CharacterPlayer(
    landmarks: List<Landmark>, aspect: Float, screenUp: () -> Vec3?, front: Boolean, tint: Color, orbit: () -> Float, planking: Boolean,
    pictureView: () -> FloatArray,
    /** The phone's turn (yaw right, pitch up, roll clockwise, degrees, read every frame): the 3D camera turns with it. */
    pan: () -> FloatArray,
    modifier: Modifier,
    /**
     * Each frame drawn: the fitted camera (steadied, before the drift and the phone's turn), the one drawn with, and where the skeleton's
     * joints are drawn (the scene's space), to lay 2D over it.
     */
    onCamera: (fit: CharacterFrame, camera: CharacterFrame, drawn: Map<HumanJoint, Vec3>) -> Unit = { _, _, _ -> },
    /** The pose detector ("lite", "heavy", ...): with heavy, the body is drawn as seen on a ground calibrated once (core's CharacterDriver.detector). */
    detector: String = "lite",
)
