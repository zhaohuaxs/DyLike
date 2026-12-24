package me.lingci.dy.player.ui.compose.browser

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import me.lingci.dy.player.R
import me.lingci.dy.player.entity.SourceData
import me.lingci.dy.player.entity.VideoData
import me.lingci.dy.player.ui.compose.components.AppIconButton
import me.lingci.dy.player.ui.compose.components.EmptyState
import me.lingci.dy.player.ui.compose.components.MetaChip
import me.lingci.dy.player.ui.compose.components.PrimaryButton
import me.lingci.dy.player.ui.compose.components.SearchField
import me.lingci.dy.player.ui.compose.components.SortBar
import me.lingci.dy.player.ui.compose.components.SortOption
import me.lingci.dy.player.ui.compose.components.StatePill
import me.lingci.dy.player.ui.compose.components.rememberStoragePermissionRequest
import me.lingci.dy.player.ui.compose.model.formatFileSize
import me.lingci.dy.player.ui.compose.playlist.PlaylistPickerSheet
import me.lingci.dy.player.ui.compose.theme.BrandHue
import me.lingci.dy.player.ui.compose.theme.DyLikeTheme
import me.lingci.dy.player.ui.compose.theme.DyLikeType
import me.lingci.dy.player.ui.compose.theme.LocalDyLikeColors
import me.lingci.dy.player.ui.compose.theme.ThemeMode
import me.lingci.dy.player.ui.long_video.LongVideoActivity
import me.lingci.dy.player.ui.short_video.ShortVideoActivity
import me.lingci.lib.base.storage.entity.FileEntity
import me.lingci.lib.base.storage.entity.StorageType
import me.lingci.lib.base.util.PermissionUtil
import me.lingci.lib.base.util.ToastUtil

/**
 * 资源库浏览页。
 *
 * 本地存储的「内部存储 / 存储卡」不再各占一个资源库入口：进入本页后由标题栏右侧的
 * 卷胶囊切换，切换即换根目录并清空面包屑（对齐旧版文件管理器的使用习惯）。
 * 排序（字段 + 升降序）走 [SortBar]，选择结果落在 SpUtil，下次进入沿用。
 */
@Composable
fun BrowserScreen(
    sourceData: SourceData,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val viewModel: BrowserViewModel = viewModel()
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    val volumes by viewModel.volumes.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()

    // 只有本地存储有「卷」的概念；WebDAV / SMB 的根恒等于配置里那一份
    val isLocal = sourceData.storageType() == StorageType.LOCAL_STORAGE
    val localVolumes = if (isLocal) volumes else emptyList()
    var volumeId by rememberSaveable(sourceData.id) { mutableStateOf("") }
    val activeVolume = remember(localVolumes, volumeId) {
        localVolumes.firstOrNull { it.id == volumeId } ?: localVolumes.firstOrNull()
    }
    // 卷根路径就是本地源这次的根；换卷等价于换一个 siteUrl，其余配置原样带过去
    val rootSource = remember(sourceData, activeVolume, isLocal) {
        if (isLocal && activeVolume != null) {
            sourceData.copy(siteUrl = activeVolume.path, schema = activeVolume.path)
        } else {
            sourceData
        }
    }

    var searchQuery by rememberSaveable { mutableStateOf("") }
    // 待加入播放列表的视频；非 null 即展示弹层（弹层挂在本页，不挂 item）
    var playlistVideos by remember { mutableStateOf<List<VideoData>?>(null) }

    // 本地浏览失败最常见的原因是存储权限被拒；直接给「授予权限」，授权后原地重连。
    val requestStoragePermission = rememberStoragePermissionRequest {
        viewModel.open(rootSource, force = true)
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    // 设置页可能改了全局长/短视频模式：回到前台重读偏好，右侧按钮才能切换为喜欢 / 播放列表
    LaunchedEffect(lifecycleOwner, viewModel) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            viewModel.reloadPrefs()
        }
    }
    LaunchedEffect(lifecycleOwner, isLocal, rootSource) {
        if (!isLocal) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (state.error == BrowserError.StoragePermission &&
                PermissionUtil.hasStorageAccess(context)
            ) {
                viewModel.open(rootSource, force = true)
            }
        }
    }
    // 一次性事件：提示文案 + 把选中文件交给播放列表弹层
    LaunchedEffect(viewModel, context) {
        viewModel.events.collect { event ->
            when (event) {
                is BrowserEvent.Message -> ToastUtil.showToast(
                    context,
                    context.getString(event.textRes, *event.args.toTypedArray())
                )
                is BrowserEvent.AddToPlaylist -> playlistVideos = event.videos
            }
        }
    }

    // 连接由 ViewModel 持有且幂等：换卷会重连，从详情页返回则直接复用
    LaunchedEffect(rootSource) {
        viewModel.reloadPrefs()
        viewModel.open(rootSource)
    }

    BackHandler {
        when {
            state.movePicker != null -> viewModel.cancelMovePicker()
            state.selectionMode -> viewModel.clearSelection()
            !viewModel.navigateUp() -> onBack()
        }
    }

    // 排序 / 搜索 / 仅喜欢筛选都是纯函数派生：原始列表只保留一次 IO 结果，换排序不重新读盘
    val displayFiles = remember(
        state.files,
        searchQuery,
        prefs.sortKey,
        prefs.sortAscending,
        state.onlyLiked,
        state.likedPaths,
        state.selectionMode
    ) {
        // 选择模式展示当前目录全部文件：避免操作到因搜索/仅喜欢筛选而不可见的选中项
        if (state.selectionMode) {
            sortFiles(state.files, prefs.sortKey, prefs.sortAscending)
        } else {
            val matched = state.files.filter { item ->
                if (state.onlyLiked && (!item.isFile || item.path !in state.likedPaths)) {
                    return@filter false
                }
                searchQuery.isBlank() || item.name.contains(searchQuery, ignoreCase = true)
            }
            sortFiles(matched, prefs.sortKey, prefs.sortAscending)
        }
    }

    BrowserContent(
        title = sourceData.title,
        rootLabel = activeVolume?.label ?: sourceData.title,
        volumes = localVolumes,
        activeVolume = activeVolume,
        breadcrumbs = state.breadcrumbs,
        files = displayFiles,
        hasAnyEntries = state.files.isNotEmpty(),
        query = searchQuery,
        // 连接阶段也算「加载中」：否则首帧 files 为空会先闪一下「没有文件」空态
        isLoading = state.loading || state.phase == BrowserPhase.Loading,
        error = state.error,
        sortKey = prefs.sortKey,
        sortAscending = prefs.sortAscending,
        longVideoMode = prefs.longVideoMode,
        selectionMode = state.selectionMode,
        selectedPaths = state.selectedPaths,
        likedPaths = state.likedPaths,
        onlyLiked = state.onlyLiked,
        busy = state.busy,
        movePicker = state.movePicker,
        currentPath = state.currentPath,
        onBack = onBack,
        onSelectVolume = { volume ->
            // 换卷即换根：清掉搜索词，连接与列表由 open() 在新 rootSource 上整体重置
            volumeId = volume.id
            searchQuery = ""
            viewModel.clearSelection()
        },
        onRequestPermission = requestStoragePermission,
        onRetry = viewModel::retryDir,
        onCrumbClick = viewModel::navigateTo,
        onQueryChange = { searchQuery = it },
        onSortKey = viewModel::setSortKey,
        onToggleSortOrder = viewModel::toggleSortAscending,
        onToggleOnlyLiked = viewModel::toggleOnlyLiked,
        onOpenFile = { item ->
            if (item.isFile) {
                viewModel.buildPlayList(displayFiles, item)?.let { (list, position) ->
                    if (prefs.longVideoMode) {
                        LongVideoActivity.start(context, list, position, false)
                    } else {
                        ShortVideoActivity.start(context, list, position, false)
                    }
                }
            } else {
                viewModel.openFolder(item)
            }
        },
        onAddToLibrary = { item ->
            viewModel.addToLibrary(item) { result ->
                ToastUtil.showToast(
                    context,
                    context.getString(
                        when (result) {
                            AddLibraryResult.Added -> R.string.media_add_success
                            AddLibraryResult.Exists -> R.string.media_add_exist
                            AddLibraryResult.Failed -> R.string.media_add_failed
                        }
                    )
                )
            }
        },
        onAddToPlaylist = { item ->
            viewModel.videosInFolder(item) { videos ->
                if (videos.isEmpty()) {
                    ToastUtil.showToast(context, context.getString(R.string.folder_no_video))
                } else {
                    playlistVideos = videos
                }
            }
        },
        onAddFileToPlaylist = { file -> viewModel.addFilesToPlaylist(listOf(file)) },
        onToggleFavorite = viewModel::toggleFavorite,
        onStartSelection = { file -> viewModel.startSelection(file.path) },
        onToggleSelection = { file -> viewModel.toggleSelection(file.path) },
        onClearSelection = viewModel::clearSelection,
        onSelectAll = viewModel::selectAll,
        onInvertSelection = viewModel::invertSelection,
        onAddSelectedToFavorites = viewModel::addSelectedToFavorites,
        onAddSelectedToPlaylist = viewModel::addSelectedToPlaylist,
        onRenameSelected = viewModel::renameSelected,
        onDeleteSelected = viewModel::deleteSelected,
        onOpenMovePicker = viewModel::openMovePicker,
        onMoveEnter = viewModel::enterMoveFolder,
        onMoveUp = viewModel::movePickerUp,
        onMoveConfirm = viewModel::confirmMoveSelected,
        onMoveDismiss = viewModel::cancelMovePicker,
        showHidden = prefs.showHidden,
        onShowHidden = viewModel::setShowHidden
    )

    playlistVideos?.let { videos ->
        PlaylistPickerSheet(
            videos = videos,
            onDismiss = { playlistVideos = null }
        )
    }
}

/**
 * 浏览页的静态内容：只吃状态与回调，不碰存储连接、不读偏好，便于单独预览。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BrowserContent(
    title: String,
    rootLabel: String,
    volumes: List<StorageVolume>,
    activeVolume: StorageVolume?,
    breadcrumbs: List<FileEntity>,
    files: List<FileEntity>,
    hasAnyEntries: Boolean = true,
    query: String,
    isLoading: Boolean,
    error: BrowserError?,
    sortKey: FileSortKey,
    sortAscending: Boolean,
    longVideoMode: Boolean = true,
    selectionMode: Boolean = false,
    selectedPaths: Set<String> = emptySet(),
    likedPaths: Set<String> = emptySet(),
    onlyLiked: Boolean = false,
    busy: Boolean = false,
    movePicker: MovePickerState? = null,
    currentPath: String = "/",
    onBack: () -> Unit,
    onSelectVolume: (StorageVolume) -> Unit,
    onRequestPermission: () -> Unit,
    onRetry: () -> Unit = {},
    onCrumbClick: (Int) -> Unit,
    onQueryChange: (String) -> Unit,
    onSortKey: (FileSortKey) -> Unit,
    onToggleSortOrder: () -> Unit,
    onToggleOnlyLiked: () -> Unit = {},
    onOpenFile: (FileEntity) -> Unit,
    onAddToLibrary: (FileEntity) -> Unit,
    onAddToPlaylist: (FileEntity) -> Unit,
    onAddFileToPlaylist: (FileEntity) -> Unit = {},
    onToggleFavorite: (FileEntity) -> Unit = {},
    onStartSelection: (FileEntity) -> Unit = {},
    onToggleSelection: (FileEntity) -> Unit = {},
    onClearSelection: () -> Unit = {},
    onSelectAll: () -> Unit = {},
    onInvertSelection: () -> Unit = {},
    onAddSelectedToFavorites: () -> Unit = {},
    onAddSelectedToPlaylist: () -> Unit = {},
    onRenameSelected: (List<String>, String) -> Unit = { _, _ -> },
    onDeleteSelected: () -> Unit = {},
    onOpenMovePicker: () -> Unit = {},
    onMoveEnter: (FileEntity) -> Unit = {},
    onMoveUp: () -> Unit = {},
    onMoveConfirm: () -> Unit = {},
    onMoveDismiss: () -> Unit = {},
    showHidden: Boolean = false,
    onShowHidden: (Boolean) -> Unit = {}
) {
    val c = LocalDyLikeColors.current
    val sortOptions = FileSortKey.entries.map { SortOption(it, stringResource(it.labelRes)) }
    // 行菜单的目标提升到页面层：放在行内会随 item 回收一起销毁
    var menuFile by remember { mutableStateOf<FileEntity?>(null) }
    var settingsOpen by remember { mutableStateOf(false) }
    var selectionMoreOpen by remember { mutableStateOf(false) }
    var confirmBatchDelete by remember { mutableStateOf(false) }
    var renameDialogOpen by remember { mutableStateOf(false) }

    val selectedFilesInOrder = remember(files, selectedPaths) {
        files.filter { it.isFile && it.path in selectedPaths }
    }

    Column(Modifier.fillMaxSize()) {
        if (selectionMode) {
            Row(
                Modifier.fillMaxWidth().padding(start = 8.dp, top = 8.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AppIconButton(
                    Icons.Default.Close,
                    stringResource(R.string.action_cancel),
                    onClearSelection
                )
                Text(
                    stringResource(R.string.library_selection_count, selectedPaths.size),
                    style = MaterialTheme.typography.titleMedium,
                    color = c.textPrimary,
                    maxLines = 1,
                    modifier = Modifier.weight(1f).padding(start = 4.dp)
                )
                val canOperate = !busy && files.any { it.isFile }
                TextButton(
                    enabled = canOperate,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
                    onClick = onSelectAll
                ) {
                    Text(
                        stringResource(R.string.action_select_all),
                        color = if (canOperate) c.accent else c.textTertiary
                    )
                }
                TextButton(
                    enabled = canOperate,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
                    onClick = onInvertSelection
                ) {
                    Text(
                        stringResource(R.string.action_select_invert),
                        color = if (canOperate) c.accent else c.textTertiary
                    )
                }
                TextButton(
                    enabled = !busy && selectedPaths.isNotEmpty(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
                    onClick = { selectionMoreOpen = true }
                ) {
                    Text(
                        stringResource(R.string.action_more),
                        color = if (!busy && selectedPaths.isNotEmpty()) c.accent else c.textTertiary
                    )
                }
            }
        } else {
            Row(
                Modifier.fillMaxWidth().padding(start = 8.dp, top = 8.dp, end = 20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AppIconButton(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.cd_back), onBack)
                Column(Modifier.weight(1f).padding(start = 6.dp)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = c.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                // 只有一个卷时不展示切换器，避免给一个点不出第二个选项的入口
                if (volumes.size > 1) {
                    Spacer(Modifier.width(8.dp))
                    VolumeSwitcher(
                        volumes = volumes,
                        active = activeVolume,
                        onSelect = onSelectVolume
                    )
                }
                // 设置入口常驻：连不上源时也要能改「显示隐藏文件夹」再重试，所以不挂在内容态里
                AppIconButton(
                    Icons.Default.Settings,
                    stringResource(R.string.browser_settings_title),
                    { settingsOpen = true }
                )
            }
        }

        if (breadcrumbs.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                breadcrumbs.forEachIndexed { index, item ->
                    if (index > 0) {
                        Spacer(Modifier.width(6.dp))
                        Icon(Icons.Default.ChevronRight, null, tint = c.textTertiary, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp))
                    }
                    MetaChip(
                        text = if (index == 0) rootLabel else item.name,
                        icon = if (index == 0 || !item.isFile) Icons.Default.Folder else Icons.Default.Movie,
                        // 点任意一级即回退到该层（旧版 FileDirItemAdapter 的 removeEnd + nextDir）
                        onClick = if (index < breadcrumbs.lastIndex && !selectionMode && !busy) {
                            { onCrumbClick(index) }
                        } else {
                            null
                        }
                    )
                }
            }
        }

        // 选择模式下收起搜索、筛选与排序：它们只改变可见列表，避免操作到被隐藏的选中项
        if (!selectionMode) {
            SearchField(
                value = query,
                onValueChange = onQueryChange,
                placeholder = stringResource(R.string.browser_search_hint),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)
            )

            // 仅喜欢筛选：位于排序规则之前，可再次点击取消
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StatePill(
                    text = stringResource(R.string.browser_only_liked),
                    selected = onlyLiked,
                    trailingIcon = if (onlyLiked) Icons.Default.Close else null,
                    trailingIconDesc = stringResource(R.string.browser_only_liked_clear),
                    onClick = onToggleOnlyLiked
                )
            }

            SortBar(
                options = sortOptions,
                selected = sortKey,
                ascending = sortAscending,
                onSelect = onSortKey,
                onToggleOrder = onToggleSortOrder,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                leading = stringResource(R.string.browser_item_count, files.size)
            )
        } else if (busy) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(color = c.accent, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text(
                    stringResource(R.string.browser_operation_running),
                    style = DyLikeType.meta,
                    color = c.textSecondary
                )
            }
        }

        if (error != null) {
            val permissionDenied = error == BrowserError.StoragePermission
            val listFailed = error == BrowserError.ListFailed
            val message = stringResource(
                when (error) {
                    BrowserError.UnsupportedSource -> R.string.browser_source_unsupported
                    BrowserError.ConnectFailed -> R.string.browser_connect_failed
                    BrowserError.StoragePermission -> R.string.permission_storage_title
                    BrowserError.ListFailed -> R.string.browser_list_failed
                }
            )
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyState(
                    message,
                    stringResource(
                        if (permissionDenied) R.string.permission_storage_rationale
                        else R.string.browser_error_body
                    ),
                    stringResource(
                        when {
                            permissionDenied -> R.string.permission_grant
                            listFailed -> R.string.action_retry
                            else -> R.string.action_back
                        }
                    ),
                    when {
                        permissionDenied -> onRequestPermission
                        listFailed -> onRetry
                        else -> onBack
                    }
                )
            }
            return@Column
        }

        if (isLoading && files.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = c.accent)
            }
            return@Column
        }

        if (files.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                when {
                    !hasAnyEntries && !onlyLiked -> EmptyState(
                        stringResource(R.string.browser_empty_title),
                        if (query.isNotBlank()) {
                            stringResource(R.string.browser_empty_search)
                        } else {
                            stringResource(R.string.browser_empty_dir)
                        }
                    )
                    onlyLiked && query.isBlank() -> EmptyState(
                        stringResource(R.string.browser_liked_empty_title),
                        stringResource(R.string.browser_liked_empty_body)
                    )
                    else -> EmptyState(
                        stringResource(R.string.browser_empty_title),
                        stringResource(R.string.browser_empty_search)
                    )
                }
            }
            return@Column
        }

        LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
            items(files, key = { it.path }) { item ->
                FileRow(
                    item = item,
                    onClick = {
                        if (selectionMode) {
                            if (item.isFile && !busy) onToggleSelection(item)
                        } else {
                            onOpenFile(item)
                        }
                    },
                    onLongClick = if (item.isFile) {
                        {
                            if (!busy) {
                                if (selectionMode) onToggleSelection(item) else onStartSelection(item)
                            }
                        }
                    } else {
                        null
                    },
                    onMore = { menuFile = item },
                    selectionMode = selectionMode,
                    selected = item.isFile && item.path in selectedPaths,
                    liked = item.isFile && item.path in likedPaths,
                    longVideoMode = longVideoMode,
                    onToggleFavorite = { onToggleFavorite(item) },
                    onAddToPlaylist = { onAddFileToPlaylist(item) }
                )
                HorizontalDivider(
                    modifier = Modifier.padding(start = 71.dp, end = 20.dp),
                    color = c.hairline
                )
            }
            item { Spacer(Modifier.height(20.dp)) }
        }
    }

    // 文件夹「更多」菜单（只对文件夹开放）
    val target = menuFile
    if (target != null) {
        ModalBottomSheet(
            onDismissRequest = { menuFile = null },
            sheetState = rememberModalBottomSheetState(),
            containerColor = c.surface
        ) {
            Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
                Text(
                    target.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = c.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
                )
                SheetAction(Icons.Default.Movie, stringResource(R.string.hint_add_to_media)) {
                    menuFile = null
                    onAddToLibrary(target)
                }
                SheetAction(
                    Icons.AutoMirrored.Filled.PlaylistPlay,
                    stringResource(R.string.hint_add_to_playlist)
                ) {
                    menuFile = null
                    onAddToPlaylist(target)
                }
            }
        }
    }

    // 多选「更多」菜单：添加到喜欢 / 修改文件名 / 添加到播放列表 / 移动到 / 删除
    if (selectionMoreOpen) {
        ModalBottomSheet(
            onDismissRequest = { selectionMoreOpen = false },
            sheetState = rememberModalBottomSheetState(),
            containerColor = c.surface
        ) {
            Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
                Text(
                    stringResource(R.string.browser_selection_title, selectedPaths.size),
                    style = MaterialTheme.typography.titleMedium,
                    color = c.textPrimary,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 10.dp)
                )
                SheetAction(Icons.Default.FavoriteBorder, stringResource(R.string.browser_action_add_to_like)) {
                    selectionMoreOpen = false
                    onAddSelectedToFavorites()
                }
                SheetAction(Icons.Default.DriveFileRenameOutline, stringResource(R.string.browser_action_rename)) {
                    selectionMoreOpen = false
                    renameDialogOpen = true
                }
                SheetAction(
                    Icons.AutoMirrored.Filled.PlaylistPlay,
                    stringResource(R.string.hint_add_to_playlist)
                ) {
                    selectionMoreOpen = false
                    onAddSelectedToPlaylist()
                }
                SheetAction(Icons.Default.FolderOpen, stringResource(R.string.browser_action_move)) {
                    selectionMoreOpen = false
                    onOpenMovePicker()
                }
                SheetAction(Icons.Default.Delete, stringResource(R.string.action_delete)) {
                    selectionMoreOpen = false
                    confirmBatchDelete = true
                }
            }
        }
    }

    if (renameDialogOpen) {
        BatchRenameDialog(
            count = selectedFilesInOrder.size,
            selected = selectedFilesInOrder.map { it.path to it.name },
            existingNames = files.map { it.name },
            onDismiss = { renameDialogOpen = false },
            onConfirm = { template ->
                renameDialogOpen = false
                onRenameSelected(selectedFilesInOrder.map { it.path }, template)
            }
        )
    }

    if (confirmBatchDelete) {
        AlertDialog(
            onDismissRequest = { confirmBatchDelete = false },
            title = { Text(stringResource(R.string.action_delete)) },
            text = {
                Text(stringResource(R.string.browser_delete_selected_confirm, selectedPaths.size))
            },
            confirmButton = {
                TextButton(
                    enabled = !busy && selectedPaths.isNotEmpty(),
                    onClick = {
                        confirmBatchDelete = false
                        onDeleteSelected()
                    }
                ) { Text(stringResource(R.string.action_confirmed)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmBatchDelete = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (movePicker != null) {
        MoveTargetSheet(
            picker = movePicker,
            currentPath = currentPath,
            busy = busy,
            onDismiss = onMoveDismiss,
            onEnter = onMoveEnter,
            onUp = onMoveUp,
            onConfirm = onMoveConfirm
        )
    }

    if (settingsOpen) {
        ModalBottomSheet(
            onDismissRequest = { settingsOpen = false },
            sheetState = rememberModalBottomSheetState(),
            containerColor = c.surface
        ) {
            Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
                Text(
                    stringResource(R.string.browser_settings_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = c.accent,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp)
                )
                BrowserSettingSwitch(
                    label = stringResource(R.string.browser_show_hidden),
                    description = stringResource(R.string.browser_show_hidden_desc),
                    checked = showHidden,
                    onCheckedChange = onShowHidden
                )
            }
        }
    }
}

@Composable
private fun BatchRenameDialog(
    count: Int,
    selected: List<Pair<String, String>>,
    existingNames: Collection<String>,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val c = LocalDyLikeColors.current
    var template by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<RenameError?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.browser_rename_title, count)) },
        text = {
            Column {
                Text(
                    stringResource(R.string.browser_rename_hint),
                    style = DyLikeType.meta,
                    color = c.textSecondary
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = template,
                    onValueChange = {
                        template = it
                        error = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(stringResource(R.string.browser_rename_placeholder)) },
                    singleLine = true,
                    isError = error != null
                )
                error?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(
                            when (it) {
                                RenameError.BlankTemplate -> R.string.browser_rename_error_blank
                                RenameError.IllegalCharacter -> R.string.browser_rename_error_illegal
                                RenameError.DuplicateName -> R.string.browser_rename_error_duplicate
                                RenameError.NameExists -> R.string.browser_rename_error_exists
                            }
                        ),
                        style = DyLikeType.meta,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = template.isNotBlank(),
                onClick = {
                    when (val plan = planBatchRename(selected, template, existingNames)) {
                        is RenamePlan.Ready -> onConfirm(template.trim())
                        is RenamePlan.Invalid -> error = plan.error
                    }
                }
            ) { Text(stringResource(R.string.action_confirmed)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MoveTargetSheet(
    picker: MovePickerState,
    currentPath: String,
    busy: Boolean,
    onDismiss: () -> Unit,
    onEnter: (FileEntity) -> Unit,
    onUp: () -> Unit,
    onConfirm: () -> Unit
) {
    val c = LocalDyLikeColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val sameDir = picker.path.trimEnd('/') == currentPath.trimEnd('/')
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = c.surface
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp)
        ) {
            Text(
                stringResource(R.string.browser_move_title),
                style = MaterialTheme.typography.titleLarge,
                color = c.textPrimary
            )
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (picker.parentPath != null) {
                    TextButton(
                        enabled = !picker.loading,
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
                        onClick = onUp
                    ) { Text(stringResource(R.string.browser_move_parent)) }
                }
                Text(
                    picker.path,
                    style = DyLikeType.meta,
                    color = c.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = 4.dp)
                )
            }
            Spacer(Modifier.height(8.dp))
            when {
                picker.loading -> Box(
                    Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = c.accent, modifier = Modifier.size(22.dp))
                }
                picker.error -> Text(
                    stringResource(R.string.browser_list_failed),
                    style = DyLikeType.meta,
                    color = c.textSecondary,
                    modifier = Modifier.padding(vertical = 16.dp)
                )
                picker.folders.isEmpty() -> Text(
                    stringResource(R.string.browser_move_empty),
                    style = DyLikeType.meta,
                    color = c.textTertiary,
                    modifier = Modifier.padding(vertical = 16.dp)
                )
                else -> Column(
                    Modifier.fillMaxWidth().heightIn(max = 300.dp).verticalScroll(rememberScrollState())
                ) {
                    picker.folders.forEach { folder ->
                        Row(
                            Modifier.fillMaxWidth().clickable { onEnter(folder) }
                                .padding(vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.Folder,
                                null,
                                tint = c.accent,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                folder.name,
                                style = MaterialTheme.typography.bodyLarge,
                                color = c.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            PrimaryButton(
                text = stringResource(R.string.browser_move_here),
                enabled = !busy && !picker.loading && !picker.error && !sameDir,
                modifier = Modifier.fillMaxWidth(),
                onClick = onConfirm
            )
        }
    }
}

/**
 * 设置行：整行可点（触控目标 ≥48dp），右侧开关只做状态显示。
 *
 * 空白处点击与开关点击必须走同一条回调，否则会出现「点文字和点开关结果不一样」。
 */
@Composable
private fun BrowserSettingSwitch(
    label: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val c = LocalDyLikeColors.current
    Row(
        Modifier.fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge, color = c.textPrimary)
            Spacer(Modifier.height(2.dp))
            Text(description, style = DyLikeType.meta, color = c.textTertiary)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedTrackColor = c.accent)
        )
    }
}

/** 底部动作行：与播放列表页的长按菜单同一套视觉 */
@Composable
private fun SheetAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    val c = LocalDyLikeColors.current
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = c.textSecondary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(14.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, color = c.textPrimary)
    }
}

/**
 * 存储卷切换器：胶囊上写当前卷名，点开列全部卷（含容量与当前标记）。
 */
@Composable
private fun VolumeSwitcher(
    volumes: List<StorageVolume>,
    active: StorageVolume?,
    onSelect: (StorageVolume) -> Unit
) {
    val c = LocalDyLikeColors.current
    var expanded by remember { mutableStateOf(false) }
    val shape = CircleShape

    Box {
        Row(
            Modifier.clip(shape)
                .background(c.surfaceRaised.copy(alpha = .68f))
                .border(1.dp, c.hairline, shape)
                .clickable { expanded = true }
                .heightIn(min = 36.dp)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                if (active?.removable == true) Icons.Default.SdStorage else Icons.Default.Storage,
                contentDescription = null,
                tint = c.textTertiary,
                modifier = Modifier.size(14.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                active?.label ?: stringResource(R.string.title_local_storage),
                style = MaterialTheme.typography.labelLarge,
                color = c.textPrimary,
                maxLines = 1
            )
            Icon(
                Icons.Default.KeyboardArrowDown,
                contentDescription = stringResource(R.string.cd_switch_storage),
                tint = c.textTertiary,
                modifier = Modifier.size(16.dp)
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            Text(
                stringResource(R.string.label_storage_location),
                modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 2.dp),
                style = DyLikeType.overline,
                color = c.textTertiary
            )
            if (volumes.isEmpty()) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.hint_no_storage_volume)) },
                    onClick = { expanded = false },
                    enabled = false
                )
            }
            volumes.forEach { volume ->
                val selected = volume.id == active?.id
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(
                                volume.label,
                                style = MaterialTheme.typography.bodyMedium,
                                color = c.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (volume.capacity.isNotBlank()) {
                                Text(
                                    volume.capacity,
                                    style = DyLikeType.micro,
                                    color = c.textTertiary,
                                    maxLines = 1
                                )
                            }
                        }
                    },
                    onClick = {
                        expanded = false
                        onSelect(volume)
                    },
                    leadingIcon = {
                        Icon(
                            if (volume.removable) Icons.Default.SdStorage else Icons.Default.Storage,
                            contentDescription = null,
                            tint = c.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    trailingIcon = if (selected) {
                        {
                            Icon(
                                Icons.Default.Check,
                                contentDescription = stringResource(R.string.cd_current_storage),
                                tint = c.accent,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    } else {
                        null
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileRow(
    item: FileEntity,
    onClick: () -> Unit,
    onMore: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    liked: Boolean = false,
    longVideoMode: Boolean = true,
    onToggleFavorite: () -> Unit = {},
    onAddToPlaylist: () -> Unit = {}
) {
    val c = LocalDyLikeColors.current

    val clickModifier = if (onLongClick != null) {
        Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
    } else {
        Modifier.clickable(onClick = onClick)
    }
    Row(
        Modifier.fillMaxWidth().then(clickModifier)
            .padding(start = 12.dp, end = 8.dp, top = 11.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selectionMode && item.isFile) {
            Checkbox(
                checked = selected,
                onCheckedChange = { onClick() },
                modifier = Modifier.padding(horizontal = 2.dp)
            )
        }
        Box(
            Modifier.size(38.dp).clip(RoundedCornerShape(11.dp))
                .background(if (item.isFile) c.surfaceRaised else c.accent.copy(alpha = .12f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                if (item.isFile) Icons.Default.Movie else Icons.Default.Folder,
                null,
                tint = if (item.isFile) c.textSecondary else c.accent,
                modifier = Modifier.size(20.dp)
            )
        }
        Column(Modifier.weight(1f).padding(start = 13.dp)) {
            Text(
                item.name,
                style = if (item.isFile) DyLikeType.meta.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp
                ) else MaterialTheme.typography.titleMedium,
                color = c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                if (item.isFile) formatFileSize(item.size) else stringResource(R.string.browser_folder),
                style = DyLikeType.micro,
                color = c.textSecondary,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
        if (item.isFile) {
            if (!selectionMode) {
                if (longVideoMode) {
                    AppIconButton(
                        Icons.AutoMirrored.Filled.PlaylistPlay,
                        stringResource(R.string.hint_add_to_playlist),
                        onClick = onAddToPlaylist,
                        tint = c.accent
                    )
                } else {
                    AppIconButton(
                        if (liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        stringResource(
                            if (liked) R.string.browser_cd_unlike else R.string.browser_cd_like
                        ),
                        onClick = onToggleFavorite,
                        tint = if (liked) c.like else c.accent
                    )
                }
            }
        } else {
            // 与旧版一致：只有目录行有「更多」，文件行直接点播放；选择模式下不参与文件夹操作
            if (!selectionMode) {
                AppIconButton(
                    Icons.Default.MoreVert,
                    stringResource(R.string.cd_more_actions),
                    onClick = onMore
                )
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun BrowserContentPreview() {
    val volumes = listOf<StorageVolume>()
    val files = listOf(
        FileEntity(name = "2024 演唱会", path = "/video/b", isFile = false),
        FileEntity(name = "第 01 集.mp4", path = "/video/a/第 01 集.mp4", isFile = true, size = 734_003_200),
        FileEntity(name = "第 02 集.mp4", path = "/video/a/第 02 集.mp4", isFile = true, size = 612_004_100)
    )
    DyLikeTheme(mode = ThemeMode.Light, brand = BrandHue.Purple, dynamicColor = false) {
        BrowserContent(
            title = "本地存储",
            rootLabel = "内部存储",
            volumes = volumes,
            activeVolume = null,
            breadcrumbs = listOf(FileEntity(name = "主页", path = "/storage/emulated/0", isFile = false)),
            files = files,
            query = "",
            isLoading = false,
            error = null,
            sortKey = FileSortKey.Name,
            sortAscending = true,
            onBack = {},
            onSelectVolume = {},
            onRequestPermission = {},
            onCrumbClick = {},
            onQueryChange = {},
            onSortKey = {},
            onToggleSortOrder = {},
            onOpenFile = {},
            onAddToLibrary = {},
            onAddToPlaylist = {}
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun FileRowPreview() {
    DyLikeTheme(mode = ThemeMode.Light, brand = BrandHue.Purple, dynamicColor = false) {
        Column {
            FileRow(
                item = FileEntity(name = "第 01 集.mp4", path = "/video/a/第 01 集.mp4", isFile = true, size = 734_003_200),
                onClick = {},
                onMore = {}
            )
            FileRow(
                item = FileEntity(name = "2024 演唱会", path = "/video/b", isFile = false),
                onClick = {},
                onMore = {}
            )
        }
    }
}