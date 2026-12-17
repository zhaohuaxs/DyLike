package me.lingci.dy.player.ui.compose.sources

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.lingci.dy.player.entity.SourceData
import me.lingci.dy.player.room.DatabaseManager
import me.lingci.dy.player.util.LibraryCompat

/** 外部资源库（WebDAV / SMB）的连接状态；本地与串流不做连接检测。 */
enum class SourceConnectStatus { Checking, Online, Offline }

/**
 * 资源库页状态。
 *
 * 列表恒有内置源（本地存储 / 串流播放），因此没有 Empty 分支：
 * 真正的空态只可能出现在内置源也构造不出来时，那种情况按 Error 处理更准确。
 * [Content.connectStatus] 只包含外部资源库的连接检测结果，key 为资源库 id。
 */
sealed interface SourcesUiState {
    data object Loading : SourcesUiState
    data class Content(
        val sources: List<SourceData>,
        val connectStatus: Map<String, SourceConnectStatus> = emptyMap()
    ) : SourcesUiState
    data class Error(val message: String) : SourcesUiState
}

/**
 * 资源库页（WebDAV / SMB 管理）的 ViewModel。
 *
 * 内置源与库内源在同一条 Flow 里拼装，保证「列表内容」与「我的页统计」同源
 * （统计走 LibraryCompat.builtinSourceCount + observeCount）。
 * 外部资源库入列后异步做一次真实连接测试，结果按配置签名缓存：配置未变的条目
 * 不会因别的条目增删改而重测，回到页面时由 [refreshConnections] 主动重测。
 */
class SourcesViewModel(app: Application) : AndroidViewModel(app) {

    private val _uiState = MutableStateFlow<SourcesUiState>(SourcesUiState.Loading)
    val uiState: StateFlow<SourcesUiState> = _uiState.asStateFlow()

    private val builtinSources: List<SourceData> by lazy { buildBuiltinSources() }

    // 以下状态只在主线程读写（viewModelScope 默认 Main 调度器）
    private var currentSources: List<SourceData> = emptyList()
    private val connectStatuses = mutableMapOf<String, SourceConnectStatus>()
    private val probeJobs = mutableMapOf<String, Job>()
    private val probeSignatures = mutableMapOf<String, String>()

    init {
        viewModelScope.launch {
            runCatching {
                DatabaseManager.sourceDataDao.observeAll().collect { custom ->
                    onSourcesChanged(custom)
                }
            }.onFailure {
                _uiState.value = SourcesUiState.Error(it.message.orEmpty())
            }
        }
    }

    private fun onSourcesChanged(custom: List<SourceData>) {
        val external = custom.filter { it.isCustomType() }
        val activeIds = external.mapTo(mutableSetOf()) { it.id }

        // 已删除来源：停掉在途检测并清掉状态
        (probeJobs.keys - activeIds).forEach { id ->
            probeJobs.remove(id)?.cancel()
        }
        probeSignatures.keys.retainAll(activeIds)
        connectStatuses.keys.retainAll(activeIds)

        external.forEach { source ->
            val signature = probeSignature(source)
            if (probeSignatures.put(source.id, signature) != signature) {
                connectStatuses[source.id] = SourceConnectStatus.Checking
                launchProbe(source, signature)
            }
        }
        currentSources = builtinSources + custom.sortedBy { it.index }
        _uiState.value = SourcesUiState.Content(currentSources, connectStatuses.toMap())
    }

    /** 回到页面时重测外部资源库；正在检测中的条目不重复发起。 */
    fun refreshConnections() {
        val external = currentSources.filter { it.isCustomType() }
        if (external.isEmpty()) return
        var changed = false
        external.forEach { source ->
            if (connectStatuses[source.id] == SourceConnectStatus.Checking) return@forEach
            val signature = probeSignature(source)
            probeSignatures[source.id] = signature
            connectStatuses[source.id] = SourceConnectStatus.Checking
            launchProbe(source, signature)
            changed = true
        }
        if (changed) publishContent()
    }

    private fun launchProbe(source: SourceData, signature: String) {
        probeJobs[source.id]?.cancel()
        probeJobs[source.id] = viewModelScope.launch {
            val online = withContext(Dispatchers.IO) { probeConnection(source) }
            // 检测期间配置被修改或来源被删除：丢弃过期结果
            if (probeSignatures[source.id] != signature) return@launch
            connectStatuses[source.id] =
                if (online) SourceConnectStatus.Online else SourceConnectStatus.Offline
            publishContent()
        }
    }

    private suspend fun probeConnection(source: SourceData): Boolean {
        val storage = runCatching { source.toStorage() }.getOrNull() ?: return false
        return try {
            storage.testConnect()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        } finally {
            storage.release()
        }
    }

    private fun probeSignature(source: SourceData): String = listOf(
        source.storageType().name,
        source.siteUrl,
        source.schema,
        source.port,
        source.username,
        source.password
    ).joinToString("\u0000")

    private fun publishContent() {
        // 只刷新列表态；保存/删除失败留下的 Error 不被在途检测结果覆盖
        if (_uiState.value !is SourcesUiState.Content) return
        _uiState.value = SourcesUiState.Content(currentSources, connectStatuses.toMap())
    }

    /**
     * 新增或更新一条资源库。
     *
     * 与旧版 SourceFragment.showSourceManager 保持一致：id 为空时按 [LibraryCompat.sourceId]
     * 生成稳定 id，库内不存在则插入、已存在则更新，调用方不需要区分新增/编辑。
     */
    fun saveSource(source: SourceData) {
        viewModelScope.launch {
            runCatching {
                val dao = DatabaseManager.sourceDataDao
                val id = LibraryCompat.sourceId(source)
                source.id = id
                val existing = dao.getById(id)
                if (existing == null) {
                    if (source.index == 0) source.index = nextIndex()
                    dao.insert(source)
                } else {
                    // 编辑不重排：沿用原有 index，否则改个名字就会跳到最后一位
                    source.index = existing.index
                    dao.update(source)
                }
            }.onFailure {
                _uiState.value = SourcesUiState.Error(it.message.orEmpty())
            }
        }
    }

    /** 删除资源库并清理其站点前缀下的播放历史（与旧版行为一致）。 */
    fun deleteSource(source: SourceData) {
        viewModelScope.launch {
            runCatching {
                DatabaseManager.sourceDataDao.delete(source)
                DatabaseManager.playHistoryDao.deleteByVideoUrlPrefix("${source.siteUrl}%")
            }.onFailure {
                _uiState.value = SourcesUiState.Error(it.message.orEmpty())
            }
        }
    }

    private suspend fun nextIndex(): Int {
        val list = DatabaseManager.sourceDataDao.list()
        return (list.maxOfOrNull { it.index } ?: 0) + 1
    }

    private fun buildBuiltinSources(): List<SourceData> {
        // 本地存储与外部存储合并为一个入口，内部存储 / 存储卡的切换在浏览页里做
        return BuiltinSources.all(getApplication())
    }
}
