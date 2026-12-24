package me.lingci.dy.player.ui.compose.browser

/**
 * 批量重命名规则（对齐截图弹窗）：
 * - `%d` 代表序号（1,2,3）
 * - `%02d` / `%03d` 代表补零序号（01,02,03 / 001,002）
 * - 不包含占位符时直接在模板后补序号（视频 -> 视频1、视频2）
 * - 自动保留原文件后缀
 */
private val RENAME_PLACEHOLDER = Regex("%0?(\\d*)d")
private val ILLEGAL_FILE_CHARS = setOf('/', '\\', ':', '*', '?', '"', '<', '>', '|')

enum class RenameError {
    BlankTemplate,
    IllegalCharacter,
    DuplicateName,
    NameExists
}

data class RenameTarget(
    val path: String,
    val oldName: String,
    val newName: String
)

sealed interface RenamePlan {
    data class Ready(val targets: List<RenameTarget>) : RenamePlan
    data class Invalid(val error: RenameError) : RenamePlan
}

/** 生成单个文件名（不含后缀）的模板结果；无占位符时直接补序号 */
fun applyRenameTemplate(template: String, index: Int): String {
    val trimmed = template.trim()
    if (!RENAME_PLACEHOLDER.containsMatchIn(trimmed)) return trimmed + index
    return RENAME_PLACEHOLDER.replace(trimmed) { match ->
        val width = match.groupValues[1].toIntOrNull() ?: 0
        if (width > 0) index.toString().padStart(width.coerceAtMost(9), '0') else index.toString()
    }
}

/** 按模板生成完整文件名：扩展名沿用原文件（无后缀时不追加点） */
fun buildRenamedFileName(oldName: String, template: String, index: Int): String {
    val base = applyRenameTemplate(template, index)
    val dot = oldName.lastIndexOf('.')
    val ext = if (dot > 0 && dot < oldName.length - 1) oldName.substring(dot + 1) else ""
    return if (ext.isEmpty()) base else "$base.$ext"
}

fun isValidFileName(name: String): Boolean {
    if (name.isBlank()) return false
    if (name == "." || name == "..") return false
    if (name.any { it in ILLEGAL_FILE_CHARS || it.code < 0x20 }) return false
    if (name.endsWith(" ") || name.endsWith(".")) return false
    return true
}

/**
 * 根据当前选择与目录已有文件名生成完整的重命名计划。
 *
 * 执行前一次性校验全部目标名：非法字符、重名、以及目标名已被目录中其他条目占用。
 * 目标名等于原文件名视为无需改名（允许，不视为冲突）。
 * 占用者是另一个选中项时也直接拒绝，避免顺序改名时互相覆盖。
 */
fun planBatchRename(
    selected: List<Pair<String, String>>,
    template: String,
    existingNames: Collection<String>
): RenamePlan {
    val trimmed = template.trim()
    if (trimmed.isBlank()) return RenamePlan.Invalid(RenameError.BlankTemplate)
    if (!isValidFileName(trimmed)) return RenamePlan.Invalid(RenameError.IllegalCharacter)
    val existing = existingNames.mapTo(HashSet()) { it.lowercase() }
    val seen = HashSet<String>()
    val targets = ArrayList<RenameTarget>(selected.size)
    selected.forEachIndexed { index, (path, oldName) ->
        val newName = buildRenamedFileName(oldName, trimmed, index + 1)
        if (!isValidFileName(newName)) return RenamePlan.Invalid(RenameError.IllegalCharacter)
        val key = newName.lowercase()
        if (!seen.add(key)) return RenamePlan.Invalid(RenameError.DuplicateName)
        if (key != oldName.lowercase() && key in existing) {
            return RenamePlan.Invalid(RenameError.NameExists)
        }
        targets += RenameTarget(path = path, oldName = oldName, newName = newName)
    }
    return RenamePlan.Ready(targets)
}

/** 播放地址比较口径：本地 `file://` 与裸路径视为同一地址 */
fun normalizeVideoUrl(url: String): String {
    val trimmed = url.trim()
    return if (trimmed.startsWith("file://", ignoreCase = true)) trimmed.substring(7) else trimmed
}

/** 拼接存储相对/绝对目录与文件名，保持根目录 "/" 不出现双斜杠 */
fun joinStoragePath(dirPath: String, name: String): String {
    val base = dirPath.trimEnd('/')
    return if (base.isEmpty()) "/$name" else "$base/$name"
}

/** 取文件所在目录（用于在同目录下生成改名后的新路径） */
fun parentStoragePath(path: String): String {
    val trimmed = path.trimEnd('/')
    val lastSlash = trimmed.lastIndexOf('/')
    return if (lastSlash <= 0) "/" else trimmed.substring(0, lastSlash)
}

/** 同目录下改名后的完整路径 */
fun renamedStoragePath(oldPath: String, newName: String): String =
    joinStoragePath(parentStoragePath(oldPath), newName)

/** 文件所在目录的名称（对齐 VideoData.parentPath 约定） */
fun parentFolderName(path: String): String {
    val parent = parentStoragePath(path).trimEnd('/')
    return if (parent.isEmpty()) "" else parent.substringAfterLast('/')
}