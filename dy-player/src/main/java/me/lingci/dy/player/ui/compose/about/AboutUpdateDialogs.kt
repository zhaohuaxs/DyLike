package me.lingci.dy.player.ui.compose.about

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import me.lingci.dy.player.R
import me.lingci.dy.player.ui.compose.model.formatFileSize
import me.lingci.dy.player.ui.compose.theme.DyLikeType
import me.lingci.dy.player.ui.compose.theme.LocalDyLikeColors
import me.lingci.dy.player.update.ApkInstallCompatibility
import me.lingci.dy.player.update.ReleaseUpdateInfo

@Composable
fun AboutUpdateDialogHost(
    dialog: AboutUpdateDialogState,
    currentVersion: String,
    onDismiss: () -> Unit,
    onStartDownload: (ReleaseUpdateInfo) -> Unit,
    onOpenBrowser: (String) -> Unit,
    onCancelDownload: () -> Unit,
    onRetryDownload: (ReleaseUpdateInfo) -> Unit,
    onBackupBeforeInstall: () -> Unit,
    onConfirmInstallAnyway: () -> Unit,
    onGoToInstallPermission: () -> Unit
) {
    when (dialog) {
        AboutUpdateDialogState.Hidden -> Unit

        is AboutUpdateDialogState.Available -> AvailableUpdateDialog(
            info = dialog.info,
            currentVersion = currentVersion,
            onDismiss = onDismiss,
            onDownload = { onStartDownload(dialog.info) },
            onOpenBrowser = { onOpenBrowser(dialog.info.htmlUrl) },
            onOpenUrl = onOpenBrowser
        )

        is AboutUpdateDialogState.Downloading -> DownloadingUpdateDialog(
            state = dialog,
            onCancel = onCancelDownload
        )

        is AboutUpdateDialogState.CompatibilityWarning -> CompatibilityWarningDialog(
            state = dialog,
            onBackup = onBackupBeforeInstall,
            onConfirmInstall = onConfirmInstallAnyway,
            onDismiss = onDismiss
        )

        is AboutUpdateDialogState.NeedInstallPermission -> InstallPermissionDialog(
            onGoToSettings = onGoToInstallPermission,
            onDismiss = onDismiss
        )

        is AboutUpdateDialogState.Error -> UpdateErrorDialog(
            state = dialog,
            onRetryDownload = dialog.retryInfo?.let { info -> { onRetryDownload(info) } },
            onOpenBrowser = { onOpenBrowser(dialog.htmlUrl) },
            onDismiss = onDismiss
        )
    }
}

@Composable
private fun AvailableUpdateDialog(
    info: ReleaseUpdateInfo,
    currentVersion: String,
    onDismiss: () -> Unit,
    onDownload: () -> Unit,
    onOpenBrowser: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    val c = LocalDyLikeColors.current
    val hasApk = info.apkAsset != null
    val sizeText = info.apkAsset?.size?.let { formatFileSize(it) }.orEmpty()
    val metaText = if (sizeText.isNotEmpty()) {
        stringResource(R.string.update_available_meta_with_size, currentVersion, sizeText)
    } else {
        stringResource(R.string.update_available_meta, currentVersion)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        title = {
            Text(
                text = stringResource(R.string.update_available_title, info.tagName),
                color = c.textPrimary,
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    text = metaText,
                    color = c.textTertiary,
                    style = DyLikeType.meta
                )
                Spacer(Modifier.height(12.dp))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 340.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    if (info.releaseNotes.isNotBlank()) {
                        ReleaseNotesMarkdownView(
                            markdown = info.releaseNotes,
                            onOpenUrl = onOpenUrl
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.update_no_notes),
                            color = c.textSecondary,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
                if (hasApk) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.update_open_in_browser_link),
                        color = c.accent,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier
                            .clickable(onClick = onOpenBrowser)
                            .padding(vertical = 4.dp)
                    )
                }
            }
        },
        confirmButton = {
            if (hasApk) {
                TextButton(onClick = onDownload) {
                    Text(stringResource(R.string.update_action_download_install))
                }
            } else {
                TextButton(onClick = onOpenBrowser) {
                    Text(stringResource(R.string.update_action_open_browser))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    stringResource(
                        if (hasApk) R.string.update_action_later else R.string.update_action_close
                    )
                )
            }
        }
    )
}

@Composable
private fun DownloadingUpdateDialog(
    state: AboutUpdateDialogState.Downloading,
    onCancel: () -> Unit
) {
    val c = LocalDyLikeColors.current
    val hasKnownTotal = !state.verifying && state.totalBytes > 0L
    val progress = if (hasKnownTotal) {
        (state.downloadedBytes.toFloat() / state.totalBytes.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false
        ),
        containerColor = c.surface,
        title = {
            Text(
                text = stringResource(
                    if (state.verifying) R.string.update_verifying_title
                    else R.string.update_downloading_title,
                    state.info.tagName
                ),
                color = c.textPrimary,
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(Modifier.fillMaxWidth()) {
                if (hasKnownTotal) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth(),
                        color = c.accent
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        val downloadedText = formatFileSize(state.downloadedBytes).ifEmpty { "0 B" }
                        val totalText = formatFileSize(state.totalBytes)
                        Text(
                            text = "$downloadedText / $totalText",
                            color = c.textSecondary,
                            style = DyLikeType.meta
                        )
                        Text(
                            text = "${(progress * 100).toInt()}%",
                            color = c.textSecondary,
                            style = DyLikeType.meta
                        )
                    }
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = c.accent
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = if (state.verifying) {
                            stringResource(R.string.update_verifying_desc)
                        } else {
                            formatFileSize(state.downloadedBytes).ifEmpty { "0 B" }
                        },
                        color = c.textSecondary,
                        style = DyLikeType.meta
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onCancel) {
                Text(stringResource(R.string.update_action_cancel_download))
            }
        }
    )
}

@Composable
private fun CompatibilityWarningDialog(
    state: AboutUpdateDialogState.CompatibilityWarning,
    onBackup: () -> Unit,
    onConfirmInstall: () -> Unit,
    onDismiss: () -> Unit
) {
    val c = LocalDyLikeColors.current
    val warningMessage = when (val compat = state.compatibility) {
        is ApkInstallCompatibility.SignatureMismatch ->
            stringResource(R.string.update_compat_signature_mismatch)
        is ApkInstallCompatibility.PackageNameMismatch ->
            stringResource(
                R.string.update_compat_package_mismatch,
                compat.installedPackage,
                compat.apkPackage
            )
        is ApkInstallCompatibility.VersionDowngrade ->
            stringResource(
                R.string.update_compat_downgrade,
                compat.installedVersionCode,
                compat.apkVersionCode
            )
        is ApkInstallCompatibility.InspectionFailed ->
            stringResource(R.string.update_compat_inspect_failed, compat.reason)
        ApkInstallCompatibility.Compatible -> ""
    }

    AlertDialog(
        onDismissRequest = { if (!state.backingUp) onDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = !state.backingUp,
            dismissOnClickOutside = !state.backingUp
        ),
        containerColor = c.surface,
        title = {
            Text(
                text = stringResource(R.string.update_compat_warning_title),
                color = c.textPrimary,
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    text = warningMessage,
                    color = c.textSecondary,
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(14.dp))
                OutlinedButton(
                    onClick = onBackup,
                    enabled = !state.backingUp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (state.backingUp) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = c.accent
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.action_backup_running))
                    } else {
                        Text(stringResource(R.string.update_action_backup_now))
                    }
                }
                if (state.backupFileName != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.hint_backup_done, state.backupFileName),
                        color = c.accent,
                        style = DyLikeType.meta
                    )
                } else if (state.backupFailed) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.hint_backup_failed),
                        color = MaterialTheme.colorScheme.error,
                        style = DyLikeType.meta
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirmInstall,
                enabled = !state.backingUp
            ) {
                Text(stringResource(R.string.update_action_continue_install))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !state.backingUp
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
private fun InstallPermissionDialog(
    onGoToSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val c = LocalDyLikeColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        title = {
            Text(
                text = stringResource(R.string.update_permission_title),
                color = c.textPrimary,
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Text(
                text = stringResource(R.string.update_permission_desc),
                color = c.textSecondary,
                style = MaterialTheme.typography.bodyMedium
            )
        },
        confirmButton = {
            TextButton(onClick = onGoToSettings) {
                Text(stringResource(R.string.update_action_open_settings))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
private fun UpdateErrorDialog(
    state: AboutUpdateDialogState.Error,
    onRetryDownload: (() -> Unit)?,
    onOpenBrowser: () -> Unit,
    onDismiss: () -> Unit
) {
    val c = LocalDyLikeColors.current
    val (titleRes, messageRes) = when (state.kind) {
        AboutUpdateErrorKind.Network ->
            R.string.update_error_check_title to R.string.update_error_network
        AboutUpdateErrorKind.RateLimited ->
            R.string.update_error_check_title to R.string.update_error_rate_limited
        AboutUpdateErrorKind.HttpError ->
            R.string.update_error_check_title to R.string.update_error_http
        AboutUpdateErrorKind.ParseError ->
            R.string.update_error_check_title to R.string.update_error_parse
        AboutUpdateErrorKind.DownloadFailed ->
            R.string.update_error_download_title to R.string.update_error_download
        AboutUpdateErrorKind.ChecksumMismatch ->
            R.string.update_error_download_title to R.string.update_error_checksum
        AboutUpdateErrorKind.NoAsset ->
            R.string.update_error_download_title to R.string.update_error_no_asset
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        title = {
            Text(
                text = stringResource(titleRes),
                color = c.textPrimary,
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(messageRes),
                    color = c.textSecondary,
                    style = MaterialTheme.typography.bodyMedium
                )
                if (!state.detail.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = state.detail,
                        color = c.textTertiary,
                        style = DyLikeType.meta
                    )
                }
                if (onRetryDownload != null) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.update_open_in_browser_link),
                        color = c.accent,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier
                            .clickable(onClick = onOpenBrowser)
                            .padding(vertical = 4.dp)
                    )
                }
            }
        },
        confirmButton = {
            if (onRetryDownload != null) {
                TextButton(onClick = onRetryDownload) {
                    Text(stringResource(R.string.update_action_retry_download))
                }
            } else {
                TextButton(onClick = onOpenBrowser) {
                    Text(stringResource(R.string.update_action_open_browser))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.update_action_close))
            }
        }
    )
}
