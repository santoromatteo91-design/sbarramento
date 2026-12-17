package com.example.sbarramento

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

// Icone disegnate a mano: così l'app non ha bisogno di librerie di icone in più.

@Composable
fun IconaLucchetto(colore: Color, dimensione: Dp = 20.dp) {
    Canvas(Modifier.size(dimensione)) {
        val w = size.width
        val h = size.height
        drawArc(
            color = colore,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(w * 0.30f, h * 0.12f),
            size = Size(w * 0.40f, h * 0.50f),
            style = Stroke(width = w * 0.09f)
        )
        drawRoundRect(
            color = colore,
            topLeft = Offset(w * 0.20f, h * 0.40f),
            size = Size(w * 0.60f, h * 0.46f),
            cornerRadius = CornerRadius(w * 0.09f, w * 0.09f)
        )
    }
}

@Composable
fun IconaCampana(colore: Color, dimensione: Dp = 20.dp) {
    Canvas(Modifier.size(dimensione)) {
        val w = size.width
        val h = size.height
        val corpo = Path().apply {
            moveTo(w * 0.14f, h * 0.76f)
            lineTo(w * 0.86f, h * 0.76f)
            lineTo(w * 0.78f, h * 0.66f)
            lineTo(w * 0.78f, h * 0.42f)
            arcTo(
                rect = Rect(w * 0.22f, h * 0.14f, w * 0.78f, h * 0.70f),
                startAngleDegrees = 0f,
                sweepAngleDegrees = -180f,
                forceMoveTo = false
            )
            lineTo(w * 0.22f, h * 0.66f)
            close()
        }
        drawPath(corpo, colore)
        drawCircle(colore, radius = w * 0.09f, center = Offset(w * 0.5f, h * 0.88f))
        drawCircle(colore, radius = w * 0.05f, center = Offset(w * 0.5f, h * 0.12f))
    }
}

@Composable
fun IconaIngranaggio(colore: Color, dimensione: Dp = 20.dp) {
    Canvas(Modifier.size(dimensione)) {
        val w = size.width
        val centro = Offset(w / 2f, size.height / 2f)
        drawCircle(colore, radius = w * 0.21f, center = centro, style = Stroke(width = w * 0.09f))
        for (i in 0 until 8) {
            val angolo = i * Math.PI / 4.0
            val c = cos(angolo).toFloat()
            val s = sin(angolo).toFloat()
            drawLine(
                color = colore,
                start = Offset(centro.x + c * w * 0.27f, centro.y + s * w * 0.27f),
                end = Offset(centro.x + c * w * 0.42f, centro.y + s * w * 0.42f),
                strokeWidth = w * 0.13f,
                cap = StrokeCap.Round
            )
        }
    }
}
