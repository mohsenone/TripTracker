package com.peaks.tracker.ui.onboarding

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp

enum class OnboardArt { Welcome, Map, Track, Tools, Customize }

@Composable
fun OnboardingHero(kind: OnboardArt, modifier: Modifier = Modifier) {
    val skyTop = MaterialTheme.colorScheme.primaryContainer
    val skyBot = MaterialTheme.colorScheme.surface
    val pine = MaterialTheme.colorScheme.primary
    val mist = MaterialTheme.colorScheme.secondary
    val amber = MaterialTheme.colorScheme.tertiary
    val on = MaterialTheme.colorScheme.onPrimaryContainer

    Box(
        modifier = modifier
            .size(220.dp)
            .clip(RoundedCornerShape(36.dp))
            .background(Brush.verticalGradient(listOf(skyTop, skyBot)))
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            when (kind) {
                OnboardArt.Welcome -> {
                    drawCircle(
                        color = amber.copy(alpha = 0.9f),
                        radius = w * 0.11f,
                        center = Offset(w * 0.72f, h * 0.28f)
                    )
                    drawCircle(
                        color = amber.copy(alpha = 0.18f),
                        radius = w * 0.2f,
                        center = Offset(w * 0.72f, h * 0.28f)
                    )
                    val back = Path().apply {
                        moveTo(0f, h * 0.78f)
                        lineTo(w * 0.32f, h * 0.42f)
                        lineTo(w * 0.58f, h * 0.7f)
                        lineTo(w, h * 0.5f)
                        lineTo(w, h)
                        lineTo(0f, h)
                        close()
                    }
                    drawPath(back, pine.copy(alpha = 0.45f))
                    val front = Path().apply {
                        moveTo(0f, h * 0.88f)
                        lineTo(w * 0.42f, h * 0.36f)
                        lineTo(w * 0.62f, h * 0.58f)
                        lineTo(w * 0.82f, h * 0.4f)
                        lineTo(w, h * 0.7f)
                        lineTo(w, h)
                        lineTo(0f, h)
                        close()
                    }
                    drawPath(front, pine)
                    val snow = Path().apply {
                        moveTo(w * 0.42f, h * 0.36f)
                        lineTo(w * 0.5f, h * 0.46f)
                        lineTo(w * 0.38f, h * 0.48f)
                        close()
                    }
                    drawPath(snow, Color.White)
                }
                OnboardArt.Map -> {
                    val sheet = Path().apply {
                        moveTo(w * 0.18f, h * 0.22f)
                        lineTo(w * 0.82f, h * 0.18f)
                        lineTo(w * 0.86f, h * 0.78f)
                        lineTo(w * 0.16f, h * 0.82f)
                        close()
                    }
                    drawPath(sheet, Color.White.copy(alpha = 0.92f))
                    drawPath(sheet, pine.copy(alpha = 0.35f), style = Stroke(6f))
                    drawLine(mist, Offset(w * 0.28f, h * 0.4f), Offset(w * 0.74f, h * 0.36f), 4f)
                    drawLine(mist, Offset(w * 0.26f, h * 0.54f), Offset(w * 0.76f, h * 0.5f), 4f)
                    drawLine(mist, Offset(w * 0.3f, h * 0.68f), Offset(w * 0.7f, h * 0.64f), 4f)
                    drawCircle(pine, w * 0.055f, Offset(w * 0.52f, h * 0.46f))
                    val pin = Path().apply {
                        moveTo(w * 0.52f - w * 0.04f, h * 0.5f)
                        lineTo(w * 0.52f + w * 0.04f, h * 0.5f)
                        lineTo(w * 0.52f, h * 0.62f)
                        close()
                    }
                    drawPath(pin, pine)
                    drawCircle(Color.White, w * 0.018f, Offset(w * 0.52f, h * 0.45f))
                }
                OnboardArt.Track -> {
                    val trail = Path().apply {
                        moveTo(w * 0.16f, h * 0.78f)
                        quadraticBezierTo(w * 0.32f, h * 0.5f, w * 0.5f, h * 0.58f)
                        quadraticBezierTo(w * 0.7f, h * 0.68f, w * 0.84f, h * 0.28f)
                    }
                    drawPath(
                        trail,
                        pine,
                        style = Stroke(width = 14f, cap = StrokeCap.Round)
                    )
                    drawCircle(amber, w * 0.045f, Offset(w * 0.16f, h * 0.78f))
                    drawCircle(Color.White, w * 0.02f, Offset(w * 0.16f, h * 0.78f))
                    drawCircle(pine, w * 0.05f, Offset(w * 0.84f, h * 0.28f))
                    drawCircle(Color.White, w * 0.02f, Offset(w * 0.84f, h * 0.28f))
                    drawCircle(mist, w * 0.028f, Offset(w * 0.5f, h * 0.58f))
                }
                OnboardArt.Tools -> {
                    val c = Offset(w * 0.5f, h * 0.5f)
                    val r = w * 0.32f
                    drawCircle(Color.White.copy(alpha = 0.9f), r, c)
                    drawCircle(pine, r, c, style = Stroke(10f))
                    rotate(-22f, c) {
                        val needle = Path().apply {
                            moveTo(c.x, c.y - r * 0.72f)
                            lineTo(c.x - r * 0.1f, c.y)
                            lineTo(c.x + r * 0.1f, c.y)
                            close()
                        }
                        drawPath(needle, Color(0xFFC62828))
                        val south = Path().apply {
                            moveTo(c.x, c.y + r * 0.62f)
                            lineTo(c.x - r * 0.08f, c.y)
                            lineTo(c.x + r * 0.08f, c.y)
                            close()
                        }
                        drawPath(south, pine.copy(alpha = 0.55f))
                    }
                    drawCircle(on, 8f, c)
                }
                OnboardArt.Customize -> {
                    val colors = listOf(pine, mist, amber, Color(0xFF6B3FA0), Color(0xFFB3262E))
                    colors.forEachIndexed { i, col ->
                        drawRoundRect(
                            color = col,
                            topLeft = Offset(w * 0.18f + i * w * 0.13f, h * 0.32f),
                            size = Size(w * 0.11f, h * 0.38f),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(18f, 18f)
                        )
                    }
                }
            }
        }
    }
}
