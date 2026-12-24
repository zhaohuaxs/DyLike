package me.lingci.dy.player.util

import android.net.Uri
import me.lingci.dy.player.entity.VideoData
import me.lingci.lib.base.storage.entity.StorageType
import java.io.File

/**
 * 本地存储条目对应的文件已不在磁盘上才视为缺失。
 *
 * 远端 / 在线条目不在此做存在性校验：逐项 stat 代价高，且可能只是当前离线，
 * 交给播放器错误处理。调用方应在 IO 线程调用（[File.exists] 是磁盘 IO）。
 */
fun VideoData.isMissingLocalVideo(): Boolean {
    if (type != StorageType.LOCAL_STORAGE) return false
    val path = localFilePath(videoUrl)
    return path.isNotBlank() && !File(path).exists()
}

/** `file://` URL 转本地绝对路径；普通绝对路径原样返回 */
fun localFilePath(videoUrl: String): String {
    if (!videoUrl.startsWith("file://")) return videoUrl
    return try {
        Uri.parse(videoUrl).path ?: videoUrl
    } catch (e: Exception) {
        videoUrl
    }
}