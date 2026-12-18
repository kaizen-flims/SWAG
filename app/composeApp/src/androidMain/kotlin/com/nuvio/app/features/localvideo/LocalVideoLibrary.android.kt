package com.nuvio.app.features.localvideo

import android.content.ContentResolver
import android.graphics.Point
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.text.format.Formatter
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.nuvio.app.core.ui.NuvioScreen
import com.nuvio.app.core.ui.ScreenActivityEffect
import com.nuvio.app.features.player.PlayerLaunch
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal actual fun LocalVideoLibrary(listState: LazyListState, onPlay: (PlayerLaunch) -> Unit) {
    val folder by LocalVideoStore.folder.collectAsStateWithLifecycle()
    val current = folder
    val resolver = LocalContext.current.contentResolver
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val profileId = ProfileRepository.activeProfileId
    val provider = stringResource(Res.string.local_video_title)
    val settings by PlayerSettingsRepository.uiState.collectAsStateWithLifecycle()
    var refresh by remember { mutableIntStateOf(0) }
    var loading by remember(current) { mutableStateOf(current != null) }
    var scan by remember(current) { mutableStateOf<VideoScan?>(null) }
    var searchVisible by rememberSaveable(current?.tree) { mutableStateOf(false) }
    var query by rememberSaveable(current?.tree) { mutableStateOf("") }
    val pick = rememberVideoFolderPicker { refresh++ }

    ScreenActivityEffect(current, refresh, lifecycle) { active ->
        if (active && current != null) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                loading = true
                scan = current.scan(resolver)
                loading = false
            }
        }
    }
    val videos = remember(scan, query) {
        val term = query.trim()
        val all = scan?.videos.orEmpty()
        if (term.isEmpty()) all else all.filter {
            it.file.name.contains(term, true) || it.directory.contains(term, true)
        }
    }

    NuvioScreen(
        horizontalPadding = 16.dp,
        topPadding = 0.dp,
        listState = listState,
        autoHidesNativeTabBar = true,
    ) {
        if (current != null) {
            item(key = "local-folder") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.weight(1f).clip(MaterialTheme.shapes.medium)
                            .clickable(onClickLabel = stringResource(Res.string.local_video_change), onClick = pick)
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(Icons.Rounded.Folder, null, tint = MaterialTheme.colorScheme.primary)
                        Column(Modifier.weight(1f)) {
                            Text(current.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            scan?.let {
                                val count = it.videos.size
                                Text(
                                    pluralStringResource(Res.plurals.local_video_count, count, count),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    if (scan?.videos?.isNotEmpty() == true || searchVisible) {
                        IconButton(onClick = { searchVisible = !searchVisible; query = "" }) {
                            Icon(
                                if (searchVisible) Icons.Rounded.Close else Icons.Rounded.Search,
                                stringResource(Res.string.local_video_search),
                            )
                        }
                    }
                    IconButton(onClick = { refresh++ }, enabled = !loading) {
                        if (loading) CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Rounded.Refresh, stringResource(Res.string.local_video_refresh))
                    }
                }
            }
            if (searchVisible) {
                item(key = "local-search") {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text(stringResource(Res.string.local_video_search)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                }
            }
            if (scan?.partial == true) {
                item { Text(stringResource(Res.string.local_video_partial), style = MaterialTheme.typography.bodyMedium) }
            }
        }
        when {
            current == null -> item {
                FolderPrompt(provider, stringResource(Res.string.local_video_folder_description), pick)
            }
            loading && scan == null -> Unit
            scan == null -> item {
                FolderPrompt(stringResource(Res.string.local_video_unavailable), stringResource(Res.string.local_video_reconnect), pick)
            }
            scan?.videos.isNullOrEmpty() -> item {
                FolderPrompt(stringResource(Res.string.local_video_empty), stringResource(Res.string.local_video_empty_detail), pick)
            }
            videos.isEmpty() -> item {
                Text(stringResource(Res.string.local_video_no_matches), style = MaterialTheme.typography.bodyMedium)
            }
            else -> items(videos, key = { it.file.uri }) { video ->
                val id = remember(video.file) { video.file.mediaId() }
                val (position, duration) = if (settings.privateViewingEnabled) {
                    0L to 0L
                } else {
                    LocalVideoStore.progress(profileId, id)
                }
                VideoRow(video, position, duration) {
                    if (current == LocalVideoStore.folder.value) {
                        val resume = if (settings.privateViewingEnabled) 0L else LocalVideoStore.progress(profileId, id).first
                        onPlay(video.playerLaunch(profileId, id, provider, resume))
                    }
                }
            }
        }
    }
}

@Composable
private fun FolderPrompt(title: String, detail: String, onChoose: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 44.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Rounded.Folder, null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.primary)
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(
            detail,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(onClick = onChoose) { Text(stringResource(Res.string.local_video_choose)) }
    }
}

@Composable
private fun VideoRow(video: LocalVideo, position: Long, duration: Long, onPlay: () -> Unit) {
    val context = LocalContext.current
    val file = video.file
    val preview by produceState<ImageBitmap?>(null, file) {
        value = withContext(thumbnailDispatcher) { context.contentResolver.thumbnail(file.uri) }
    }
    Row(
        modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClick = onPlay)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            Modifier.size(112.dp, 63.dp).clip(MaterialTheme.shapes.small)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            val bitmap = preview
            if (bitmap != null) Image(bitmap, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
            else Icon(Icons.Rounded.PlayArrow, null, tint = MaterialTheme.colorScheme.primary)
            if (duration > 0L && position > 0L) {
                LinearProgressIndicator(
                    progress = { (position.toFloat() / duration).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter),
                )
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(file.stem, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            val detail = buildList {
                file.name.substringAfterLast('.', "").takeIf { it.length in 1..6 }?.let { add(it.uppercase()) }
                file.size?.takeIf { it > 0 }?.let { add(Formatter.formatShortFileSize(context, it)) }
                if (video.directory.isNotBlank()) add(video.directory)
            }
            Text(
                detail.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private val thumbnailDispatcher = Dispatchers.IO.limitedParallelism(2)

@Suppress("DEPRECATION")
private fun ContentResolver.thumbnail(url: String): ImageBitmap? = runCatching {
    val uri = Uri.parse(url)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        loadThumbnail(uri, Size(320, 180), null)
    } else {
        DocumentsContract.getDocumentThumbnail(this, uri, Point(320, 180), null)
    }?.asImageBitmap()
}.getOrNull()
