package com.coachchicken

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * After a completed plank: just the card, with a share button and a big Done button pinned at the bottom
 * (the card scrolls only if the screen is too short to show all of it, e.g. in landscape).
 */
@Composable
fun DoneScreen(card: CardData, onDone: () -> Unit) {
    val share = rememberCardSharer()
    val scope = rememberCoroutineScope()
    val layer = rememberGraphicsLayer()
    val backdrop = MaterialTheme.colorScheme.surface
    Column(Modifier.fillMaxSize().systemBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FitHeight(Modifier.weight(1f).fillMaxWidth()) {
            // the card is also recorded into a layer, so the share button can send exactly what is on screen as a picture
            Box(
                Modifier.drawWithContent {
                    layer.record { this@drawWithContent.drawContent() }
                    drawLayer(layer)
                }.background(backdrop).padding(4.dp),
            ) { PlankCardView(card) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            HudButton(
                "Share",
                {
                    scope.launch {
                        runCatching {
                            val seconds = card.record.durationMs / 1000
                            share(layer.toImageBitmap(), "Plank ${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')} 🥚 Aura Farm")
                        }
                    }
                },
                Modifier.width(150.dp), HudStyle.SECONDARY, height = 56.dp,
            )
            HudButton("Done", onDone, Modifier.weight(1f), HudStyle.PRIMARY, height = 56.dp)
        }
    }
}
