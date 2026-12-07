package me.lingci.dy.player.ui.short_video

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import me.lingci.dy.player.ui.long_video.PlayInfo
import me.lingci.lib.base.util.AppFile
import me.lingci.lib.base.util.JsonUtil
import me.lingci.lib.base.util.logD
import me.lingci.lib.dm.view.entity.xml.DmItem

/**
 * 短视频评论持久化控制器。
 *
 * Activity 只负责展示入口和刷新当前页计数；评论增删、播放位置绑定和 `info` 目录下的 json
 * 写入集中在这里，避免短视频页继续承载文件格式细节。
 */
class ShortCommentController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val currentPlayPosition: () -> Long,
    private val updateCommentCount: (Int) -> Unit
) {

    /** 读取指定视频的播放信息；文件不存在或解析失败时返回 null。 */
    fun loadPlayInfo(videoId: String): PlayInfo? {
        if (videoId.isBlank()) return null
        return try {
            val file = AppFile(context).buildCustom("info", "${videoId}.json")
            if (file.exists() && file.canRead()) {
                JsonUtil.toEntity<PlayInfo>(file.readText())
            } else {
                null
            }
        } catch (e: Exception) {
            logD("loadPlayInfo failed", e.message)
            null
        }
    }

    /** 新增评论并把结果写回对应视频的播放信息文件。 */
    fun addComment(videoId: String, item: DmItem, playInfo: PlayInfo?): PlayInfo? {
        if (videoId.isBlank()) {
            return null
        }
        val playPosition = currentPlayPosition()
        item.style = "$playPosition"
        val info = playInfo?.copy(
            playSeek = playPosition,
            comments = playInfo.comments.toMutableList()
        ) ?: PlayInfo(playSeek = playPosition)
        info.comments.add(item)
        save(videoId, info)
        updateCommentCount(info.comments.size)
        return info
    }

    /** 删除指定位置的评论并持久化。 */
    fun deleteComment(videoId: String, position: Int, playInfo: PlayInfo?): PlayInfo? {
        if (videoId.isBlank() || playInfo == null) {
            return null
        }
        val info = playInfo.copy(
            playSeek = currentPlayPosition(),
            comments = playInfo.comments.toMutableList()
        )
        if (position in 0 until info.comments.size) {
            info.comments.removeAt(position)
        }
        save(videoId, info)
        updateCommentCount(info.comments.size)
        return info
    }

    /** 读取指定视频已保存的评论数量，用于 ViewPager 页面首次绑定时展示角标。 */
    fun loadCommentCount(videoId: String): Int {
        return try {
            val file = AppFile(context).buildCustom("info", "${videoId}.json")
            if (file.exists() && file.canRead()) {
                val info = JsonUtil.toEntity<PlayInfo>(file.readText())
                info.comments.size
            } else {
                0
            }
        } catch (e: Exception) {
            logD("loadCommentCount failed", e.message)
            0
        }
    }

    /** 异步保存评论信息，避免评论弹窗回调阻塞主线程。 */
    private fun save(videoId: String, info: PlayInfo) {
        scope.launch(Dispatchers.IO) {
            AppFile(context).buildCustom("info", "${videoId}.json").writeText(
                JsonUtil.toJsonString(info)
            )
        }
    }
}
