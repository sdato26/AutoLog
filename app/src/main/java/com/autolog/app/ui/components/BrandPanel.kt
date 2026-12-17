package com.autolog.app.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.autolog.app.R
import com.autolog.app.ui.theme.BluePrimary
import com.autolog.app.ui.theme.BluePrimaryDark

private val brandGradient = Brush.linearGradient(listOf(BluePrimaryDark, BluePrimary, Color(0xFF123991)))

@Composable
fun BrandPanel(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier = modifier
            .clipToBounds()
            .background(brandGradient)
            .drawBehind {
                val radius = size.width * 0.39f
                val center = Offset(size.width * 1.03f, size.height * 0.76f)
                val white = Color.White
                drawCircle(white.copy(alpha = 0.05f), radius, center)
                drawCircle(white.copy(alpha = 0.10f), radius * 1.08f, center, style = Stroke(1.dp.toPx()))
                drawCircle(white.copy(alpha = 0.10f), radius * 0.74f, center, style = Stroke(1.dp.toPx()))
                repeat(45) { index ->
                    val major = index % 5 == 0
                    rotate(4f * index, pivot = center) {
                        drawLine(
                            color = white.copy(alpha = if (major) 0.13f else 0.07f),
                            start = center + Offset(0f, radius * 0.96f),
                            end = center + Offset(0f, radius * if (major) 0.82f else 0.9f),
                            strokeWidth = if (major) 2.dp.toPx() else 1.dp.toPx()
                        )
                    }
                }
            },
        contentAlignment = Alignment.Center,
        content = content
    )
}

@Composable
fun BrandLogo() {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Image(
            painter = painterResource(R.drawable.ic_launcher_foreground_img),
            contentDescription = null,
            modifier = Modifier.size(108.dp).drawBehind {
                drawCircle(Color.White, radius = size.minDimension * 0.39f)
            }
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "AutoLog",
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center,
            color = Color.White
        )
    }
}
