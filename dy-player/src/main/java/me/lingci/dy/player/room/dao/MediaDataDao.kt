package me.lingci.dy.player.room.dao

import androidx.room3.Dao
import androidx.room3.Delete
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.RawQuery
import androidx.room3.RoomRawQuery
import androidx.room3.Transaction
import androidx.room3.Upsert
import kotlinx.coroutines.flow.Flow
import me.lingci.dy.player.entity.MediaData
import me.lingci.dy.player.entity.MediaLibType
import me.lingci.dy.player.room.entity.LibraryCardRow
import me.lingci.dy.player.room.entity.MediaWithVideos

/**
 * MediaData DAO接口
 *
 * 数据访问模式（v3 三次回填）：废弃 loadAll→内存改→saveAll 整 list 模式，
 * 改为分页查询 + 按 id 单条操作 + SQL 排序；is_virtual=0 过滤虚拟媒体。
 */
@Dao
interface MediaDataDao {

    companion object {
        /** 媒体库分页大小 */
        const val PAGE_SIZE = 200
    }

    // ---- 响应式查询（Flow）----

    /** 媒体库分页查询：SQL 排序（pinned → pinnedAt → lastPlayedAt → index），排除虚拟媒体 */
    @Query("""
        SELECT * FROM media_data
        WHERE media_type IN (1,2,3,4,7) AND is_virtual = 0
        ORDER BY pinned DESC, pinned_at DESC, last_played_at DESC, `index` DESC
        LIMIT :limit OFFSET :offset
    """)
    fun observeLibraryPage(limit: Int, offset: Int): Flow<List<MediaData>>

    /**
     * 首页分页查询（排序下推到 SQL）。
     *
     * 首页要让用户切「最近观看 / 名称 / 添加时间」，而 ORDER BY 无法用 `:param` 占位，
     * 固定 @Query 只能有限几种顺序。这里用 @RawQuery 接一段调用方拼好的白名单 SQL，
     * 分页仍然生效——内存排序只能排到已加载页，翻页后顺序会断。
     *
     * [observedEntities] 必须写明：Flow 的失效通知靠它订阅表变化，漏了就不会自动刷新。
     */
    @RawQuery(observedEntities = [MediaData::class])
    fun observeLibraryCardsRaw(query: RoomRawQuery): Flow<List<LibraryCardRow>>

    @Query("SELECT DISTINCT media_type FROM media_data WHERE media_type IN (1,2,3,4,7) AND is_virtual = 0 ORDER BY media_type")
    fun observeLibraryTypes(): Flow<List<MediaLibType>>

    @Query("SELECT * FROM media_data WHERE media_type = :type AND is_virtual = 0 ORDER BY pinned DESC, pinned_at DESC, last_played_at DESC")
    fun observeByType(type: MediaLibType): Flow<List<MediaData>>

    /** 媒体库总数（响应式，供「我的」统计展示；新增/删除媒体时自动重发） */
    @Query("SELECT count(*) FROM media_data WHERE media_type IN (1,2,3,4,7) AND is_virtual = 0")
    fun observeCount(): Flow<Int>

    /**
     * 按存储源过滤的媒体库总数。
     *
     * [storageId] 传 `__builtin_local__` 表示本地源：本地媒体的 storage_id 为空，
     * 所以用 media_type IN (1,2)（DEFAULT/LOCAL）判定，避免把 storage_id 同样为空的在线媒体算进来。
     */
    @Query(
        """
        SELECT count(*) FROM media_data
        WHERE media_type IN (1,2,3,4,7) AND is_virtual = 0
          AND (
            (:storageId = '__builtin_local__' AND media_type IN (1,2))
            OR COALESCE(storage_id, '') = :storageId
          )
        """
    )
    fun observeCountByStorage(storageId: String): Flow<Int>

    /** 按存储源过滤后存在的媒体类型（首页类型 chip 只列当前源里有的类型） */
    @Query(
        """
        SELECT DISTINCT media_type FROM media_data
        WHERE media_type IN (1,2,3,4,7) AND is_virtual = 0
          AND (
            (:storageId = '__builtin_local__' AND media_type IN (1,2))
            OR COALESCE(storage_id, '') = :storageId
          )
        ORDER BY media_type
        """
    )
    fun observeTypesByStorage(storageId: String): Flow<List<MediaLibType>>

    @Query("SELECT * FROM media_data WHERE storage_id = :storageId AND media_type IN (1,2,3,4,7) AND is_virtual = 0")
    fun observeByStorage(storageId: String): Flow<List<MediaData>>

    /** 媒体 + 全部剧集（@Transaction + @Relation，需 Room >= 3.0.3） */
    @Transaction
    @Query("SELECT * FROM media_data WHERE id = :mediaId")
    suspend fun getWithVideos(mediaId: String): MediaWithVideos?

    // ---- 单次查询（suspend）----

    @Query("SELECT count(*) FROM media_data WHERE media_type IN (1,2,3,4,7) AND is_virtual = 0")
    suspend fun count(): Int

    @Query("SELECT * FROM media_data WHERE id = :id")
    suspend fun getById(id: String): MediaData?

    /** 全表快照（备份导出用，含虚拟宿主与 DEFAULT 类型） */
    @Query("SELECT * FROM media_data")
    suspend fun list(): List<MediaData>

    /**
     * 媒体库全量（与 observeLibraryPage 同一筛选口径，不含虚拟宿主）。
     * 供入库去重 / 编辑定位使用：去重必须覆盖全库，不能只比前 N 条。
     */
    @Query("""
        SELECT * FROM media_data
        WHERE media_type IN (1,2,3,4,7) AND is_virtual = 0
        ORDER BY pinned DESC, pinned_at DESC, last_played_at DESC, `index` DESC
    """)
    suspend fun listLibrary(): List<MediaData>

    /** 同一部剧的全部季（详情页季 Tab 用）；series_key 为空的行不参与分组。 */
    @Query(
        """
        SELECT * FROM media_data
        WHERE series_key = :seriesKey AND series_key <> '' AND is_virtual = 0
        ORDER BY pinned DESC, pinned_at DESC, last_played_at DESC, `index` DESC
        """
    )
    suspend fun listBySeriesKey(seriesKey: String): List<MediaData>

    // ---- 写入 ----

    @Upsert
    suspend fun upsert(media: MediaData)

    @Insert
    suspend fun insert(media: MediaData)

    @Insert
    suspend fun insertAll(mediaList: List<MediaData>)

    /**
     * 迁移合并写入（单条）：主键已存在则跳过，返回 rowId（-1 表示未插入）。
     * 「稍后再说」后用户仍会往 Room 写数据，重迁移时同 id 行以库内为准。
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(media: MediaData): Long

    /** 迁移合并写入（批量）：同主键行跳过，返回逐行 rowId（-1 表示未插入） */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(mediaList: List<MediaData>): LongArray

    @Delete
    suspend fun delete(media: MediaData)

    @Query("UPDATE media_data SET pinned = :pinned, pinned_at = :pinnedAt WHERE id = :id")
    suspend fun updatePinned(id: String, pinned: Boolean, pinnedAt: Long)

    @Query("UPDATE media_data SET play_last = :playLast, last_played_at = :lastPlayedAt WHERE id = :id")
    suspend fun updatePlayLast(id: String, playLast: String, lastPlayedAt: Long)

    /** 文件改名/移动后同步媒体库「上次播放」记录的视频地址 */
    @Query("UPDATE media_data SET play_last = :newUrl WHERE play_last = :oldUrl")
    suspend fun updatePlayLastByUrl(oldUrl: String, newUrl: String)

    /** 备份恢复用：清空整表（需在调用方事务内执行，避免留下空库窗口） */
    @Query("DELETE FROM media_data")
    suspend fun deleteAll()
}
