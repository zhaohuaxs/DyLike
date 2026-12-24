package me.lingci.dy.player.util

import android.app.Application
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.toList
import me.lingci.dy.player.entity.MediaData
import me.lingci.dy.player.entity.MediaLibType
import me.lingci.dy.player.entity.VideoData
import me.lingci.dy.player.room.DatabaseManager
import me.lingci.lib.base.util.FileOperator
import me.lingci.lib.base.util.Log
import me.lingci.lib.base.util.PermissionUtil
import me.lingci.lib.base.util.isVideo
import java.io.File

/** 本地媒体库在没有存储权限时抛出：调用方据此区分「空库」与「读不到」。 */
class StoragePermissionRequiredException : Exception()

/**
 * 按媒体库类型加载其全部分集。
 *
 * 详情页与「添加到播放列表」共用同一套规则：
 * 本地扫目录、远端实时列目录、在线媒体读 `video_data`。
 * 本地库缺少存储权限时抛 [StoragePermissionRequiredException]，不把「读不到」当成「空库」。
 */
object MediaVideoLoader {

    private const val TAG = "MediaVideoLoader"

    /**
     * @param assignParentMediaId 为 true 时给缺少归属的临时视频补上 `mediaId`：
     * 播放列表落库需要它（`video_data.media_id` 是外键），否则会落进虚拟宿主。
     * @param flatDirectories 为 true 时把根目录及所有层级子目录中的视频平铺加载（短视频媒体库）；
     * 为 false 时保持原有「只列当前目录」语义（长视频按季分组由详情页另行处理）。
     */
    suspend fun load(
        app: Application,
        media: MediaData,
        assignParentMediaId: Boolean = false,
        flatDirectories: Boolean = false
    ): List<VideoData> {
        val videos = when (media.type) {
            MediaLibType.HISTORY -> DatabaseManager.playHistoryDao.listHistoryVideos()
            MediaLibType.LIKE -> DatabaseManager.favoriteDao.listFavoriteVideos()
            MediaLibType.PLAYLIST -> {
                val items = if (media.items.isNotEmpty()) media.items
                else DatabaseManager.playlistItemDao.listVideosByPlaylist(media.id)
                LibraryCompat.sortByParentPath(items.toMutableList())
            }
            MediaLibType.DEFAULT, MediaLibType.LOCAL -> {
                // 权限被拒时 File.listFiles 返回 null，不能当成「空媒体库」推给 UI
                if (!PermissionUtil.hasStorageAccess(app)) {
                    throw StoragePermissionRequiredException()
                }
                val path = media.path.ifBlank { FileOperator.movieFolder.path }
                val files = if (flatDirectories) {
                    FlatFolderScanner.collectLocalVideos(File(path), FileOperator.VIDEO_EXTENSIONS)
                } else {
                    FileOperator.getSortedFiles(File(path), FileOperator.VIDEO_EXTENSIONS)
                }
                files.map { VideoData(it) }
            }
            // 浏览器“添加到媒体库”只落 MediaData，不会把远端目录扫进 video_data；
            // 这里按绑定资源库实时列目录，与旧版详情页的远端处理一致。
            MediaLibType.WEBDAV, MediaLibType.SMB -> loadRemoteVideos(media, flatDirectories)
            else -> DatabaseManager.videoDataDao.listByMedia(media.id)
        }
        if (assignParentMediaId) {
            videos.forEach { if (it.mediaId.isBlank()) it.mediaId = media.id }
        }
        return videos
    }

    private suspend fun loadRemoteVideos(
        media: MediaData,
        flatDirectories: Boolean
    ): List<VideoData> {
        val sources = DatabaseManager.sourceDataDao.list()
        val storageId = LibraryCompat.effectiveStorageId(media, sources) ?: return emptyList()
        val source = sources.firstOrNull { it.id == storageId } ?: return emptyList()
        val storage = source.toStorage() ?: return emptyList()
        return try {
            if (!storage.testConnect()) return emptyList()
            val items = if (flatDirectories) {
                FlatFolderScanner.collectRemoteFiles(media.path) { path ->
                    storage.listFile(path, false).toList()
                }
            } else {
                storage.listFile(media.path, false).toList()
                    .filter { it.isFile && it.name.isVideo() }
            }
            items.map { item ->
                VideoData().apply {
                    name = item.name
                    videoUrl = storage.fullPath(item.path)
                    putToken(storage.getToken())
                    type = source.storageType()
                    parentPath = item.path.substringBeforeLast("/").substringAfterLast("/")
                    mediaId = media.id
                    // 远端没有本地文件可 stat：修改时间与大小都来自列目录
                    lastModified = item.lastModified
                    fileSize = item.size
                    id = md5()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "加载远端媒体库失败: ${media.title} ${e.message}")
            emptyList()
        } finally {
            storage.release()
        }
    }
}
