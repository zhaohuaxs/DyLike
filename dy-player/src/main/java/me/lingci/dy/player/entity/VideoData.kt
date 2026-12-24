package me.lingci.dy.player.entity

import android.os.Parcelable
import androidx.core.net.toUri
import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Index
import androidx.room3.Ignore
import androidx.room3.PrimaryKey
import androidx.room3.ColumnTypeConverters
import kotlinx.parcelize.IgnoredOnParcel
import kotlinx.parcelize.Parcelize
import kotlinx.serialization.InternalSerializationApi
import kotlinx.serialization.Serializable
import me.lingci.dy.player.room.StorageTypeConverter
import me.lingci.lib.base.okhttp.RedirectResolver
import me.lingci.lib.base.storage.entity.StorageType
import me.lingci.lib.base.util.Log
import me.lingci.lib.base.util.md5
import java.io.File
import java.util.Locale

/**
 *   @author : happyc
 *   time    : 2024/09/21
 *   desc    :
 *   version : 1.0
 */
@OptIn(InternalSerializationApi::class)
@Serializable
@Parcelize
@Entity(
    tableName = "video_data",
    // 删除媒体时级联删除其全部剧集
    foreignKeys = [ForeignKey(
        entity = MediaData::class,
        parentColumns = ["id"],
        childColumns = ["media_id"],
        onDelete = ForeignKey.CASCADE
    )],
    indices = [Index("media_id"), Index("sort_index")]
)
@ColumnTypeConverters(StorageTypeConverter::class)
data class VideoData(

    @PrimaryKey
    var id: String = "",
    var name: String = "",
    @ColumnInfo(name = "media_id")
    var mediaId: String = "",
    @ColumnInfo(name = "video_url")
    var videoUrl: String = "",
    var dmUrl: String = "",
    @Ignore
    var headers: MutableMap<String, String> = mutableMapOf(),
    var preview: String = "",
    @ColumnInfo(name = "storage_type", typeAffinity = ColumnInfo.INTEGER)
    var type: StorageType = StorageType.WEBDAV,
    // 上次播放标记：不落库，运行时由 mediaData.playLast == videoUrl 派生
    @Ignore
    var lastPlay: Boolean = false,
    @Ignore
    var like: Boolean = false,   // 收藏状态移到 favorite 表，此字段仅运行时使用
    @Ignore
    var selected: Boolean = false,
    @ColumnInfo(name = "parent_path")
    var parentPath: String = "",
    // 同媒体内的排序序号（扫描时按 parentPath 排序写入，查询 ORDER BY sort_index）
    @ColumnInfo(name = "sort_index")
    var sortIndex: Int = 0,

    // 远端条目（WebDAV/SMB/在线）的修改时间：列目录时由存储接口带回，不落库。
    // 远端视频没有可 stat 的本地文件，缺了它「按修改时间排序」对远端库恒等于不排序。
    @Ignore
    var lastModified: Long = 0,

    // 远端条目（WebDAV/SMB）列目录时带回的文件大小，不落库（排序/详情页角标运行时用）；
    // 本地文件不预填，按页解析时再 stat，避免整库扫描阶段对上千条逐项 stat。
    @Ignore
    var fileSize: Long = 0,

    ) : Parcelable {

    /**
     * beanId 缓存：本地扫描出来的 VideoData 没有 id，重复 Diff/排序时每次都重算 MD5 非常昂贵。
     * key 同时包含 id 与 videoUrl，id 后续被赋值/变更时会自动失效，避免返回旧值。
     * Room：@Ignore 不落库；Parcelize/序列化只处理主构造参数，不会带上缓存。
     */
    @Ignore
    @IgnoredOnParcel
    private var beanIdCacheKey: String? = null

    @Ignore
    @IgnoredOnParcel
    private var beanIdCacheValue: String? = null

    companion object {
        const val TOKEN_KEY: String = "Authorization"
    }

    constructor() : this(id = "")

    constructor(file: File) : this(
        name = file.name,
        videoUrl = file.path,
        type = StorageType.LOCAL_STORAGE,
        parentPath = file.parentFile?.name ?: ""
    )

    fun putToken(token: String) {
        headers[TOKEN_KEY] = token
    }

    fun getToken(): String? {
        return headers[TOKEN_KEY]
    }

    /**
     * 缩略图/字幕文件名使用的稳定 key：有 id 用 id，否则用 videoUrl 的 md5。
     * 与 [beanId] 语义一致，复用同一份缓存，避免绑定 item 时重复计算。
     */
    fun md5(): String = beanId()

    fun beanId(): String {
        val cacheKey = if (id.isNotBlank()) "id:$id" else "url:$videoUrl"
        if (cacheKey == beanIdCacheKey) {
            beanIdCacheValue?.let { return it }
        }
        val value = if (id.isNotBlank()) id else videoUrl.md5()
        beanIdCacheKey = cacheKey
        beanIdCacheValue = value
        return value
    }

    /**
     * 获取播放URL。当类型为WEBDAV且URL以http开头时，会同步执行网络请求解析重定向。
     * 注意：此方法可能阻塞，禁止在主线程调用，必须在IO线程执行。
     */
    fun playUrl(): String {
        Log.d(this@VideoData, "playUrl", type)
        return if (type == StorageType.WEBDAV && videoUrl.startsWith("http")) {
            RedirectResolver.getRedirectUrl(videoUrl, headers)
        } else {
            videoUrl
        }
    }

    fun isNetworkPlayback(playUrl: String = videoUrl): Boolean {
        val scheme = playUrl.toUri().scheme?.lowercase(Locale.ROOT)
        return type == StorageType.WEBDAV
                || type == StorageType.SMB
                || type == StorageType.STREAM_LINK
                || type == StorageType.ONLINE_LINK
                || scheme == "http"
                || scheme == "https"
                || scheme == "smb"
                || scheme == "rtmp"
    }

    fun is302(url: String): Boolean {
        if (url.startsWith("http")) {
            return try {
                url.toUri().host != videoUrl.toUri().host
            } catch (e: Exception) {
                false
            }
        }
        return false
    }

    val dmLink: String
        get() = "${videoUrl.substringBeforeLast(".")}.xml"

    val dmSubLink: String
        get() = "${videoUrl.substringBeforeLast(".")}_合并.xml"

    val srtLink: String
        get() = "${videoUrl.substringBeforeLast(".")}.srt"

    val assLink: String
        get() = "${videoUrl.substringBeforeLast(".")}.ass"

}