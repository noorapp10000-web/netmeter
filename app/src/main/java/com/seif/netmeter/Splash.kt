package com.seif.netmeter

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin

private fun seg(t: Float, a: Float, b: Float) = ((t - a) / (b - a)).coerceIn(0f, 1f)
private fun easeOut(x: Float) = 1f - (1f - x) * (1f - x) * (1f - x)
private fun easeInOut(x: Float) = if (x < 0.5f) 4f * x * x * x else 1f - (-2f * x + 2f).pow(3) / 2f
private fun back(x: Float): Float { val c1 = 1.70158f; val c3 = c1 + 1f; return 1f + c3 * (x - 1f).pow(3) + c1 * (x - 1f).pow(2) }
private fun frac(v: Float) = v - floor(v)

@Composable
fun Splash(onDone: () -> Unit) {
    val tm = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        tm.animateTo(1f, tween(2800, easing = LinearEasing))
        onDone()
    }
    val name = "NetMeter"
    Box(
        Modifier.fillMaxSize().graphicsLayer { alpha = 1f - seg(tm.value, 0.9f, 1f) }
            .background(Brush.radialGradient(listOf(Color(0xFF1B2450), Color(0xFF0A0E1A)), radius = 1500f)),
        contentAlignment = Alignment.Center,
    ) {
        // floating particles and pulse rings
        Canvas(Modifier.fillMaxSize()) {
            val tv = tm.value
            val fade = seg(tv, 0f, 0.3f)
            for (i in 0 until 26) {
                val x = frac(sin(i * 12.9898f) * 43758.5453f)
                val y = frac(sin(i * 78.233f) * 12345.6789f)
                val sp = 0.15f + frac(sin(i * 3.1f) * 999f) * 0.35f
                val py = ((y - tv * sp) % 1f + 1f) % 1f
                val r = 1.5f + frac(sin(i * 5.7f) * 777f) * 3.5f
                drawCircle(Color.White.copy(alpha = (0.10f + frac(sin(i * 9.1f) * 555f) * 0.25f) * fade), r.dp.toPx(), Offset(x * size.width, py * size.height))
            }
            val c = Offset(size.width / 2, size.height / 2)
            for (k in 0..1) {
                val p = seg(tv, 0.12f + k * 0.12f, 0.6f + k * 0.12f)
                if (p > 0f && p < 1f) {
                    drawCircle(Color(0xFF6C8CFF).copy(alpha = (1f - p) * 0.35f), (80f + 220f * easeOut(p)).dp.toPx(), c, style = Stroke(2.dp.toPx()))
                }
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Canvas(
                Modifier.size(170.dp).graphicsLayer {
                    val p = seg(tm.value, 0f, 0.28f)
                    val s = back(p) * (1f + 0.12f * seg(tm.value, 0.9f, 1f))
                    scaleX = s; scaleY = s
                    rotationZ = (1f - easeOut(p)) * -16f
                    alpha = seg(tm.value, 0f, 0.1f)
                }
            ) {
                val tv = tm.value
                val u = size.width / 108f
                val tile = Path().apply { addRoundRect(RoundRect(6 * u, 6 * u, 102 * u, 102 * u, CornerRadius(28 * u))) }
                clipPath(tile) {
                    drawRect(Brush.linearGradient(listOf(Color(0xFF3A4BFF), Color(0xFF6A4DF0), Color(0xFF9B5CF6)), Offset(0f, 0f), Offset(size.width, size.height)))
                    drawCircle(Color.White.copy(alpha = 0.10f), 50 * u, Offset(104 * u, 10 * u))
                    drawCircle(Color.White.copy(alpha = 0.07f), 40 * u, Offset(6 * u, 104 * u))
                    // shine
                    val sx = (-0.4f + 1.8f * easeInOut(seg(tv, 0.6f, 0.82f))) * size.width
                    if (tv > 0.6f && tv < 0.82f) {
                        drawRect(
                            Brush.linearGradient(
                                listOf(Color.Transparent, Color.White.copy(alpha = 0.38f), Color.Transparent),
                                Offset(sx, 0f), Offset(sx + 46 * u, 46 * u),
                            )
                        )
                    }
                }
                val c = Offset(54 * u, 54 * u)
                val r = 24 * u
                val tl = Offset(c.x - r, c.y - r)
                val sz = androidx.compose.ui.geometry.Size(2 * r, 2 * r)
                drawArc(Color.White.copy(alpha = 0.18f * seg(tv, 0.15f, 0.3f)), 0f, 360f, false, tl, sz, style = Stroke(8 * u))
                drawArc(Color(0xFF2DD4BF), -90f, 140f * easeInOut(seg(tv, 0.25f, 0.5f)), false, tl, sz, style = Stroke(8 * u, cap = StrokeCap.Round))
                drawArc(Color(0xFFFFB547), 62f, 95f * easeInOut(seg(tv, 0.45f, 0.62f)), false, tl, sz, style = Stroke(8 * u, cap = StrokeCap.Round))
                val dy = (1f - back(seg(tv, 0.4f, 0.62f))) * -30 * u
                val al = seg(tv, 0.4f, 0.5f)
                val arrow = Path().apply {
                    moveTo(49 * u, 43 * u + dy); lineTo(59 * u, 43 * u + dy); lineTo(59 * u, 53 * u + dy)
                    lineTo(65 * u, 53 * u + dy); lineTo(54 * u, 66 * u + dy); lineTo(43 * u, 53 * u + dy); lineTo(49 * u, 53 * u + dy); close()
                }
                drawPath(arrow, Color.White.copy(alpha = al))
                val half = 7 * u * easeOut(seg(tv, 0.58f, 0.68f))
                if (half > 0f) drawLine(Color.White, Offset(54 * u - half, 70.5f * u), Offset(54 * u + half, 70.5f * u), strokeWidth = 3.5f * u, cap = StrokeCap.Round)
            }
            Spacer(Modifier.height(26.dp))
            Row {
                name.forEachIndexed { i, ch ->
                    val p = seg(tm.value, 0.55f + i * 0.025f, 0.55f + i * 0.025f + 0.18f)
                    Text(
                        ch.toString(), color = Color.White, fontSize = 36.sp, fontWeight = FontWeight.Bold, fontFamily = Poppins,
                        modifier = Modifier.graphicsLayer { alpha = p; translationY = (1f - easeOut(p)) * 40f },
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                t("Every network, every app"), color = Color(0xFF9AA6C4), fontSize = 14.sp, fontFamily = Poppins,
                modifier = Modifier.graphicsLayer { alpha = seg(tm.value, 0.78f, 0.92f); translationY = (1f - seg(tm.value, 0.78f, 0.92f)) * 20f },
            )
        }
    }
}
