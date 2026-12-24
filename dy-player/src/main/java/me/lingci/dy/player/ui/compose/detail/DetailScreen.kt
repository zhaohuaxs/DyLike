package me.lingci.dy.player.ui.compose.detail

import android.content.res.Configuration
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.itemsIndexed as staggeredItemsIndexed
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import me.lingci.dy.player.R
import me.lingci.dy.player.entity.MediaData
import me.lingci.dy.player.entity.MediaLibType
import me.lingci.dy.player.entity.VideoData
import me.lingci.dy.player.entity.formatTime
import me.lingci.dy.player.ui.compose.adaptive.WindowWidth
import me.lingci.dy.player.ui.compose.adaptive.windowWidthClass
import me.lingci.dy.player.ui.compose.components.AppIconButton
import me.lingci.dy.player.ui.compose.components.CoverImage
import me.lingci.dy.player.ui.compose.components.FastScrollbar
import me.lingci.dy.player.ui.compose.components.SearchField
import me.lingci.dy.player.ui.compose.components.SortBar
import me.lingci.dy.player.ui.compose.components.SortOption
import me.lingci.dy.player.ui.compose.components.ThumbImage
import me.lingci.dy.player.ui.compose.components.rememberStoragePermissionRequest
import me.lingci.dy.player.ui.compose.model.MediaUiModel
import me.lingci.dy.player.ui.compose.theme.BrandHue
import me.lingci.dy.player.ui.compose.theme.DyLikeTheme
import me.lingci.dy.player.ui.compose.theme.DyLikeType
import me.lingci.dy.player.ui.compose.theme.LocalDyLikeColors
import me.lingci.dy.player.ui.compose.theme.ThemeMode
import me.lingci.dy.player.util.decodeHtmlEntities
import kotlinx.coroutines.launch
import kotlin.math.abs

/** 距离列表尾部还有这么多项就开始续页，留够 IO 时间，滑动不会看到空白等待。 */
private const val LOAD_MORE_AHEAD = 12

/** 剧集列表里，剧集之前的固定条目：顶栏、封面、搜索框、排序条。 */
private const val EPISODE_HEADER_ITEMS = 4

/** 超过这个项数就直接定位：动画滚动会一帧帧经过中间所有项，几百项会卡成幻灯片。 */
private const val SCROLL_ANIMATE_MAX_ITEMS = 24

/** 「上次播放」卡片的描边宽度。 */
private val LAST_PLAYED_BORDER = 2.dp

/** 列表底部固定预留的按钮高度：条件化 padding 会让整屏重新布局，滚动位置也会被拽动。 */
private val JUMP_BUTTON_SPACE = 76.dp

/** 按钮距列表底部的距离。 */
private val JUMP_BUTTON_GAP = 20.dp

/** 路由入口：只负责拿 ViewModel 与状态订阅，页面本身保持无状态。 */
@Composable
fun DetailRoute(
    mediaId: String,
    directPlay: Boolean = false,
    onBack: () -> Unit = {},
    /**
     * [MediaData] 只在这里透传给播放页：播放页要靠它写回 `play_last` / 历史 / 进度，
     * 不传的话从详情页起播就是「无媒体上下文」，记录会全部丢失。
     */
    onPlay: (MediaData?, List<VideoData>, Int, Boolean, String) -> Unit = { _, _, _, _, _ -> },
    /** 打开弹幕绑定页：视频列表与所属媒体 id 由详情页提供，目标页不在组合期做 IO。 */
    onOpenDanmaku: (List<VideoData>, String) -> Unit = { _, _ -> }
) {
    val vm: DetailViewModel = viewModel(factory = DetailViewModel.Factory)
    val state by vm.state.collectAsStateWithLifecycle()
    var directPlayRequested by remember { mutableStateOf(false) }
    LaunchedEffect(mediaId) { vm.load(mediaId) }
    LaunchedEffect(directPlay, state.phase, state.totalCount, state.lastPlayedIndex, state.shortMode) {
        if (!directPlay || directPlayRequested || state.phase != DetailPhase.Content) return@LaunchedEffect
        if (state.playList.isEmpty()) return@LaunchedEffect
        directPlayRequested = true
        onPlay(state.media, state.playList, state.lastPlayedIndex ?: 0, state.shortMode, state.seasonLabel)
    }

    // 一次性事件转成本地滚动请求：列表状态属于 Screen，这里只负责下发与消费
    var scrollRequest by remember { mutableStateOf<Int?>(null) }
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner, vm) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            vm.events.collect { event ->
                when (event) {
                    is DetailEvent.ScrollToEntry -> scrollRequest = event.index
                }
            }
        }
    }

    LaunchedEffect(lifecycleOwner, vm) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (!directPlay) vm.refresh()
        }
    }

    if (directPlay) {
        DetailDirectPlayStatus(state = state, onBack = onBack, onRetry = { vm.load(mediaId, force = true) })
        return
    }

    DetailScreen(
        state = state,
        scrollRequest = scrollRequest,
        onScrollConsumed = { scrollRequest = null },
        onBack = onBack,
        onPlay = { videos, index, isShort, seasonLabel ->
            onPlay(state.media, videos, index, isShort, seasonLabel)
        },
        onRetry = { vm.load(mediaId, force = true) },
        onOpEd = vm::updateOpEd,
        onQueryChange = vm::setQuery,
        onSortField = vm::setSortField,
        onToggleSortOrder = vm::toggleSortOrder,
        onToggleShowText = vm::toggleShowText,
        onToggleShowFileMeta = vm::toggleShowFileMeta,
        onLoadMore = vm::loadMore,
        onJumpLastPlayed = vm::jumpToLastPlayed,
        onJumpToIndex = vm::jumpToIndex,
        onSelectSeason = vm::selectSeason,
        onOpenDanmaku = onOpenDanmaku
    )
}

@Composable
private fun DetailDirectPlayStatus(
    state: DetailUiState,
    onBack: () -> Unit,
    onRetry: () -> Unit
) {
    val c = LocalDyLikeColors.current
    val requestStoragePermission = rememberStoragePermissionRequest(onRetry)
    Box(Modifier.fillMaxSize()) {
        AppIconButton(
            Icons.AutoMirrored.Filled.ArrowBack,
            stringResource(R.string.action_back),
            onBack,
            modifier = Modifier.padding(8.dp)
        )
        Column(
            modifier = Modifier.align(Alignment.Center).padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            when (state.phase) {
                DetailPhase.Loading -> CircularProgressIndicator(color = c.accent)
                DetailPhase.Error -> {
                    Text(
                        stringResource(
                            if (state.needsStoragePermission) {
                                R.string.permission_storage_rationale
                            } else {
                                R.string.detail_load_failed
                            }
                        ),
                        style = DyLikeType.meta,
                        color = c.textSecondary
                    )
                    TextButton(
                        onClick = if (state.needsStoragePermission) requestStoragePermission else onRetry
                    ) {
                        Text(
                            stringResource(
                                if (state.needsStoragePermission) R.string.permission_grant else R.string.action_retry
                            )
                        )
                    }
                }
                DetailPhase.Content -> if (state.playList.isEmpty()) {
                    Text(stringResource(R.string.detail_no_match_video), style = DyLikeType.meta, color = c.textTertiary)
                } else {
                    CircularProgressIndicator(color = c.accent)
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun DetailDirectPlayStatusPreview() {
    DyLikeTheme(ThemeMode.Dark, BrandHue.Purple, false) {
        DetailDirectPlayStatus(state = DetailUiState(), onBack = {}, onRetry = {})
    }
}

/**
 * 媒体库详情：短视频走瀑布流，长视频走线性剧集列表。
 *
 * 卡片数据（缩略图路径 / 宽高比 / 信息角标文本）全部来自 [ShortCardUiModel]，
 * 组合期不再做 md5、`File.exists()`、图片尺寸解码；并且只渲染 [DetailUiState.entries]
 * 这部分「已解析」的条目，滚动到底再续页——上千个视频也不会在首帧集中做 IO。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DetailScreen(
    state: DetailUiState,
    scrollRequest: Int? = null,
    onScrollConsumed: () -> Unit = {},
    onBack: () -> Unit = {},
    onPlay: (List<VideoData>, Int, Boolean, String) -> Unit = { _, _, _, _ -> },
    onRetry: () -> Unit = {},
    onOpEd: (Int, Int) -> Unit = { _, _ -> },
    onQueryChange: (String) -> Unit = {},
    onSortField: (DetailSortField) -> Unit = {},
    onToggleSortOrder: () -> Unit = {},
    /** 「显示/隐藏标题」：偏好持久化在 ViewModel（全局 SP），切页 / 重启后保留 */
    onToggleShowText: () -> Unit = {},
    /** 「显示/隐藏信息」：缩略图内左下角「日期 | 大小」角标，同样全局持久化 */
    onToggleShowFileMeta: () -> Unit = {},
    onLoadMore: () -> Unit = {},
    onJumpLastPlayed: () -> Unit = {},
    onJumpToIndex: (Int) -> Unit = {},
    onSelectSeason: (String) -> Unit = {},
    onOpenDanmaku: (List<VideoData>, String) -> Unit = { _, _ -> }
) {
    val c = LocalDyLikeColors.current
    val configuration = LocalConfiguration.current
    // 平板 / 横屏：头部卡片与「选择季」固定左栏，搜索与分集列表在右栏。
    // 断点统一走 adaptive/AdaptiveLayout.windowWidthClass，页面内不再另写一套宽度判断。
    val widthClass = windowWidthClass(configuration.screenWidthDp.dp)
    val twoPane = widthClass != WindowWidth.Compact ||
        configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    // 双栏时顶栏 / 封面 / 搜索都不在列表里，定位下标不再需要补头部条目。
    val headerCountState = rememberUpdatedState(if (twoPane) 0 else EPISODE_HEADER_ITEMS)
    val gridState = rememberLazyStaggeredGridState()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    var opEdDialogOpen by remember { mutableStateOf(false) }

    val entries = state.entries
    val playList = state.playList
    val lastPlayedIndex = state.lastPlayedIndex
    val headerSubtitle = if (state.seasons.size > 1) {
        stringResource(
            R.string.detail_season_episodes,
            state.seasonLabel,
            state.totalCount,
            state.seasons.size
        )
    } else {
        stringResource(R.string.detail_media_count, state.totalCount)
    }
    val showDanmaku = state.media?.let { media ->
        media.type != MediaLibType.HISTORY &&
            media.type != MediaLibType.LIKE &&
            media.type != MediaLibType.PLAYLIST
    } ?: false

    // 目标项是否已在可见范围内。derivedStateOf 只在布尔翻转时触发重组，
    // 不会因为滚动过程中 layoutInfo 每帧变化而整屏重组。
    val lastPlayedIndexState = rememberUpdatedState(lastPlayedIndex)
    val gridLastPlayedVisible by remember(gridState) {
        derivedStateOf {
            val index = lastPlayedIndexState.value ?: return@derivedStateOf false
            gridState.layoutInfo.visibleItemsInfo.any { it.index == index }
        }
    }
    val listLastPlayedVisible by remember(listState) {
        derivedStateOf {
            val index = lastPlayedIndexState.value ?: return@derivedStateOf false
            listState.layoutInfo.visibleItemsInfo.any { it.index == index + headerCountState.value }
        }
    }

    // 定位请求：距离远时直接跳（动画滚几百项会很卡），近处才用动画
    LaunchedEffect(scrollRequest, state.shortMode) {
        val target = scrollRequest ?: return@LaunchedEffect
        if (state.shortMode) {
            if (abs(target - gridState.firstVisibleItemIndex) > SCROLL_ANIMATE_MAX_ITEMS) {
                gridState.scrollToItem(target)
            } else {
                gridState.animateScrollToItem(target)
            }
        } else {
            val item = target + headerCountState.value
            if (abs(item - listState.firstVisibleItemIndex) > SCROLL_ANIMATE_MAX_ITEMS) {
                listState.scrollToItem(item)
            } else {
                listState.animateScrollToItem(item)
            }
        }
        onScrollConsumed()
    }

    // 两条列表（瀑布流 / 剧集）各自监听自己的可见范围；inactive 的那条 layoutInfo 为空，不会误触发
    val loadedCount by rememberUpdatedState(entries.size)
    val loadMore by rememberUpdatedState(onLoadMore)
    LaunchedEffect(gridState) {
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .collect { lastVisible ->
                if (lastVisible >= loadedCount - LOAD_MORE_AHEAD) loadMore()
            }
    }
    LaunchedEffect(listState) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .collect { lastVisible ->
                if (lastVisible >= loadedCount - LOAD_MORE_AHEAD) loadMore()
            }
    }

    when (state.phase) {
        DetailPhase.Loading -> {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = c.accent)
            }
            return
        }
        DetailPhase.Error -> {
            if (state.needsStoragePermission) {
                val requestStoragePermission = rememberStoragePermissionRequest(onGranted = onRetry)
                Column(
                    Modifier.fillMaxSize().padding(horizontal = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        stringResource(R.string.permission_storage_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = c.textPrimary
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.permission_storage_rationale),
                        style = DyLikeType.meta,
                        color = c.textTertiary
                    )
                    Spacer(Modifier.height(8.dp))
                    TextButton(requestStoragePermission) {
                        Text(stringResource(R.string.permission_grant))
                    }
                }
                return
            }
            Column(
                Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    stringResource(R.string.detail_load_failed),
                    style = DyLikeType.meta,
                    color = c.textTertiary
                )
                Spacer(Modifier.height(4.dp))
                TextButton(onRetry) { Text(stringResource(R.string.action_retry)) }
            }
            return
        }
        DetailPhase.Content -> Unit
    }

    // 换季回到列表顶部：列表状态在竖屏 / 双栏之间复用，否则会停在上季的滚动偏移。
    // seasonLabel 由 ViewModel 乐观更新，滚动与新数据替换之间不会出现全屏 Loading。
    LaunchedEffect(state.seasonLabel) {
        if (!state.shortMode) listState.scrollToItem(0)
    }

    val title = state.media?.title?.decodeHtmlEntities() ?: "媒体库详情"

    if (state.shortMode) {
        Column(Modifier.fillMaxSize()) {
            DetailTopBar(
                title = title,
                showText = state.showText,
                showFileMeta = state.showFileMeta,
                onBack = onBack,
                onToggleText = onToggleShowText,
                onToggleFileMeta = onToggleShowFileMeta
            )
            SearchField(
                state.query,
                onQueryChange,
                stringResource(R.string.detail_search_videos),
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
            )
            DetailSortBar(
                field = state.sortField,
                ascending = state.sortAscending,
                count = state.totalCount,
                onSelect = onSortField,
                onToggleOrder = onToggleSortOrder,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
            if (entries.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(R.string.detail_no_match_video),
                        style = DyLikeType.meta,
                        color = c.textTertiary
                    )
                }
            } else {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val columns = when (windowWidthClass(maxWidth)) {
                        WindowWidth.Compact -> 3
                        WindowWidth.Medium -> 4
                        WindowWidth.Expanded -> 6
                    }
                    LazyVerticalStaggeredGrid(
                        columns = StaggeredGridCells.Fixed(columns),
                        state = gridState,
                        modifier = Modifier.fillMaxSize(),
                        // 底部固定留出「回到上次播放」按钮的高度：条件化 padding 会让整屏重新布局
                        contentPadding = PaddingValues(
                            start = 12.dp,
                            end = 12.dp,
                            top = 4.dp,
                            bottom = JUMP_BUTTON_SPACE
                        ),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalItemSpacing = 10.dp
                    ) {
                        staggeredItemsIndexed(
                            items = entries,
                            key = { _, entry -> entry.card.id },
                            contentType = { _, _ -> "short-card" }
                        ) { _, entry ->
                            ShortCard(
                                card = entry.card,
                                showText = state.showText,
                                showFileMeta = state.showFileMeta,
                                isLastPlayed = entry.lastPlay,
                                onClick = { onPlay(playList, entry.playIndex, true, state.seasonLabel) }
                            )
                        }
                    }
                    if (lastPlayedIndex != null && !gridLastPlayedVisible) {
                        LastPlayedJumpButton(
                            loading = state.jumpingToLastPlayed,
                            onClick = onJumpLastPlayed,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = JUMP_BUTTON_GAP)
                        )
                    }
                    FastScrollbar(
                        progress = {
                            val total = state.totalCount
                            if (total <= 1) 0f else gridState.firstVisibleItemIndex.toFloat() / (total - 1)
                        },
                        totalCount = state.totalCount,
                        onScrub = { index ->
                            if (index < entries.size) scope.launch { gridState.scrollToItem(index) }
                        },
                        onScrubEnd = onJumpToIndex,
                        modifier = Modifier.align(Alignment.CenterEnd)
                    )
                    if (state.jumpingToIndex) {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter),
                            color = c.accent
                        )
                    }
                }
            }
        }
    } else {
        Box(Modifier.fillMaxSize()) {
            val showJumpButton = lastPlayedIndex != null && !listLastPlayedVisible
            if (twoPane) {
                // 平板 / 横屏：左栏固定头部卡片 + 选择季，右栏搜索 + 分集列表。
                // 左栏可独立滚动，横屏高度不足时也不会把季 Tab 挤出屏幕。
                val leftWidth = (configuration.screenWidthDp.dp * 0.36f)
                    .coerceIn(280.dp, 420.dp)
                Row(Modifier.fillMaxSize()) {
                    Column(
                        Modifier
                            .width(leftWidth)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState())
                            .padding(end = 8.dp)
                    ) {
                        DetailTopBar(
                            title = title,
                            showText = null,
                            showFileMeta = false,
                            onBack = onBack,
                            onToggleText = {},
                            onToggleFileMeta = {}
                        )
                        DetailHeaderBlock(
                            cover = state.cover,
                            subtitle = headerSubtitle,
                            opValue = state.opOffset.formatTime(),
                            edValue = state.edOffset.formatTime(),
                            showDanmaku = showDanmaku,
                            opEdEnabled = state.media?.type?.isLibraryType == true,
                            seasons = state.seasons,
                            onPlay = {
                                onPlay(playList, lastPlayedIndex ?: 0, false, state.seasonLabel)
                            },
                            onOpEdClick = { opEdDialogOpen = true },
                            onDanmakuClick = {
                                state.media?.let { onOpenDanmaku(playList, it.id) }
                            },
                            onSelectSeason = onSelectSeason
                        )
                        Spacer(Modifier.height(16.dp))
                    }
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        SearchField(
                            state.query,
                            onQueryChange,
                            stringResource(R.string.detail_search_episodes),
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                        DetailSortBar(
                            field = state.sortField,
                            ascending = state.sortAscending,
                            count = state.totalCount,
                            onSelect = onSortField,
                            onToggleOrder = onToggleSortOrder,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                        )
                        EpisodeList(
                            state = state,
                            listState = listState,
                            showJumpButton = showJumpButton,
                            onPlay = onPlay,
                            onJumpLastPlayed = onJumpLastPlayed,
                            onJumpToIndex = onJumpToIndex,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            } else {
                EpisodeList(
                    state = state,
                    listState = listState,
                    showJumpButton = showJumpButton,
                    onPlay = onPlay,
                    onJumpLastPlayed = onJumpLastPlayed,
                    onJumpToIndex = onJumpToIndex,
                    modifier = Modifier.fillMaxSize(),
                    showHeaderItems = true,
                    topBar = {
                        DetailTopBar(
                            title = title,
                            showText = null,
                            showFileMeta = false,
                            onBack = onBack,
                            onToggleText = {},
                            onToggleFileMeta = {}
                        )
                    },
                    headerBlock = {
                        DetailHeaderBlock(
                            cover = state.cover,
                            subtitle = headerSubtitle,
                            opValue = state.opOffset.formatTime(),
                            edValue = state.edOffset.formatTime(),
                            showDanmaku = showDanmaku,
                            opEdEnabled = state.media?.type?.isLibraryType == true,
                            seasons = state.seasons,
                            onPlay = {
                                onPlay(playList, lastPlayedIndex ?: 0, false, state.seasonLabel)
                            },
                            onOpEdClick = { opEdDialogOpen = true },
                            onDanmakuClick = {
                                state.media?.let { onOpenDanmaku(playList, it.id) }
                            },
                            onSelectSeason = onSelectSeason
                        )
                    },
                    searchField = {
                        SearchField(
                            state.query,
                            onQueryChange,
                            stringResource(R.string.detail_search_episodes),
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                    },
                    sortBar = {
                        DetailSortBar(
                            field = state.sortField,
                            ascending = state.sortAscending,
                            count = state.totalCount,
                            onSelect = onSortField,
                            onToggleOrder = onToggleSortOrder,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                        )
                    }
                )
            }
            // 换季或回前台刷新期间旧列表继续可见，只在顶部显示细进度条，避免整屏闪白
            if (state.switchingSeason || state.refreshing || state.jumpingToIndex) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter),
                    color = c.accent
                )
            }
        }
    }

    if (opEdDialogOpen && state.media != null) {
        OpEdOffsetDialog(
            opOffset = state.opOffset,
            edOffset = state.edOffset,
            onConfirm = { op, ed ->
                onOpEd(op, ed)
                opEdDialogOpen = false
            },
            onDismiss = { opEdDialogOpen = false }
        )
    }
}

/**
 * 头部卡片 + 选择季：竖屏作为列表头部 item 一起滚动，平板 / 横屏固定在左栏。
 * 只吃已解析的 UiModel 与基础类型，不碰 Room 实体。
 */
@Composable
private fun DetailHeaderBlock(
    cover: MediaUiModel?,
    subtitle: String,
    opValue: String,
    edValue: String,
    showDanmaku: Boolean,
    /** 片头片尾只有落库的媒体库才能保存；播放列表是内存还原的 MediaData，入口不显示 */
    opEdEnabled: Boolean = true,
    seasons: List<SeasonUi>,
    modifier: Modifier = Modifier,
    onPlay: () -> Unit,
    onOpEdClick: () -> Unit,
    onDanmakuClick: () -> Unit,
    onSelectSeason: (String) -> Unit
) {
    Column(modifier) {
        CoverHeader(
            cover = cover,
            subtitle = subtitle,
            opValue = opValue,
            edValue = edValue,
            showDanmaku = showDanmaku,
            opEdEnabled = opEdEnabled,
            onPlay = onPlay,
            onOpEdClick = onOpEdClick,
            onDanmakuClick = onDanmakuClick
        )
        if (seasons.size > 1) {
            SeasonTabRow(seasons = seasons, onSelect = onSelectSeason)
        }
    }
}

/**
 * 剧集列表：竖屏把顶栏 / 封面 / 搜索作为头部 item 一起滚动，双栏时只滚分集。
 * 两种布局共用同一个 [listState]，旋转屏幕不会丢滚动位置。
 */
@Composable
private fun EpisodeList(
    state: DetailUiState,
    listState: LazyListState,
    showJumpButton: Boolean,
    onPlay: (List<VideoData>, Int, Boolean, String) -> Unit,
    onJumpLastPlayed: () -> Unit,
    onJumpToIndex: (Int) -> Unit,
    modifier: Modifier = Modifier,
    showHeaderItems: Boolean = false,
    topBar: @Composable () -> Unit = {},
    headerBlock: @Composable () -> Unit = {},
    searchField: @Composable () -> Unit = {},
    sortBar: @Composable () -> Unit = {}
) {
    val c = LocalDyLikeColors.current
    val scope = rememberCoroutineScope()
    // 竖屏时头部条目占掉前几项，滑块进度与拖动下标都要减掉这部分
    val headerCount = if (showHeaderItems) EPISODE_HEADER_ITEMS else 0
    Box(modifier) {
        LazyColumn(
            Modifier.fillMaxSize(),
            state = listState,
            // 固定尾部留白：跳转按钮出现/消失时整屏不会重新布局
            contentPadding = PaddingValues(bottom = JUMP_BUTTON_SPACE)
        ) {
            if (showHeaderItems) {
                item { topBar() }
                item { headerBlock() }
                item { searchField() }
                // 排序条作为列表固定头部：和搜索框一起滚走，列表本体占满剩余高度
                item { sortBar() }
            }
            if (state.entries.isEmpty()) {
                item {
                    Box(
                        Modifier.fillMaxWidth().padding(48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            stringResource(R.string.detail_no_match_episode),
                            style = DyLikeType.meta,
                            color = c.textTertiary
                        )
                    }
                }
            } else {
                itemsIndexed(state.entries, key = { _, entry -> entry.card.id }) { _, entry ->
                    EpisodeRow(
                        card = entry.card,
                        isLastPlayed = entry.lastPlay,
                        onClick = {
                            onPlay(state.playList, entry.playIndex, false, state.seasonLabel)
                        }
                    )
                }
            }
        }
        if (showJumpButton) {
            LastPlayedJumpButton(
                loading = state.jumpingToLastPlayed,
                onClick = onJumpLastPlayed,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = JUMP_BUTTON_GAP)
            )
        }
        FastScrollbar(
            progress = {
                val total = state.totalCount
                if (total <= 1) {
                    0f
                } else {
                    (listState.firstVisibleItemIndex - headerCount)
                        .coerceIn(0, total - 1)
                        .toFloat() / (total - 1)
                }
            },
            totalCount = state.totalCount,
            onScrub = { index ->
                if (index < state.entries.size) {
                    scope.launch { listState.scrollToItem(index + headerCount) }
                }
            },
            onScrubEnd = onJumpToIndex,
            modifier = Modifier.align(Alignment.CenterEnd)
        )
    }
}

@Composable
private fun DetailTopBar(
    title: String,
    /** 短视频瀑布流传状态值；长视频页面传 null（没有卡片显示开关，不出菜单） */
    showText: Boolean?,
    showFileMeta: Boolean,
    onBack: () -> Unit,
    onToggleText: () -> Unit,
    onToggleFileMeta: () -> Unit
) {
    val c = LocalDyLikeColors.current
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(start = 8.dp, top = 8.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AppIconButton(Icons.AutoMirrored.Filled.ArrowBack, "返回", onBack)
        Column(Modifier.weight(1f).padding(start = 6.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.headlineSmall,
                color = c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        // 排序已移到列表里的 SortBar：顶栏下拉既显示不了当前生效的字段，也要多一次点击才能看到选项。
        // 这里只留「显示/隐藏标题」「显示/隐藏信息」这类没有别处入口的卡片显示开关（偏好全局持久化）。
        if (showText != null) {
            Box {
                AppIconButton(Icons.Default.MoreVert, "更多", { menuOpen = true })
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(
                                    if (showText) R.string.action_hide_title else R.string.action_show_title
                                )
                            )
                        },
                        onClick = {
                            onToggleText()
                            menuOpen = false
                        }
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(
                                    if (showFileMeta) R.string.action_hide_info else R.string.action_show_info
                                )
                            )
                        },
                        onClick = {
                            onToggleFileMeta()
                            menuOpen = false
                        }
                    )
                }
            }
        }
    }
}

/** 分集列表的排序条：字段 + 升降序，选中项与方向都直接来自 UiState，与 SP 里持久化的一致。 */
@Composable
private fun DetailSortBar(
    field: DetailSortField,
    ascending: Boolean,
    count: Int,
    onSelect: (DetailSortField) -> Unit,
    onToggleOrder: () -> Unit,
    modifier: Modifier = Modifier
) {
    SortBar(
        options = DetailSortField.entries.map { SortOption(it, stringResource(it.labelRes)) },
        selected = field,
        ascending = ascending,
        onSelect = onSelect,
        onToggleOrder = onToggleOrder,
        leading = stringResource(R.string.sort_leading_episodes, count),
        modifier = modifier
    )
}

@Composable
private fun CoverHeader(
    cover: MediaUiModel?,
    subtitle: String,
    opValue: String,
    edValue: String,
    showDanmaku: Boolean,
    opEdEnabled: Boolean = true,
    onPlay: () -> Unit,
    onOpEdClick: () -> Unit,
    onDanmakuClick: () -> Unit
) {
    val c = LocalDyLikeColors.current
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(12.dp))
    ) {
        if (cover != null) {
            CoverImage(cover = cover, modifier = Modifier.fillMaxSize())
        } else {
            Box(Modifier.fillMaxSize().background(c.surfaceRaised))
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0.4f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.6f))
            )
        )
        // 封面中间的播放按钮补上点击响应：原来点封面是空操作
        Surface(
            shape = CircleShape,
            color = Color.Black.copy(alpha = 0.32f),
            modifier = Modifier.align(Alignment.Center).size(54.dp).clickable(onClick = onPlay)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Default.PlayArrow, null, modifier = Modifier.size(28.dp), tint = Color.White)
            }
        }
        if (opEdEnabled) {
            Column(
                Modifier.align(Alignment.TopEnd).padding(10.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.4f))
                    .clickable(onClick = onOpEdClick)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text("OP $opValue", style = DyLikeType.meta, color = Color.White)
                Text("ED $edValue", style = DyLikeType.meta, color = Color.White)
            }
        }
        if (showDanmaku) {
            Surface(
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.4f),
                modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp).size(36.dp)
                    .clickable(onClick = onDanmakuClick)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painterResource(R.drawable.ic_dm_track),
                        stringResource(R.string.title_danmaku_binding),
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
        Column(
            Modifier.align(Alignment.BottomStart).padding(16.dp)
        ) {
            Text(
                cover?.title ?: "",
                style = MaterialTheme.typography.headlineSmall,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                subtitle,
                style = DyLikeType.meta,
                color = Color.White.copy(alpha = 0.78f)
            )
        }
    }
}

/** 季 Tab：与封面在同一个 item 内，不改变剧集列表的头部 item 数量。 */
@Composable
private fun SeasonTabRow(
    seasons: List<SeasonUi>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val c = LocalDyLikeColors.current
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(
            stringResource(R.string.detail_season_tab),
            style = MaterialTheme.typography.labelMedium,
            color = c.textTertiary
        )
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            seasons.forEach { season ->
                Text(
                    season.label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (season.selected) Color.White else c.textPrimary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (season.selected) c.accent else c.surfaceRaised)
                        .clickable { onSelect(season.mediaId) }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun EpisodeRow(
    card: ShortCardUiModel,
    isLastPlayed: Boolean,
    onClick: () -> Unit
) {
    val c = LocalDyLikeColors.current
    val playLabel = stringResource(R.string.cd_play)
    val description = buildList {
        add(card.title)
        if (isLastPlayed) add(stringResource(R.string.detail_last_played))
        if (card.dmCount > 0) add(stringResource(R.string.cd_episode_dm_bound, card.dmCount))
    }.joinToString("，")
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (isLastPlayed) c.accent.copy(alpha = 0.08f) else Color.Transparent)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .clickable(onClickLabel = playLabel, onClick = onClick)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.width(104.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(6.dp))
                .background(c.surfaceRaised)
        ) {
            ThumbImage(
                path = card.thumbPath,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            if (isLastPlayed) {
                Text(
                    stringResource(R.string.detail_last_played),
                    style = DyLikeType.meta,
                    color = c.accent,
                    maxLines = 1
                )
                Spacer(Modifier.height(2.dp))
            }
            Text(
                card.title,
                style = MaterialTheme.typography.bodyLarge,
                color = c.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (card.dmCount > 0) {
            Spacer(Modifier.width(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painterResource(R.drawable.ic_dm_track),
                    contentDescription = null,
                    tint = c.textTertiary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    "${card.dmCount}",
                    style = DyLikeType.meta,
                    color = c.textTertiary
                )
            }
        }
    }
}

@Composable
private fun LastPlayedJumpButton(
    loading: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = LocalDyLikeColors.current
    Surface(
        shape = CircleShape,
        color = c.accent,
        shadowElevation = 6.dp,
        modifier = modifier
            .clip(CircleShape)
            .clickable(enabled = !loading, onClick = onClick)
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = c.onAccent
                )
            } else {
                Icon(
                    Icons.Filled.Replay,
                    contentDescription = null,
                    tint = c.onAccent,
                    modifier = Modifier.size(16.dp)
                )
            }
            Spacer(Modifier.width(6.dp))
            Text(
                stringResource(R.string.detail_back_to_last_played),
                style = MaterialTheme.typography.labelLarge,
                color = c.onAccent
            )
        }
    }
}

@Composable
private fun OpEdOffsetDialog(
    opOffset: Int,
    edOffset: Int,
    onConfirm: (Int, Int) -> Unit,
    onDismiss: () -> Unit
) {
    val c = LocalDyLikeColors.current
    var op by remember { mutableStateOf(opOffset.toFloat()) }
    var ed by remember { mutableStateOf(edOffset.toFloat()) }
    val sliderColors = SliderDefaults.colors(
        thumbColor = c.accent,
        activeTrackColor = c.accent,
        inactiveTrackColor = c.hairline,
        activeTickColor = c.accent,
        inactiveTickColor = c.hairline
    )
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = c.surfaceRaised,
            tonalElevation = 6.dp
        ) {
            Column(Modifier.padding(24.dp)) {
                Text("片头片尾偏移", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                Spacer(Modifier.height(16.dp))
                Text("片头 ${op.toInt().formatTime()}", style = DyLikeType.meta, color = c.textSecondary)
                Slider(op, { op = it }, valueRange = 0f..600f, colors = sliderColors)
                Spacer(Modifier.height(12.dp))
                Text("片尾 ${ed.toInt().formatTime()}", style = DyLikeType.meta, color = c.textSecondary)
                Slider(ed, { ed = it }, valueRange = 0f..600f, colors = sliderColors)
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onDismiss) { Text("取消") }
                    Spacer(Modifier.width(8.dp))
                    TextButton({ onConfirm(op.toInt(), ed.toInt()) }) { Text("确定") }
                }
            }
        }
    }
}

@Composable
private fun ShortCard(
    card: ShortCardUiModel,
    showText: Boolean,
    showFileMeta: Boolean,
    isLastPlayed: Boolean,
    onClick: () -> Unit
) {
    val c = LocalDyLikeColors.current
    val shape = RoundedCornerShape(8.dp)
    val playLabel = stringResource(R.string.cd_play)

    Column(
        Modifier.fillMaxWidth().clip(shape)
            .semantics(mergeDescendants = true) { contentDescription = card.title }
            .clickable(onClickLabel = playLabel, onClick = onClick)
    ) {
        // 尺寸只由 aspectRatio 决定：图片晚到也不改变卡片高度，瀑布流不会因此整体重排
        Box(
            Modifier.fillMaxWidth().aspectRatio(card.aspectRatio).clip(shape)
                .background(c.surfaceRaised)
                // 上次播放：描边高亮（border 在内容之后绘制，不会被图片盖住）
                .then(
                    if (isLastPlayed) Modifier.border(LAST_PLAYED_BORDER, c.accent, shape)
                    else Modifier
                )
        ) {
            // 占位图保持纯色块：原来这里居中画了播放图标，缩略图尚未生成时整屏都是图标，
            // 比纯色底更抓眼；卡片本身已可点击（有 onClickLabel），图标没有额外汇报
            ThumbImage(
                path = card.thumbPath,
                modifier = Modifier.fillMaxSize(),
                // 缩略图是后补的（生成晚于首帧）时，卡片高度不会跟着变，这里用 Crop 填满而不是留黑边
                contentScale = ContentScale.Crop
            )
            // 图上角标只有两处：左上「上次播放」、左下「信息（日期 | 大小）」，都是图片内的 Surface，
            // 一个在上一个在下；标题在图片下方（见下），三者互不影响。
            // 原先压在缩略图底部的黑色渐变蒙层不承载任何文案，只会让缩略图整体发暗，已移除。
            if (isLastPlayed) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = c.accent,
                    modifier = Modifier.align(Alignment.TopStart).padding(6.dp)
                ) {
                    Text(
                        stringResource(R.string.detail_last_played),
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        style = DyLikeType.meta,
                        color = c.onAccent
                    )
                }
            }
            if (showFileMeta && card.metaText.isNotEmpty()) {
                // 3 列手机单卡约 105dp，扣掉内外 padding 文字可用约 81dp：
                // `2026-12-18 | 482.35 MB` 单行放不下，允许自然折成「日期 |」「大小」两行
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    // 压在缩略图上的角标固定用「浅黑底 + 白字」：不跟随主题（浅色主题下 textPrimary 是深色，
                    // 配深底会变成黑字黑底）；alpha 取 0.28 与 Components 里的图上标签一致，不把图片压暗
                    color = Color.Black.copy(alpha = 0.28f),
                    modifier = Modifier.align(Alignment.BottomStart).padding(6.dp)
                ) {
                    Text(
                        card.metaText,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        style = DyLikeType.micro,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        if (showText) {
            Spacer(Modifier.height(6.dp))
            Text(
                card.title,
                style = MaterialTheme.typography.bodyMedium,
                color = c.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF101014, heightDp = 900)
@Composable
private fun DetailShortPreview() {
    val entries = remember {
        List(9) { index ->
            DetailEntryUi(
                card = ShortCardUiModel(
                    id = "preview-$index",
                    title = "第 ${index + 1} 集",
                    thumbPath = null,
                    aspectRatio = if (index % 3 == 0) 3f / 4f else 16f / 9f,
                    metaText = if (index % 3 == 0) "2026-12-18 | 482.35 MB" else "2026-12-18 | 12.4 MB"
                ),
                playIndex = index,
                lastPlay = index == 2
            )
        }
    }
    DyLikeTheme(ThemeMode.Dark, BrandHue.Purple, false) {
        DetailScreen(
            state = DetailUiState(
                phase = DetailPhase.Content,
                entries = entries,
                playList = emptyList(),
                totalCount = entries.size,
                shortMode = true,
                // 预览打开两个卡片开关：图片下方标题 + 左上「上次播放」/ 左下「日期 | 大小」角标
                showText = true,
                showFileMeta = true,
                // 预览里带上「上次播放」：卡片描边 + 底部跳转按钮
                lastPlayedIndex = 2
            )
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF101014, heightDp = 900)
@Composable
private fun DetailSeasonsPreview() {
    val entries = List(4) { index ->
        DetailEntryUi(
            card = ShortCardUiModel(
                id = "preview-season-$index",
                title = "第 ${index + 1} 集",
                thumbPath = null,
                aspectRatio = 16f / 9f,
                dmCount = when (index) {
                    0 -> 2
                    1 -> 1
                    else -> 0
                }
            ),
            playIndex = index,
            lastPlay = index == 0
        )
    }
    DyLikeTheme(ThemeMode.Dark, BrandHue.Purple, false) {
        DetailScreen(
            state = DetailUiState(
                phase = DetailPhase.Content,
                entries = entries,
                playList = emptyList(),
                totalCount = entries.size,
                seasons = listOf(
                    SeasonUi(mediaId = "s1", label = "S01", selected = true),
                    SeasonUi(mediaId = "s2", label = "S02", selected = false),
                    SeasonUi(mediaId = "s3", label = "Season 03", selected = false)
                ),
                seasonLabel = "S01"
            )
        )
    }
}

/** 平板 / 横屏：头部卡片与「选择季」固定左栏，搜索与分集列表在右栏。 */
@Preview(showBackground = true, backgroundColor = 0xFF101014, widthDp = 1100, heightDp = 700)
@Composable
private fun DetailWideSeasonsPreview() {
    val entries = List(8) { index ->
        DetailEntryUi(
            card = ShortCardUiModel(
                id = "preview-wide-$index",
                title = "第 ${index + 1} 集",
                thumbPath = null,
                aspectRatio = 16f / 9f
            ),
            playIndex = index,
            lastPlay = index == 0
        )
    }
    DyLikeTheme(ThemeMode.Dark, BrandHue.Purple, false) {
        DetailScreen(
            state = DetailUiState(
                phase = DetailPhase.Content,
                entries = entries,
                playList = emptyList(),
                totalCount = entries.size,
                seasons = listOf(
                    SeasonUi(mediaId = "s1", label = "第一季", selected = true),
                    SeasonUi(mediaId = "s2", label = "第二季", selected = false),
                    SeasonUi(mediaId = "s3", label = "第三季", selected = false)
                ),
                seasonLabel = "第一季"
            )
        )
    }
}
