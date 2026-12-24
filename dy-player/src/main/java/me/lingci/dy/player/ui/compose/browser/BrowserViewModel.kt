package me.lingci.dy.player.ui.compose.browser

import androidx.annotation.StringRes
import android.app.Application
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.lingci.dy.player.R
import me.lingci.dy.player.entity.MediaData
import me.lingci.dy.player.entity.MediaLibType
import me.lingci.dy.player.entity.SourceData
import me.lingci.dy.player.entity.VideoData
import me.lingci.dy.player.room.DatabaseManager
import me.lingci.dy.player.util.FlatFolderScanner
import me.lingci.dy.player.util.LibraryCompat
import me.lingci.dy.player.util.SpUtil
import me.lingci.dy.player.util.refreshLibraryMetadata
import me.lingci.lib.base.storage.IStorage
import me.lingci.lib.base.storage.entity.FileEntity
import me.lingci.lib.base.storage.entity.StorageType
import me.lingci.lib.base.util.PermissionUtil
import me.lingci.lib.base.util.isVideo
import me.lingci.lib.base.util.notStartDot

/** 浏览页需要的偏好，原先由 Composable 里直接 new SpUtil 读取。 */
@Immutable
data class BrowserPrefs(
    val showHidden: Boolean = false,
    val longVideoMode: Boolean = true,
    val sortKey: FileSortKey = FileSortKey.Name,
    val sortAscending: Boolean = true
)

/** 页面级阶段：连接中 / 可浏览 / 连接失败。目录本身「读取中」由 [BrowserUiState.loading] 表达。 */
enum class BrowserPhase { Loading, Content, Error }

/**
 * 连接失败或目录列举失败的原因。文案留在资源里：ViewModel 不持有 Context，也不该拿着 `getString` 的结果做状态。
 */
enum class BrowserError { UnsupportedSource, ConnectFailed, StoragePermission, ListFailed }

/** 移动到：目录选择弹层的状态（仅当前存储源内可选） */
@Immutable
data class MovePickerState(
    val loading: Boolean = true,
    val path: String = "",
    val parentPath: String? = null,
    val folders: List<FileEntity> = emptyList(),
    val error: Boolean = false
)

/**
 * 浏览页状态。
 *
 * [breadcrumbs] 首项恒为当前卷的根，末项就是正在浏览的目录；[files] 是该目录的原始列表，
 * 搜索与排序属于纯派生，仍由 Screen 的 `remember` 算，换排序不重新读盘。
 */
@Immutable
data class BrowserUiState(
    val phase: BrowserPhase = BrowserPhase.Loading,
    val breadcrumbs: List<FileEntity> = emptyList(),
    val files: List<FileEntity> = emptyList(),
    val loading: Boolean = false,
    val error: BrowserError? = null,
    val selectionMode: Boolean = false,
    val selectedPaths: Set<String> = emptySet(),
    val onlyLiked: Boolean = false,
    val likedPaths: Set<String> = emptySet(),
    val busy: Boolean = false,
    val movePicker: MovePickerState? = null
) {
    val currentPath: String get() = breadcrumbs.lastOrNull()?.path ?: "/"

    val selectedFiles: List<FileEntity>
        get() = files.filter { it.isFile && it.path in selectedPaths }
}

/** 一次性事件：提示文案由 Route 解析资源 id，不在 ViewModel 里拿 Context.getString */
sealed interface BrowserEvent {
    data class Message(@param:StringRes val textRes: Int, val args: List<Any> = emptyList()) : BrowserEvent
    data class AddToPlaylist(val videos: List<VideoData>) : BrowserEvent
}

/** 「添加到媒体库」的三种结果，用于给用户不同的提示。 */
enum class AddLibraryResult { Added, Exists, Failed }

/**
 * 资源库浏览页的 ViewModel。
 *
 * [IStorage] 由这里持有：连接、列举目录、文件操作都在 `viewModelScope` 内完成，Screen 只接
 * [state] + 回调。之前连接与目录列举留在 Screen，理由是「storage 生命周期跟着页面走」，
 * 实际用 `onCleared` 释放同样准确，还能省掉「去详情再返回要重连一次」。
 */
class BrowserViewModel(app: Application) : AndroidViewModel(app) {

    private companion object {
        const val TAG = "BrowserViewModel"
    }

    private val _prefs = MutableStateFlow(BrowserPrefs())
    val prefs: StateFlow<BrowserPrefs> = _prefs.asStateFlow()

    private val _state = MutableStateFlow(BrowserUiState())
    val state: StateFlow<BrowserUiState> = _state.asStateFlow()

    private val _events = Channel<BrowserEvent>(Channel.BUFFERED)
    val events: Flow<BrowserEvent> = _events.receiveAsFlow()

    /**
     * 本地存储的卷列表（内部存储 / 存储卡 / U 盘）。
     *
     * 资源库把本地与外部存储合并成了一个入口，卷的差异只能在这里体现；检测要读 StatFs，
     * 所以放在 IO 协程里跑，Screen 只拿结果渲染切换菜单。
     */
    private val _volumes = MutableStateFlow<List<StorageVolume>>(emptyList())
    val volumes: StateFlow<List<StorageVolume>> = _volumes.asStateFlow()

    private var volumesLoaded = false

    /** 当前连接；[open] 换根时先释放旧的。 */
    private var storage: IStorage? = null

    /** 连接使用的源（`siteUrl` 已按所选卷替换过），列举与构造播放列表都靠它。 */
    private var openedSource: SourceData? = null

    /** 已连接的身份；重新进组合时命中即跳过重连，避免从详情页返回把目录状态清掉。 */
    private var openedKey: String? = null

    /** 目录列举任务；切目录时取消，防止慢速 WebDAV 的上一次结果覆盖当前目录。 */
    private var browseJob: Job? = null

    /** 收藏视频 URL 归一化集合（与 [BrowserUiState.likedPaths] 同源） */
    private var favoriteUrls: Set<String> = emptySet()

    /** 正在切换喜欢的路径（防止连点重复写库） */
    private val favoriteOps = HashSet<String>()

    /** 移动到弹层目录列举任务 */
    private var movePickerJob: Job? = null

    init {
        reloadPrefs()
        loadVolumes()
        // 显示隐藏文件是重新列举的口径，不是本地过滤：IStorage 在源头就把它们筛掉了
        viewModelScope.launch {
            _prefs.map { it.showHidden }
                .distinctUntilChanged()
                .drop(1)
                .collect {
                    if (storage == null) return@collect
                    browseJob?.cancel()
                    browseJob = viewModelScope.launch {
                        loadDir(_state.value.currentPath, clearSelection = true)
                    }
                }
        }
        // 收藏列表变化（本页心形、批量喜欢、短视频页喜欢、喜欢页取消）都实时反映到浏览页
        viewModelScope.launch {
            DatabaseManager.favoriteDao.observeFavoriteUrls().collect { urls ->
                favoriteUrls = urls.mapTo(HashSet()) { normalizeVideoUrl(it) }
                _state.update { cur ->
                    cur.copy(likedPaths = resolveLikedPaths(cur.files, favoriteUrls, storage))
                }
            }
        }
    }

    /** 进入页面时刷新一次：播放模式可能在设置页被改过。 */
    fun reloadPrefs() {
        val sp = SpUtil(getApplication())
        _prefs.value = BrowserPrefs(
            showHidden = sp.browserShowHide,
            longVideoMode = sp.longVideoMode,
            sortKey = sp.browserSortKey
                ?.let { name -> FileSortKey.entries.firstOrNull { it.name == name } }
                ?: FileSortKey.Name,
            sortAscending = sp.browserSortAscending
        )
    }

    fun setSortKey(key: FileSortKey) {
        if (_prefs.value.sortKey == key) return
        SpUtil(getApplication()).browserSortKey = key.name
        _prefs.value = _prefs.value.copy(sortKey = key)
    }

    fun toggleSortAscending() {
        val next = !_prefs.value.sortAscending
        SpUtil(getApplication()).browserSortAscending = next
        _prefs.value = _prefs.value.copy(sortAscending = next)
    }

    /**
     * 「显示隐藏文件夹」开关。
     *
     * 隐藏项是在**列目录阶段**被过滤掉的（`IStorage` 返回的原始列表里就有），
     * 所以这里只写 SP + 更新偏好还不够——`init` 里监听 `showHidden` 的协程会按新口径重列当前目录，
     * 用户才能立刻看到结果，而不是退出去再进来才生效。
     */
    fun setShowHidden(show: Boolean) {
        if (_prefs.value.showHidden == show) return
        SpUtil(getApplication()).browserShowHide = show
        _prefs.value = _prefs.value.copy(showHidden = show)
    }

    /** 首次进入 / 插拔存储卡后重新检测卷；重复调用时只在必要时重扫。 */
    fun loadVolumes(force: Boolean = false) {
        if (volumesLoaded && !force) return
        volumesLoaded = true
        viewModelScope.launch {
            _volumes.value = withContext(Dispatchers.IO) {
                StorageVolumes.detect(getApplication())
            }
        }
    }

    /**
     * 用给定源（卷根已替换）建立连接并从根目录开始浏览。
     *
     * 幂等：同一个源重复调用直接返回，配置变更或从详情页返回都不会重建连接。
     * 换卷 / 换源会先拆掉旧连接，再整体重置状态——否则新根路径还没接上时，
     * 旧 IStorage 会按 "/" 把上一个卷的内容列出来。
     */
    fun open(source: SourceData, force: Boolean = false) {
        val key = "${source.id}|${source.storageType()}|${source.siteUrl}|${source.schema}"
        if (!force && key == openedKey && storage != null) return
        openedKey = key
        openedSource = source

        browseJob?.cancel()
        storage?.release()
        storage = null
        _state.value = BrowserUiState()

        // 本地源没有这一步就只会列出空目录：READ/WRITE 未授予时 File.listFiles 返回 null，
        // 用户看到的是「此目录为空」而不是权限提示。
        if (source.storageType() == StorageType.LOCAL_STORAGE && !hasStoragePermission()) {
            fail(BrowserError.StoragePermission)
            return
        }

        browseJob = viewModelScope.launch { connect(source) }
    }

    private fun hasStoragePermission(): Boolean =
        PermissionUtil.hasStorageAccess(getApplication())

    private suspend fun connect(source: SourceData) {
        val created = source.toStorage()
        if (created == null) {
            fail(BrowserError.UnsupportedSource)
            return
        }
        val ok = withContext(Dispatchers.IO) {
            runCatching { created.testConnect() }.getOrDefault(false)
        }
        if (!ok) {
            created.release()
            fail(BrowserError.ConnectFailed)
            return
        }
        storage = created
        val root = created.rootFile()
        _state.value = BrowserUiState(
            phase = BrowserPhase.Content,
            breadcrumbs = listOf(root),
            loading = true
        )
        loadDir(root.path)
    }

    private fun fail(error: BrowserError) {
        _state.value = BrowserUiState(phase = BrowserPhase.Error, error = error)
    }

    /** 进入子目录（面包屑追加一项）。 */
    fun openFolder(item: FileEntity) {
        if (storage == null || _state.value.busy) return
        val crumbs = _state.value.breadcrumbs + item
        browseJob?.cancel()
        movePickerJob?.cancel()
        _state.update {
            it.copy(
                breadcrumbs = crumbs,
                selectionMode = false,
                selectedPaths = emptySet(),
                movePicker = null
            )
        }
        browseJob = viewModelScope.launch { loadDir(item.path) }
    }

    /** 点面包屑任意一级回退到该层。 */
    fun navigateTo(index: Int) {
        val crumbs = _state.value.breadcrumbs
        if (index < 0 || index >= crumbs.lastIndex || storage == null || _state.value.busy) return
        val target = crumbs.take(index + 1)
        browseJob?.cancel()
        movePickerJob?.cancel()
        _state.update {
            it.copy(
                breadcrumbs = target,
                selectionMode = false,
                selectedPaths = emptySet(),
                movePicker = null
            )
        }
        browseJob = viewModelScope.launch { loadDir(target.last().path) }
    }

    /** 系统返回：退回上一层返回 true；已在根目录返回 false，由 Screen 退出页面。 */
    fun navigateUp(): Boolean {
        if (_state.value.busy) return true
        val crumbs = _state.value.breadcrumbs
        if (crumbs.size <= 1) return false
        navigateTo(crumbs.size - 2)
        return true
    }

    /** 复读当前目录：列举失败（网络抖动 / 鉴权失效）后的重试入口 */
    fun retryDir() {
        if (storage == null) return
        browseJob?.cancel()
        browseJob = viewModelScope.launch { loadDir(_state.value.currentPath) }
    }

    private suspend fun loadDir(
        path: String,
        clearSelection: Boolean = false,
        keepFilesWhileLoading: Boolean = false
    ) {
        val current = storage ?: return
        if (openedSource?.storageType() == StorageType.LOCAL_STORAGE && !hasStoragePermission()) {
            fail(BrowserError.StoragePermission)
            return
        }
        val showHidden = _prefs.value.showHidden
        _state.update {
            it.copy(
                loading = true,
                files = if (keepFilesWhileLoading) it.files else emptyList(),
                error = null,
                selectionMode = if (clearSelection) false else it.selectionMode,
                selectedPaths = if (clearSelection) emptySet() else it.selectedPaths
            )
        }
        // 列举失败不能呈现成「空目录」：网络抖动、鉴权失效与真没有文件必须可区分
        val items: List<FileEntity>? = withContext(Dispatchers.IO) {
            try {
                buildList<FileEntity> {
                    current.listFile(path, false).collect { item ->
                        val visible = !item.isFile && (showHidden || item.name.notStartDot())
                        if (visible || item.name.isVideo()) add(item)
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e(TAG, "listDir failed path=$path", e)
                null
            }
        }
        if (items == null) {
            _state.update {
                it.copy(loading = false, files = emptyList(), error = BrowserError.ListFailed)
            }
        } else {
            _state.update { cur ->
                val visibleFiles = items.filter { it.isFile }.mapTo(HashSet()) { it.path }
                val pruned = if (cur.selectionMode) cur.selectedPaths.intersect(visibleFiles) else cur.selectedPaths
                cur.copy(
                    loading = false,
                    files = items,
                    error = null,
                    selectedPaths = pruned,
                    selectionMode = if (cur.selectionMode) pruned.isNotEmpty() else false,
                    likedPaths = resolveLikedPaths(items, favoriteUrls, storage)
                )
            }
        }
    }

    private fun resolveLikedPaths(
        files: List<FileEntity>,
        likedUrls: Set<String>,
        currentStorage: IStorage?
    ): Set<String> {
        if (files.isEmpty() || likedUrls.isEmpty() || currentStorage == null) return emptySet()
        val result = HashSet<String>()
        files.forEach { file ->
            if (file.isFile && normalizeVideoUrl(currentStorage.fullPath(file.path)) in likedUrls) {
                result += file.path
            }
        }
        return result
    }

    // ---- 选择模式 ----

    fun startSelection(path: String) {
        _state.update { cur ->
            if (cur.files.none { it.isFile && it.path == path }) {
                cur
            } else {
                cur.copy(selectionMode = true, selectedPaths = cur.selectedPaths + path)
            }
        }
    }

    fun toggleSelection(path: String) {
        _state.update { cur ->
            if (!cur.selectionMode) {
                cur
            } else {
                cur.copy(
                    selectedPaths = if (path in cur.selectedPaths) {
                        cur.selectedPaths - path
                    } else {
                        cur.selectedPaths + path
                    }
                )
            }
        }
    }

    fun clearSelection() {
        movePickerJob?.cancel()
        _state.update { it.copy(selectionMode = false, selectedPaths = emptySet(), movePicker = null) }
    }

    /** 全选当前目录下的视频文件（文件夹不参与选择） */
    fun selectAll() {
        _state.update { cur ->
            if (!cur.selectionMode) {
                cur
            } else {
                cur.copy(selectedPaths = cur.files.filter { it.isFile }.mapTo(HashSet()) { it.path })
            }
        }
    }

    /** 反选当前目录下的视频文件 */
    fun invertSelection() {
        _state.update { cur ->
            if (!cur.selectionMode) {
                cur
            } else {
                val files = cur.files.filter { it.isFile }.mapTo(HashSet()) { it.path }
                cur.copy(selectedPaths = files - cur.selectedPaths)
            }
        }
    }

    fun toggleOnlyLiked() {
        _state.update { it.copy(onlyLiked = !it.onlyLiked) }
    }

    // ---- 喜欢 ----

    fun toggleFavorite(file: FileEntity) {
        if (!file.isFile) return
        val currentStorage = storage ?: return
        val source = openedSource ?: return
        if (!favoriteOps.add(file.path)) return
        val liked = file.path in _state.value.likedPaths
        viewModelScope.launch {
            try {
                val video = file.toVideoData(currentStorage, source)
                val ok = withContext(Dispatchers.IO) {
                    BrowserVideoOps.setFavorite(video, like = !liked)
                }
                _events.send(
                    BrowserEvent.Message(
                        when {
                            !ok -> R.string.favorite_failed
                            liked -> R.string.browser_like_removed
                            else -> R.string.browser_like_added
                        }
                    )
                )
            } finally {
                favoriteOps.remove(file.path)
            }
        }
    }

    fun addSelectedToFavorites() {
        val cur = _state.value
        val files = cur.selectedFiles
        val currentStorage = storage ?: return
        val source = openedSource ?: return
        if (files.isEmpty() || cur.busy) return
        setBusy(true)
        viewModelScope.launch {
            try {
                val outcome = withContext(Dispatchers.IO) {
                    BrowserVideoOps.addFavorites(files.map { it.toVideoData(currentStorage, source) })
                }
                val textRes: Int
                val args: List<Any>
                when {
                    outcome.added == 0 && outcome.failed == 0 -> {
                        textRes = R.string.browser_like_batch_all_existing
                        args = emptyList()
                    }
                    outcome.existing == 0 && outcome.failed == 0 -> {
                        textRes = R.string.browser_like_batch_done
                        args = listOf(outcome.added)
                    }
                    else -> {
                        textRes = R.string.browser_like_batch_result
                        args = listOf(outcome.added, outcome.existing, outcome.failed)
                    }
                }
                _events.send(BrowserEvent.Message(textRes, args))
                if (outcome.failed == 0) {
                    _state.update {
                        it.copy(selectionMode = false, selectedPaths = emptySet())
                    }
                }
            } finally {
                setBusy(false)
            }
        }
    }

    // ---- 播放列表 ----

    /** 把给定视频文件转成播放列表条目；已存在的库内记录会复用原主键 */
    fun addFilesToPlaylist(files: List<FileEntity>) {
        val currentStorage = storage ?: return
        val source = openedSource ?: return
        val targets = files.filter { it.isFile }
        if (targets.isEmpty()) return
        viewModelScope.launch {
            val videos = withContext(Dispatchers.IO) {
                targets.mapNotNull { file ->
                    runCatching {
                        BrowserVideoOps.resolveExistingVideo(file.toVideoData(currentStorage, source))
                    }.getOrNull()
                }
            }
            if (videos.isEmpty()) {
                _events.send(BrowserEvent.Message(R.string.folder_no_video))
            } else {
                _events.send(BrowserEvent.AddToPlaylist(videos))
            }
        }
    }

    fun addSelectedToPlaylist() {
        addFilesToPlaylist(_state.value.selectedFiles)
    }

    // ---- 改名 ----

    fun renameSelected(orderedPaths: List<String>, template: String) {
        val cur = _state.value
        val currentStorage = storage ?: return
        val source = openedSource ?: return
        if (cur.busy) return
        val filesByPath = cur.files.associateBy { it.path }
        val selected = orderedPaths.mapNotNull { path -> filesByPath[path]?.takeIf { it.isFile } }
        if (selected.isEmpty()) return
        val plan = planBatchRename(
            selected = selected.map { it.path to it.name },
            template = template,
            existingNames = cur.files.map { it.name }
        )
        if (plan !is RenamePlan.Ready) {
            viewModelScope.launch { _events.send(BrowserEvent.Message(R.string.browser_rename_failed)) }
            return
        }
        setBusy(true)
        viewModelScope.launch {
            try {
                val outcome = withContext(Dispatchers.IO) {
                    BrowserVideoOps.renameFiles(getApplication(), currentStorage, source, plan.targets)
                }
                sendBatchMessage(
                    outcome = outcome,
                    doneRes = R.string.browser_rename_done,
                    partialRes = R.string.browser_rename_partial
                )
                applyBatchOutcome(outcome)
                refreshCurrentDirAfterOp()
            } finally {
                setBusy(false)
            }
        }
    }

    // ---- 删除 ----

    fun deleteSelected() {
        val cur = _state.value
        val files = cur.selectedFiles
        val currentStorage = storage ?: return
        if (files.isEmpty() || cur.busy) return
        setBusy(true)
        viewModelScope.launch {
            try {
                val outcome = withContext(Dispatchers.IO) {
                    BrowserVideoOps.deleteFiles(getApplication(), currentStorage, files)
                }
                sendBatchMessage(
                    outcome = outcome,
                    doneRes = R.string.browser_delete_done,
                    partialRes = R.string.browser_delete_partial
                )
                applyBatchOutcome(outcome)
                refreshCurrentDirAfterOp()
            } finally {
                setBusy(false)
            }
        }
    }

    // ---- 移动到 ----

    fun openMovePicker() {
        val cur = _state.value
        val currentStorage = storage ?: return
        if (cur.busy || cur.selectedFiles.isEmpty()) return
        val rootPath = cur.breadcrumbs.firstOrNull()?.path ?: "/"
        _state.update {
            it.copy(movePicker = MovePickerState(loading = true, path = rootPath))
        }
        loadMoveFolder(rootPath)
    }

    fun enterMoveFolder(folder: FileEntity) {
        if (folder.isFile) return
        _state.update { cur ->
            cur.copy(movePicker = cur.movePicker?.copy(loading = true, path = folder.path, folders = emptyList(), error = false))
        }
        loadMoveFolder(folder.path)
    }

    fun movePickerUp() {
        val picker = _state.value.movePicker ?: return
        val parent = picker.parentPath ?: return
        _state.update { cur ->
            cur.copy(movePicker = cur.movePicker?.copy(loading = true, path = parent, folders = emptyList(), error = false))
        }
        loadMoveFolder(parent)
    }

    fun cancelMovePicker() {
        movePickerJob?.cancel()
        _state.update { it.copy(movePicker = null) }
    }

    private fun loadMoveFolder(path: String) {
        val currentStorage = storage ?: return
        val rootPath = _state.value.breadcrumbs.firstOrNull()?.path ?: "/"
        val showHidden = _prefs.value.showHidden
        movePickerJob?.cancel()
        movePickerJob = viewModelScope.launch {
            val folders = withContext(Dispatchers.IO) {
                runCatching {
                    currentStorage.listFile(path, false).toList()
                        .filter { !it.isFile && !it.returnParent && it.name.isNotBlank() && (showHidden || it.name.notStartDot()) }
                }.getOrNull()
            }
            val currentPicker = _state.value.movePicker ?: return@launch
            if (currentPicker.path != path) return@launch
            val parentPath = if (path.trimEnd('/') == rootPath.trimEnd('/')) {
                null
            } else {
                path.substringBeforeLast('/').ifBlank { "/" }
            }
            _state.update { cur ->
                cur.copy(
                    movePicker = cur.movePicker?.copy(
                        loading = false,
                        path = path,
                        parentPath = parentPath,
                        folders = folders ?: emptyList(),
                        error = folders == null
                    )
                )
            }
        }
    }

    fun confirmMoveSelected() {
        val cur = _state.value
        val picker = cur.movePicker ?: return
        val files = cur.selectedFiles
        val currentStorage = storage ?: return
        val source = openedSource ?: return
        if (cur.busy || files.isEmpty() || picker.loading || picker.error) return
        if (picker.path.trimEnd('/') == cur.currentPath.trimEnd('/')) {
            viewModelScope.launch { _events.send(BrowserEvent.Message(R.string.browser_move_same_dir)) }
            return
        }
        val targetPath = picker.path
        movePickerJob?.cancel()
        _state.update { it.copy(movePicker = null) }
        setBusy(true)
        viewModelScope.launch {
            try {
                val outcome = withContext(Dispatchers.IO) {
                    BrowserVideoOps.moveFiles(getApplication(), currentStorage, source, files, targetPath)
                }
                sendBatchMessage(
                    outcome = outcome,
                    doneRes = R.string.browser_move_done,
                    partialRes = R.string.browser_move_partial
                )
                applyBatchOutcome(outcome)
                refreshCurrentDirAfterOp()
            } finally {
                setBusy(false)
            }
        }
    }

    private suspend fun sendBatchMessage(outcome: BatchFileOutcome, doneRes: Int, partialRes: Int) {
        val succeeded = outcome.succeeded.size
        val failed = outcome.failed.size
        val textRes = if (failed == 0) doneRes else partialRes
        val args = if (failed == 0) listOf(succeeded) else listOf(succeeded, failed)
        _events.send(BrowserEvent.Message(textRes, args))
        if (outcome.syncFailed > 0) {
            _events.send(BrowserEvent.Message(R.string.browser_db_sync_failed, listOf(outcome.syncFailed)))
        }
    }

    private fun applyBatchOutcome(outcome: BatchFileOutcome) {
        val succeeded = outcome.succeeded.toSet()
        _state.update { cur ->
            val remaining = cur.selectedPaths - succeeded
            cur.copy(
                selectedPaths = remaining,
                selectionMode = if (cur.selectionMode) remaining.isNotEmpty() else false
            )
        }
    }

    private suspend fun refreshCurrentDirAfterOp() {
        loadDir(_state.value.currentPath, keepFilesWhileLoading = true)
    }

    private fun setBusy(busy: Boolean) {
        _state.update { it.copy(busy = busy) }
    }

    /**
     * 把当前目录列表转成播放用的列表，返回「列表 + 点击项下标」。
     *
     * `FileEntity → VideoData` 要读 [IStorage] 的 `fullPath` / `getToken`，Screen 拿不到连接，
     * 所以这里算好再交给它起播；没连上时返回 null。
     */
    fun buildPlayList(
        allFiles: List<FileEntity>,
        clicked: FileEntity
    ): Pair<ArrayList<VideoData>, Int>? {
        val current = storage ?: return null
        val source = openedSource ?: return null
        val list = ArrayList<VideoData>(allFiles.size)
        var position = 0
        allFiles.forEach { file ->
            if (!file.isFile) return@forEach
            list += file.toVideoData(current, source)
            if (file.path == clicked.path) position = list.size - 1
        }
        return list to position
    }

    /**
     * 把浏览到的目录加成一个媒体库。
     *
     * 判重口径与旧版 FileBrowserActivity.addToMedia 一致（id 稳定 → 相同目录生成相同 id），
     * 但不再只扫前 200 条做比对：直接按 id 查一行，超量媒体库下也不会误判。
     *
     * storageId 只在 WebDAV / SMB 时写入：内置的本地源不落 source_data，
     * 写 "__builtin_local__" 会撞 media_data.storage_id 的外键（SET_NULL），插入直接失败。
     */
    fun addToLibrary(item: FileEntity, onResult: (AddLibraryResult) -> Unit) {
        val source = openedSource ?: return
        viewModelScope.launch {
            val result = try {
                val sourceType = source.type ?: StorageType.WEBDAV
                val media = MediaData().apply {
                    title = item.name.trim()
                    path = item.path
                    type = MediaLibType.fromStorage(sourceType)
                    storageType = sourceType
                    storageId = if (sourceType == StorageType.LOCAL_STORAGE) null else source.id
                }
                media.id = LibraryCompat.mediaId(media, DatabaseManager.sourceDataDao.list())
                // 与 LibraryCompat.writeMedia 同口径打标，避免同剧多季在 Compose 侧无季 Tab
                media.refreshLibraryMetadata()
                if (DatabaseManager.mediaDataDao.getById(media.id) != null) {
                    AddLibraryResult.Exists
                } else {
                    DatabaseManager.mediaDataDao.insert(media)
                    AddLibraryResult.Added
                }
            } catch (e: Exception) {
                android.util.Log.e(TAG, "addToLibrary failed: ${item.path}", e)
                AddLibraryResult.Failed
            }
            onResult(result)
        }
    }

    /** 收集目录下所有视频（含嵌套子目录，最多 [FlatFolderScanner.MAX_DEPTH] 层），供「添加到播放列表」使用；空列表由调用方提示。 */
    fun videosInFolder(folder: FileEntity, onResult: (List<VideoData>) -> Unit) {
        val current = storage ?: return
        val source = openedSource ?: return
        viewModelScope.launch {
            val videos = withContext(Dispatchers.IO) {
                runCatching {
                    FlatFolderScanner.collectRemoteFiles(folder.path) { path ->
                        current.listFile(path, false).toList()
                    }.map { child ->
                        child.toVideoData(current, source)
                    }
                }.getOrDefault(emptyList())
            }
            onResult(videos)
        }
    }

    override fun onCleared() {
        browseJob?.cancel()
        movePickerJob?.cancel()
        storage?.release()
        storage = null
        super.onCleared()
    }
}

/**
 * FileEntity → 播放用的 VideoData。旧版在「列表点击播放」和「加入播放列表」两处各写了一遍，
 * 这里收敛成一处，避免 parentPath / token 的取值规则漂移。
 */
internal fun FileEntity.toVideoData(
    storage: IStorage,
    source: SourceData,
    parentName: String? = null
): VideoData = VideoData().apply {
    name = this@toVideoData.name
    videoUrl = storage.fullPath(path)
    type = source.type ?: StorageType.WEBDAV
    parentPath = parentName ?: path.substringBeforeLast("/").substringAfterLast("/")
    putToken(storage.getToken())
}