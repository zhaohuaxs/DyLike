package me.lingci.dy.player.ui.compose.danmaku_binding

import android.app.Application
import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.lingci.dy.player.entity.SourceData
import me.lingci.dy.player.room.DatabaseManager
import me.lingci.dy.player.room.entity.AppMeta
import me.lingci.dy.player.ui.danmaku_binding.DanmakuBindingMatcher
import me.lingci.dy.player.ui.danmaku_binding.DanmakuBindingMediaItem
import me.lingci.dy.player.ui.danmaku_binding.bindingCopy
import me.lingci.dy.player.ui.danmaku_binding.bindingKey
import me.lingci.dy.player.ui.danmaku_binding.displayNameWithoutExtension
import me.lingci.dy.player.ui.danmaku_binding.isArchiveFile
import me.lingci.dy.player.ui.danmaku_binding.isRemoteSource
import me.lingci.dy.player.ui.danmaku_binding.isUsableBindingTrack
import me.lingci.dy.player.ui.danmaku_binding.removeExtensionForDisplay
import me.lingci.dy.player.ui.long_video.PlayHelper
import me.lingci.dy.player.ui.long_video.PlayInfo
import me.lingci.dy.player.util.RemoteDmCache
import me.lingci.dy.player.util.SeriesKey
import me.lingci.lib.base.storage.IStorage
import me.lingci.lib.base.storage.entity.FileEntity
import me.lingci.lib.base.storage.entity.StorageType
import me.lingci.lib.base.util.Comparators
import me.lingci.lib.base.util.FileOperator
import me.lingci.lib.base.util.JsonUtil
import me.lingci.lib.dm.view.entity.DmTrack
import me.lingci.lib.dm.view.util.ZipXmlLoader
import java.io.File

/** 媒体行的绑定提示：只描述状态，具体文案由 UI 用 stringResource 拼。 */
@Immutable
sealed interface DanmakuMatchHint {
    @Immutable data object Bound : DanmakuMatchHint
    @Immutable data class UnresolvedArchive(val count: Int) : DanmakuMatchHint
    @Immutable data object Unbound : DanmakuMatchHint
    @Immutable data object Unmatched : DanmakuMatchHint
    @Immutable data class PrimarySwitched(val title: String) : DanmakuMatchHint
    @Immutable data class ManualBound(val title: String) : DanmakuMatchHint
    @Immutable data class AutoMatched(val title: String) : DanmakuMatchHint
    @Immutable data class EpisodeAligned(val title: String) : DanmakuMatchHint
    @Immutable data class Scored(val episodeSame: Boolean?, val score: Int) : DanmakuMatchHint
}

@Immutable
data class DanmakuTrackUiModel(
    val key: String,
    val title: String,
    val isPrimary: Boolean,
    val unresolvedArchive: Boolean
)

@Immutable
data class DanmakuMediaUiModel(
    val sourceIndex: Int,
    val key: String,
    val title: String,
    val boundCount: Int,
    val primaryTitle: String?,
    val hint: DanmakuMatchHint,
    val hasChanges: Boolean,
    val selected: Boolean,
    val tracks: List<DanmakuTrackUiModel>
)

/** 弹幕文件的归属：无主 / 归属当前媒体 / 归属其它媒体。 */
@Immutable
sealed interface DanmakuFileOwner {
    @Immutable data object None : DanmakuFileOwner
    @Immutable data object Current : DanmakuFileOwner
    @Immutable data class Other(val mediaIndex: Int, val title: String) : DanmakuFileOwner
}

@Immutable
data class DanmakuFileUiModel(
    val sourceIndex: Int,
    val key: String,
    val title: String,
    val score: Int,
    val isArchive: Boolean,
    val isRemote: Boolean = false,
    val owner: DanmakuFileOwner,
    val isPrimaryForCurrent: Boolean,
    val isStrongMatch: Boolean = false
)

@Immutable
data class DanmakuBindingSummary(
    val totalMedia: Int = 0,
    val boundMedia: Int = 0,
    val trackCount: Int = 0,
    val changedCount: Int = 0
)

/** 绑定页可选的弹幕来源：本地文件夹由 UI 单独处理，这里只列 WebDAV 存储源。 */
@Immutable
data class DanmakuSourceUiModel(
    val id: String,
    val title: String
)

@Immutable
data class DanmakuRemoteEntry(
    val name: String,
    val path: String
)

/** WebDAV 目录浏览器的状态；只在绑定页内使用。 */
@Immutable
data class DanmakuRemotePickerState(
    val visible: Boolean = false,
    val sourceId: String = "",
    val sourceTitle: String = "",
    val path: String = "/",
    val folders: List<DanmakuRemoteEntry> = emptyList(),
    val favorites: List<DanmakuRemoteEntry> = emptyList(),
    val loading: Boolean = false,
    val failed: Boolean = false
)

enum class DanmakuBindingPhase { Loading, Content, Empty, Error }

@Immutable
data class DanmakuBindingUiState(
    val phase: DanmakuBindingPhase = DanmakuBindingPhase.Loading,
    val media: List<DanmakuMediaUiModel> = emptyList(),
    val files: List<DanmakuFileUiModel> = emptyList(),
    val sources: List<DanmakuSourceUiModel> = emptyList(),
    val query: String = "",
    val folderPath: String = "",
    val summary: DanmakuBindingSummary = DanmakuBindingSummary(),
    val selectedIndex: Int = -1
)

/** 一次性提示：ViewModel 不持有资源 id，只表达「哪条提示 + 参数」。 */
@Immutable
sealed interface DanmakuBindingMessage {
    @Immutable data class FolderLoaded(val count: Int) : DanmakuBindingMessage
    @Immutable data object NothingToClear : DanmakuBindingMessage
    @Immutable data object ClearedAll : DanmakuBindingMessage
    @Immutable data object Reset : DanmakuBindingMessage
    @Immutable data object ArchiveUnsupported : DanmakuBindingMessage
    @Immutable data object RemoteArchiveUnsupported : DanmakuBindingMessage
    @Immutable data object RemoteFileMissing : DanmakuBindingMessage
    @Immutable data object NoBoundTracks : DanmakuBindingMessage
    @Immutable data class OwnerInfo(val title: String) : DanmakuBindingMessage
    @Immutable data class Saved(val count: Int) : DanmakuBindingMessage
    @Immutable data class SaveFailed(val count: Int) : DanmakuBindingMessage
    @Immutable data object NoChanges : DanmakuBindingMessage
    @Immutable data class AutoMatchFinished(val matched: Int, val pending: Int) : DanmakuBindingMessage
    @Immutable data object NoDanmakuFiles : DanmakuBindingMessage
}

sealed interface DanmakuBindingEvent {
    data class Message(val message: DanmakuBindingMessage) : DanmakuBindingEvent

    /** 保存流程结束（成功、失败或无事可做），退出拦截据此放行返回。 */
    data object SaveFinished : DanmakuBindingEvent
}

/**
 * 本地弹幕绑定页 ViewModel。
 *
 * 内部沿用旧页面的业务模型 [DanmakuBindingMediaItem]（[VideoData]/[PlayInfo]/[DmTrack] 都是
 * 可变实体，不能直接进 Compose 参数），对外只暴露 [DanmakuMediaUiModel]/[DanmakuFileUiModel]。
 * 绑定结果仍落在每个视频的 PlayInfo JSON 里，与旧页面完全一致。
 */
class DanmakuBindingViewModel(app: Application) : AndroidViewModel(app) {

    private val context: Context get() = getApplication()

    /** 内部工作副本：复用旧模型的方法（hasChanges/primaryTrack/isPrimary），避免重写绑定判重逻辑。 */
    private class WorkingMedia(
        val item: DanmakuBindingMediaItem,
        var hint: DanmakuMatchHint
    )

    private data class LoadMeta(
        val seasonNumber: Int?,
        val sources: List<SourceData>,
        val mediaStorageId: String,
        val mediaPath: String
    )

    private data class RestoredFolder(
        val displayPath: String,
        val files: List<FileEntity>
    )

    private data class AutoProposal(
        val mediaIndex: Int,
        val candidate: DanmakuBindingMatcher.Candidate,
        val margin: Int,
        val episodeOnly: Boolean = false
    )

    private val mediaItems = mutableListOf<WorkingMedia>()
    private val danmakuFiles = mutableListOf<FileEntity>()
    private var sources: List<SourceData> = emptyList()
    private var query = ""
    private var selectedIndex = -1
    private var folderPath = ""
    private var mediaId = ""
    private var mediaStorageId = ""
    private var mediaPath = ""
    private var mediaSeasonNumber: Int? = null
    private var folderSeasonNumber: Int? = null
    private var remoteFolderPath = ""
    // 用户已主动切换来源时，丢弃迟到的目录恢复结果
    private var folderVersion = 0
    private var loaded = false
    // 串行化常用目录写库，避免快速点星时旧快照后写覆盖新状态
    private val favoriteWriteMutex = Mutex()

    private val _state = MutableStateFlow(DanmakuBindingUiState())
    val state: StateFlow<DanmakuBindingUiState> = _state.asStateFlow()

    private val _remotePicker = MutableStateFlow(DanmakuRemotePickerState())
    val remotePicker: StateFlow<DanmakuRemotePickerState> = _remotePicker.asStateFlow()

    private val _events = Channel<DanmakuBindingEvent>(Channel.BUFFERED)
    val events: Flow<DanmakuBindingEvent> = _events.receiveAsFlow()

    fun load(id: String, tempFilePath: String) {
        if (loaded) return
        loaded = true
        mediaId = id
        viewModelScope.launch {
            try {
                val working = withContext(Dispatchers.IO) {
                    val videos = DanmakuBindingTransfer.readTempVideos(tempFilePath)
                    videos.map { video ->
                        val info = PlayHelper.loadInfoSync(context, video)
                        val tracks = info?.dmTrack.orEmpty()
                            .filter { it.isUsableBindingTrack() }
                            .map { it.bindingCopy() }
                            .toMutableList()
                        // 主弹幕使用条目级 key，避免同一压缩包内不同条目互相覆盖
                        val lastTrackKey = info?.lastDmTrack?.bindingKey().orEmpty()
                        val unresolvedCount = tracks.count { it.isUnresolvedLegacyArchive() }
                        WorkingMedia(
                            item = DanmakuBindingMediaItem(
                                videoData = video,
                                originalInfo = info,
                                originalTracks = tracks.map { it.bindingCopy() }.toMutableList(),
                                originalLastTrackKey = lastTrackKey,
                                workingTracks = tracks,
                                lastTrackKey = lastTrackKey
                            ),
                            hint = when {
                                unresolvedCount > 0 -> DanmakuMatchHint.UnresolvedArchive(unresolvedCount)
                                tracks.isEmpty() -> DanmakuMatchHint.Unbound
                                else -> DanmakuMatchHint.Bound
                            }
                        )
                    }
                }
                val meta = withContext(Dispatchers.IO) {
                    val media = if (mediaId.isBlank()) null else DatabaseManager.mediaDataDao.getById(mediaId)
                    val storedSeason = media?.seasonNumber?.takeIf { it != Int.MAX_VALUE }
                    val pathSeason = media?.path.orEmpty()
                        .let(SeriesKey::seasonLabelOf)
                        .let(SeriesKey::seasonNumberOf)
                        .takeIf { it != Int.MAX_VALUE }
                    val parentSeason = working.firstOrNull()?.item?.videoData?.parentPath.orEmpty()
                        .let(SeriesKey::seasonLabelOf)
                        .let(SeriesKey::seasonNumberOf)
                        .takeIf { it != Int.MAX_VALUE }
                    val storageId = media?.storageId.orEmpty()
                    val loadedSources = runCatching { DatabaseManager.sourceDataDao.list() }
                        .getOrDefault(emptyList())
                        .filter { it.storageType() == StorageType.WEBDAV }
                        .sortedWith(
                            compareByDescending<SourceData> { storageId.isNotBlank() && it.id == storageId }
                                .thenBy { it.index }
                        )
                    LoadMeta(
                        seasonNumber = storedSeason ?: pathSeason ?: parentSeason,
                        sources = loadedSources,
                        mediaStorageId = storageId,
                        mediaPath = media?.path.orEmpty()
                    )
                }
                mediaSeasonNumber = meta.seasonNumber
                sources = meta.sources
                mediaStorageId = meta.mediaStorageId
                mediaPath = meta.mediaPath

                mediaItems.clear()
                mediaItems.addAll(working)
                if (mediaItems.isNotEmpty()) {
                    selectedIndex = 0
                    mediaItems[0].item.selected = true
                }
                // 先展示媒体列表，远端目录扫描在后台完成，避免 WebDAV 超时拖住整页
                publish()

                val restoreVersion = folderVersion
                val restored = withContext(Dispatchers.IO) {
                    try {
                        restoreFolder()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        RestoredFolder("", emptyList())
                    }
                }
                if (restoreVersion != folderVersion) {
                    return@launch
                }
                if (restored.displayPath.isNotBlank()) {
                    folderPath = restored.displayPath
                    folderSeasonNumber = seasonNumberOfFolder(remoteFolderPath.ifBlank { restored.displayPath })
                }
                if (restored.files.isNotEmpty()) {
                    danmakuFiles.clear()
                    danmakuFiles.addAll(restored.files)
                }
                publish()
            } catch (e: Exception) {
                _state.value = DanmakuBindingUiState(phase = DanmakuBindingPhase.Error)
            }
        }
    }

    fun setQuery(value: String) {
        val next = value.trim()
        if (next == query) return
        query = next
        publish()
    }

    fun selectMedia(index: Int) {
        if (index !in mediaItems.indices) return
        selectedIndex = index
        mediaItems.forEachIndexed { i, media -> media.item.selected = i == index }
        publish()
    }

    fun chooseFolder(path: String) {
        if (path.isBlank()) return
        folderVersion++
        remoteFolderPath = ""
        folderPath = path
        folderSeasonNumber = seasonNumberOfFolder(path)
        saveFolderToMeta(path)
        viewModelScope.launch {
            val files = withContext(Dispatchers.IO) { scanFiles(File(path)) }
            danmakuFiles.clear()
            danmakuFiles.addAll(files)
            publish()
            emitMessage(DanmakuBindingMessage.FolderLoaded(files.size))
        }
    }

    /** 打开某个 WebDAV 源的目录浏览器；优先定位到当前媒体所在目录。 */
    fun openRemotePicker(sourceId: String) {
        val source = sources.firstOrNull { it.id == sourceId } ?: return
        val initial = if (sourceId == mediaStorageId && mediaPath.isNotBlank()) {
            normalizeRemotePath(mediaPath)
        } else {
            "/"
        }
        remoteFolderPath = initial
        _remotePicker.value = DanmakuRemotePickerState(
            visible = true,
            sourceId = source.id,
            sourceTitle = source.title.ifBlank { source.siteUrl },
            path = initial,
            loading = true
        )
        loadRemoteFavorites(source.id)
        loadRemoteFolders(initial)
    }

    fun remoteNavigate(path: String) {
        val picker = _remotePicker.value
        if (!picker.visible || path.isBlank()) return
        val normalized = normalizeRemotePath(path)
        remoteFolderPath = normalized
        _remotePicker.value = picker.copy(path = normalized, loading = true, failed = false)
        loadRemoteFolders(normalized)
    }

    fun remoteUp() {
        val picker = _remotePicker.value
        if (!picker.visible || picker.path == "/") return
        remoteNavigate(parentRemotePath(picker.path))
    }

    fun confirmRemoteFolder() {
        val picker = _remotePicker.value
        if (!picker.visible) return
        val source = sources.firstOrNull { it.id == picker.sourceId } ?: return
        val path = normalizeRemotePath(picker.path)
        folderVersion++
        remoteFolderPath = path
        folderPath = remoteDisplay(source, path)
        folderSeasonNumber = seasonNumberOfFolder(path)
        saveScopeToMeta("$SCOPE_REMOTE$SCOPE_SEP${source.id}$SCOPE_SEP$path")
        _remotePicker.value = picker.copy(visible = false, loading = false)
        viewModelScope.launch {
            val files = withContext(Dispatchers.IO) { scanStorageFiles(source, path) }
            danmakuFiles.clear()
            danmakuFiles.addAll(files)
            publish()
            emitMessage(DanmakuBindingMessage.FolderLoaded(files.size))
        }
    }

    fun dismissRemotePicker() {
        _remotePicker.value = _remotePicker.value.copy(visible = false, loading = false)
    }

    /** 把当前 WebDAV 目录加入/移出常用目录，并立即持久化。 */
    fun toggleRemoteFavorite(path: String) {
        val picker = _remotePicker.value
        if (!picker.visible) return
        val normalized = normalizeRemotePath(path)
        if (normalized == "/") return
        val exists = picker.favorites.any { it.path == normalized }
        val favorites = if (exists) {
            picker.favorites.filterNot { it.path == normalized }
        } else {
            picker.favorites + DanmakuRemoteEntry(remoteFolderLabel(normalized), normalized)
        }
        _remotePicker.value = picker.copy(favorites = favorites)
        viewModelScope.launch {
            favoriteWriteMutex.withLock {
                val latest = _remotePicker.value
                if (latest.sourceId != picker.sourceId) return@withLock
                runCatching {
                    withContext(Dispatchers.IO) {
                        DatabaseManager.appMetaDao.put(
                            AppMeta(
                                key = remoteFavoriteKey(latest.sourceId),
                                value = JsonUtil.toJsonString(latest.favorites.map { it.path })
                            )
                        )
                    }
                }
            }
        }
    }

    private fun loadRemoteFavorites(sourceId: String) {
        viewModelScope.launch {
            val paths = runCatching {
                withContext(Dispatchers.IO) {
                    JsonUtil.toList<String>(
                        DatabaseManager.appMetaDao.get(remoteFavoriteKey(sourceId)).orEmpty()
                    )
                }
            }.getOrDefault(emptyList())
            val current = _remotePicker.value
            if (!current.visible || current.sourceId != sourceId) return@launch
            val favorites = paths
                .map(::normalizeRemotePath)
                .filter { it != "/" }
                .distinct()
                .map { DanmakuRemoteEntry(remoteFolderLabel(it), it) }
            _remotePicker.value = current.copy(favorites = favorites)
        }
    }

    private fun loadRemoteFolders(path: String) {
        val source = sources.firstOrNull { it.id == _remotePicker.value.sourceId } ?: return
        viewModelScope.launch {
            val folders = withContext(Dispatchers.IO) {
                val storage = runCatching { source.toStorageSafe() }.getOrNull()
                    ?: return@withContext null
                try {
                    storage.listFile(path, true).toList()
                        .filter { !it.isFile }
                        .map { entity ->
                            DanmakuRemoteEntry(
                                name = entity.name.ifBlank { entity.path.substringAfterLast('/') },
                                path = normalizeRemotePath(entity.path)
                            )
                        }
                        .sortedWith(Comparator { a, b ->
                            Comparators.stringComparator().compare(a.name, b.name)
                        })
                } catch (e: Exception) {
                    null
                } finally {
                    runCatching { storage.release() }
                }
            }
            val current = _remotePicker.value
            if (current.path != path || current.sourceId != source.id) return@launch
            _remotePicker.value = current.copy(
                folders = folders.orEmpty(),
                loading = false,
                failed = folders == null
            )
        }
    }

    fun autoMatch() {
        if (danmakuFiles.isEmpty()) {
            emitMessage(DanmakuBindingMessage.NoDanmakuFiles)
            return
        }
        viewModelScope.launch {
            val (proposals, suggestions) = withContext(Dispatchers.Default) {
                val matchableFiles = danmakuFiles.filterNot { it.isArchiveFile() }
                val usedKeys = mediaItems.flatMap { media ->
                    media.item.workingTracks.map { it.bindingKey() }
                }.toMutableSet()
                val proposed = mutableListOf<AutoProposal>()
                val suggested = mutableMapOf<Int, DanmakuBindingMatcher.Candidate?>()
                mediaItems.forEachIndexed { index, media ->
                    if (media.item.workingTracks.isNotEmpty()) return@forEachIndexed
                    val candidates = candidatesFor(media, matchableFiles).filterNot { candidate ->
                        usedKeys.contains(candidate.file.bindingKey())
                    }
                    val first = candidates.firstOrNull()
                    suggested[index] = first
                    val autoBind = DanmakuBindingMatcher.autoBindMatch(candidates)
                    if (autoBind != null && usedKeys.add(autoBind.candidate.file.bindingKey())) {
                        proposed += AutoProposal(index, autoBind.candidate, autoBind.margin)
                    }
                }

                // 严格标题+集数匹配之后，再按 dm-tool 的批量合并思路做一次唯一集数对齐。
                // 形成至少 2 组一对一集数关系即放宽标题要求，单集仍走严格规则。
                val strictMedia = proposed.map { it.mediaIndex }.toSet()
                val strictFiles = proposed.map { it.candidate.file.bindingKey() }.toSet()
                val occupiedMedia = mediaItems.indices
                    .filter { mediaItems[it].item.workingTracks.isNotEmpty() }
                    .toSet()
                val aligned = DanmakuBindingMatcher.alignEpisodes(
                    media = mediaItems.map { it.item.videoData },
                    files = matchableFiles,
                    mediaSeasonHints = List(mediaItems.size) { mediaSeasonNumber },
                    fileSeasonHint = folderSeasonNumber,
                    excludedMedia = strictMedia + occupiedMedia,
                    excludedFiles = usedKeys + strictFiles
                )
                aligned.forEach { match ->
                    proposed += AutoProposal(
                        mediaIndex = match.mediaIndex,
                        candidate = match.candidate,
                        margin = 0,
                        episodeOnly = true
                    )
                }

                proposed.sortedWith(
                    compareByDescending<AutoProposal> { it.candidate.score }
                        .thenByDescending { it.margin }
                        .thenBy { it.mediaIndex }
                ) to suggested
            }
            val usedKeys = mediaItems.flatMap { media ->
                media.item.workingTracks.map { it.bindingKey() }
            }.toMutableSet()
            var matched = 0
            proposals.forEach { proposal ->
                val media = mediaItems.getOrNull(proposal.mediaIndex) ?: return@forEach
                if (media.item.workingTracks.isNotEmpty()) return@forEach
                val key = proposal.candidate.file.bindingKey()
                if (!usedKeys.add(key)) return@forEach
                val track = proposal.candidate.file.toDmTrack()
                media.item.workingTracks.add(track)
                media.item.lastTrackKey = track.bindingKey()
                media.hint = if (proposal.episodeOnly) {
                    DanmakuMatchHint.EpisodeAligned(track.displayNameWithoutExtension())
                } else {
                    DanmakuMatchHint.AutoMatched(track.displayNameWithoutExtension())
                }
                matched++
            }
            mediaItems.forEachIndexed { index, media ->
                if (media.item.workingTracks.isNotEmpty()) return@forEachIndexed
                val suggestion = suggestions[index]
                media.hint = if (suggestion == null) {
                    DanmakuMatchHint.Unmatched
                } else {
                    DanmakuMatchHint.Scored(suggestion.episodeSame, suggestion.score)
                }
            }
            publish()
            val pending = mediaItems.count { it.item.workingTracks.isEmpty() }
            emitMessage(DanmakuBindingMessage.AutoMatchFinished(matched, pending))
        }
    }

    /** 点击右侧文件：无主则绑定；已归属当前媒体则切主弹幕。改绑其它媒体由 UI 先确认。 */
    fun bindFile(sourceIndex: Int) {
        val media = mediaItems.getOrNull(selectedIndex) ?: return
        val file = danmakuFiles.getOrNull(sourceIndex) ?: return
        if (file.isRemoteSource()) {
            bindRemoteFile(selectedIndex, file, rebind = false)
            return
        }
        if (file.isArchiveFile()) {
            emitMessage(DanmakuBindingMessage.ArchiveUnsupported)
            return
        }
        val key = file.bindingKey()
        if (media.item.hasTrack(key)) {
            setPrimary(selectedIndex, key)
            return
        }
        if (mediaItems.any { it.item.hasTrack(key) }) return
        attach(media, file)
    }

    /** 已确认改绑：先从原归属媒体移除，再挂到当前选中媒体。 */
    fun rebindFile(sourceIndex: Int) {
        val media = mediaItems.getOrNull(selectedIndex) ?: return
        val file = danmakuFiles.getOrNull(sourceIndex) ?: return
        if (file.isRemoteSource()) {
            bindRemoteFile(selectedIndex, file, rebind = true)
            return
        }
        if (file.isArchiveFile()) {
            emitMessage(DanmakuBindingMessage.ArchiveUnsupported)
            return
        }
        val key = file.bindingKey()
        removeFromOtherOwner(selectedIndex, key)
        attach(media, file)
    }

    /**
     * 远端文件绑定前先确认远端仍存在；绑定本身只写远端身份，不下载正文。
     * 缓存留到播放前由 [RemoteDmCache.prepareAll] 生成。
     */
    private fun bindRemoteFile(mediaIndex: Int, file: FileEntity, rebind: Boolean) {
        if (file.isArchiveFile()) {
            emitMessage(DanmakuBindingMessage.RemoteArchiveUnsupported)
            return
        }
        val key = file.bindingKey()
        viewModelScope.launch {
            val exists = withContext(Dispatchers.IO) { remoteFileExists(file) }
            if (!exists) {
                emitMessage(DanmakuBindingMessage.RemoteFileMissing)
                return@launch
            }
            val media = mediaItems.getOrNull(mediaIndex) ?: return@launch
            if (!rebind) {
                if (media.item.hasTrack(key)) {
                    setPrimary(mediaIndex, key)
                    return@launch
                }
                if (mediaItems.any { it.item.hasTrack(key) }) return@launch
            } else {
                removeFromOtherOwner(mediaIndex, key)
            }
            attach(media, file)
        }
    }

    private fun removeFromOtherOwner(mediaIndex: Int, key: String) {
        val ownerIndex = mediaItems.indexOfFirst { it.item.hasTrack(key) }
        if (ownerIndex >= 0 && ownerIndex != mediaIndex) {
            val owner = mediaItems[ownerIndex]
            owner.item.workingTracks.removeAll { it.bindingKey() == key }
            if (owner.item.lastTrackKey == key) {
                owner.item.lastTrackKey = owner.item.primaryTrack()?.bindingKey().orEmpty()
            }
            owner.hint = if (owner.item.workingTracks.isEmpty()) {
                DanmakuMatchHint.Unbound
            } else {
                DanmakuMatchHint.Bound
            }
        }
    }

    fun setPrimary(mediaIndex: Int, trackKey: String) {
        val media = mediaItems.getOrNull(mediaIndex) ?: return
        media.item.lastTrackKey = trackKey
        media.item.workingTracks = media.item.workingTracks.map { track ->
            track.bindingCopy().copy(selected = track.bindingKey() == trackKey)
        }.toMutableList()
        val title = media.item.workingTracks
            .firstOrNull { it.bindingKey() == trackKey }
            ?.displayNameWithoutExtension()
            .orEmpty()
        media.hint = DanmakuMatchHint.PrimarySwitched(title)
        publish()
    }

    fun removeTrack(mediaIndex: Int, trackKey: String) {
        val media = mediaItems.getOrNull(mediaIndex) ?: return
        media.item.workingTracks.removeAll { it.bindingKey() == trackKey }
        if (media.item.lastTrackKey == trackKey) {
            media.item.lastTrackKey = media.item.primaryTrack()?.bindingKey().orEmpty()
        }
        media.hint = if (media.item.workingTracks.isEmpty()) {
            DanmakuMatchHint.Unbound
        } else {
            DanmakuMatchHint.Bound
        }
        publish()
    }

    fun showBoundTracks(index: Int) {
        val media = mediaItems.getOrNull(index) ?: return
        if (media.item.workingTracks.isEmpty()) {
            emitMessage(DanmakuBindingMessage.NoBoundTracks)
        }
    }

    fun notifyOwnerInfo(ownerTitle: String) {
        emitMessage(DanmakuBindingMessage.OwnerInfo(ownerTitle))
    }

    fun notifyArchiveUnsupported() {
        emitMessage(DanmakuBindingMessage.ArchiveUnsupported)
    }

    fun notifyNothingToClear() {
        emitMessage(DanmakuBindingMessage.NothingToClear)
    }

    fun clearCurrent() {
        val media = mediaItems.getOrNull(selectedIndex) ?: return
        media.item.workingTracks.clear()
        media.item.lastTrackKey = ""
        media.hint = DanmakuMatchHint.Unbound
        publish()
    }

    fun clearAll() {
        mediaItems.forEach { media ->
            media.item.workingTracks.clear()
            media.item.lastTrackKey = ""
            media.hint = DanmakuMatchHint.Unbound
        }
        publish()
        emitMessage(DanmakuBindingMessage.ClearedAll)
    }

    fun requestClearAll() {
        if (mediaItems.none { it.item.workingTracks.isNotEmpty() }) {
            emitMessage(DanmakuBindingMessage.NothingToClear)
        } else {
            clearAll()
        }
    }

    /** 还原选择：丢弃所有未保存改动并清空弹幕目录，对齐旧页面的「排序」菜单语义。 */
    fun resetMatches() {
        folderVersion++
        query = ""
        danmakuFiles.clear()
        folderPath = ""
        folderSeasonNumber = null
        remoteFolderPath = ""
        mediaItems.forEach { media ->
            media.item.workingTracks = media.item.originalTracks.map { it.bindingCopy() }.toMutableList()
            media.item.lastTrackKey = media.item.originalLastTrackKey
            media.hint = if (media.item.workingTracks.isEmpty()) {
                DanmakuMatchHint.Unbound
            } else {
                DanmakuMatchHint.Bound
            }
        }
        publish()
        emitMessage(DanmakuBindingMessage.Reset)
    }

    fun hasUnsavedChanges(): Boolean = mediaItems.any { it.item.hasChanges() }

    /** 唯一保存入口：手动保存与退出保存都走这里，避免三处写盘互相覆盖。 */
    fun save() {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                var changed = 0
                var failed = 0
                mediaItems.forEach { media ->
                    if (!media.item.hasChanges()) return@forEach
                    val primaryKey = media.item.primaryTrack()?.bindingKey().orEmpty()
                    val sanitized = media.item.workingTracks.map { track ->
                        track.bindingCopy().copy(selected = track.bindingKey() == primaryKey)
                    }.toMutableList()
                    val primaryTrack = sanitized.firstOrNull { it.bindingKey() == primaryKey }
                        ?: sanitized.firstOrNull()
                    val info = (media.item.originalInfo ?: PlayInfo()).copy(
                        dmTrack = sanitized,
                        lastDmTrack = primaryTrack
                    )
                    val ok = PlayHelper.saveInfoSync(context, media.item.videoData, info)
                    if (ok) {
                        changed++
                        media.item.originalInfo = info
                        media.item.originalTracks = sanitized.map { it.bindingCopy() }.toMutableList()
                        media.item.lastTrackKey = primaryKey
                        media.item.originalLastTrackKey = primaryKey
                    } else {
                        failed++
                    }
                }
                changed to failed
            }
            publish()
            val (changed, failed) = result
            when {
                failed > 0 -> emitMessage(DanmakuBindingMessage.SaveFailed(failed))
                changed > 0 -> emitMessage(DanmakuBindingMessage.Saved(changed))
                else -> emitMessage(DanmakuBindingMessage.NoChanges)
            }
            _events.send(DanmakuBindingEvent.SaveFinished)
        }
    }

    private fun attach(media: WorkingMedia, file: FileEntity) {
        val track = file.toDmTrack()
        media.item.workingTracks.forEach { it.selected = false }
        media.item.workingTracks.add(track)
        media.item.lastTrackKey = track.bindingKey()
        media.hint = DanmakuMatchHint.ManualBound(file.displayNameWithoutExtension())
        publish()
    }

    private fun matchesMediaQuery(media: WorkingMedia): Boolean {
        if (query.isBlank()) return true
        val videoName = media.item.videoData.name
        if (videoName.contains(query, ignoreCase = true)) return true
        // 主弹幕标题也参与搜索：用户经常按弹幕文件名找对应视频
        val primaryTitle = media.item.primaryTrack()?.displayNameWithoutExtension().orEmpty()
        return primaryTitle.contains(query, ignoreCase = true)
    }

    private fun publish() {
        val mediaUi = mediaItems.mapIndexedNotNull { index, media ->
            if (matchesMediaQuery(media)) buildMediaUi(index, media) else null
        }
        val summary = DanmakuBindingSummary(
            totalMedia = mediaItems.size,
            boundMedia = mediaItems.count { it.item.workingTracks.isNotEmpty() },
            trackCount = mediaItems.sumOf { it.item.workingTracks.size },
            changedCount = mediaItems.count { it.item.hasChanges() }
        )
        _state.value = DanmakuBindingUiState(
            phase = if (mediaItems.isEmpty()) DanmakuBindingPhase.Empty else DanmakuBindingPhase.Content,
            media = mediaUi,
            files = buildFileUi(),
            sources = sources.map { source ->
                DanmakuSourceUiModel(
                    id = source.id,
                    title = source.title.ifBlank { source.siteUrl }
                )
            },
            query = query,
            folderPath = folderPath,
            summary = summary,
            selectedIndex = selectedIndex
        )
    }

    private fun buildMediaUi(index: Int, media: WorkingMedia): DanmakuMediaUiModel {
        val item = media.item
        return DanmakuMediaUiModel(
            sourceIndex = index,
            key = item.videoData.id.ifBlank { item.videoData.videoUrl },
            title = item.videoData.name,
            boundCount = item.workingTracks.size,
            primaryTitle = item.primaryTrack()?.displayNameWithoutExtension(),
            hint = media.hint,
            hasChanges = item.hasChanges(),
            selected = item.selected,
            tracks = item.workingTracks.map { track ->
                DanmakuTrackUiModel(
                    key = track.bindingKey(),
                    title = track.displayNameWithoutExtension(),
                    isPrimary = item.isPrimary(track.bindingKey()),
                    unresolvedArchive = track.isUnresolvedLegacyArchive()
                )
            }
        )
    }

    private fun buildFileUi(): List<DanmakuFileUiModel> {
        val selected = mediaItems.getOrNull(selectedIndex)
        val candidates = selected?.let(::candidatesFor).orEmpty()
        val candidateMap = candidates.associateBy { it.file.bindingKey() }
        val indexByKey = danmakuFiles.mapIndexed { index, file -> file.bindingKey() to index }.toMap()
        return danmakuFiles.filter { file ->
            query.isBlank() ||
                file.name.contains(query, ignoreCase = true) ||
                selected?.item?.videoData?.name?.contains(query, ignoreCase = true) == true
        }.map { file ->
            val key = file.bindingKey()
            val ownerIndex = mediaItems.indexOfFirst { it.item.hasTrack(key) }
            val owner = mediaItems.getOrNull(ownerIndex)
            val candidate = candidateMap[key]
            val ownerUi = if (owner == null) {
                DanmakuFileOwner.None
            } else if (ownerIndex == selectedIndex) {
                DanmakuFileOwner.Current
            } else {
                DanmakuFileOwner.Other(
                    mediaIndex = ownerIndex,
                    title = owner.item.videoData.name.removeExtensionForDisplay()
                )
            }
            DanmakuFileUiModel(
                sourceIndex = indexByKey[key] ?: -1,
                key = key,
                title = file.displayNameWithoutExtension(),
                score = candidate?.score ?: 0,
                isArchive = file.isArchiveFile(),
                isRemote = file.isRemoteSource(),
                owner = ownerUi,
                isPrimaryForCurrent = owner != null &&
                    ownerIndex == selectedIndex &&
                    owner.item.isPrimary(key),
                isStrongMatch = candidate?.autoBindable == true || candidate?.episodeBindable == true
            )
        }.sortedWith(
            compareByDescending<DanmakuFileUiModel> { it.owner is DanmakuFileOwner.Current }
                .thenByDescending { it.score }
                .thenBy(Comparators.stringComparator()) { it.title }
        )
    }

    private fun candidatesFor(
        media: WorkingMedia,
        files: List<FileEntity> = danmakuFiles
    ): List<DanmakuBindingMatcher.Candidate> {
        return DanmakuBindingMatcher.match(
            media.item.videoData,
            files,
            videoSeasonHint = mediaSeasonNumber,
            fileSeasonHint = folderSeasonNumber
        )
    }

    private fun seasonNumberOfFolder(path: String): Int? {
        return SeriesKey.seasonNumberOf(SeriesKey.seasonLabelOf(path)).takeIf { it != Int.MAX_VALUE }
    }

    private fun scanFiles(folder: File): List<FileEntity> {
        return FileOperator.getSortedFiles(folder, FileOperator.DM_EXTENSIONS).map {
            FileEntity(
                title = it.name,
                name = it.name,
                path = it.path,
                // 压缩包统一标记 zip/7z/rar，绑定页会禁止整包绑定
                mimeType = ZipXmlLoader.archiveMimeType(it.path)
            )
        }
    }

    /** 扫描 WebDAV 目录中的弹幕候选文件；只读目录，不下载正文。 */
    private suspend fun scanStorageFiles(source: SourceData, path: String): List<FileEntity> {
        val storage = runCatching { source.toStorageSafe() }.getOrNull() ?: return emptyList()
        return try {
            storage.listFile(path, true).toList()
                .filter { entity ->
                    entity.isFile && FileOperator.DM_EXTENSIONS.any { extension ->
                        entity.name.lowercase().endsWith(extension)
                    }
                }
                .map { entity ->
                    entity.copy(
                        title = entity.name.ifBlank { entity.path.substringAfterLast('/') },
                        mimeType = ZipXmlLoader.archiveMimeType(entity.name),
                        storageId = entity.storageId.ifBlank { source.id },
                        type = StorageType.WEBDAV
                    )
                }
                .sortedWith(Comparators.fileEntityNameComparator())
        } catch (e: Exception) {
            emptyList()
        } finally {
            runCatching { storage.release() }
        }
    }

    /** 恢复上次使用的弹幕来源：优先新键 dm_scope，回退旧键 dm_folder。 */
    private suspend fun restoreFolder(): RestoredFolder {
        val scope = loadScopeFromMeta()
        if (scope.startsWith("$SCOPE_REMOTE$SCOPE_SEP")) {
            val parts = scope.split(SCOPE_SEP, limit = 3)
            val source = sources.firstOrNull { it.id == parts.getOrNull(1).orEmpty() }
            val path = parts.getOrNull(2).orEmpty()
            if (source != null && path.isNotBlank()) {
                remoteFolderPath = path
                return RestoredFolder(remoteDisplay(source, path), scanStorageFiles(source, path))
            }
        }
        val localPath = if (scope.startsWith("$SCOPE_LOCAL$SCOPE_SEP")) {
            scope.substringAfter(SCOPE_SEP)
        } else {
            loadFolderFromMeta()
        }
        if (localPath.isNotBlank() && File(localPath).isDirectory) {
            return RestoredFolder(localPath, scanFiles(File(localPath)))
        }
        return RestoredFolder("", emptyList())
    }

    private suspend fun remoteFileExists(file: FileEntity): Boolean {
        val source = sources.firstOrNull { it.id == file.storageId } ?: return false
        val storage = runCatching { source.toStorageSafe() }.getOrNull() ?: return false
        return try {
            storage.getFileInfo(file.path)?.isFile == true
        } catch (e: Exception) {
            false
        } finally {
            runCatching { storage.release() }
        }
    }

    private fun normalizeRemotePath(path: String): String {
        val value = path.trim().replace('\\', '/')
        if (value.isBlank() || value == "/") return "/"
        return "/" + value.trim('/')
    }

    private fun parentRemotePath(path: String): String {
        val normalized = normalizeRemotePath(path)
        if (normalized == "/") return "/"
        val index = normalized.lastIndexOf('/')
        return if (index <= 0) "/" else normalized.substring(0, index)
    }

    private fun remoteFolderLabel(path: String): String =
        path.trimEnd('/').substringAfterLast('/').ifBlank { path }

    private fun remoteFavoriteKey(sourceId: String) = "dm_remote_fav|$sourceId"

    private fun remoteDisplay(source: SourceData, path: String): String {
        val title = source.title.ifBlank { source.siteUrl }
        val normalized = normalizeRemotePath(path)
        return "webdav://$title${if (normalized == "/") "/" else normalized}"
    }

    private fun SourceData.toStorageSafe(): IStorage? {
        val normalized = if (type == null) copy(type = storageType()) else this
        return normalized.toStorage()
    }

    private fun saveFolderToMeta(path: String) {
        saveScopeToMeta("$SCOPE_LOCAL$SCOPE_SEP$path")
    }

    private fun saveScopeToMeta(scope: String) {
        if (mediaId.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                // MediaData.dmFolder 为 @Ignore 字段不落库，改用 app_meta 键值对按媒体 id 持久化
                DatabaseManager.appMetaDao.put(AppMeta(key = "dm_scope|$mediaId", value = scope))
            }
            // 保留旧键，降级版本仍能恢复本地目录
            val legacyFolder = if (scope.startsWith("$SCOPE_LOCAL$SCOPE_SEP")) {
                scope.substringAfter(SCOPE_SEP)
            } else {
                ""
            }
            runCatching {
                DatabaseManager.appMetaDao.put(AppMeta(key = "dm_folder|$mediaId", value = legacyFolder))
            }
        }
    }

    private suspend fun loadScopeFromMeta(): String {
        if (mediaId.isBlank()) return ""
        return runCatching { DatabaseManager.appMetaDao.get("dm_scope|$mediaId").orEmpty() }
            .getOrDefault("")
    }

    private suspend fun loadFolderFromMeta(): String {
        if (mediaId.isBlank()) return ""
        return runCatching { DatabaseManager.appMetaDao.get("dm_folder|$mediaId").orEmpty() }
            .getOrDefault("")
    }

    private fun emitMessage(message: DanmakuBindingMessage) {
        _events.trySend(DanmakuBindingEvent.Message(message))
    }

    private fun FileEntity.toDmTrack(): DmTrack {
        val remote = isRemoteSource()
        return DmTrack(
            title = name.ifBlank { title },
            // 远端轨道只写缓存指针，播放前会重算；local 仍写真实路径
            path = if (remote) {
                RemoteDmCache.cacheFile(
                    context = context,
                    storageId = storageId,
                    remotePath = path,
                    extensionHint = ZipXmlLoader.archiveMimeType(path)
                ).absolutePath
            } else {
                path
            },
            mineType = mimeType,
            selected = true,
            checked = false,
            showAction = false,
            remoteStorageId = if (remote) storageId else "",
            remotePath = if (remote) path else ""
        )
    }

    private companion object {
        const val SCOPE_SEP = "\u001F"
        const val SCOPE_LOCAL = "local"
        const val SCOPE_REMOTE = "remote"
    }
}
