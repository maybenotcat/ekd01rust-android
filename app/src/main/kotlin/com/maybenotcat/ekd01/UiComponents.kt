package com.maybenotcat.ekd01

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
fun ScreenHeader(title: String, onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        FilledTonalIconButton(onClick = onClose) { Chevron(back = true, description = stringResource(R.string.close)) }
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
    }
}

@Composable
fun Chevron(back: Boolean = false, description: String? = null) {
    val color = LocalContentColor.current
    Canvas(Modifier.size(20.dp).then(if (description == null) Modifier else
        Modifier.semantics { contentDescription = description })) {
        val x = if (back) .6f else .4f
        val mid = if (back) .35f else .65f
        drawLine(color, Offset(size.width * x, size.height * .25f), Offset(size.width * mid, size.height * .5f), 2.dp.toPx(), StrokeCap.Round)
        drawLine(color, Offset(size.width * mid, size.height * .5f), Offset(size.width * x, size.height * .75f), 2.dp.toPx(), StrokeCap.Round)
    }
}

@Composable
fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, top = 18.dp, bottom = 8.dp))
}

@Composable
fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()) { Column(content = content) }
}

@Composable
fun NavigationRow(title: String, subtitle: String? = null, enabled: Boolean = true, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .padding(horizontal = 18.dp, vertical = 17.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else .45f))
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant) { Chevron() }
    }
}

@Composable
fun InformationTile(title: String, value: String?) {
    SettingsCard {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value ?: "—", style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
fun MessageCard(message: String, error: Boolean = false) {
    Surface(shape = RoundedCornerShape(16.dp),
        color = if (error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainer,
        contentColor = if (error) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth()) {
        Text(message, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

enum class NavigationSymbol { RIDE, TELEMETRY, SETTINGS }

@Composable
fun NavigationIcon(symbol: NavigationSymbol) {
    val color = LocalContentColor.current
    Canvas(Modifier.size(24.dp)) {
        val line = 1.8.dp.toPx()
        when (symbol) {
            NavigationSymbol.RIDE -> {
                drawCircle(color, size.width * .35f, Offset(size.width * .5f, size.height * .5f), style = Stroke(line))
                drawLine(color, Offset(size.width * .5f, size.height * .5f), Offset(size.width * .72f, size.height * .28f), line, StrokeCap.Round)
                drawCircle(color, 2.dp.toPx(), Offset(size.width * .5f, size.height * .5f))
            }
            NavigationSymbol.TELEMETRY -> repeat(3) { index ->
                val height = size.height * (.32f + index * .2f)
                drawRoundRect(color, Offset(size.width * (.12f + index * .29f), size.height * .85f - height),
                    Size(size.width * .18f, height), CornerRadius(2.dp.toPx()))
            }
            NavigationSymbol.SETTINGS -> repeat(3) { index ->
                val y = size.height * (.22f + index * .28f)
                drawLine(color, Offset(size.width * .12f, y), Offset(size.width * .88f, y), line, StrokeCap.Round)
                drawCircle(color, 3.dp.toPx(), Offset(size.width * (if (index == 1) .65f else .35f), y))
            }
        }
    }
}
