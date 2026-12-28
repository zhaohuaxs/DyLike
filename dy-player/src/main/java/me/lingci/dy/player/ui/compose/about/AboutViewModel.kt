package me.lingci.dy.player.ui.compose.about

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.lingci.dy.player.BuildConfig
import me.lingci.dy.player.ui.compose.backup.AppBackupExporter
import me.lingci.dy.player.update.ApkCompatibilityInspector
import me.lingci.dy.player.update.ApkDownloadResult
import me.lingci.dy.player.update.ApkInstallCompatibility
import me.lingci.dy.player.update.GithubReleaseUpdater
import me.lingci.dy.player.update.ReleaseCheckResult
import me.lingci.dy.player.update.ReleaseUpdateInfo
import me.lingci.dy.player.update.ReleaseUpdatePolicy
import me.lingci.dy.player.update.UpdateErrorKind
import java.io.File

enum class AboutUpdateErrorKind {
    Network,
    RateLimited,
    HttpError,
    ParseError,
    DownloadFailed,
    ChecksumMismatch,
    NoAsset
}

sealed interface AboutUpdateDialogState {
    data object Hidden : AboutUpdateDialogState

    data class Available(
        val info: ReleaseUpdateInfo
    ) : AboutUpdateDialogState

    data class Downloading(
        val info: ReleaseUpdateInfo,
        val downloadedBytes: Long = 0L,
        val totalBytes: Long = -1L,
        val verifying: Boolean = false
    ) : AboutUpdateDialogState

    data class CompatibilityWarning(
        val info: ReleaseUpdateInfo,
        val apkFile: File,
        val compatibility: ApkInstallCompatibility,
        val backingUp: Boolean = false,
        val backupFileName: String? = null,
        val backupFailed: Boolean = false
    ) : AboutUpdateDialogState

    data class NeedInstallPermission(
        val apkFile: File
    ) : AboutUpdateDialogState

    data class Error(
        val kind: AboutUpdateErrorKind,
        val detail: String? = null,
        val htmlUrl: String = ReleaseUpdatePolicy.RELEASES_PAGE_URL,
        val retryInfo: ReleaseUpdateInfo? = null
    ) : AboutUpdateDialogState
}

data class AboutUpdateUiState(
    val checking: Boolean = false,
    val upToDateConfirmed: Boolean = false,
    val dialog: AboutUpdateDialogState = AboutUpdateDialogState.Hidden
)

sealed interface AboutUpdateEvent {
    data object UpToDate : AboutUpdateEvent
    data class OpenUrl(val url: String) : AboutUpdateEvent
    data class InstallApk(val apkFile: File) : AboutUpdateEvent
    data object RequestUnknownSourcesPermission : AboutUpdateEvent
}

class AboutViewModel(app: Application) : AndroidViewModel(app) {

    private val context: Context get() = getApplication()

    private val _state = MutableStateFlow(AboutUpdateUiState())
    val state: StateFlow<AboutUpdateUiState> = _state.asStateFlow()

    private val _events = Channel<AboutUpdateEvent>(Channel.BUFFERED)
    val events: Flow<AboutUpdateEvent> = _events.receiveAsFlow()

    private var checkJob: Job? = null
    private var downloadJob: Job? = null
    private var backupJob: Job? = null
    private var pendingInstallApk: File? = null

    fun checkForUpdate() {
        if (_state.value.checking) return
        if (_state.value.dialog is AboutUpdateDialogState.Downloading) return

        checkJob?.cancel()
        _state.update { it.copy(checking = true) }
        checkJob = viewModelScope.launch {
            try {
                when (val result = GithubReleaseUpdater.checkLatestRelease(context, BuildConfig.VERSION_NAME)) {
                    ReleaseCheckResult.UpToDate -> {
                        _state.update {
                            it.copy(
                                checking = false,
                                upToDateConfirmed = true,
                                dialog = AboutUpdateDialogState.Hidden
                            )
                        }
                        _events.send(AboutUpdateEvent.UpToDate)
                    }

                    is ReleaseCheckResult.UpdateAvailable -> {
                        _state.update {
                            it.copy(
                                checking = false,
                                upToDateConfirmed = false,
                                dialog = AboutUpdateDialogState.Available(result.info)
                            )
                        }
                    }

                    is ReleaseCheckResult.Error -> {
                        val kind = when (result.kind) {
                            UpdateErrorKind.Network -> AboutUpdateErrorKind.Network
                            UpdateErrorKind.RateLimited -> AboutUpdateErrorKind.RateLimited
                            UpdateErrorKind.HttpError -> AboutUpdateErrorKind.HttpError
                            UpdateErrorKind.ParseError -> AboutUpdateErrorKind.ParseError
                        }
                        _state.update {
                            it.copy(
                                checking = false,
                                dialog = AboutUpdateDialogState.Error(
                                    kind = kind,
                                    detail = result.detail,
                                    htmlUrl = ReleaseUpdatePolicy.RELEASES_PAGE_URL
                                )
                            )
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                _state.update { if (it.checking) it.copy(checking = false) else it }
            }
        }
    }

    fun startDownload(info: ReleaseUpdateInfo) {
        val asset = info.apkAsset
        if (asset == null) {
            _state.update {
                it.copy(
                    dialog = AboutUpdateDialogState.Error(
                        kind = AboutUpdateErrorKind.NoAsset,
                        htmlUrl = info.htmlUrl
                    )
                )
            }
            return
        }

        downloadJob?.cancel()
        _state.update {
            it.copy(
                dialog = AboutUpdateDialogState.Downloading(
                    info = info,
                    downloadedBytes = 0L,
                    totalBytes = if (asset.size > 0L) asset.size else -1L,
                    verifying = false
                )
            )
        }

        downloadJob = viewModelScope.launch {
            try {
                val result = GithubReleaseUpdater.downloadApk(
                    context = context,
                    info = info,
                    onProgress = { downloaded, total ->
                        _state.update { current ->
                            val dialog = current.dialog
                            if (dialog is AboutUpdateDialogState.Downloading && dialog.info.tagName == info.tagName) {
                                current.copy(
                                    dialog = dialog.copy(
                                        downloadedBytes = downloaded,
                                        totalBytes = total,
                                        verifying = false
                                    )
                                )
                            } else {
                                current
                            }
                        }
                    },
                    onVerifying = {
                        _state.update { current ->
                            val dialog = current.dialog
                            if (dialog is AboutUpdateDialogState.Downloading && dialog.info.tagName == info.tagName) {
                                current.copy(dialog = dialog.copy(verifying = true))
                            } else {
                                current
                            }
                        }
                    }
                )

                when (result) {
                    is ApkDownloadResult.Success -> {
                        val compatibility = withContext(Dispatchers.IO) {
                            ApkCompatibilityInspector.inspect(context, result.apkFile)
                        }
                        if (compatibility is ApkInstallCompatibility.Compatible) {
                            proceedToInstall(result.apkFile)
                        } else {
                            _state.update {
                                it.copy(
                                    dialog = AboutUpdateDialogState.CompatibilityWarning(
                                        info = info,
                                        apkFile = result.apkFile,
                                        compatibility = compatibility
                                    )
                                )
                            }
                        }
                    }

                    ApkDownloadResult.ChecksumMismatch -> {
                        _state.update {
                            it.copy(
                                dialog = AboutUpdateDialogState.Error(
                                    kind = AboutUpdateErrorKind.ChecksumMismatch,
                                    htmlUrl = info.htmlUrl,
                                    retryInfo = info
                                )
                            )
                        }
                    }

                    ApkDownloadResult.NoAsset -> {
                        _state.update {
                            it.copy(
                                dialog = AboutUpdateDialogState.Error(
                                    kind = AboutUpdateErrorKind.NoAsset,
                                    htmlUrl = info.htmlUrl
                                )
                            )
                        }
                    }

                    is ApkDownloadResult.Error -> {
                        _state.update {
                            it.copy(
                                dialog = AboutUpdateDialogState.Error(
                                    kind = AboutUpdateErrorKind.DownloadFailed,
                                    detail = result.detail,
                                    htmlUrl = info.htmlUrl,
                                    retryInfo = info
                                )
                            )
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        _state.update {
            if (it.dialog is AboutUpdateDialogState.Downloading) {
                it.copy(dialog = AboutUpdateDialogState.Hidden)
            } else {
                it
            }
        }
    }

    fun backupBeforeInstall() {
        val currentDialog = _state.value.dialog as? AboutUpdateDialogState.CompatibilityWarning ?: return
        if (currentDialog.backingUp) return

        _state.update {
            val dialog = it.dialog
            if (dialog is AboutUpdateDialogState.CompatibilityWarning) {
                it.copy(dialog = dialog.copy(backingUp = true, backupFailed = false))
            } else {
                it
            }
        }

        backupJob?.cancel()
        backupJob = viewModelScope.launch {
            try {
                val fileName = AppBackupExporter.exportToDownloads(context)
                _state.update {
                    val dialog = it.dialog
                    if (dialog is AboutUpdateDialogState.CompatibilityWarning) {
                        it.copy(
                            dialog = dialog.copy(
                                backingUp = false,
                                backupFileName = fileName,
                                backupFailed = false
                            )
                        )
                    } else {
                        it
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.update {
                    val dialog = it.dialog
                    if (dialog is AboutUpdateDialogState.CompatibilityWarning) {
                        it.copy(
                            dialog = dialog.copy(
                                backingUp = false,
                                backupFailed = true
                            )
                        )
                    } else {
                        it
                    }
                }
            }
        }
    }

    fun confirmInstallAnyway() {
        val warning = _state.value.dialog as? AboutUpdateDialogState.CompatibilityWarning ?: return
        if (warning.backingUp) return
        viewModelScope.launch {
            proceedToInstall(warning.apkFile)
        }
    }

    fun requestInstallPermission() {
        val dialog = _state.value.dialog as? AboutUpdateDialogState.NeedInstallPermission ?: return
        pendingInstallApk = dialog.apkFile
        viewModelScope.launch {
            _events.send(AboutUpdateEvent.RequestUnknownSourcesPermission)
        }
    }

    fun onInstallPermissionResult() {
        val apkFile = pendingInstallApk
            ?: (_state.value.dialog as? AboutUpdateDialogState.NeedInstallPermission)?.apkFile
            ?: return
        if (GithubReleaseUpdater.canRequestPackageInstalls(context)) {
            pendingInstallApk = null
            _state.update { it.copy(dialog = AboutUpdateDialogState.Hidden) }
            viewModelScope.launch {
                _events.send(AboutUpdateEvent.InstallApk(apkFile))
            }
        }
    }

    fun openBrowser(url: String) {
        viewModelScope.launch {
            _events.send(AboutUpdateEvent.OpenUrl(url.ifBlank { ReleaseUpdatePolicy.RELEASES_PAGE_URL }))
        }
    }

    fun dismissDialog() {
        val dialog = _state.value.dialog
        if (dialog is AboutUpdateDialogState.Downloading) return
        if (dialog is AboutUpdateDialogState.CompatibilityWarning && dialog.backingUp) return
        if (dialog is AboutUpdateDialogState.NeedInstallPermission) {
            pendingInstallApk = null
        }
        _state.update { it.copy(dialog = AboutUpdateDialogState.Hidden) }
    }

    private suspend fun proceedToInstall(apkFile: File) {
        if (GithubReleaseUpdater.canRequestPackageInstalls(context)) {
            pendingInstallApk = null
            _state.update { it.copy(dialog = AboutUpdateDialogState.Hidden) }
            _events.send(AboutUpdateEvent.InstallApk(apkFile))
        } else {
            pendingInstallApk = apkFile
            _state.update { it.copy(dialog = AboutUpdateDialogState.NeedInstallPermission(apkFile)) }
        }
    }

    override fun onCleared() {
        checkJob?.cancel()
        downloadJob?.cancel()
        backupJob?.cancel()
        super.onCleared()
    }
}
