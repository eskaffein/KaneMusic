package io.ymusic.mediastore.model

/** A playlist membership row joined with either the resolved local [mediaItem] or cached [onlineMeta]. */
data class PlaylistItemDetail(
    val playlistId: Long,
    val code: String,
    val addedAt: Long,
    val mediaItem: MediaStoreItem,
    val onlineMeta: OnlinePlaylistMeta? = null,
) {
    val isOnlineOnly: Boolean get() = onlineMeta != null && mediaItem.id < 0L
}