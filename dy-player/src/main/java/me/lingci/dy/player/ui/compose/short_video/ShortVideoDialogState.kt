package me.lingci.dy.player.ui.compose.short_video

import me.lingci.dy.player.ui.long_video.PlayInfo
import me.lingci.dy.player.ui.short_video.ShortVideoFileInfo
import me.lingci.dy.player.ui.short_video.ShortVideoRenameRequest
import me.lingci.lib.dm.view.entity.xml.DmItem

/** 评论弹窗一次展示所需的快照；列表使用不可变 List，增删后整份替换以触发重组。 */
data class ShortVideoCommentRequest(
    val videoId: String,
    val items: List<DmItem>,
    val playInfo: PlayInfo?
)

/** 删除确认捕获打开弹窗时的列表位置，避免异步删除期间翻页删错条目。 */
data class ShortVideoDeleteRequest(val position: Int)

/**
 * 短视频页 Compose 弹层的统一状态。
 *
 * Activity 仍是 View/ViewPager2 架构，这里只承载“当前该显示哪个弹窗”和少量跨弹窗快照，
 * 保证同一时间最多只有一个弹窗可见。
 */
data class ShortVideoDialogState(
    val settingsVisible: Boolean = false,
    val timerVisible: Boolean = false,
    val moreVisible: Boolean = false,
    val infoRequest: ShortVideoFileInfo? = null,
    val commentRequest: ShortVideoCommentRequest? = null,
    val renameRequest: ShortVideoRenameRequest? = null,
    val deleteRequest: ShortVideoDeleteRequest? = null,
    val timerStatusText: String = "",
    val timerSelectedMinutes: Int = 0
)
