package com.jarvis.ai

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { HomeScreen() }
    }
}

private val JarvisBlue = Color(0xFF29B6F6)

@Composable
fun HomeScreen() {
    Column(
        modifier = Modifier.fillMaxSize().background(Color.Black),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        GlowingCore()
        Spacer(Modifier.height(32.dp))
        Text("JARVIS AI", color = JarvisBlue, fontSize = 32.sp)
        Spacer(Modifier.height(8.dp))
        Text("Phase 2 working", color = Color.White, fontSize = 16.sp)
        Text("Android ${Build.VERSION.RELEASE}", color = Color.Gray, fontSize = 14.sp)
    }
}

/** The blue circle that slowly grows and shrinks. */
@Composable
private fun GlowingCore() {
    val transition = rememberInfiniteTransition(label = "core")
    val pulse by transition.animateFloat(
        initialValue = 0.85f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1400), RepeatMode.Reverse),
        label = "pulse"
    )
    Canvas(Modifier.size(220.dp)) {
        val radius = size.minDimension / 2 * pulse
        drawCircle(
            brush = Brush.radialGradient(
                listOf(JarvisBlue.copy(alpha = 0.6f), Color.Transparent),
                center = center,
                radius = radius
            ),
            radius = radius
        )
        drawCircle(JarvisBlue, radius = radius * 0.6f, style = Stroke(width = 4.dp.toPx()))
        drawCircle(JarvisBlue, radius = radius * 0.25f)
    }
}
