package me.lingci.dy.player.ui.compose.short_video

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import me.lingci.dy.player.R
import me.lingci.dy.player.ui.short_video.ShortVideoRenameRequest

/**
 * 文件名修改弹窗。输入框只编辑主文件名，扩展名由 Activity 在提交时重新拼回，
 * 避免用户误改后缀导致文件类型变化。
 */
@Composable
fun ShortRenameDialog(
    request: ShortVideoRenameRequest,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember(request) { mutableStateOf(request.baseName) }
    var error by remember(request) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.hint_rename)) },
        text = {
            Column {
                TransparentDialogBarsEffect()
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        if (error) error = false
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    isError = error,
                    label = { Text(stringResource(R.string.hint_file_name)) },
                    supportingText = if (error) {
                        { Text("文件名不能为空", color = MaterialTheme.colorScheme.error) }
                    } else {
                        null
                    }
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val trimmed = name.trim()
                if (trimmed.isBlank()) {
                    error = true
                } else {
                    error = false
                    onConfirm(trimmed)
                }
            }) {
                Text(stringResource(R.string.action_confirmed))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

/** 删除当前视频的二次确认，替代 ShortVideoFileActions 里的 AlertDialog.Builder。 */
@Composable
fun ShortDeleteVideoDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.hint_delete_video)) },
        text = {
            Column {
                TransparentDialogBarsEffect()
                Text(stringResource(R.string.hint_delete_video_desc))
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.action_confirmed))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}
