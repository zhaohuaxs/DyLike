package me.lingci.dy.player.ui.short_video

import android.content.Intent
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.system.Os
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.lingci.dy.player.R
import me.lingci.dy.player.entity.MediaData
import me.lingci.dy.player.entity.VideoData
import me.lingci.dy.player.room.DatabaseManager
import me.lingci.dy.player.ui.compose.browser.BrowserVideoOps
import me.lingci.dy.player.ui.compose.model.formatDuration
import me.lingci.dy.player.ui.compose.model.formatFileSize
import me.lingci.dy.player.util.AppUtil
import me.lingci.dy.player.util.LibraryCompat
import me.lingci.dy.player.util.ShortTitleFormatter
import me.lingci.dy.player.util.SpUtil
import me.lingci.dy.player.util.thumb.RemoteThumbSource
import me.lingci.dy.player.view.ShortVideoControlView
import me.lingci.dy.player.view.ShortVideoController
import me.lingci.lib.base.storage.IStorage
import me.lingci.lib.base.util.logD
import me.lingci.lib.base.util.md5
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 重命名请求：捕获打开弹窗时的位置和主文件名，提交时仍按该位置改名。 */
data class ShortVideoRenameRequest(
    val position: Int,
    val baseName: String,
    val extension: String
)

/** “文件信息”弹窗快照；字段均为格式化后的展示文本，空串表示该项无数据。 */
data class ShortVideoFileInfo(
    val name: String,
    val resolution: String = "",
    val codec: String = "",
    val duration: String = "",
    val frameRate: String = "",
    val bitRate: String = "",
    val size: String = "",
    val createdTime: String = "",
    val modifiedTime: String = ""
)

/**
 * 短视频文件操作入口。
 *
 * 这里封装重命名、删除和分享，统一处理本地文件与媒体库存储源解析。Activity 通过回调
 * 提供当前播放位置和 UI 刷新动作，避免文件 IO 逻辑和页面播放编排混在一起。
 *
 * 列表/adapter/controller 均以函数形式注入，保证页面重建或字段重新赋值后仍能读到最新引用。
 */
class ShortVideoFileActions(
    private val activity: FragmentActivity,
    private val scope: CoroutineScope,
    private val spUtil: SpUtil,
    private val mediaData: () -> MediaData?,
    private val videoList: () -> MutableList<VideoData>,
    private val currentPosition: () -> Int,
    private val adapter: () -> ShortVideoAdapter,
    private val controller: () -> ShortVideoController,
    private val currentControlView: () -> ShortVideoControlView?,
    private val removeItemById: (String) -> Unit
) {

    /** 构造重命名弹窗需要的当前文件信息；无法定位当前项时返回 null。 */
    fun buildRenameRequest(): ShortVideoRenameRequest? {
        val position = currentPosition()
        val videoList = videoList()
        if (position !in videoList.indices) return null
        val videoData = videoList[position]
        return ShortVideoRenameRequest(
            position = position,
            baseName = videoData.name.substringBeforeLast(".", videoData.name),
            extension = videoData.videoUrl.substringAfterLast(".", "")
        )
    }

    /**
     * 读取当前视频的“文件信息”快照（文件属性 + 容器/轨道元数据），必须在协程中调用。
     * 文件属性优先本地 stat；远端条目用列表缓存值，缺失时按存储源 getFileInfo 兜底。
     * 分辨率/编码/时长等由 MediaMetadataRetriever 解复用得到，本地直接读路径，
     * 远端复用 RemoteThumbSource 的随机读数据源（与缩略图同一条链路）。
     */
    suspend fun loadCurrentFileInfo(): ShortVideoFileInfo? {
        val position = currentPosition()
        val list = videoList()
        if (position !in list.indices) return null
        val videoData = list[position]
        return withContext(Dispatchers.IO) {
            try {
                readFileInfo(videoData)
            } catch (e: Exception) {
                logD("loadFileInfo failed", e.message)
                ShortVideoFileInfo(name = videoData.name)
            }
        }
    }

    /** 按重命名请求提交新主文件名，扩展名沿用原文件。 */
    fun rename(request: ShortVideoRenameRequest, newBaseName: String) {
        val newName = if (request.extension.isBlank()) {
            newBaseName
        } else {
            "$newBaseName.${request.extension}"
        }
        renameVideo(request.position, newName)
    }

    /** 删除确认通过后按打开确认框时的位置执行删除。 */
    fun deleteAt(position: Int) {
        deleteVideo(position)
    }

    /** 分享当前视频；远程文件会先下载到外部缓存目录再通过 FileProvider 暴露。 */
    fun shareVideo() {
        val position = currentPosition()
        val videoList = videoList()
        if (position !in videoList.indices) return
        val videoData = videoList[position]

        scope.launch(Dispatchers.IO) {
            try {
                val file = if (videoData.videoUrl.startsWith("/") || videoData.videoUrl.startsWith("file://")) {
                    File(videoData.videoUrl)
                } else {
                    val cacheFile = File(activity.externalCacheDir, "share/${videoData.name}")
                    if (!cacheFile.exists()) {
                        cacheFile.parentFile?.mkdirs()
                        val storage = resolveStorage(videoData)
                        if (storage == null) {
                            withContext(Dispatchers.Main) {
                                Toast.makeText(activity, "无法分享远程文件", Toast.LENGTH_SHORT).show()
                            }
                            return@launch
                        }
                        // 先写临时文件，成功后再原子改名。否则下载中断留下的半成品
                        // 会被下面的 exists() 判定当成完整缓存，直接分享出去。
                        val tempFile = File(cacheFile.parentFile, "${cacheFile.name}.part")
                        tempFile.delete()
                        val downloaded = storage.download(videoData.videoUrl, tempFile.absolutePath)
                        if (!downloaded || !tempFile.renameTo(cacheFile)) {
                            tempFile.delete()
                            withContext(Dispatchers.Main) {
                                Toast.makeText(activity, "下载失败，无法分享", Toast.LENGTH_SHORT).show()
                            }
                            return@launch
                        }
                    }
                    cacheFile
                }

                if (!file.exists()) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(activity, "文件不存在", Toast.LENGTH_SHORT).show()
                    }
                    return@launch
                }

                val uri = FileProvider.getUriForFile(
                    activity,
                    "${activity.packageName}.provider",
                    file
                )
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "video/*"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                withContext(Dispatchers.Main) {
                    activity.startActivity(Intent.createChooser(intent, activity.getString(R.string.hint_share_video)))
                }
            } catch (e: Exception) {
                logD("shareVideo failed", e.message)
                withContext(Dispatchers.Main) {
                    Toast.makeText(activity, activity.getString(R.string.action_share) + "失败", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    /** 在 IO 线程执行重命名，并在主线程同步列表标题和控制器标题。 */
    private fun renameVideo(position: Int, newName: String) {
        val videoList = videoList()
        if (position !in videoList.indices) return
        val videoData = videoList[position]
        val oldPath = videoData.videoUrl

        scope.launch(Dispatchers.IO) {
            val success = try {
                val storage = resolveStorage(videoData)
                if (storage != null) {
                    storage.rename(storage.toRelativePath(oldPath), newName)
                } else {
                    val oldFile = File(oldPath)
                    if (oldFile.exists()) {
                        val parent = oldFile.parentFile
                        if (parent != null) {
                            oldFile.renameTo(File(parent, newName))
                        } else {
                            false
                        }
                    } else {
                        false
                    }
                }
            } catch (e: Exception) {
                logD("renameVideo failed", e.message)
                false
            }

            if (success) {
                // 同步数据库：video_data 主键随 URL 变化，收藏/历史/播放列表/缩略图一并迁移
                val newPath = oldPath.substring(0, oldPath.lastIndexOf("/") + 1) + newName
                try {
                    BrowserVideoOps.syncPathChanged(
                        activity.applicationContext,
                        oldPath,
                        newPath,
                        newName,
                        newParentPath = oldPath.substringBeforeLast("/").substringAfterLast("/"),
                        detachFromLibrary = false
                    )
                } catch (e: Exception) {
                    logD("renameVideo db sync failed", e.message)
                }
            }

            withContext(Dispatchers.Main) {
                if (success) {
                    // oldPath 对 WebDav 是完整 URL（含 https:// 前缀），这里只替换末段文件名，
                    // 前缀保持不变，确保 videoUrl 仍是完整 URL，下次操作仍能被 toRelativePath 正确处理。
                    val newPath = oldPath.substring(0, oldPath.lastIndexOf("/") + 1) + newName
                    videoData.name = newName
                    videoData.videoUrl = newPath
                    adapter().notifyItemChanged(position)
                    val displayTitle = ShortTitleFormatter.format(newName)
                    currentControlView()?.setTitle(displayTitle)
                    controller().setTitle(displayTitle)
                    Toast.makeText(activity, activity.getString(R.string.action_rename) + "成功", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(activity, activity.getString(R.string.action_rename) + "失败", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    /** 在 IO 线程执行删除，并在成功后移除当前 ViewPager 数据项。 */
    private fun deleteVideo(position: Int) {
        val videoList = videoList()
        if (position !in videoList.indices) return
        val videoData = videoList[position]
        // 慢远程删除等待期间用户可能翻页/增删，完成后必须按稳定媒体 ID 提交。
        if (videoData.id.isBlank()) videoData.id = videoData.md5()
        val mediaId = videoData.id
        val path = videoData.videoUrl

        scope.launch(Dispatchers.IO) {
            val success = try {
                val storage = resolveStorage(videoData)
                if (storage != null) {
                    storage.delete(storage.toRelativePath(path))
                } else {
                    val file = File(path)
                    if (file.exists()) file.delete() else true
                }
            } catch (e: Exception) {
                logD("deleteVideo failed", e.message)
                false
            }

            if (success) {
                // 统一清理 video_data（子表级联）与孤儿引用、缩略图、队列快照；失败时退回旧清理口径
                val synced = try {
                    BrowserVideoOps.syncDeleted(activity.applicationContext, path)
                } catch (e: Exception) {
                    logD("deleteVideo db sync failed", e.message)
                    false
                }
                if (!synced) cleanupDeletedVideo(mediaId)
            }

            withContext(Dispatchers.Main) {
                if (success) {
                    removeItemById(mediaId)
                    Toast.makeText(activity, activity.getString(R.string.action_delete) + "成功", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(activity, activity.getString(R.string.action_delete) + "失败", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    /**
     * 文件删除成功后清理各处引用：收藏、播放历史、播放列表条目与缩略图缓存。
     * 不清理的话，从喜欢 / 历史 / 播放列表入口仍能点到已删文件并触发播放错误。
     */
    private suspend fun cleanupDeletedVideo(mediaId: String) {
        try {
            DatabaseManager.favoriteDao.deleteByVideoId(mediaId)
        } catch (e: Exception) {
            logD("cleanup favorite failed", e.message)
        }
        try {
            DatabaseManager.playHistoryDao.deleteByVideoId(mediaId)
        } catch (e: Exception) {
            logD("cleanup history failed", e.message)
        }
        try {
            DatabaseManager.playlistItemDao.deleteByVideoId(mediaId)
        } catch (e: Exception) {
            logD("cleanup playlist item failed", e.message)
        }
        try {
            val thumb = AppUtil.buildThumbFile(activity.applicationContext, mediaId)
            if (thumb.exists()) thumb.delete()
        } catch (e: Exception) {
            logD("cleanup thumb failed", e.message)
        }
    }

    /** 汇总文件属性与媒体元数据，生成“文件信息”弹窗快照。 */
    private suspend fun readFileInfo(videoData: VideoData): ShortVideoFileInfo {
        val url = videoData.videoUrl
        val name = videoData.name.ifBlank { url.substringBefore('?').substringAfterLast('/') }
        val localPath = when {
            url.startsWith("/") -> url
            url.startsWith("file://") -> Uri.parse(url).path
            else -> null
        }

        var size = videoData.fileSize
        var modified = videoData.lastModified
        var created = 0L
        val localFile = localPath?.let(::File)
        if (localFile != null && localFile.exists()) {
            size = localFile.length()
            modified = localFile.lastModified()
            created = readCreationTime(localFile)
        } else if (size <= 0 || modified <= 0) {
            // 从数据库恢复的远端条目不带列表返回值，按存储源 stat 一次兜底
            runCatching {
                val storage = resolveStorage(videoData)
                if (storage != null) storage.getFileInfo(storage.toRelativePath(url)) else null
            }.getOrNull()?.let { entity ->
                if (size <= 0) size = entity.size
                if (modified <= 0) modified = entity.lastModified
            }
        }

        val meta = readVideoMeta(videoData, localPath)
        val rotated = meta.rotation == 90 || meta.rotation == 270
        val width = if (rotated) meta.height else meta.width
        val height = if (rotated) meta.width else meta.height
        val frameRate = when {
            meta.frameRate > 0f -> meta.frameRate
            meta.frameCount > 0 && meta.durationMs > 0 ->
                meta.frameCount * 1000f / meta.durationMs
            else -> 0f
        }

        return ShortVideoFileInfo(
            name = name,
            resolution = if (width > 0 && height > 0) "$width × $height" else "",
            codec = formatVideoCodec(meta.codecMime.ifBlank { meta.mime }),
            duration = if (meta.durationMs > 0) formatDuration(meta.durationMs) else "",
            frameRate = if (frameRate > 0f) String.format(Locale.US, "%.2f fps", frameRate) else "",
            bitRate = formatBitRate(meta.bitRate),
            size = if (size > 0) formatFileSize(size) else "",
            createdTime = formatDateTime(created),
            modifiedTime = formatDateTime(modified)
        )
    }

    private data class VideoMeta(
        val width: Int = 0,
        val height: Int = 0,
        val rotation: Int = 0,
        val mime: String = "",
        val codecMime: String = "",
        val durationMs: Long = 0L,
        val bitRate: Long = 0L,
        val frameRate: Float = 0f,
        val frameCount: Long = 0L
    )

    /** 用 MediaMetadataRetriever 解复用读取视频规格；失败返回空值，不影响文件属性展示。 */
    private fun readVideoMeta(videoData: VideoData, localPath: String?): VideoMeta {
        val retriever = MediaMetadataRetriever()
        var source: MediaDataSource? = null
        return try {
            if (localPath != null) {
                retriever.setDataSource(localPath)
            } else {
                source = RemoteThumbSource.open(videoData) ?: return VideoMeta()
                retriever.setDataSource(source)
            }
            fun meta(key: Int): String? = retriever.extractMetadata(key)
            val fileMime = meta(MediaMetadataRetriever.METADATA_KEY_MIMETYPE).orEmpty()
            VideoMeta(
                width = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0,
                height = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0,
                rotation = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0,
                mime = fileMime,
                codecMime = readVideoTrackCodec(localPath, source),
                durationMs = meta(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L,
                bitRate = meta(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull() ?: 0L,
                frameRate = meta(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)?.toFloatOrNull() ?: 0f,
                frameCount = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toLongOrNull() ?: 0L
            )
        } catch (e: Exception) {
            logD("readVideoMeta failed", e.message)
            VideoMeta()
        } finally {
            runCatching { retriever.release() }
            runCatching { source?.close() }
        }
    }

    /**
     * 读取首条视频轨道的编码 MIME（如 video/avc）。
     * MediaMetadataRetriever 的 METADATA_KEY_MIMETYPE 返回的是容器类型（如 video/mp4），
     * 真实编码需从轨道格式的 MediaFormat.KEY_MIME 获取。
     */
    private fun readVideoTrackCodec(localPath: String?, source: MediaDataSource?): String {
        val extractor = MediaExtractor()
        return try {
            when {
                localPath != null -> extractor.setDataSource(localPath)
                source != null -> extractor.setDataSource(source)
                else -> return ""
            }
            for (i in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(i)
                    .getString(MediaFormat.KEY_MIME)
                    .orEmpty()
                if (mime.startsWith("video/")) return mime
            }
            ""
        } catch (e: Exception) {
            logD("readVideoTrackCodec failed", e.message)
            ""
        } finally {
            runCatching { extractor.release() }
        }
    }

    /**
     * 文件创建时间（毫秒）。API 26+ 走 java.nio 的 creationTime（Android 实际取 inode ctime），
     * 低版本或失败时回退 Os.stat 的 st_ctime；都拿不到返回 0。
     */
    private fun readCreationTime(file: File): Long {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val millis = runCatching {
                Files.readAttributes(file.toPath(), BasicFileAttributes::class.java)
                    .creationTime().toMillis()
            }.getOrNull() ?: 0L
            if (millis > 0L) return millis
        }
        return runCatching { Os.stat(file.absolutePath).st_ctime * 1000L }.getOrDefault(0L)
    }

    /** MIME → 常见编码名称；未知类型原样展示 MIME。 */
    private fun formatVideoCodec(mime: String): String {
        val key = mime.trim().lowercase(Locale.ROOT)
        return when (key) {
            "" -> ""
            "video/avc" -> "H.264 (AVC)"
            "video/hevc" -> "H.265 (HEVC)"
            "video/av01" -> "AV1"
            "video/x-vnd.on2.vp9" -> "VP9"
            "video/x-vnd.on2.vp8" -> "VP8"
            "video/mp4v-es" -> "MPEG-4"
            "video/3gpp" -> "H.263"
            "video/mpeg2" -> "MPEG-2"
            else -> mime.trim()
        }
    }

    private fun formatBitRate(bitRate: Long): String {
        if (bitRate <= 0) return ""
        return if (bitRate >= 1_000_000) {
            String.format(Locale.US, "%.2f Mbps", bitRate / 1_000_000.0)
        } else {
            String.format(Locale.US, "%.0f kbps", bitRate / 1000.0)
        }
    }

    private fun formatDateTime(epochMs: Long): String {
        if (epochMs <= 0L) return ""
        return SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(epochMs))
    }

    /** 根据媒体库记录优先解析 storageId，兼容旧数据只按视频类型匹配存储源。 */
    // 挂起函数：调用方（shareVideo/renameVideo/deleteVideo）均已处于协程内（Room3 DAO 为 suspend）
    private suspend fun resolveStorage(videoData: VideoData): IStorage? {
        // 挂起读取存储源列表（替代 LibraryCompat.loadSources）
        val sourceList = DatabaseManager.sourceDataDao.list()
        val storageId = mediaData()?.let { LibraryCompat.effectiveStorageId(it, sourceList) }
        val source = if (storageId != null) {
            sourceList.find { it.id == storageId }
        } else {
            sourceList.find { it.type == videoData.type }
        }
        return source?.toStorage()
    }

    /**
     * 将 videoData.videoUrl 转成 storage.delete/rename 期望的相对路径。
     *
     * 背景：WebDav 的 videoUrl 是完整 URL（如 https://dav.example.com/dav/movies/a.mp4），
     * 但 WebDavStorage.delete/rename 内部又会拼一次 rootUrl，必须先剥离掉前缀。
     * - WebDav：fullPath("") 返回 rootUrl，命中 startsWith → 剥离得到 "/movies/a.mp4"。
     * - 本地：LocalStorage.fullPath("") 返回 ""，root 为空 → 原样返回。
     *
     * 同时幂等：传入已经是相对路径的字符串也能正确处理（startsWith 不命中 → 原样返回）。
     */
    private fun IStorage.toRelativePath(fullUrl: String): String {
        val root = fullPath("")
        return if (root.isNotEmpty() && fullUrl.startsWith(root)) {
            fullUrl.removePrefix(root)
        } else {
            fullUrl
        }
    }
}
