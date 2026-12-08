package me.lingci.dy.player.ui.compose.media_add

import me.lingci.dy.player.entity.CoverType
import me.lingci.dy.player.entity.MediaData

/**
 * 媒体编辑的读改写规则：只覆盖表单字段，来源与运行时状态全部保留。
 *
 * 历史问题：编辑远端库时用解析出的新实体整行覆盖，导致 type/storageType/storageId、
 * 置顶、上次播放、OP/ED 偏移等字段被清空或降级成本地库。
 */
internal object MediaEditPolicy {

    fun applyForm(
        original: MediaData,
        title: String,
        path: String,
        coverType: CoverType,
        showFile: String,
        playMode: Int,
    ): MediaData = original.copy(
        title = title.trim(),
        path = path,
        coverType = coverType,
        showFile = showFile,
        playMode = playMode,
    )
}
