package com.maybenotcat.ekd01

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import java.math.RoundingMode

internal data class NumberEdit(val label: Int, val value: Int, val scale: Int,
                               val bounds: IntRange, val step: Int = 1, val apply: (Int) -> Unit)
internal fun parseScaledNumber(text: String, scale: Int, bounds: IntRange, step: Int = 1): Int? = runCatching {
    text.replace(',', '.').trim().toBigDecimal().multiply(scale.toBigDecimal())
        .setScale(0, RoundingMode.UNNECESSARY).intValueExact()
}.getOrNull()?.takeIf { it in bounds && step > 0 && (it - bounds.first) % step == 0 }

@Composable
internal fun NumberEditDialog(field: NumberEdit, enabled: Boolean, onDismiss: () -> Unit) {
    var text by remember(field) { mutableStateOf(field.value.toBigDecimal().divide(field.scale.toBigDecimal()).stripTrailingZeros().toPlainString()) }
    val parsed = remember(text, field) { parseScaledNumber(text, field.scale, field.bounds, field.step) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(field.label)) },
        text = { OutlinedTextField(text, { text = it }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), isError = parsed == null) },
        confirmButton = { TextButton(enabled = parsed != null && enabled, onClick = { field.apply(parsed!!); onDismiss() }) { Text(stringResource(android.R.string.ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } })
}
