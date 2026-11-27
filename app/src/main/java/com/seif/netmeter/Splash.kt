package com.seif.netmeter

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

@Composable
fun Splash(onDone: () -> Unit) {
    val tile = remember { Animatable(0f) }
    val sweep = remember { Animatable(0f) }
    val arrow = remember { Animatable(0f) }
    val text = remember { Animatable(0f) }
    val out = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        coroutineScope {
            async { tile.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessLow)) }
            async { delay(250); sweep.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
            async { delay(700); arrow.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMedium)) }
            async { delay(1000); text.animateTo(1f, tween(500)) }
        }
        delay(450)
        out.animateTo(0f, tween(350))
        onDone()
    }
    Box(
        Modifier.fillMaxSize().alpha(out.value)
            .background(Brush.radialGradient(listOf(Color(0xFF1B2450), Color(0xFF0A0E1A)), radius = 1400f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Canvas(Modifier.size(160.dp).scale(0.4f + 0.6f * tile.value).alpha(tile.value.coerceIn(0f, 1f))) {
                val u = size.width / 108f
                drawRoundRect(
                    Brush.linearGradient(listOf(Color(0xFF4F6BFF), Color(0xFF8B5CF6))),
                    topLeft = Offset(6 * u, 6 * u), size = Size(96 * u, 96 * u), cornerRadius = CornerRadius(28 * u),
                )
                val c = Offset(54 * u, 54 * u)
                val r = 22 * u
                val rect = androidx.compose.ui.geometry.Rect(c.x - r, c.y - r, c.x + r, c.y + r)
                drawArc(Color.White.copy(alpha = 0.25f), -90f, 360f, false, rect.topLeft, rect.size, style = Stroke(7 * u))
                drawArc(Color(0xFF2DD4BF), -90f, 250f * sweep.value, false, rect.topLeft, rect.size, style = Stroke(7 * u, cap = StrokeCap.Round))
                val dy = (1f - arrow.value) * -22 * u
                val a = Path().apply {
                    moveTo(50.5f * u, 45 * u + dy); lineTo(57.5f * u, 45 * u + dy); lineTo(57.5f * u, 54 * u + dy)
                    lineTo(62 * u, 54 * u + dy); lineTo(54 * u, 63 * u + dy); lineTo(46 * u, 54 * u + dy); lineTo(50.5f * u, 54 * u + dy); close()
                }
                drawPath(a, Color.White.copy(alpha = arrow.value.coerceIn(0f, 1f)))
                drawLine(Color.White.copy(alpha = arrow.value.coerceIn(0f, 1f)), Offset(46 * u, 67.5f * u), Offset(62 * u, 67.5f * u), strokeWidth = 3.5f * u, cap = StrokeCap.Round)
            }
            Spacer(Modifier.height(26.dp))
            Text(
                "NetMeter", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold, fontFamily = Poppins,
                modifier = Modifier.alpha(text.value).offset(y = ((1f - text.value) * 14).dp),
            )
            Spacer(Modifier.height(4.dp))
            Text(
                t("Every network, every app"), color = Color(0xFF9AA6C4), fontSize = 14.sp, fontFamily = Poppins,
                modifier = Modifier.alpha(text.value).offset(y = ((1f - text.value) * 14).dp),
            )
        }
    }
}
