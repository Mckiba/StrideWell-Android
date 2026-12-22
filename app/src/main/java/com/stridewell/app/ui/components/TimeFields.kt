package com.stridewell.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import com.stridewell.app.ui.theme.Spacing
import com.stridewell.app.ui.theme.StridewellTheme

/** Hours, minutes and seconds side by side, each up to two digits. Labels shorten at large text. */
@Composable
fun TimeFields(
    hours: String,
    minutes: String,
    seconds: String,
    onHoursChange: (String) -> Unit,
    onMinutesChange: (String) -> Unit,
    onSecondsChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    lastImeAction: ImeAction = ImeAction.Next
) {
    val short = isLargeText()
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        TimeField(hours, onHoursChange, if (short) "Hr" else "Hours", Modifier.weight(1f))
        TimeField(minutes, onMinutesChange, if (short) "Min" else "Minutes", Modifier.weight(1f))
        TimeField(seconds, onSecondsChange, if (short) "Sec" else "Seconds", Modifier.weight(1f), lastImeAction)
    }
}

@Composable
private fun TimeField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    imeAction: ImeAction = ImeAction.Next
) {
    OutlinedTextField(
        value = value,
        onValueChange = { onValueChange(it.filter(Char::isDigit).take(2)) },
        modifier = modifier,
        label = { Text(label, maxLines = 1) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = imeAction)
    )
}

@Composable
private fun TimeFieldsPreviewFrame() {
    StridewellTheme(darkTheme = false) {
        TimeFields("3", "", "", {}, {}, {}, Modifier.padding(Spacing.md))
    }
}

@Preview(name = "Time fields", showBackground = true, widthDp = 360)
@Composable
private fun TimeFieldsPreview() = TimeFieldsPreviewFrame()

@Preview(name = "Time fields, large font", showBackground = true, widthDp = 360, fontScale = 1.6f)
@Composable
private fun TimeFieldsLargeFontPreview() = TimeFieldsPreviewFrame()
