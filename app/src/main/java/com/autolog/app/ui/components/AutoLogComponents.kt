package com.autolog.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

@Composable
fun ScreenHeader(title: String, navigation: (@Composable () -> Unit)? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .padding(horizontal = if (navigation == null) 20.dp else 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        navigation?.invoke()
        Text(
            text = title,
            modifier = Modifier.weight(1f).semantics { heading() },
            style = if (navigation == null) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge
        )
    }
}

@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    val shape = MaterialTheme.shapes.large
    if (onClick == null) {
        Surface(modifier = modifier.fillMaxWidth(), shape = shape, border = border) {
            Column(content = content)
        }
    } else {
        Surface(onClick = onClick, modifier = modifier.fillMaxWidth(), shape = shape, border = border) {
            Column(content = content)
        }
    }
}

@Composable
fun IconTile(icon: ImageVector) {
    Box(
        modifier = Modifier
            .size(42.dp)
            .background(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.shapes.small),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
    }
}

@Composable
fun AddButton(description: String, onClick: () -> Unit) {
    FloatingActionButton(
        onClick = onClick,
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        shape = MaterialTheme.shapes.large
    ) {
        Icon(Icons.Filled.Add, contentDescription = description, modifier = Modifier.size(28.dp))
    }
}

@Composable
fun PrimaryButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false
) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 52.dp),
        shape = MaterialTheme.shapes.medium,
        enabled = enabled && !loading
    ) {
        if (loading) {
            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
        } else {
            Text(label, textAlign = TextAlign.Center)
        }
    }
}

@Composable
fun ChoiceRow(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val labelStyle = MaterialTheme.typography.labelMedium
    val measurer = rememberTextMeasurer()
    val labelWidth = options.maxOf { measurer.measure(it, style = labelStyle, maxLines = 1).size.width }
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.surfaceVariant, MaterialTheme.shapes.medium)
            .padding(4.dp)
            .selectableGroup()
    ) {
        val cellWidth = constraints.maxWidth / options.size
        val stack = cellWidth < labelWidth + with(LocalDensity.current) { 12.dp.roundToPx() }
        val option: @Composable (Int, Modifier) -> Unit = { index, modifier ->
            val active = index == selected
            Box(
                modifier = modifier
                    .heightIn(min = 48.dp)
                    .clip(MaterialTheme.shapes.small)
                    .background(if (active) colors.surface else colors.surfaceVariant)
                    .selectable(selected = active, onClick = { onSelect(index) }, role = Role.Tab)
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = options[index],
                    style = labelStyle,
                    textAlign = TextAlign.Center,
                    color = if (active) colors.primary else colors.onSurfaceVariant
                )
            }
        }
        if (stack) {
            Column {
                options.indices.forEach { option(it, Modifier.fillMaxWidth()) }
            }
        } else {
            Row {
                options.indices.forEach { option(it, Modifier.weight(1f)) }
            }
        }
    }
}
