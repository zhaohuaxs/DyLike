package me.lingci.dy.player.ui.compose.short_video

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import me.lingci.dy.player.R
import me.lingci.dy.player.util.SpUtil
import me.lingci.lib.player.danmaku.PlayerInitializer

/**
 * 短视频长按设置弹窗。
 *
 * 开关与长按倍速仍直接写 [PlayerInitializer.Player] 和 SharedPreferences，和旧实现保持一致；
 * 每次修改后通过 [onChanged] 让 Activity 刷新循环、起播与沉浸状态。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShortSettingsSheet(
    timerStatus: String,
    onDismiss: () -> Unit,
    onChanged: () -> Unit,
    onTimerClose: () -> Unit
) {
    val context = LocalContext.current
    val spUtil = remember(context) { SpUtil(context) }
    var showTitle by remember { mutableStateOf(PlayerInitializer.Player.shortShowTitle) }
    var showLike by remember { mutableStateOf(PlayerInitializer.Player.shortShowLike) }
    var showComment by remember { mutableStateOf(PlayerInitializer.Player.shortShowComment) }
    var showSeekbar by remember { mutableStateOf(PlayerInitializer.Player.shortShowSeekbar) }
    var showPager by remember { mutableStateOf(PlayerInitializer.Player.shortShowPager) }
    var hideSysBar by remember { mutableStateOf(!PlayerInitializer.Player.shortShowSysBar) }
    var autoNext by remember { mutableStateOf(PlayerInitializer.Player.shortAutoNext) }
    var showMore by remember { mutableStateOf(PlayerInitializer.Player.shortShowMore) }
    var leftSpeed by remember { mutableStateOf(PlayerInitializer.Player.shortLeftSpeed) }
    var rightSpeed by remember { mutableStateOf(PlayerInitializer.Player.shortRightSpeed) }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        ) {
            TransparentDialogBarsEffect()
            Text(
                text = "倍数设置",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = 4.dp, bottom = 8.dp)
            )
            SpeedRow(
                label = "左边长按",
                selected = leftSpeed,
                onSelect = { speed ->
                    leftSpeed = speed
                    PlayerInitializer.Player.shortLeftSpeed = speed
                    onChanged()
                }
            )
            SpeedRow(
                label = "右边长按",
                selected = rightSpeed,
                onSelect = { speed ->
                    rightSpeed = speed
                    PlayerInitializer.Player.shortRightSpeed = speed
                    onChanged()
                }
            )

            Text(
                text = "开关",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = 12.dp, bottom = 4.dp)
            )
            SettingSwitchRow("显示视频标题", showTitle) {
                showTitle = it
                PlayerInitializer.Player.shortShowTitle = it
                spUtil.showShortTitle = it
                onChanged()
            }
            SettingSwitchRow("显示点赞按钮", showLike) {
                showLike = it
                PlayerInitializer.Player.shortShowLike = it
                spUtil.showShortLike = it
                onChanged()
            }
            SettingSwitchRow("显示评论按钮", showComment) {
                showComment = it
                PlayerInitializer.Player.shortShowComment = it
                spUtil.showShortComment = it
                onChanged()
            }
            SettingSwitchRow("显示进度条", showSeekbar) {
                showSeekbar = it
                PlayerInitializer.Player.shortShowSeekbar = it
                spUtil.showShortSeekbar = it
                onChanged()
            }
            SettingSwitchRow("显示进度标识", showPager) {
                showPager = it
                PlayerInitializer.Player.shortShowPager = it
                spUtil.showShortPager = it
                onChanged()
            }
            SettingSwitchRow("沉浸体验", hideSysBar) {
                hideSysBar = it
                PlayerInitializer.Player.shortShowSysBar = !it
                spUtil.showSysBar = !it
                onChanged()
            }
            SettingSwitchRow("自动连播", autoNext) {
                autoNext = it
                PlayerInitializer.Player.shortAutoNext = it
                spUtil.shortPlayNext = it
                onChanged()
            }
            SettingSwitchRow(stringResource(R.string.hint_show_more), showMore) {
                showMore = it
                PlayerInitializer.Player.shortShowMore = it
                spUtil.showShortMore = it
                onChanged()
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clickable(onClick = onTimerClose),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.hint_timer_close),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = timerStatus,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SpeedRow(
    label: String,
    selected: Float,
    onSelect: (Float) -> Unit
) {
    val options = listOf(0.5f to "0.5x", 1f to "1x", 1.5f to "1.5x", 2f to "2x", 2.5f to "2.5x", 3f to "3x")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(64.dp)
        )
        options.forEach { (speed, text) ->
            SpeedTextButton(
                text = text,
                selected = selected == speed,
                onClick = { onSelect(speed) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun SpeedTextButton(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    TextButton(
        onClick = onClick,
        modifier = modifier.height(40.dp),
        contentPadding = PaddingValues(0.dp)
    ) {
        Text(
            text = text,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            textAlign = TextAlign.Center,
            maxLines = 1
        )
    }
}

@Composable
private fun SettingSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
    Spacer(Modifier.height(2.dp))
}
