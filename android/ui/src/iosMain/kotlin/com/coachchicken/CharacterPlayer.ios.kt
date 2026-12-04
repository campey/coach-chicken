package com.coachchicken

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.coachchicken.core.Landmark
import com.coachchicken.core.Vec3

/** Not yet: the iPhone's Filament (Metal) renderer is the next step of issue #14; until then the session draws the 2D bones. */
actual val drawsCharacter: Boolean = false

@Composable
actual fun CharacterPlayer(landmarks: List<Landmark>, aspect: Float, screenUp: () -> Vec3?, front: Boolean, tint: Color, modifier: Modifier) = Unit
