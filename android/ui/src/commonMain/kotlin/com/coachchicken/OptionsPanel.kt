package com.coachchicken

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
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

/** One value a setting can take; [note] says why it can't be picked in this build (shown greyed out), or null if it can. */
data class OptionChoice(val id: String, val label: String, val note: String? = null)

/**
 * One setting: its [title], the [explanation] shown beside the list while it is focused, and its [choices] (stepped with the
 * arrows, or picked in the explanation's list; [current] is the one in use).
 */
data class OptionRow(
    val title: String, val explanation: String,
    val choices: List<OptionChoice> = emptyList(), val current: String? = null, val onPick: (String) -> Unit = {},
    /** Why it can't be changed now (another setting it needs is off): greyed out, this said under its name; null when it can. */
    val disabled: String? = null,
)

/** A group of settings under a heading. */
data class OptionSection(val title: String, val rows: List<OptionRow>)

/**
 * The session's options, full screen behind the cog on its start screen (a beta's controls, in release builds too). The settings
 * on the left in [sections], each changed with its arrows; the focused one explained on the right, with all its values, the one in
 * use marked and those this build can't run greyed out with why. RESET puts every setting back to its default ([onReset]); BACK
 * or the cross closes it ([onClose]). Narrow (portrait), the explanation goes under the list.
 */
@Composable
fun OptionsPanel(
    sections: List<OptionSection>, onReset: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier,
    /** The setting explained when it opens (its title); the first if null. */
    initialFocus: String? = null,
) {
    val rows = sections.flatMap { it.rows }
    var focus by remember { mutableStateOf(initialFocus ?: rows.firstOrNull()?.title) }
    val focused = rows.firstOrNull { it.title == focus } ?: rows.firstOrNull()
    Column(
        modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Navy1, Navy2, Navy3)))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {} // nothing behind it is touched
            .systemBarsPadding(),
    ) {
        // the bar: the title, and a cross to close
        Row(Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.55f)).padding(start = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("OPTIONS", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp, modifier = Modifier.weight(1f))
            Box(Modifier.size(52.dp).clickable(onClick = onClose), contentAlignment = Alignment.Center) { CloseIcon() }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val wide = maxWidth >= 600.dp
            val list: @Composable (Modifier) -> Unit = { m ->
                Column(m.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
                    sections.forEach { section ->
                        Text(section.title.uppercase(), color = Heading, fontSize = 20.sp, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
                        section.rows.forEach { row -> SettingRow(row, focused = row === focused, onFocus = { focus = row.title }) }
                    }
                }
            }
            val detail: @Composable (Modifier) -> Unit = { m -> focused?.let { Detail(it, m) } }
            if (wide) Row(Modifier.fillMaxSize()) {
                list(Modifier.weight(0.56f).fillMaxHeight())
                Box(Modifier.width(2.dp).fillMaxHeight().padding(vertical = 8.dp).background(Color.White.copy(alpha = 0.25f)))
                detail(Modifier.weight(0.44f).fillMaxHeight())
            } else Column(Modifier.fillMaxSize()) {
                list(Modifier.weight(1f).fillMaxWidth())
                detail(Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.25f)))
            }
        }
        // RESET and BACK, bottom right
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
            BarButton("RESET", onReset)
            BarButton("BACK", onClose)
        }
    }
}

private val Navy1 = Color(0xFF16205A)
private val Navy2 = Color(0xFF0B1230)
private val Navy3 = Color(0xFF070B1F)
private val Strip = Color(0xFF0E1638) // a setting's row
private val Well = Color(0xFF060A1C) // the value between the arrows
private val Heading = Color(0xFFFFC83D) // a warm gold for the section headings
private val Accent = Color(0xFF2F8CFF) // a calm blue for what can be pressed and what is picked (red read as an error)
private val Muted = Color.White.copy(alpha = 0.65f)

/** A setting's row: its name, then the value between ‹ and › (bars under it, one per value). */
@Composable
private fun SettingRow(row: OptionRow, focused: Boolean, onFocus: () -> Unit) {
    val picks = if (row.disabled != null) emptyList() else row.choices.filter { it.note == null }
    Column(
        Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(4.dp)).background(Strip)
            .border(2.dp, if (focused) Color.White.copy(alpha = 0.85f) else Color.Transparent, RoundedCornerShape(4.dp))
            .clickable(onClick = onFocus).padding(8.dp),
    ) {
        Row(Modifier.padding(start = 4.dp, bottom = 6.dp), verticalAlignment = Alignment.Bottom) {
            Text(row.title.uppercase(), color = if (row.disabled == null) Color.White else Color.White.copy(alpha = 0.4f), fontSize = 13.sp, fontWeight = FontWeight.Bold)
            row.disabled?.let { Text("  $it", color = Muted, fontSize = 12.sp, fontStyle = FontStyle.Italic) }
        }
        run {
            val at = picks.indexOfFirst { it.id == row.current }
            fun step(by: Int) {
                onFocus()
                if (picks.isEmpty()) return
                val next = picks[((if (at < 0) 0 else at) + by + picks.size) % picks.size]
                if (next.id != row.current) row.onPick(next.id)
            }
            Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
                Arrow("‹", enabled = picks.size > 1) { step(-1) }
                Column(Modifier.weight(1f).fillMaxHeight().background(Well), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Text((row.choices.firstOrNull { it.id == row.current }?.label ?: "—").uppercase(), color = if (row.disabled == null) Color.White else Color.White.copy(alpha = 0.35f), fontSize = 14.sp, fontWeight = FontWeight.Black)
                    // a bar for each value it can take here, the one in use bright
                    Row(Modifier.padding(top = 4.dp, start = 12.dp, end = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        picks.forEach { Box(Modifier.width(28.dp).height(3.dp).background(if (it.id == row.current) Color.White else Color.White.copy(alpha = 0.25f))) }
                    }
                }
                Arrow("›", enabled = picks.size > 1) { step(1) }
            }
        }
    }
}

@Composable
private fun Arrow(glyph: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.width(48.dp).fillMaxHeight().background(if (enabled) Accent else Accent.copy(alpha = 0.3f)).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(glyph, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Black) }
}

/** The focused setting explained, with all its values: the one in use marked, those this build can't run greyed out with why. */
@Composable
private fun Detail(row: OptionRow, modifier: Modifier) {
    Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 14.dp)) {
        Text(row.title.uppercase(), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic)
        Text(row.explanation, color = Color(0xFFBFD4FF), fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp, bottom = 12.dp))
        row.disabled?.let { Text(it, color = Heading, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 10.dp)) }
        row.choices.forEach { c ->
            val inUse = c.id == row.current
            val can = c.note == null && row.disabled == null
            Row(
                Modifier.padding(vertical = 2.dp).clip(RoundedCornerShape(2.dp))
                    .background(if (!inUse) Color.Transparent else if (row.disabled == null) Accent else Color.White.copy(alpha = 0.15f))
                    .clickable(enabled = can && !inUse) { row.onPick(c.id) }.padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(if (inUse) "▸ " else "   ", color = Color.White, fontSize = 13.sp)
                Text(c.label.uppercase(), color = if (can) Color.White else Color.White.copy(alpha = 0.35f), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                c.note?.let { Text("  $it", color = Muted, fontSize = 12.sp, fontStyle = FontStyle.Italic) }
            }
        }
    }
}

@Composable
private fun BarButton(label: String, onClick: () -> Unit) {
    Box(
        Modifier.border(2.dp, Color.White.copy(alpha = 0.8f), RoundedCornerShape(3.dp)).background(Navy2).clickable(onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 9.dp),
    ) { Text(label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Black) }
}

/**
 * The session's settings as [OptionsPanel] shows them: the detector (its model, where it runs) and debugging (debug pictures, the
 * pose log). Models this build doesn't offer appear with [modelNote]'s reason, or not at all if it has none; [debugCapture] null
 * leaves debug pictures out (no such thing on the platform), [saveLog] null the log; the pictures need the log ([UiState.debugPictures]).
 */
fun sessionOptions(
    models: List<String>, model: String, onModel: (String) -> Unit, modelNote: (String) -> String?,
    delegates: List<String>, delegate: String, onDelegate: (String) -> Unit,
    debugCapture: Boolean?, onDebugCapture: (Boolean) -> Unit,
    saveLog: Boolean?, onSaveLog: (Boolean) -> Unit,
): List<OptionSection> {
    val allModels = listOf("heavy", "lite", "full", "vision")
    val detector = buildList {
        add(OptionRow(
            "Pose model",
            "How the camera sees you. Heavy is the most accurate and the default. Lite is quicker but places your legs and depth less " +
                "surely. Full sits between them. Vision is Apple's own, an experiment on the iPhone.",
            choices = allModels.mapNotNull { id ->
                if (id in models) OptionChoice(id, poseModelName(id)) else modelNote(id)?.let { OptionChoice(id, poseModelName(id), it) }
            },
            current = model, onPick = onModel,
        ))
        if (delegates.size > 1) add(OptionRow(
            "Run it on",
            "The graphics chip is several times faster with Heavy, and the default. The processor works on every phone but slows the " +
                "skeleton down. If the graphics chip can't run it, Lite on the processor takes over.",
            choices = delegates.map { OptionChoice(it, poseDelegateName(it)) }, current = delegate, onPick = onDelegate,
        ))
    }
    val debugging = buildList {
        if (saveLog != null) add(OptionRow(
            "Save pose log",
            "Saves what the camera saw in each run, frame by frame (your joints' positions and what the app made of them), as a text " +
                "file in Downloads/Aura Farm when the run ends, for a bug report. It stays on this phone until you share it.",
            choices = listOf(OptionChoice("off", "Off"), OptionChoice("on", "On")), current = if (saveLog) "on" else "off",
            onPick = { onSaveLog(it == "on") },
        ))
        if (debugCapture != null) add(OptionRow(
            "Debug pictures",
            "Saves screenshots and camera pictures (photos of you) during each run, and puts them in one zip with its pose log in " +
                "Downloads/Aura Farm when it ends, instead of the log alone. They stay on this phone until you share them, for a bug report.",
            choices = listOf(OptionChoice("off", "Off"), OptionChoice("on", "On")), current = if (debugCapture) "on" else "off",
            onPick = { onDebugCapture(it == "on") },
            disabled = if (saveLog == false) "Needs Save pose log" else null,
        ))
    }
    return listOfNotNull(OptionSection("Detector", detector).takeIf { detector.isNotEmpty() }, OptionSection("Debugging", debugging).takeIf { debugging.isNotEmpty() })
}
