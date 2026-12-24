package me.lingci.dy.player.ui.compose.short_video

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.lingci.dy.player.R
import me.lingci.lib.base.R as BaseR

/**
 * 短视频“更多”底部弹窗：文件信息、重命名、删除、分享。
 * 点击动作后由 Activity 统一收起本弹窗并打开下一级弹窗。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShortMoreSheet(
    onDismiss: () -> Unit,
    onInfo: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onShare: () -> Unit
) {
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
                .padding(bottom = 16.dp)
        ) {
            TransparentDialogBarsEffect()
            MoreActionRow(
                iconRes = R.drawable.ic_info_outline_24,
                label = stringResource(R.string.action_file_info),
                onClick = onInfo
            )
            MoreActionRow(
                iconRes = R.drawable.ic_drive_file_rename_outline_24,
                label = stringResource(R.string.action_rename),
                onClick = onRename
            )
            MoreActionRow(
                iconRes = BaseR.drawable.ic_delete_24,
                label = stringResource(R.string.action_delete),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                onClick = onDelete
            )
            MoreActionRow(
                iconRes = R.drawable.ic_share_24,
                label = stringResource(R.string.action_share),
                onClick = onShare
            )
        }
    }
}

@Composable
private fun MoreActionRow(
    iconRes: Int,
    label: String,
    tint: Color? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = label,
            modifier = Modifier.size(24.dp),
            tint = tint ?: MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.width(16.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
