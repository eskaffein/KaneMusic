package io.ymusic.mediastore.model

/** Cached metadata for a YouTube video added to a local playlist without downloading it first. */
data class OnlinePlaylistMeta(
    val code: String,
    val title: String,
    val artist: String?,
    val thumbnailUrl: String?,
    val durationMs: Long?,
    val live: Boolean = false,
)