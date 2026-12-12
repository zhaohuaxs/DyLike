package me.lingci.dy.player.util

import me.lingci.dy.player.core.ShortTitleStrategy
import me.lingci.lib.player.danmaku.PlayerInitializer

/**
 * 短视频标题格式化器。
 *
 * 处理流程：
 * 1. 去扩展名
 * 2. 按 strategy 处理首行 / 剩余
 * 3. 按分隔符拆分剩余为多行
 * 4. 应用最大行数限制
 * 5. 把自定义开头文本拼到指定行行首（见 [applyPrefix]）
 *
 * 所有策略对异常输入（无分隔符、非法正则等）均回退为「去扩展名原样显示」，
 * 保证任何文件名都能安全展示。
 */
object ShortTitleFormatter {

    /** 默认分隔符，非法分隔符回退使用。 */
    private const val DEFAULT_DELIMITER = "-"

    /**
     * 便捷重载：直接从 [PlayerInitializer.Player] 读取运行时策略参数格式化标题。
     * 供 Adapter / Activity 等业务侧统一调用，避免重复样板代码。
     */
    fun format(rawName: String): String {
        return format(
            rawName = rawName,
            strategy = ShortTitleStrategy.fromValue(PlayerInitializer.Player.shortTitleStrategy),
            delimiter = PlayerInitializer.Player.shortTitleDelimiter,
            regex = PlayerInitializer.Player.shortTitleRegex,
            maxLines = PlayerInitializer.Player.shortTitleMaxLines,
            prefix = PlayerInitializer.Player.shortTitlePrefix,
            prefix2 = PlayerInitializer.Player.shortTitlePrefixLine2
        )
    }

    /**
     * 把原始文件名格式化为展示标题（多行用 \n 分隔）。
     *
     * @param rawName 原始文件名（VideoData.name，可能含扩展名）
     * @param strategy 策略
     * @param delimiter 分隔符（单字符，如 "-" "_"；非法则回退 "-"）
     * @param regex 首行正则（仅 REGEX_FIRST 用；空则回退为 FIRST_LINE 语义）
     * @param maxLines 最大行数（0 = 不限制）
     * @param prefix 首行开头文本（按字面拼接；纯空白 = 不启用；RAW 策略忽略）
     * @param prefix2 第二行开头文本（仅当标题确实有第二行时拼接；同样纯空白 = 关闭）
     */
    fun format(
        rawName: String,
        strategy: ShortTitleStrategy,
        delimiter: String,
        regex: String,
        maxLines: Int,
        prefix: String = "",
        prefix2: String = ""
    ): String {
        if (rawName.isBlank()) return rawName
        // 1. 去扩展名
        val base = rawName.substringBeforeLast(".")
        if (strategy == ShortTitleStrategy.RAW) return base

        val delim = sanitizeDelimiter(delimiter)
        val body = when (strategy) {
            ShortTitleStrategy.SPLIT_ALL -> joinLines(base.split(delim), maxLines)
            ShortTitleStrategy.FIRST_LINE -> splitByFirstDelimiter(base, delim, maxLines)
            ShortTitleStrategy.REGEX_FIRST -> extractFirstByRegex(base, delim, regex, maxLines)
            ShortTitleStrategy.RAW -> base
        }
        // 前缀放在最后一步：maxLines 折叠已经完成，前缀不会卷进「末行合并」里
        return applyPrefix(body, prefix, prefix2)
    }

    /**
     * 把两段自定义开头文本分别拼到首行、第二行行首。
     *
     * - 按字面拼接：不 trim、不补分隔符也不补空格，要分隔符就把字符写进文本里（如 `UP-VLOG-`）
     * - 纯空白视为关闭；换行会被剔除，避免文本自身破坏「第几行」的语义
     * - [prefix2] 只在该行真实存在时生效：只有一行时第二行文本不显示，也不会挤到首行
     * - 该行已经以对应文本开头时跳过，避免文件名自带同款前缀后拼出双份
     */
    fun applyPrefix(body: String, prefix: String, prefix2: String = ""): String {
        if (body.isEmpty()) return body
        val lines = body.split("\n").toMutableList()
        for ((index, raw) in listOf(0 to prefix, 1 to prefix2)) {
            if (index >= lines.size) continue
            val text = raw.replace("\r", "").replace("\n", "")
            if (text.isBlank() || lines[index].startsWith(text)) continue
            lines[index] = text + lines[index]
        }
        return lines.joinToString("\n")
    }

    private fun sanitizeDelimiter(delimiter: String): String {
        return if (delimiter.length == 1) delimiter else DEFAULT_DELIMITER
    }

    /** 分隔符前作首行，剩余按分隔符换行。无分隔符则原样返回。 */
    private fun splitByFirstDelimiter(base: String, delim: String, maxLines: Int): String {
        val idx = base.indexOf(delim)
        if (idx < 0) return base
        val first = base.substring(0, idx).trim()
        val rest = base.substring(idx + delim.length)
        val restLines = rest.split(delim).map { it.trim() }.filter { it.isNotEmpty() }
        return joinLines(listOf(first) + restLines, maxLines)
    }

    /**
     * 正则提取首行，剩余按分隔符换行。
     * - 正则为空 / 非法 / 无匹配 → 回退 [splitByFirstDelimiter]。
     * - 优先取第一个捕获组，否则取整个匹配。
     */
    private fun extractFirstByRegex(
        base: String,
        delim: String,
        regex: String,
        maxLines: Int
    ): String {
        if (regex.isBlank()) return splitByFirstDelimiter(base, delim, maxLines)
        val match = try {
            Regex(regex).find(base)
        } catch (e: Exception) {
            // 非法正则，回退首行提取
            null
        } ?: return splitByFirstDelimiter(base, delim, maxLines)

        // 正则没有捕获组时 groups[1] 会抛 IndexOutOfBoundsException，先按 groupCount 判断
        val captured = if (match.groups.size > 1) match.groups[1]?.value else null
        val first = (captured ?: match.value).trim().ifEmpty {
            return splitByFirstDelimiter(base, delim, maxLines)
        }
        val rest = base.removeRange(match.range).trim()
        val restLines = rest.split(delim).map { it.trim() }.filter { it.isNotEmpty() }
        return joinLines(listOf(first) + restLines, maxLines)
    }

    /** 拼接多行；超过最大行数时末行合并剩余内容。 */
    private fun joinLines(lines: List<String>, maxLines: Int): String {
        val filtered = lines.filter { it.isNotEmpty() }
        if (filtered.isEmpty()) return ""
        if (maxLines in 1 until filtered.size) {
            val head = filtered.take(maxLines - 1)
            val tail = filtered.drop(maxLines - 1).joinToString("")
            return (head + tail).joinToString("\n")
        }
        return filtered.joinToString("\n")
    }

}
