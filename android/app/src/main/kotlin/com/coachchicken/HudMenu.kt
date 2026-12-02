package com.coachchicken

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// The home screen's menu, in the game HUD language (see Hud.kt): a navy panel with a cyan edge and a hard shadow, and one row per
// action with an icon so it can be scanned rather than read. Icons are drawn here, on a 24-unit grid, so the app does not need the
// (very large) extended icon library.

/** The picture at the left of a menu row. */
internal enum class MenuIcon { LOG, BELL, BACKUP, RESTORE, CHICKEN, ISSUE }

/** One row of the menu. */
internal class MenuEntry(val icon: MenuIcon, val label: String, val enabled: Boolean = true, val onClick: () -> Unit)

/** The menu's panel. The popup that shows it lives in the caller; this takes only plain state so a screenshot test can render it. */
@Composable
internal fun HudMenuPanel(entries: List<MenuEntry>, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(14.dp)
    Box(modifier.width(244.dp)) {
        Box(Modifier.matchParentSize().padding(start = 3.dp, top = 4.dp).clip(shape).background(Color(0xFF05081A)))
        Column(
            Modifier.fillMaxWidth().padding(end = 3.dp, bottom = 4.dp)
                .clip(shape).background(HudNavy).border(BorderStroke(2.dp, HudCyan), shape).padding(vertical = 6.dp),
        ) {
            entries.forEachIndexed { i, e ->
                if (i > 0) Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(1.dp).background(Color.White.copy(alpha = 0.08f)))
                Row(
                    Modifier.fillMaxWidth().alpha(if (e.enabled) 1f else 0.4f)
                        .clickable(enabled = e.enabled, role = Role.Button, onClick = e.onClick)
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // the icon sits in its own small tile, so the eye finds it first
                    Box(
                        Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(HudBlue.copy(alpha = 0.55f))
                            .border(BorderStroke(1.dp, HudCyan.copy(alpha = 0.5f)), RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center,
                    ) { MenuIconView(e.icon, Modifier.size(22.dp)) }
                    Text(
                        e.label.uppercase(), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Black,
                        fontStyle = FontStyle.Italic, letterSpacing = 0.8.sp, maxLines = 2,
                    )
                }
            }
        }
    }
}

@Composable
internal fun MenuIconView(icon: MenuIcon, modifier: Modifier = Modifier, tint: Color = HudCyan) {
    if (icon == MenuIcon.CHICKEN) {
        androidx.compose.foundation.Image(painterResource(R.drawable.ic_chicken_head), contentDescription = null, modifier = modifier.scale(1.55f)) // the head drawable has blank margin, so scale it up to fill the tile
        return
    }
    Canvas(modifier) { drawMenuIcon(icon, tint) }
}

private fun DrawScope.drawMenuIcon(icon: MenuIcon, tint: Color) {
    val u = size.minDimension / 24f
    val stroke = Stroke(2f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
    fun p(x: Float, y: Float) = Offset(x * u, y * u)
    fun line(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(tint, p(x1, y1), p(x2, y2), 2f * u, StrokeCap.Round)
    fun tray() = drawPath(Path().apply { moveTo(4f * u, 15f * u); lineTo(4f * u, 19f * u); lineTo(20f * u, 19f * u); lineTo(20f * u, 15f * u) }, tint, style = stroke)
    when (icon) {
        MenuIcon.LOG -> { // a clipboard with two lines of writing
            drawRoundRect(tint, p(5f, 4f), Size(14f * u, 17f * u), androidx.compose.ui.geometry.CornerRadius(2.5f * u), style = stroke)
            drawRoundRect(tint, p(9f, 2f), Size(6f * u, 4f * u), androidx.compose.ui.geometry.CornerRadius(1.5f * u))
            line(8.5f, 11f, 15.5f, 11f); line(8.5f, 15f, 13f, 15f)
        }
        MenuIcon.BELL -> {
            drawPath(
                Path().apply {
                    moveTo(5f * u, 17f * u); lineTo(7f * u, 15f * u); lineTo(7f * u, 11f * u)
                    arcTo(Rect(7f * u, 6f * u, 17f * u, 16f * u), 180f, 180f, false)
                    lineTo(17f * u, 15f * u); lineTo(19f * u, 17f * u); close()
                },
                tint, style = stroke,
            )
            line(10.5f, 20.5f, 13.5f, 20.5f); line(12f, 3.5f, 12f, 6f)
        }
        MenuIcon.BACKUP -> { line(12f, 14f, 12f, 4.5f); line(8f, 8.5f, 12f, 4.5f); line(16f, 8.5f, 12f, 4.5f); tray() }
        MenuIcon.RESTORE -> { line(12f, 4f, 12f, 13.5f); line(8f, 9.5f, 12f, 13.5f); line(16f, 9.5f, 12f, 13.5f); tray() }
        MenuIcon.ISSUE -> { // a speech bubble with an exclamation mark
            drawPath(
                Path().apply {
                    addRoundRect(androidx.compose.ui.geometry.RoundRect(Rect(4f * u, 4f * u, 20f * u, 16f * u), androidx.compose.ui.geometry.CornerRadius(3f * u)))
                    moveTo(9f * u, 16f * u); lineTo(9f * u, 20.5f * u); lineTo(13.5f * u, 16f * u)
                },
                tint, style = stroke,
            )
            line(12f, 7.5f, 12f, 11f); drawCircle(tint, 1.1f * u, p(12f, 13.4f))
        }
        MenuIcon.CHICKEN -> Unit // drawn from the mascot's own picture
    }
}
