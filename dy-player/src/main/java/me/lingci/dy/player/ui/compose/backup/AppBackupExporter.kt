package me.lingci.dy.player.ui.compose.backup

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.lingci.dy.player.migrate.MigrationChecker
import me.lingci.dy.player.room.DatabaseManager
import me.lingci.dy.player.util.AppUtil
import me.lingci.dy.player.util.SpUtil
import me.lingci.lib.base.json.JSONObject
import me.lingci.lib.base.util.FileOperator
import me.lingci.lib.base.util.JsonUtil
import java.io.File
import java.io.IOException

/**
 * 共享的应用配置与数据库导出工具。
 *
 * 导出内容 = SP 整体快照（`spAll`，见 [SpBackupCodec]）+ info 目录文件 + Room 9 表快照，
 * 写入 `Download/DyLike/dy_backup_*.json`。供「备份与还原」页面与「检查更新」兼容告警复用。
 */
object AppBackupExporter {

    suspend fun exportToDownloads(context: Context): String = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val sp = SpUtil(appContext)
        val data = JSONObject()
        data.putValue("backupType", "dy_like")
        // v3 备份：媒体库/历史/收藏/播放列表走 Room 表快照导出（schema_version 对齐当前目标版本），
        // 旧的 4 个 SP JSON 字段不再导出（迁移后 SP 停写，仅剩回滚价值，不可作为数据源）
        data.putValue("schema_version", MigrationChecker.TARGET_SCHEMA_VERSION)
        data.putValue("exported_at", System.currentTimeMillis())
        // 播放内核单列保留：只认这两个顶层字段的旧版本恢复端还能读回内核设置，
        // 其余配置一律以 spAll 为准，不再逐 key 双写
        // 先走一次 getter，把 videoPlayerExo → videoPlayerCore 的一次性迁移落进 SP，保证快照完整
        val longCore = sp.videoPlayerCore
        val shortCore = sp.shortVideoPlayerCore
        data.putValue("videoPlayerCore", longCore)
        data.putValue("shortVideoPlayerCore", shortCore)
        // SP 整体快照：整份 preferences 带类型标注导出。
        // 新增偏好字段自动纳入，不需要再到备份代码里补一行（旧实现要改导出+导入两处）
        data.putValue("spAll", SpBackupCodec.encode(sp))
        // 弹幕绑定等 per-video 数据在 info/*.json 里，按原文打包
        appContext.getExternalFilesDir("info")?.list()?.let { list ->
            val playInfoList = JSONObject()
            for (path in list) {
                File(appContext.getExternalFilesDir("info"), path).let { file ->
                    if (file.exists() && file.isFile) {
                        playInfoList.putValue(file.name, file.readText())
                    }
                }
            }
            data.putValue("playInfoList", playInfoList)
        }
        // Room 表快照：9 表全量导出，逐表 JSON 字符串存储（恢复端 JsonUtil.toList 还原）
        val tables = JSONObject()
        tables.putValue("source_data", JsonUtil.toJsonString(DatabaseManager.sourceDataDao.list()))
        tables.putValue("media_data", JsonUtil.toJsonString(DatabaseManager.mediaDataDao.list()))
        tables.putValue("video_data", JsonUtil.toJsonString(DatabaseManager.videoDataDao.list()))
        tables.putValue("play_history", JsonUtil.toJsonString(DatabaseManager.playHistoryDao.list()))
        tables.putValue("favorite", JsonUtil.toJsonString(DatabaseManager.favoriteDao.list()))
        tables.putValue("playlist", JsonUtil.toJsonString(DatabaseManager.playlistDao.list()))
        tables.putValue("playlist_item", JsonUtil.toJsonString(DatabaseManager.playlistItemDao.list()))
        tables.putValue("media_shuffle_state", JsonUtil.toJsonString(DatabaseManager.shuffleStateDao.list()))
        tables.putValue("app_meta", JsonUtil.toJsonString(DatabaseManager.appMetaDao.list()))
        data.putValue("tables", tables)

        val filename = "dy_backup_${AppUtil.formatNow()}.json"
        val written = FileOperator.writeText(FileOperator.buildDownFile("DyLike", filename), data.toJsonStr())
        if (!written) {
            throw IOException("Failed to write backup file: $filename")
        }
        filename
    }
}
