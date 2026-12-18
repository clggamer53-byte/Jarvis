package com.jarvis.ai.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

@Composable
fun HomeScreen(
    listening: Boolean, level: Float, status: String, onMicClick: () -> Unit,
    extra: @Composable () -> Unit = {}
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text("JARVIS AI", color = JarvisBlue, fontSize = 28.sp, letterSpacing = 6.sp)
        Spacer(Modifier.height(24.dp))
        GlowingCore(fast = listening)
        Spacer(Modifier.height(24.dp))
        Waveform(active = listening, loudness = level)
        Spacer(Modifier.height(12.dp))
        Text(
            if (listening) "Sun raha hoon..." else status,
            color = Color.Gray,
            fontSize = 13.sp,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = onMicClick,
            colors = ButtonDefaults.buttonColors(
                containerColor = if (listening) Color(0xFFEF5350) else JarvisBlue
            )
        ) {
            Text(if (listening) "Stop" else "🎤  Speak", fontSize = 18.sp)
        }
        extra()
    }
}

/** The glowing circle. It pulses faster while listening. */
@Composable
private fun GlowingCore(fast: Boolean) {
    val transition = rememberInfiniteTransition(label = "core")
    val slowPulse by transition.animateFloat(
        0.85f, 1f, infiniteRepeatable(tween(1600), RepeatMode.Reverse), label = "slow"
    )
    val fastPulse by transition.animateFloat(
        0.85f, 1f, infiniteRepeatable(tween(500), RepeatMode.Reverse), label = "fast"
    )
    val angle by transition.animateFloat(
        0f, 360f, infiniteRepeatable(tween(6000, easing = LinearEasing)), label = "angle"
    )
    Canvas(Modifier.size(220.dp)) {
        val radius = size.minDimension / 2 * if (fast) fastPulse else slowPulse
        drawCircle(
            brush = Brush.radialGradient(
                listOf(JarvisBlue.copy(alpha = 0.6f), Color.Transparent),
                center = center,
                radius = radius
            ),
            radius = radius
        )
        drawCircle(JarvisBlue, radius = radius * 0.6f, style = Stroke(width = 3.dp.toPx()))
        drawCircle(JarvisBlue, radius = radius * 0.25f)
        // Three rotating arcs around the core.
        val ring = size.minDimension * 0.76f
        val topLeft = Offset((size.width - ring) / 2, (size.height - ring) / 2)
        repeat(3) { i ->
            drawArc(
                color = JarvisBlue,
                startAngle = angle + i * 120f,
                sweepAngle = 60f,
                useCenter = false,
                topLeft = topLeft,
                size = androidx.compose.ui.geometry.Size(ring, ring),
                style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
            )
        }
    }
}

/** Moving bars that grow with your voice. */
@Composable
private fun Waveform(active: Boolean, loudness: Float) {
    val transition = rememberInfiniteTransition(label = "wave")
    val phase by transition.animateFloat(
        0f, (2 * PI).toFloat(), infiniteRepeatable(tween(900, easing = LinearEasing)), label = "phase"
    )
    Canvas(Modifier.fillMaxWidth().height(60.dp)) {
        val bars = 25
        val gap = size.width / bars
        repeat(bars) { i ->
            val level = if (active) 0.12f + (0.2f + 0.68f * loudness) * abs(sin(phase + i * 0.55f)) else 0.08f
            val half = size.height * level / 2
            val x = gap * i + gap / 2
            drawLine(
                color = JarvisBlue,
                start = Offset(x, size.height / 2 - half),
                end = Offset(x, size.height / 2 + half),
                strokeWidth = 4.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
    }
}
