package me.lingci.dy.player.ui.compose.short_video

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import me.lingci.dy.player.R

private val timerPresets = listOf(10, 20, 30, 45, 60)

/**
 * 定时关闭底部弹窗。
 *
 * 预设分钟直接回调；自定义分钟在二级 Compose AlertDialog 中校验 1~999，校验通过后再回调。
 * 当前选中项由 [selectedMinutes] 决定，自定义值不在预设列表时高亮“自定义”。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimerCloseSheet(
    selectedMinutes: Int,
    onDismiss: () -> Unit,
    onSelect: (Int) -> Unit
) {
    var customVisible by remember { mutableStateOf(false) }
    var customText by remember { mutableStateOf("") }
    var customError by remember { mutableStateOf<String?>(null) }
    val customInvalidText = stringResource(R.string.hint_timer_custom_invalid)

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        ) {
            TransparentDialogBarsEffect()
            Text(
                text = stringResource(R.string.hint_timer_close),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = 4.dp, bottom = 8.dp)
            )
            TimerOption(
                label = stringResource(R.string.timer_off),
                selected = selectedMinutes == 0,
                onClick = { onSelect(0) }
            )
            timerPresets.forEach { minutes ->
                TimerOption(
                    label = when (minutes) {
                        10 -> stringResource(R.string.timer_10_min)
                        20 -> stringResource(R.string.timer_20_min)
                        30 -> stringResource(R.string.timer_30_min)
                        45 -> stringResource(R.string.timer_45_min)
                        else -> stringResource(R.string.timer_60_min)
                    },
                    selected = selectedMinutes == minutes,
                    onClick = { onSelect(minutes) }
                )
            }
            TimerOption(
                label = stringResource(R.string.timer_custom),
                selected = selectedMinutes > 0 && selectedMinutes !in timerPresets,
                onClick = {
                    customError = null
                    customText = if (selectedMinutes > 0 && selectedMinutes !in timerPresets) {
                        selectedMinutes.toString()
                    } else {
                        ""
                    }
                    customVisible = true
                }
            )
        }
    }

    if (customVisible) {
        AlertDialog(
            onDismissRequest = {
                customVisible = false
                customError = null
            },
            title = { Text(stringResource(R.string.hint_timer_close)) },
            text = {
                Column {
                    TransparentDialogBarsEffect()
                    OutlinedTextField(
                        value = customText,
                        onValueChange = {
                            customText = it.filter(Char::isDigit)
                            customError = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        isError = customError != null,
                        label = { Text(stringResource(R.string.hint_timer_custom_input)) },
                        supportingText = customError?.let { error -> { Text(error) } },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val minutes = customText.toIntOrNull()
                    if (minutes == null || minutes !in 1..999) {
                        customError = customInvalidText
                    } else {
                        customVisible = false
                        customError = null
                        onSelect(minutes)
                    }
                }) {
                    Text(stringResource(R.string.action_confirmed))
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    customVisible = false
                    customError = null
                }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun TimerOption(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val background = if (selected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surface
    }
    Text(
        text = label,
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodyLarge,
        color = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(background)
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp)
    )
}
