package com.coachchicken

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** How a pose model is named in the options. */
fun poseModelName(id: String): String = when (id) {
    "heavy" -> "Heavy"
    "full" -> "Full"
    "lite" -> "Lite"
    "vision" -> "Vision"
    else -> id.replaceFirstChar { it.uppercase() }
}

/** How a place to run the detector is named in the options. */
fun poseDelegateName(id: String): String = when (id) {
    "gpu" -> "Graphics chip"
    "cpu" -> "Processor"
    else -> id.uppercase()
}

/**
 * The session's options, behind the cog on its start screen (a beta's controls, in release builds too): the pose model, where it
 * runs, the debug pictures and saving the pose log, each explained. A row shows only when there is a choice ([models] with more
 * than one, [delegates] with more than one, [debugCapture] not null, [onSaveLog] not null). [unavailable] are models shown greyed
 * out, each with why it can't be picked here (Full: debug builds only). [onClose] closes it (the Done button or a tap outside).
 */
@Composable
fun OptionsPanel(
    models: List<String>, model: String, onModel: (String) -> Unit,
    unavailable: List<Pair<String, String>> = emptyList(),
    delegates: List<String>, delegate: String, onDelegate: (String) -> Unit,
    debugCapture: Boolean?, onToggleDebug: () -> Unit,
    onSaveLog: (() -> Unit)?,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val none = remember { MutableInteractionSource() }
    Box(
        modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).clickable(interactionSource = none, indication = null, onClick = onClose),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.systemBarsPadding().padding(16.dp).widthIn(max = 460.dp).clip(RoundedCornerShape(18.dp)).background(Color(0xFF1B2333))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {} // taps on the card stay on it
                .verticalScroll(rememberScrollState()).padding(20.dp),
        ) {
            Text("Options", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text("Aura Farm is in beta: these are here to try things out and help find problems.", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
            if (models.size > 1) Section(
                "Pose model",
                "How the camera sees you. Heavy is the most accurate and the default. Lite is quicker but places your legs and depth less " +
                    "surely. Full sits between them. Vision is Apple's own, an experiment on the iPhone.",
            ) { Choices(models, model, ::poseModelName, onModel, unavailable) }
            if (delegates.size > 1) Section(
                "Run it on",
                "The graphics chip is several times faster with Heavy, and the default. The processor works on every phone but slows " +
                    "the skeleton down. If the graphics chip can't run it, Lite on the processor takes over.",
            ) { Choices(delegates, delegate, ::poseDelegateName, onDelegate) }
            if (debugCapture != null) Section(
                "Debug pictures",
                "Saves screenshots and camera pictures (photos of you) during a session, and puts them in one zip with the pose log in " +
                    "Downloads/Aura Farm when it ends. They stay on this phone until you share them, for a bug report.",
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(
                        checked = debugCapture, onCheckedChange = { onToggleDebug() },
                        colors = SwitchDefaults.colors(checkedTrackColor = Accent),
                    )
                    Text(if (debugCapture) "On" else "Off", color = Color.White, fontSize = 14.sp, modifier = Modifier.padding(start = 12.dp))
                }
            }
            if (onSaveLog != null) Section(
                "Pose log",
                "What the camera saw this session, frame by frame: your joints' positions and what the app made of them. Saved as a " +
                    "text file in Downloads/Aura Farm, for a bug report.",
            ) { Pill("Save pose log", selected = false, onClick = onSaveLog) }
            Spacer(Modifier.height(20.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { Pill("Done", selected = true, onClick = onClose) }
        }
    }
}

private val Muted = Color.White.copy(alpha = 0.65f)
private val Accent = Color(0xFFE8463A) // the record button's red

@Composable
private fun Section(title: String, explanation: String, control: @Composable () -> Unit) {
    Column(Modifier.padding(top = 20.dp)) {
        Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Text(explanation, color = Muted, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp))
        control()
    }
}

@Composable
private fun Choices(ids: List<String>, current: String, name: (String) -> String, onPick: (String) -> Unit, unavailable: List<Pair<String, String>> = emptyList()) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        ids.forEach { id -> Pill(name(id), selected = id == current) { onPick(id) } }
        // the ones this build can't run: greyed out, why under each
        unavailable.forEach { (id, why) ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Pill(name(id), selected = false, enabled = false) {}
                Text(why, color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

@Composable
private fun Pill(label: String, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val ink = if (enabled) Color.White else Color.White.copy(alpha = 0.35f)
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(if (selected) Accent else Color.Transparent)
            .border(1.5.dp, if (selected) Accent else ink.copy(alpha = if (enabled) 0.5f else 0.25f), RoundedCornerShape(50))
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 16.dp, vertical = 9.dp),
    ) { Text(label, color = ink, fontSize = 14.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal) }
}
