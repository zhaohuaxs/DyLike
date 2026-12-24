package me.lingci.dy.player.ui.compose.short_video

import androidx.compose.runtime.Composable

/**
 * 短视频页所有 Compose 弹层的统一入口。
 *
 * Activity 只更新 [ShortVideoDialogState]；这里根据状态渲染对应的 BottomSheet / AlertDialog。
 * 每个弹窗的 dismiss 回调必须把对应状态清空，避免旋转或返回后残留。
 */
@Composable
fun ShortVideoDialogHost(
    state: ShortVideoDialogState,
    onSettingsDismiss: () -> Unit,
    onSettingsChanged: () -> Unit,
    onTimerClose: () -> Unit,
    onMoreDismiss: () -> Unit,
    onMoreInfo: () -> Unit,
    onMoreRename: () -> Unit,
    onMoreDelete: () -> Unit,
    onMoreShare: () -> Unit,
    onTimerDismiss: () -> Unit,
    onTimerSelected: (Int) -> Unit,
    onCommentDismiss: () -> Unit,
    onCommentSend: (String) -> Unit,
    onCommentDelete: (Int) -> Unit,
    onRenameDismiss: () -> Unit,
    onRenameConfirm: (String) -> Unit,
    onDeleteDismiss: () -> Unit,
    onDeleteConfirm: () -> Unit,
    onInfoDismiss: () -> Unit
) {
    if (state.moreVisible) {
        ShortMoreSheet(
            onDismiss = onMoreDismiss,
            onInfo = onMoreInfo,
            onRename = onMoreRename,
            onDelete = onMoreDelete,
            onShare = onMoreShare
        )
    }
    if (state.settingsVisible) {
        ShortSettingsSheet(
            timerStatus = state.timerStatusText,
            onDismiss = onSettingsDismiss,
            onChanged = onSettingsChanged,
            onTimerClose = onTimerClose
        )
    }
    if (state.timerVisible) {
        TimerCloseSheet(
            selectedMinutes = state.timerSelectedMinutes,
            onDismiss = onTimerDismiss,
            onSelect = onTimerSelected
        )
    }
    state.commentRequest?.let { request ->
        ShortCommentSheet(
            request = request,
            onDismiss = onCommentDismiss,
            onSend = onCommentSend,
            onDelete = onCommentDelete
        )
    }
    state.renameRequest?.let { request ->
        ShortRenameDialog(
            request = request,
            onDismiss = onRenameDismiss,
            onConfirm = onRenameConfirm
        )
    }
    state.deleteRequest?.let {
        ShortDeleteVideoDialog(
            onDismiss = onDeleteDismiss,
            onConfirm = onDeleteConfirm
        )
    }
    state.infoRequest?.let { info ->
        ShortVideoFileInfoDialog(
            info = info,
            onDismiss = onInfoDismiss
        )
    }
}
