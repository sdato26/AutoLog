package com.autolog.app.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.autolog.app.R

@Composable
fun CarPlaceholder(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = modifier.background(
            Brush.verticalGradient(listOf(colors.primaryContainer, colors.surfaceVariant))
        ).padding(contentPadding),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(R.drawable.car_placeholder),
            contentDescription = null,
            modifier = Modifier.widthIn(max = 260.dp).fillMaxWidth(0.9f)
        )
    }
}
