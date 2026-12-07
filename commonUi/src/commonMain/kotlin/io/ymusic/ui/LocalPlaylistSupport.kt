package io.ymusic.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.ymusic.dynamicengine.yt.YtFeedItem
import io.ymusic.mediastore.BetterMediaStore
import io.ymusic.mediastore.model.MediaStoreItem
import io.ymusic.mediastore.model.OnlinePlaylistMeta
import io.ymusic.mediastore.model.Playlist
import io.ymusic.mediastore.model.PlaylistItemDetail
import io.ymusic.player.PlayableItem
import io.ymusic.settings.AppSettings
import io.ymusic.settings.SettingsStore
import io.ymusic.settings.flow
import io.ymusic.settings.put
import io.ymusic.ui.resources.Res
import io.ymusic.ui.resources.add_to_playlist_local
import io.ymusic.ui.resources.add_to_playlist_local_desc
import io.ymusic.ui.resources.add_to_playlist_new
import io.ymusic.ui.resources.add_to_playlist_source_title
import io.ymusic.ui.resources.add_to_playlist_youtube
import io.ymusic.ui.resources.add_to_playlist_youtube_desc
import io.ymusic.ui.resources.cd_add_to_playlist
import io.ymusic.ui.resources.dialog_cancel
import io.ymusic.ui.resources.liked_songs_playlist_name
import io.ymusic.ui.resources.local_playlist_added
import io.ymusic.ui.resources.local_playlist_created
import io.ymusic.ui.resources.playlist_create_confirm
import io.ymusic.ui.resources.playlist_create_title
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/** Entry points for saving YouTube videos or mixed queues to device-local playlists without sign-in. */
class LocalPlaylistActions(
    /** Add [video] to a local playlist (shows source choice when signed in to YouTube, else opens local picker). */
    val addVideo: (video: YtFeedItem) -> Unit,
    /** Save the current queue (local files + YouTube videos) as a new local playlist. */
    val saveQueueAsLocalPlaylist: (items: List<PlayableItem>) -> Unit,
)

val LocalLocalPlaylistActions = staticCompositionLocalOf<LocalPlaylistActions?> { null }

/** Request hosted at the app root so any screen (Discover, Search, Now Playing) can add to local playlists. */
sealed interface LocalPlaylistRequest {
    data class ChooseSource(val video: YtFeedItem) : LocalPlaylistRequest
    data class PickLocalForVideo(val video: YtFeedItem) : LocalPlaylistRequest
    data class SaveQueue(val items: List<PlayableItem>) : LocalPlaylistRequest
}

/** Returns true if [playlist] is the built-in "Liked songs" ("Lagu Favorit") system playlist. */
internal fun isBuiltInLikedPlaylist(
    playlist: Playlist,
    savedLikedId: Long?,
    likedDefaultName: String,
): Boolean =
    (savedLikedId != null && playlist.id == savedLikedId) ||
        playlist.name.equals("Lagu Favorit", ignoreCase = true) ||
        playlist.name.equals("Liked songs", ignoreCase = true) ||
        playlist.name.equals(likedDefaultName, ignoreCase = true)
/** Ensures the built-in "Liked songs" ("Lagu Favorit") local playlist exists and returns its ID. */
internal suspend fun ensureLikedSongsPlaylist(
    store: BetterMediaStore,
    settings: SettingsStore,
    defaultName: String,
): Playlist {
    val all = store.playlists()
    val savedId = settings.flow(AppSettings.likedSongsPlaylistId).value.toLongOrNull()
    if (savedId != null) {
        all.firstOrNull { it.id == savedId }?.let { return it }
    }
    all.firstOrNull {
        it.name.equals("Lagu Favorit", ignoreCase = true) ||
            it.name.equals("Liked songs", ignoreCase = true) ||
            it.name.equals(defaultName, ignoreCase = true)
    }?.let { existing ->
        settings.put(AppSettings.likedSongsPlaylistId, existing.id.toString())
        return existing
    }
    val created = store.createPlaylist(defaultName)
    settings.put(AppSettings.likedSongsPlaylistId, created.id.toString())
    return created
}

/** Resolves the playlist code and optional online metadata for any currently playing [PlayableItem]. */
internal suspend fun resolvePlayableForLocalPlaylist(
    store: BetterMediaStore,
    item: PlayableItem,
    fallbackDurationMs: Long? = null,
): Pair<String, OnlinePlaylistMeta?>? = when (item) {
    is PlayableItem.LocalMedia -> {
        val row = item.mediaId?.let { store.findItem(it) }
        val code = row?.playlistCode ?: item.videoId
        code?.let { it to null }
    }
    is PlayableItem.YtMedia -> {
        val code = item.videoId
        val resolvedDuration = item.durationMs?.takeIf { it > 0L } ?: fallbackDurationMs?.takeIf { it > 0L }
        val meta = OnlinePlaylistMeta(
            code = code,
            title = item.title ?: code,
            artist = item.artist,
            thumbnailUrl = item.thumbnailUrl ?: youtubeThumbUrl(code),
            durationMs = resolvedDuration,
            live = item.live,
        )
        code to meta
    }
}

internal fun YtFeedItem.toOnlinePlaylistMeta(): OnlinePlaylistMeta = OnlinePlaylistMeta(
    code = id,
    title = title.ifBlank { id },
    artist = channelTitle ?: subtitleLine1,
    thumbnailUrl = thumbs.firstOrNull()?.url ?: youtubeThumbUrl(id),
    durationMs = duration?.let(::parseDurationToMs),
    live = live,
)

private fun parseDurationToMs(text: String): Long? {
    val parts = text.trim().split(':', '.').mapNotNull { it.toLongOrNull() }
    return when (parts.size) {
        2 -> (parts[0] * 60L + parts[1]) * 1000L
        3 -> (parts[0] * 3600L + parts[1] * 60L + parts[2]) * 1000L
        else -> null
    }
}

internal fun PlaylistItemDetail.toPlayableItem(): PlayableItem =
    if (isOnlineOnly) {
        val meta = onlineMeta!!
        PlayableItem.YtMedia(
            videoId = meta.code,
            title = meta.title,
            artist = meta.artist,
            thumbnailUrl = meta.thumbnailUrl ?: youtubeThumbUrl(meta.code),
            durationMs = meta.durationMs,
            live = meta.live,
        )
    } else {
        mediaItem.toLocalMedia()
    }

@Composable
internal fun LocalPlaylistHost(
    graph: AppGraph,
    request: LocalPlaylistRequest?,
    onChooseYoutube: (videoId: String) -> Unit,
    onDone: () -> Unit,
) {
    val store = graph.mediaStore ?: return
    val current = request ?: return
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    val likedDefaultName = stringResource(Res.string.liked_songs_playlist_name)

    when (current) {
        is LocalPlaylistRequest.ChooseSource -> {
            LocalVideoPlaylistPicker(
                store = store,
                settings = graph.settings,
                likedDefaultName = likedDefaultName,
                video = current.video,
                onDismiss = onDone,
                onNotify = snackbar,
            )
        }
        is LocalPlaylistRequest.PickLocalForVideo -> {
            LocalVideoPlaylistPicker(
                store = store,
                settings = graph.settings,
                likedDefaultName = likedDefaultName,
                video = current.video,
                onDismiss = onDone,
                onNotify = snackbar,
            )
        }
        is LocalPlaylistRequest.SaveQueue -> {
            var existingNames by remember { mutableStateOf<List<String>>(emptyList()) }
            LaunchedEffect(Unit) {
                ensureLikedSongsPlaylist(store, graph.settings, likedDefaultName)
                existingNames = store.playlists().map { it.name }
            }
            PlaylistNameDialog(
                title = stringResource(Res.string.playlist_create_title),
                confirmLabel = stringResource(Res.string.playlist_create_confirm),
                initial = "",
                existingNames = existingNames,
                onDismiss = onDone,
                onConfirm = { name ->
                    val pl = store.createPlaylist(name)
                    val codes = mutableListOf<String>()
                    val metas = mutableListOf<OnlinePlaylistMeta>()
                    for (entry in current.items) {
                        val resolved = resolvePlayableForLocalPlaylist(store, entry) ?: continue
                        codes += resolved.first
                        resolved.second?.let { metas += it }
                    }
                    if (metas.isNotEmpty()) store.upsertOnlinePlaylistMeta(metas)
                    if (codes.isNotEmpty()) store.addCodesToPlaylist(pl.id, codes.distinct())
                    snackbar(getString(Res.string.local_playlist_created, pl.name))
                },
            )
        }
    }
}

@Composable
private fun AddToPlaylistSourceDialog(
    onDismiss: () -> Unit,
    onPickLocal: () -> Unit,
    onPickYoutube: () -> Unit,
    localPickerContent: @Composable (closeAll: () -> Unit) -> Unit,
) {
    var pickedLocal by remember { mutableStateOf(false) }
    if (pickedLocal) {
        localPickerContent(onDismiss)
        return
    }
    ElevatedBarDialog(
        title = stringResource(Res.string.add_to_playlist_source_title),
        onDismiss = onDismiss,
        canScrollBackward = false,
        canScrollForward = false,
        buttons = { DialogSecondaryButton(stringResource(Res.string.dialog_cancel), onClick = onDismiss) },
    ) {
        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            SourceChoiceRow(
                icon = Icons.Default.PhoneAndroid,
                title = stringResource(Res.string.add_to_playlist_local),
                subtitle = stringResource(Res.string.add_to_playlist_local_desc),
                onClick = {
                    onPickLocal()
                    pickedLocal = true
                },
            )
            SourceChoiceRow(
                icon = PlaylistYoutubeIcon,
                title = stringResource(Res.string.add_to_playlist_youtube),
                subtitle = stringResource(Res.string.add_to_playlist_youtube_desc),
                onClick = onPickYoutube,
            )
        }
    }
}

@Composable
private fun SourceChoiceRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(DesignColors.Accent.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, Modifier.size(22.dp), tint = DesignColors.Accent)
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = DesignColors.Ink))
            Text(subtitle, style = TextStyle(fontSize = 12.5.sp, color = DesignColors.InkMuted), modifier = Modifier.padding(top = 2.dp))
        }
    }
}

@Composable
private fun LocalVideoPlaylistPicker(
    store: BetterMediaStore,
    settings: SettingsStore,
    likedDefaultName: String,
    video: YtFeedItem,
    onDismiss: () -> Unit,
    onNotify: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var lists by remember { mutableStateOf<List<Playlist>?>(null) }
    var allNames by remember { mutableStateOf<List<String>>(emptyList()) }
    var creating by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val savedLikedId = settings.flow(AppSettings.likedSongsPlaylistId).value.toLongOrNull()
        val all = store.playlists()
        allNames = all.map { it.name }
        lists = all.filterNot { isBuiltInLikedPlaylist(it, savedLikedId, likedDefaultName) }
    }

    suspend fun addVideoTo(playlist: Playlist) {
        val meta = video.toOnlinePlaylistMeta()
        store.upsertOnlinePlaylistMeta(listOf(meta))
        store.addCodesToPlaylist(playlist.id, listOf(video.id))
        onNotify(getString(Res.string.local_playlist_added, playlist.name))
    }

    if (creating) {
        PlaylistNameDialog(
            title = stringResource(Res.string.playlist_create_title),
            confirmLabel = stringResource(Res.string.playlist_create_confirm),
            initial = "",
            existingNames = allNames,
            onDismiss = onDismiss,
            onConfirm = { name ->
                val pl = store.createPlaylist(name)
                addVideoTo(pl)
            },
        )
        return
    }

    val listState = rememberLazyListState()
    ElevatedBarDialog(
        title = stringResource(Res.string.cd_add_to_playlist),
        onDismiss = onDismiss,
        canScrollBackward = listState.canScrollBackward,
        canScrollForward = listState.canScrollForward,
        buttons = { DialogSecondaryButton(stringResource(Res.string.dialog_cancel), onClick = onDismiss) },
    ) {
        val loaded = lists
        if (loaded == null) {
            Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(28.dp), color = DesignColors.Accent)
            }
        } else {
            LazyColumn(state = listState, modifier = Modifier.fillMaxWidth()) {
                item("new") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { creating = true }
                            .padding(horizontal = 24.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(DesignColors.Surface)
                                .border(BorderStroke(1.dp, DesignColors.OutlineSoft), RoundedCornerShape(8.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Default.Add, null, Modifier.size(20.dp), tint = DesignColors.Accent)
                        }
                        Text(
                            stringResource(Res.string.add_to_playlist_new),
                            style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium, color = DesignColors.Accent),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                items(loaded, key = { it.id }) { pl ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                scope.launch {
                                    addVideoTo(pl)
                                    onDismiss()
                                }
                            }
                            .padding(horizontal = 24.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(DesignColors.Surface)
                                .border(BorderStroke(1.dp, DesignColors.OutlineSoft), RoundedCornerShape(8.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.AutoMirrored.Outlined.QueueMusic,
                                null,
                                Modifier.size(20.dp),
                                tint = DesignColors.Accent,
                            )
                        }
                        Text(
                            pl.name,
                            style = TextStyle(fontSize = 14.sp, color = DesignColors.Ink),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}