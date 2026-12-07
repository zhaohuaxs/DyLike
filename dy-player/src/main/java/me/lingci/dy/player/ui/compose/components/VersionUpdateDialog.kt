package me.lingci.dy.player.ui.compose.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import me.lingci.dy.player.R
import me.lingci.dy.player.entity.VersionData
import me.lingci.dy.player.ui.compose.theme.BrandHue
import me.lingci.dy.player.ui.compose.theme.DyLikeTheme
import me.lingci.dy.player.ui.compose.theme.LocalDyLikeColors
import me.lingci.dy.player.ui.compose.theme.ThemeMode

/**
 * 版本更新/公告弹窗（Compose 版）。
 *
 * 行为对齐旧 `VersionDialog`：
 * - `type == 0` 是公告，只展示「确认」；
 * - `type == 1` 是可选更新，可点外部/返回关闭；
 * - `type == 2` 是强制更新，不能关闭；
 * - 旧版取消按钮一直是 `GONE`，因此这里也保持单按钮，非强制更新走外部/返回 dismissal。
 */
@Composable
fun VersionUpdateDialog(
    version: VersionData,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val colors = LocalDyLikeColors.current
    val isAnnouncement = version.type == 0
    val forced = version.type == 2

    AlertDialog(
        onDismissRequest = { if (!forced) onDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = !forced,
            dismissOnClickOutside = !forced
        ),
        containerColor = colors.surface,
        title = {
            Text(
                text = stringResource(
                    if (isAnnouncement) R.string.hint_version_message
                    else R.string.hint_version_update
                ),
                color = colors.textPrimary,
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = version.info,
                    color = colors.textSecondary,
                    style = MaterialTheme.typography.bodyLarge
                )
                if (version.remark.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = version.remark,
                        color = colors.textTertiary,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    stringResource(
                        if (isAnnouncement) R.string.action_confirmed
                        else R.string.action_goto_update
                    )
                )
            }
        }
    )
}

@Preview(showBackground = true, widthDp = 360)
@Composable
fun VersionUpdateDialogPreview() {
    DyLikeTheme(ThemeMode.Dark, BrandHue.Purple, false) {
        VersionUpdateDialog(
            version = VersionData(
                info = "修复播放进度偶发丢失\n优化媒体库滚动性能",
                type = 1,
                versionCode = 31,
                downUrl = "https://example.com",
                remark = "当前版本 0.3.0-d"
            ),
            onDismiss = {},
            onConfirm = {}
        )
    }
}
