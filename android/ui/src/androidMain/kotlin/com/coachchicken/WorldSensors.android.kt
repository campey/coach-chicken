package com.coachchicken

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import com.coachchicken.core.Scene
import com.coachchicken.core.Vec3
import com.coachchicken.core.screenUpFromDevice
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Live phone orientation from the rotation sensor (3 degrees of freedom), steering the field behind the skeleton. The sensor is
 * listened to while [listen] (the camera is on), so it has settled by the time the view needs it; the view turns only while
 * [enabled] (the plank), from a straight ahead [ViewReference] takes afresh each time it starts (issue #31).
 */
@Composable
actual fun rememberWorldView(listen: Boolean, enabled: Boolean): State<WorldView> {
    val context = LocalContext.current
    val view = LocalView.current
    val state = remember { mutableStateOf(WorldView()) }
    val turn = remember { ViewTurn() }
    // a fresh straight ahead and a level view each time the plank starts
    DisposableEffect(enabled) {
        turn.start(enabled)
        if (enabled) state.value = WorldView()
        onDispose { }
    }
    DisposableEffect(listen) {
        if (!listen) return@DisposableEffect onDispose { }
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        // the game rotation vector: no compass, so the heading drifts slowly instead of jumping. The compass-corrected one jumped
        // 32 degrees in the first second with the phone lying still (3d.15 pose log, VIEW yaw 0 -> -27 -> -32 while the user
        // planked), and the view panned to follow it and put the player off the side of the screen. Only turns matter here.
        val game = sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
        val sensor = game ?: sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        SessionDebug.sink?.invoke("VIEW_SENSOR ${if (game != null) "game_rotation_vector" else "rotation_vector"}")
        var lastLog = 0L
        var settledLogged: Long? = null
        val r = FloatArray(9)
        // moves [cur] towards [target]: ignores tiny sensor noise, and otherwise eases so the scene never twitches
        fun ease(cur: Float, target: Float): Float {
            val d = target - cur
            return if (kotlin.math.abs(d) < 0.35f) cur else cur + (d - 0.35f * kotlin.math.sign(d)) * 0.08f
        }
        val listener = object : SensorEventListener {
            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) = Unit
            override fun onSensorChanged(e: SensorEvent) {
                SensorManager.getRotationMatrixFromVector(r, e.values)
                // the way the screen looks (into the screen, like looking through a window), in east/north/up
                val de = -r[2]; val dn = -r[5]; val du = -r[8]
                val heading = Math.toDegrees(atan2(de, dn).toDouble())
                val pitchAbs = Math.toDegrees(asin(du.coerceIn(-1f, 1f)).toDouble())
                val now = android.os.SystemClock.elapsedRealtime()
                // pitch too is measured from straight ahead (a propped phone leans back, which would otherwise push the whole
                // horizon off the screen)
                val turned = turn.reference.update(now, heading, pitchAbs)
                if (!turn.on || turned == null) return
                val smooth = turn.smooth
                turn.reference.settledAtMs?.takeIf { it != settledLogged }?.let {
                    settledLogged = it
                    SessionDebug.sink?.invoke("VIEW_REFERENCE heading=%.0f pitch=%.0f".format(java.util.Locale.ROOT, heading, pitchAbs))
                }
                val (yaw, pitch) = turned
                // which way is up, in the phone's own axes, then in the screen's axes for the current rotation
                val screenUp = screenUpFromDevice(Vec3(r[6].toDouble(), r[7].toDouble(), r[8].toDouble()), view.display?.rotation ?: Surface.ROTATION_0)
                val sx = screenUp.x.toFloat(); val sy = screenUp.y.toFloat()
                val roll = Math.toDegrees(atan2(sx, sy).toDouble()).toFloat().coerceIn(-20f, 20f)
                val eased = WorldView(
                    ease(smooth.yaw, yaw.toFloat().coerceIn(-60f, 60f)), ease(smooth.pitch, pitch.toFloat().coerceIn(-20f, 20f)), ease(smooth.roll, roll), screenUp,
                )
                turn.smooth = eased
                state.value = state.value.updatedTo(eased)
                if (now - lastLog > 500) {
                    lastLog = now
                    SessionDebug.sink?.invoke(
                        "VIEW rot=${view.display?.rotation} up_dev=%.2f,%.2f,%.2f screen_up=%.2f,%.2f,%.2f ".format(java.util.Locale.ROOT, r[6], r[7], r[8], sx, sy, screenUp.z) +
                            "yaw=%.0f pitch=%.0f(abs %.0f) roll=%.0f".format(java.util.Locale.ROOT, eased.yaw, eased.pitch, pitchAbs, eased.roll),
                    )
                }
            }
        }
        if (sensor != null) sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        onDispose { sm.unregisterListener(listener) }
    }
    return state
}
