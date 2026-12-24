package me.lingci.dy.player.util

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import me.lingci.lib.base.storage.entity.FileEntity
import me.lingci.lib.base.util.FileOperator
import me.lingci.lib.base.util.extensionFile
import me.lingci.lib.base.util.isVideo
import java.io.File

/**
 * 短视频媒体库的平铺目录扫描。
 *
 * 与长视频「剧集根库按季下钻」不同：短视频没有季的概念，根目录及所有层级子目录里的
 * 视频都收进同一个列表，保持「当前目录文件在前、子目录按自然序依次展开」的深度优先顺序。
 */
object FlatFolderScanner {

    /** 本地与远端统一的最大目录嵌套深度：根目录为第 0 层，最多再向下展开 8 层。 */
    const val MAX_DEPTH = 8

    /** 本地递归收集视频文件；跳过隐藏目录与隐藏文件，目录按自然序展开。 */
    fun collectLocalVideos(
        root: File,
        extensions: List<String>,
        maxDepth: Int = MAX_DEPTH
    ): List<File> {
        if (!root.exists() || !root.isDirectory || !root.canRead()) return emptyList()
        val result = mutableListOf<File>()
        val stack = ArrayDeque<Pair<File, Int>>()
        stack.addLast(root to 0)
        val visited = HashSet<String>()
        while (stack.isNotEmpty()) {
            val (dir, depth) = stack.removeLast()
            val key = runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath)
            if (!visited.add(key)) continue
            val children = dir.listFiles() ?: continue
            val childDirs = ArrayList<File>()
            for (child in children.sortedWith(FileOperator.fileNameComparator())) {
                if (child.isDirectory) {
                    if (!child.name.startsWith(".") && depth < maxDepth) childDirs.add(child)
                } else if (child.extensionFile(extensions)) {
                    result.add(child)
                }
            }
            // 栈后进先出，倒序压栈保证子目录按自然序处理
            for (i in childDirs.lastIndex downTo 0) {
                stack.addLast(childDirs[i] to depth + 1)
            }
        }
        return result
    }

    /**
     * 远端递归收集视频文件。
     *
     * [listChildren] 返回指定目录下的直接子项；隐藏项与父目录入口会被跳过，
     * 已访问目录按规范化路径去重，避免 SMB/WebDAV 符号链接形成环。
     */
    suspend fun collectRemoteFiles(
        rootPath: String,
        maxDepth: Int = MAX_DEPTH,
        listChildren: suspend (String) -> List<FileEntity>
    ): List<FileEntity> {
        val result = mutableListOf<FileEntity>()
        val stack = ArrayDeque<Pair<String, Int>>()
        stack.addLast(rootPath to 0)
        val visited = HashSet<String>()
        while (stack.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val (dirPath, depth) = stack.removeLast()
            val key = normalizeDirKey(dirPath)
            if (!visited.add(key)) continue
            val entries = try {
                listChildren(dirPath)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                continue
            }
            val childDirs = ArrayList<String>()
            for (entry in entries) {
                if (entry.returnParent || entry.name.isBlank() || entry.name.startsWith(".")) continue
                if (entry.isFile) {
                    if (entry.name.isVideo()) result.add(entry)
                } else if (depth < maxDepth && entry.path.isNotBlank()) {
                    if (normalizeDirKey(entry.path) != key) childDirs.add(entry.path)
                }
            }
            for (i in childDirs.lastIndex downTo 0) {
                stack.addLast(childDirs[i] to depth + 1)
            }
        }
        return result
    }

    private fun normalizeDirKey(path: String): String {
        val normalized = path.replace('\\', '/').trimEnd('/')
        return normalized.ifBlank { "/" }
    }
}