package io.ymusic.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Playlist lines with a small YouTube play-badge (matches desktopRust assets/brand/playlist-youtube.svg). */
internal val PlaylistYoutubeIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "PlaylistYoutube",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).addPath(
        pathData = addPathNodes("M3 6h14v2H3V6zm0 4h14v2H3v-2zm0 4h8v2H3v-2z"),
        fill = SolidColor(Color.Black),
    ).addPath(
        pathData = addPathNodes(
            "M13 13.5C13 12.12 14.12 11 15.5 11h5c1.38 0 2.5 1.12 2.5 2.5v4c0 1.38-1.12 2.5-2.5 2.5h-5" +
                "c-1.38 0-2.5-1.12-2.5-2.5v-4zm3.75-.25v4.5l3.75-2.25-3.75-2.25z",
        ),
        fill = SolidColor(Color.Black),
        pathFillType = PathFillType.EvenOdd,
    ).build()
}