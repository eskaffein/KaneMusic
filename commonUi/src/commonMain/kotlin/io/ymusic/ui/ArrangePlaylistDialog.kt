package io.ymusic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import io.ymusic.mediastore.BetterMediaStore
import io.ymusic.mediastore.model.PlaylistItemDetail
import io.ymusic.ui.resources.Res
import io.ymusic.ui.resources.arrange_songs
import io.ymusic.ui.resources.cd_drag_to_reorder
import io.ymusic.ui.resources.dialog_cancel
import io.ymusic.ui.resources.dialog_save
import io.ymusic.ui.resources.dialog_undo
import io.ymusic.ui.resources.menu_remove_from_playlist
import kmpcommon.log.Logger
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import projectcommon.error.TechnicalException
import projectcommon.error.codedError
import kotlin.coroutines.cancellation.CancellationException

/**
 * The working copy behind [ArrangePlaylistDialog]. Every reorder or removal can be undone one at a time.
 */
internal class ArrangeState(private val original: List<PlaylistItemDetail>) {
    var items by mutableStateOf(original)
        private set
    private val history = mutableStateListOf<List<PlaylistItemDetail>>()
    private var dragStart: List<PlaylistItemDetail>? = null

    val canUndo: Boolean get() = history.isNotEmpty()
    val removedCodes: List<String> get() = (original.map { it.code }.toSet() - items.map { it.code }.toSet()).toList()

    fun remove(index: Int) {
        if (index !in items.indices) return
        history += items
        items = items.toMutableList().also { it.removeAt(index) }
    }

    fun undo() {
        items = history.removeAt(history.lastIndex)
    }

    fun dragStarted() {
        dragStart = items
    }

    fun dragMoved(from: Int, to: Int) {
        items = items.moved(from, to)
    }

    fun dragEnded(from: Int, to: Int) {
        val start = dragStart ?: return
        dragStart = null
        if (from != to) history += start
    }

    private fun <T> List<T>.moved(from: Int, to: Int): List<T> = toMutableList().also { it.add(to, it.removeAt(from)) }
}

/** Reorder and remove a user playlist's songs; nothing is written until Save. */
@Composable
internal fun ArrangePlaylistDialog(
    store: BetterMediaStore,
    playlistId: Long,
    items: List<PlaylistItemDetail>,
    logger: Logger?,
    onDismiss: () -> Unit,
) {
    val arrange = remember { ArrangeState(items) }
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    var busy by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val dragState = rememberReorderDragState(listState, indexOffset = 0) { from, to -> arrange.dragMoved(from, to) }
    val dismiss = { if (!busy) onDismiss() }
    ElevatedBarDialog(
        title = stringResource(Res.string.arrange_songs),
        onDismiss = dismiss,
        canScrollBackward = listState.canScrollBackward,
        canScrollForward = listState.canScrollForward,
        dismissOnClickOutside = false,
        buttons = {
            DialogSecondaryButton(stringResource(Res.string.dialog_undo), enabled = !busy && arrange.canUndo, onClick = arrange::undo)
            Spacer(Modifier.weight(1f))
            DialogSecondaryButton(stringResource(Res.string.dialog_cancel), enabled = !busy, onClick = dismiss)
            TextButton(
                enabled = !busy,
                onClick = {
                    busy = true
                    scope.launch {
                        try {
                            saveArrangement(store, playlistId, arrange)
                            onDismiss()
                        } catch (c: CancellationException) {
                            throw c
                        } catch (e: Exception) {
                            val wrapped = TechnicalException("E50006", "saving the playlist arrangement failed", cause = e)
                            logger?.fork("arrange-playlist", mapOf("playlist" to playlistId.toString()))?.captureError(wrapped)
                            snackbar(errorText(wrapped.codedError()?.code ?: "E50006").load())
                        } finally {
                            busy = false
                        }
                    }
                },
            ) {
                Text(stringResource(Res.string.dialog_save), color = if (busy) DesignColors.InkFaint else DesignColors.Accent)
            }
        },
    ) {
        LazyColumn(state = listState) {
            itemsIndexed(arrange.items, key = { _, item -> item.code }) { index, item ->
                ArrangeRow(item, index, arrange, dragState)
            }
        }
    }
}

/** Songs the playlist holds but the library can't resolve right now aren't shown; they keep their place after the arranged ones. */
private suspend fun saveArrangement(store: BetterMediaStore, playlistId: Long, arrange: ArrangeState) {
    store.removeCodesFromPlaylist(playlistId, arrange.removedCodes)
    val arranged = arrange.items.map { it.code }
    val shown = arranged.toSet()
    val unresolved = store.playlistItems(playlistId).map { it.code }.filter { it !in shown }
    store.reorderPlaylist(playlistId, arranged + unresolved)
}

private fun formatQueueStyleDuration(ms: Long?): String? {
    val totalSec = (ms ?: return null).takeIf { it > 0L }?.div(1000L) ?: return null
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) {
        "$h.${m.toString().padStart(2, '0')}.${s.toString().padStart(2, '0')}"
    } else {
        "$m.${s.toString().padStart(2, '0')}"
    }
}

@Composable
private fun ArrangeRow(
    item: PlaylistItemDetail,
    index: Int,
    arrange: ArrangeState,
    dragState: ReorderDragState,
) {
    val dragging = dragState.draggingIndex == index
    val currentIndex by rememberUpdatedState(index)
    var dragFrom by remember { mutableIntStateOf(-1) }
    val song = item.mediaItem
    val sub = listOfNotNull(formatQueueStyleDuration(song.durationMs), song.artist).joinToString(" · ")
    Row(
        Modifier
            .fillMaxWidth()
            .zIndex(if (dragging) 1f else 0f)
            .graphicsLayer { translationY = if (dragging) dragState.dragOffset else 0f }
            .then(
                if (dragging) Modifier.shadow(4.dp).background(DesignColors.SurfaceElevated)
                else Modifier,
            )
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(width = 28.dp, height = 48.dp)
                // Not keyed on the index: each swap moves this row to a new index mid-drag.
                .pointerInput(dragState) {
                    detectDragGestures(
                        onDragStart = {
                            dragFrom = currentIndex
                            arrange.dragStarted()
                            dragState.start(currentIndex)
                        },
                        onDragEnd = {
                            val to = dragState.draggingIndex ?: dragFrom
                            dragState.end()
                            arrange.dragEnded(dragFrom, to)
                        },
                        onDragCancel = {
                            val to = dragState.draggingIndex ?: dragFrom
                            dragState.end()
                            arrange.dragEnded(dragFrom, to)
                        },
                    ) { change, amount ->
                        change.consume()
                        dragState.drag(amount.y)
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Default.DragHandle,
                stringResource(Res.string.cd_drag_to_reorder),
                Modifier.size(18.dp),
                tint = DesignColors.Outline,
            )
        }
        val artUrl = item.onlineMeta?.let { it.thumbnailUrl ?: youtubeThumbUrl(it.code) }
            ?: if (song.id > 0L) localArtUrl(song) else song.youtubeVid?.let { youtubeThumbUrl(it) }
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
            ArtImage(artUrl, RoundedCornerShape(6.dp)) { ThumbPlaceholder(Icons.Default.MusicNote, 18.dp) }
        }
        Column(Modifier.weight(1f)) {
            Text(
                song.title,
                style = TextStyle(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = DesignColors.Ink),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (sub.isNotEmpty()) {
                Text(
                    sub,
                    style = TextStyle(fontSize = 11.sp, color = DesignColors.InkSecondary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        ActionIcon(
            Icons.Outlined.Delete,
            stringResource(Res.string.menu_remove_from_playlist),
            iconSize = 20.dp,
            tint = DesignColors.InkSecondary,
        ) { arrange.remove(currentIndex) }
    }
}