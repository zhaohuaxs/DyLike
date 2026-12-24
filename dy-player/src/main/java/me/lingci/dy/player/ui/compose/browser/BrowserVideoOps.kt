package me.lingci.dy.player.ui.compose.browser

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import me.lingci.dy.player.entity.MediaData
import me.lingci.dy.player.entity.MediaLibType
import me.lingci.dy.player.entity.SourceData
import me.lingci.dy.player.entity.VideoData
import me.lingci.dy.player.room.DatabaseManager
import me.lingci.dy.player.room.entity.Favorite
import me.lingci.dy.player.util.AppUtil
import me.lingci.dy.player.util.LibraryCompat
import me.lingci.lib.base.storage.IStorage
import me.lingci.lib.base.storage.entity.FileEntity
import me.lingci.lib.base.storage.entity.StorageType
import me.lingci.lib.base.util.md5
import java.io.File

data class BatchFileOutcome(
    val succeeded: List<String>,
    val failed: List<String>,
    /** 文件系统操作成功但数据库同步失败的项数（已计入 succeeded） */
    val syncFailed: Int = 0
)

data class FavoriteBatchOutcome(
    val added: Int,
    val existing: Int,
    val failed: Int
)

/**
 * 资源库浏览页的视频文件操作：喜欢、重命名、移动、删除。
 *
 * 文件系统操作成功后统一调用 [syncPathChanged] / [syncDeleted] 同步数据库：
 * `video_data.id` 对独立文件是 `md5(videoUrl)`，而 favorite / playlist_item / play_history
 * 都以 `video_id` 为外键，因此改名或移动必须做一次主键迁移（新行落库 → 子表 video_id
 * UPDATE → 删旧行），否则收藏/历史/播放列表会随旧行级联丢失。
 */
object BrowserVideoOps {

    private const val TAG = "BrowserVideoOps"

    /** 复用已存在的 video_data 行（按 URL 匹配），避免历史非 md5 主键产生重复行 */
    suspend fun resolveExistingVideo(video: VideoData): VideoData {
        if (video.id.isNotBlank()) return video
        val existing = DatabaseManager.videoDataDao.getByUrl(video.videoUrl)
        if (existing != null) {
            video.id = existing.id
            video.mediaId = existing.mediaId
        }
        return video
    }

    /** 喜欢 / 取消喜欢单个视频，返回是否成功（已喜欢时重复写入也算成功） */
    suspend fun setFavorite(video: VideoData, like: Boolean): Boolean = try {
        val videoDao = DatabaseManager.videoDataDao
        val existing = videoDao.getByUrl(video.videoUrl)
        if (like) {
            if (existing != null) {
                video.id = existing.id
                video.mediaId = existing.mediaId
            }
            LibraryCompat.ensureVideoParent(video)
            DatabaseManager.favoriteDao.insertIgnore(
                Favorite(mediaId = video.mediaId.ifBlank { null }, videoId = video.id)
            )
            true
        } else {
            val id = existing?.id ?: video.videoUrl.md5()
            DatabaseManager.favoriteDao.deleteByVideoId(id)
            true
        }
    } catch (e: CancellationException) {
        throw e
    } catch (t: Throwable) {
        Log.e(TAG, "setFavorite failed ${video.videoUrl}", t)
        false
    }

    /** 批量添加到喜欢：逐项写入并统计新增 / 已存在 / 失败 */
    suspend fun addFavorites(videos: List<VideoData>): FavoriteBatchOutcome {
        var added = 0
        var existing = 0
        var failed = 0
        videos.forEach { video ->
            try {
                resolveExistingVideo(video)
                LibraryCompat.ensureVideoParent(video)
                val rowId = DatabaseManager.favoriteDao.insertIgnore(
                    Favorite(mediaId = video.mediaId.ifBlank { null }, videoId = video.id)
                )
                if (rowId == -1L) existing++ else added++
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.e(TAG, "addFavorite failed ${video.videoUrl}", t)
                failed++
            }
        }
        return FavoriteBatchOutcome(added = added, existing = existing, failed = failed)
    }

    /** 按计划执行重命名：逐项执行，成功的项同步数据库与缩略图缓存 */
    suspend fun renameFiles(
        context: Context,
        storage: IStorage,
        source: SourceData,
        targets: List<RenameTarget>
    ): BatchFileOutcome {
        val succeeded = ArrayList<String>(targets.size)
        val failed = ArrayList<String>()
        var syncFailed = 0
        targets.forEach { target ->
            if (target.newName == target.oldName) {
                succeeded += target.path
                return@forEach
            }
            try {
                val newPath = renamedStoragePath(target.path, target.newName)
                if (pathExists(storage, source, newPath)) {
                    failed += target.path
                    return@forEach
                }
                val renamed = storage.rename(target.path, target.newName)
                if (!renamed) {
                    failed += target.path
                    return@forEach
                }
                val oldUrl = storage.fullPath(target.path)
                val newUrl = storage.fullPath(newPath)
                val parentPath = parentFolderName(target.path)
                if (!syncPathChanged(
                        context,
                        oldUrl,
                        newUrl,
                        target.newName,
                        newParentPath = parentPath,
                        detachFromLibrary = false
                    )
                ) {
                    syncFailed++
                }
                succeeded += target.path
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.e(TAG, "rename failed ${target.path}", t)
                failed += target.path
            }
        }
        return BatchFileOutcome(succeeded, failed, syncFailed)
    }

    /** 移动视频文件到当前存储源内的目标目录（移动后视作移出媒体库） */
    suspend fun moveFiles(
        context: Context,
        storage: IStorage,
        source: SourceData,
        files: List<FileEntity>,
        targetDirPath: String
    ): BatchFileOutcome {
        val succeeded = ArrayList<String>(files.size)
        val failed = ArrayList<String>()
        var syncFailed = 0
        files.forEach { file ->
            try {
                val destPath = joinStoragePath(targetDirPath, file.name)
                if (destPath == file.path || pathExists(storage, source, destPath)) {
                    failed += file.path
                    return@forEach
                }
                val moved = storage.move(file.path, destPath)
                if (!moved) {
                    failed += file.path
                    return@forEach
                }
                val oldUrl = storage.fullPath(file.path)
                val newUrl = storage.fullPath(destPath)
                val parentPath = folderName(targetDirPath)
                if (!syncPathChanged(
                        context,
                        oldUrl,
                        newUrl,
                        file.name,
                        newParentPath = parentPath,
                        detachFromLibrary = true
                    )
                ) {
                    syncFailed++
                }
                succeeded += file.path
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.e(TAG, "move failed ${file.path}", t)
                failed += file.path
            }
        }
        return BatchFileOutcome(succeeded, failed, syncFailed)
    }

    /** 删除视频文件，并清理数据库引用与缩略图缓存 */
    suspend fun deleteFiles(
        context: Context,
        storage: IStorage,
        files: List<FileEntity>
    ): BatchFileOutcome {
        val succeeded = ArrayList<String>(files.size)
        val failed = ArrayList<String>()
        var syncFailed = 0
        files.forEach { file ->
            try {
                val url = storage.fullPath(file.path)
                val deleted = storage.delete(file.path)
                if (!deleted) {
                    failed += file.path
                    return@forEach
                }
                if (!syncDeleted(context, url)) syncFailed++
                succeeded += file.path
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.e(TAG, "delete failed ${file.path}", t)
                failed += file.path
            }
        }
        return BatchFileOutcome(succeeded, failed, syncFailed)
    }

    private suspend fun pathExists(
        storage: IStorage,
        source: SourceData,
        path: String
    ): Boolean = try {
        if (source.storageType() == StorageType.LOCAL_STORAGE) {
            File(path).exists()
        } else {
            storage.getFileInfo(path) != null
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    /**
     * 文件改名/移动后的数据库同步。
     *
     * 没有 video_data 行时无需处理（媒体库按目录实时扫描）；有行时保持主键迁移一致性：
     * 新主键 `md5(newUrl)` 先落库，再把三张子表的 video_id 迁过去，最后删除旧行。
     * [detachFromLibrary] 为 true 时把视频从真实媒体库改挂到「未归类」虚拟宿主（移出媒体库但保留喜欢/历史）。
     */
    suspend fun syncPathChanged(
        context: Context,
        oldUrl: String,
        newUrl: String,
        newName: String,
        newParentPath: String,
        detachFromLibrary: Boolean
    ): Boolean = try {
        val videoDao = DatabaseManager.videoDataDao
        val existing = videoDao.getByUrl(oldUrl)
            ?: videoDao.getById(oldUrl.md5())
                ?.takeIf { normalizeVideoUrl(it.videoUrl) == normalizeVideoUrl(oldUrl) }
        if (existing == null) {
            // 没有库记录也要同步队列快照与「上次播放」，否则重建播放页仍会指向旧路径
            DatabaseManager.inTransaction {
                DatabaseManager.mediaDataDao.updatePlayLastByUrl(oldUrl, newUrl)
                DatabaseManager.playingListDao.updateVideoPath(
                    oldUrl, newUrl, newName, newUrl.md5(), newParentPath
                )
            }
            true
        } else {
            val oldId = existing.id
            val newId = newUrl.md5()
            var targetMediaId = existing.mediaId
            if (detachFromLibrary) {
                val media = DatabaseManager.mediaDataDao.getById(existing.mediaId)
                if (media == null || !media.isVirtual) {
                    targetMediaId = ensureVirtualMediaId(existing.type)
                }
            }
            if (oldId == newId) {
                DatabaseManager.inTransaction {
                    videoDao.updateNameAndUrl(oldId, newName, newUrl, newParentPath)
                    if (targetMediaId != existing.mediaId) {
                        videoDao.updateMediaIdByPk(oldId, targetMediaId)
                        DatabaseManager.favoriteDao.updateMediaId(oldId, targetMediaId)
                    }
                    DatabaseManager.mediaDataDao.updatePlayLastByUrl(oldUrl, newUrl)
                    DatabaseManager.playingListDao.updateVideoPath(
                        oldUrl, newUrl, newName, newId, newParentPath
                    )
                }
            } else {
                val updated = existing.copy(
                    id = newId,
                    name = newName,
                    videoUrl = newUrl,
                    mediaId = targetMediaId,
                    parentPath = newParentPath
                )
                DatabaseManager.inTransaction {
                    // 清理新主键上可能残留的旧行与子行，避免唯一索引/外键冲突
                    videoDao.deleteByIds(listOf(newId))
                    DatabaseManager.favoriteDao.deleteByVideoId(newId)
                    DatabaseManager.playlistItemDao.deleteByVideoId(newId)
                    DatabaseManager.playHistoryDao.deleteByVideoId(newId)
                    videoDao.insertAll(listOf(updated))
                    DatabaseManager.favoriteDao.updateVideoId(oldId, newId)
                    DatabaseManager.playlistItemDao.updateVideoId(oldId, newId)
                    DatabaseManager.playHistoryDao.updateVideoId(oldId, newId)
                    if (targetMediaId != existing.mediaId) {
                        DatabaseManager.favoriteDao.updateMediaId(newId, targetMediaId)
                    }
                    DatabaseManager.mediaDataDao.updatePlayLastByUrl(oldUrl, newUrl)
                    DatabaseManager.playingListDao.updateVideoPath(
                        oldUrl, newUrl, newName, newId, newParentPath
                    )
                    videoDao.deleteByIds(listOf(oldId))
                }
            }
            renameThumb(context, oldId, newId)
            true
        }
    } catch (e: CancellationException) {
        throw e
    } catch (t: Throwable) {
        Log.e(TAG, "syncPathChanged failed $oldUrl -> $newUrl", t)
        false
    }

    /** 取存储路径最后一段目录名（与 VideoData.parentPath 的约定一致） */
    private fun folderName(dirPath: String): String {
        val trimmed = dirPath.trimEnd('/')
        if (trimmed.isEmpty()) return ""
        return trimmed.substringAfterLast('/')
    }

    /** 文件删除后的数据库清理：删 video_data 行（级联子表）并兜底清理孤儿引用、缩略图与队列快照 */
    suspend fun syncDeleted(context: Context, oldUrl: String): Boolean = try {
        val videoDao = DatabaseManager.videoDataDao
        val byUrl = videoDao.getByUrl(oldUrl)
        val byId = videoDao.getById(oldUrl.md5())
        val rows = buildList {
            if (byUrl != null) add(byUrl)
            if (byId != null && byId.id != byUrl?.id) add(byId)
        }
        val ids = (rows.map { it.id } + oldUrl.md5()).toSet()
        DatabaseManager.inTransaction {
            ids.forEach { videoDao.deleteByIds(listOf(it)) }
            ids.forEach { id ->
                DatabaseManager.favoriteDao.deleteByVideoId(id)
                DatabaseManager.playHistoryDao.deleteByVideoId(id)
                DatabaseManager.playlistItemDao.deleteByVideoId(id)
            }
            DatabaseManager.mediaDataDao.updatePlayLastByUrl(oldUrl, "")
            DatabaseManager.playingListDao.deleteByVideoUrl(oldUrl)
        }
        ids.forEach { deleteThumb(context, it) }
        true
    } catch (e: CancellationException) {
        throw e
    } catch (t: Throwable) {
        Log.e(TAG, "syncDeleted failed $oldUrl", t)
        false
    }

    private suspend fun ensureVirtualMediaId(storageType: StorageType): String {
        val mediaDao = DatabaseManager.mediaDataDao
        val virtualId = "virtual|${storageType.name}|0".md5()
        if (mediaDao.getById(virtualId) == null) {
            mediaDao.insert(
                MediaData(
                    id = virtualId,
                    title = "未归类",
                    type = MediaLibType.fromStorage(storageType),
                    storageType = storageType,
                    isVirtual = true
                )
            )
        }
        return virtualId
    }

    private fun renameThumb(context: Context, oldId: String, newId: String) {
        if (oldId == newId) return
        try {
            val oldFile = AppUtil.buildThumbFile(context, oldId)
            if (!oldFile.exists()) return
            val newFile = AppUtil.buildThumbFile(context, newId)
            newFile.parentFile?.mkdirs()
            if (newFile.exists()) newFile.delete()
            if (!oldFile.renameTo(newFile)) {
                oldFile.copyTo(newFile, overwrite = true)
                oldFile.delete()
            }
        } catch (t: Throwable) {
            Log.e(TAG, "renameThumb failed $oldId -> $newId", t)
        }
    }

    private fun deleteThumb(context: Context, id: String) {
        try {
            val file = AppUtil.buildThumbFile(context, id)
            if (file.exists()) file.delete()
        } catch (t: Throwable) {
            Log.e(TAG, "deleteThumb failed $id", t)
        }
    }
}