package com.raouf.grabit.ui.components

import com.raouf.grabit.domain.model.FileKind
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import com.raouf.grabit.str
import com.raouf.grabit.R
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.clickable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage

/** Grey and half as bright, so that the part that has arrived stands out. */
private val colourless = ColorFilter.colorMatrix(
    ColorMatrix().apply { setToSaturation(0f); for (row in 0..2) for (column in 0..2) this[row, column] *= 0.5f },
)

/**
 * The picture of a download. While the file is on its way the picture is grey and gets its colours back from left to
 * right, as far as the file has arrived. [arrived] is null once the file is complete.
 */
@Composable
fun GrabThumbnail(url: String?, kind: FileKind, modifier: Modifier = Modifier, arrived: Float? = null, onPlay: (() -> Unit)? = null) {
    val part by animateFloatAsState(arrived?.coerceIn(0f, 1f) ?: 1f, label = "arrived")
    val edge = MaterialTheme.colorScheme.primary
    val filled = MaterialTheme.colorScheme.secondaryContainer
    Box(
        modifier.size(width = 112.dp, height = 63.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
            .then(if (onPlay != null) Modifier.clickable(onClickLabel = if (kind == FileKind.AUDIO) str(R.string.listen_now) else str(R.string.watch_now), onClick = onPlay) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        // Shown when there is no picture, or until it is loaded
        Box(Modifier.matchParentSize().drawWithContent { if (arrived != null) drawRect(filled, size = Size(size.width * part, size.height)) })
        if (onPlay == null) Icon(kind.icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        if (url != null) {
            if (arrived != null) {
                AsyncImage(url, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop, colorFilter = colourless)
            }
            AsyncImage(
                url, null, contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize().drawWithContent { clipRect(right = size.width * part) { this@drawWithContent.drawContent() } },
            )
        }
        if (arrived != null && part > 0f) {
            Box(
                Modifier.matchParentSize().drawWithContent {
                    val width = 3.dp.toPx()
                    drawRect(edge, Offset((size.width * part - width).coerceAtLeast(0f), 0f), Size(width, size.height))
                },
            )
        }
        if (onPlay != null) Box(Modifier.size(32.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.PlayArrow, null, Modifier.size(20.dp), tint = Color.White)
        }
    }
}

val FileKind.icon: ImageVector get() = when (this) {
    FileKind.VIDEO -> Icons.Rounded.Movie
    FileKind.AUDIO -> Icons.Rounded.MusicNote
    FileKind.IMAGE -> Icons.Rounded.Image
    FileKind.ARCHIVE -> Icons.Rounded.FolderZip
    FileKind.APP -> Icons.Rounded.Apps
    FileKind.DOCUMENT -> Icons.Rounded.Description
    FileKind.OTHER -> Icons.AutoMirrored.Rounded.InsertDriveFile
}
