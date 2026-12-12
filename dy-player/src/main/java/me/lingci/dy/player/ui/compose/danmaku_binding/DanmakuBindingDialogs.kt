package me.lingci.dy.player.ui.compose.danmaku_binding

import androidx.annotation.StringRes
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.lingci.dy.player.R
import me.lingci.dy.player.ui.compose.theme.LocalDyLikeColors

@Composable
fun ClearAllBindingDialog(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.danmaku_binding_dialog_clear_all_title)) },
        text = { Text(stringResource(R.string.danmaku_binding_dialog_clear_all_message)) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.action_confirmed))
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
fun FileActionDialog(
    file: DanmakuFileUiModel,
    onDismiss: () -> Unit,
    onBind: () -> Unit,
    onSetPrimary: () -> Unit,
    onUnbind: () -> Unit,
    onRebind: () -> Unit,
    onViewOwner: (String) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(file.title) },
        text = {
            Column {
                when (val owner = file.owner) {
                    is DanmakuFileOwner.None ->
                        ActionRow(R.string.danmaku_binding_action_bind_current, onBind)
                    is DanmakuFileOwner.Current -> {
                        ActionRow(R.string.danmaku_binding_action_set_primary, onSetPrimary)
                        ActionRow(R.string.danmaku_binding_action_unbind_current, onUnbind)
                    }
                    is DanmakuFileOwner.Other -> {
                        ActionRow(R.string.danmaku_binding_action_rebind_current, onRebind)
                        ActionRow(R.string.danmaku_binding_action_view_owner) { onViewOwner(owner.title) }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
fun RebindDialog(
    fileName: String,
    ownerTitle: String,
    currentTitle: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.danmaku_binding_dialog_rebind_title)) },
        text = {
            Text(
                stringResource(
                    R.string.danmaku_binding_dialog_rebind_message,
                    fileName,
                    ownerTitle,
                    currentTitle
                )
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.action_confirmed))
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
fun BoundTracksDialog(
    media: DanmakuMediaUiModel,
    onDismiss: () -> Unit,
    onTrackClick: (DanmakuTrackUiModel) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(media.title) },
        text = {
            Column {
                media.tracks.forEach { track ->
                    val label = if (track.isPrimary) {
                        stringResource(R.string.danmaku_binding_track_primary_prefix, track.title)
                    } else {
                        track.title
                    }
                    ActionRowText(label) { onTrackClick(track) }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
fun TrackActionDialog(
    track: DanmakuTrackUiModel,
    onDismiss: () -> Unit,
    onSetPrimary: () -> Unit,
    onRemove: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(track.title) },
        text = {
            Column {
                ActionRow(R.string.danmaku_binding_action_set_primary, onSetPrimary)
                ActionRow(R.string.danmaku_binding_action_remove, onRemove)
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
fun SourcePickerDialog(
    sources: List<DanmakuSourceUiModel>,
    onDismiss: () -> Unit,
    onPickLocal: () -> Unit,
    onPickRemote: (String) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.danmaku_binding_dialog_source_title)) },
        text = {
            Column {
                ActionRow(R.string.danmaku_binding_source_local, onPickLocal)
                if (sources.isEmpty()) {
                    Text(
                        stringResource(R.string.danmaku_binding_source_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = LocalDyLikeColors.current.textTertiary,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 10.dp)
                    )
                } else {
                    LazyColumn(Modifier.heightIn(max = 260.dp)) {
                        items(sources, key = { it.id }) { source ->
                            ActionRowText(source.title) { onPickRemote(source.id) }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
fun RemoteFolderDialog(
    state: DanmakuRemotePickerState,
    onNavigate: (String) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onUp: () -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val c = LocalDyLikeColors.current
    val currentIsFavorite = state.favorites.any { it.path == state.path }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(stringResource(R.string.danmaku_binding_dialog_remote_title, state.sourceTitle))
        },
        text = {
            Column {
                if (state.favorites.isNotEmpty()) {
                    Text(
                        stringResource(R.string.danmaku_binding_remote_favorites),
                        style = MaterialTheme.typography.labelMedium,
                        color = c.textTertiary
                    )
                    Spacer(Modifier.height(4.dp))
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(state.favorites, key = { it.path }) { folder ->
                            val selected = folder.path == state.path
                            Text(
                                text = folder.name,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) c.onAccent else c.accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(
                                        if (selected) c.accent else c.accent.copy(alpha = .12f)
                                    )
                                    .clickable { onNavigate(folder.path) }
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onUp, enabled = state.path != "/") {
                        Text(stringResource(R.string.danmaku_binding_remote_up))
                    }
                    Spacer(Modifier.width(4.dp))
                    Text(
                        state.path,
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = { onToggleFavorite(state.path) },
                        enabled = state.path != "/"
                    ) {
                        Icon(
                            if (currentIsFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                            stringResource(
                                if (currentIsFavorite) R.string.danmaku_binding_remote_unset_favorite
                                else R.string.danmaku_binding_remote_set_favorite
                            ),
                            tint = if (currentIsFavorite) c.accent else c.textTertiary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                when {
                    state.loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(R.string.danmaku_binding_remote_loading),
                            style = MaterialTheme.typography.bodyMedium,
                            color = c.textSecondary
                        )
                    }
                    state.failed -> Text(
                        stringResource(R.string.danmaku_binding_remote_failed),
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.textSecondary
                    )
                    state.folders.isEmpty() -> Text(
                        stringResource(R.string.danmaku_binding_remote_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.textTertiary
                    )
                    else -> LazyColumn(
                        Modifier.heightIn(max = if (state.favorites.isEmpty()) 260.dp else 200.dp)
                    ) {
                        items(state.folders, key = { it.path }) { folder ->
                            RemoteFolderRow(
                                folder = folder,
                                favorite = state.favorites.any { it.path == folder.path },
                                onClick = { onNavigate(folder.path) },
                                onToggleFavorite = { onToggleFavorite(folder.path) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.danmaku_binding_remote_use))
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
private fun RemoteFolderRow(
    folder: DanmakuRemoteEntry,
    favorite: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    val c = LocalDyLikeColors.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = folder.name,
            style = MaterialTheme.typography.bodyLarge,
            color = c.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onClick)
                .padding(horizontal = 4.dp, vertical = 12.dp)
        )
        IconButton(onClick = onToggleFavorite) {
            Icon(
                if (favorite) Icons.Default.Star else Icons.Default.StarBorder,
                stringResource(
                    if (favorite) R.string.danmaku_binding_remote_unset_favorite
                    else R.string.danmaku_binding_remote_set_favorite
                ),
                tint = if (favorite) c.accent else c.textTertiary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun ActionRow(@StringRes labelRes: Int, onClick: () -> Unit) {
    ActionRowText(stringResource(labelRes), onClick)
}

@Composable
private fun ActionRowText(label: String, onClick: () -> Unit) {
    val c = LocalDyLikeColors.current
    Text(
        text = label,
        style = MaterialTheme.typography.bodyLarge,
        color = c.textPrimary,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 12.dp)
    )
}
