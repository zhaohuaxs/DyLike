package me.lingci.dy.player.ui.compose.components

/**
 * 缩略图比例缓存的纯逻辑部分。
 *
 * 缓存键必须带文件版本（lastModified + length）：缩略图会在同一路径上原地重生成，
 * 只按路径缓存会让瀑布流一直按旧比例排版。
 */
internal object ThumbRatioPolicy {

    const val MIN_RATIO = 0.4f
    const val MAX_RATIO = 3f

    fun cacheKey(path: String, lastModified: Long, length: Long): String =
        "$path@$lastModified:$length"

    /** 读不到宽高时返回 null，调用方应返回兜底值且不写缓存。 */
    fun ratioFor(width: Int, height: Int): Float? {
        if (width <= 0 || height <= 0) return null
        return (width.toFloat() / height).coerceIn(MIN_RATIO, MAX_RATIO)
    }
}
