package me.lingci.dy.player.ui.compose.library

import me.lingci.dy.player.room.entity.ResumeRow

/**
 * 首页「继续观看」的稳定 key 规则。
 *
 * SQL 侧已按 `(updated_at DESC, id DESC)` 为每个 sourceKey 选出唯一最新行；
 * 这里再做一次 sourceKey 去重，保证 LazyRow 的 mediaId 不会重复。
 */
internal object ResumeKeyPolicy {

    const val LIBRARY_PREFIX = "lib:"

    /** `lib:<mediaId>` 还原为 mediaId；其他来源保持原样。 */
    fun mediaId(sourceKey: String): String = sourceKey.removePrefix(LIBRARY_PREFIX)

    /** 输入需已按最新优先排序；同一 sourceKey 只保留第一条。 */
    fun selectLatest(rows: List<ResumeRow>): List<ResumeRow> = rows.distinctBy { it.sourceKey }
}
