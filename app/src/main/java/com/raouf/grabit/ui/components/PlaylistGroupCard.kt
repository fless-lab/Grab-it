package com.raouf.grabit.ui.components

import com.raouf.grabit.domain.model.FileKind
import com.raouf.grabit.plural
import com.raouf.grabit.R
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.raouf.grabit.ui.home.DownloadItem

@Composable
fun PlaylistGroupCard(group: DownloadItem.PlaylistGroup, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val done = group.isAllCompleted
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(if (done) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.surface)
            .clickable(onClick = onClick)
            .padding(start = if (done) 0.dp else 12.dp, top = if (done) 6.dp else 12.dp, bottom = if (done) 6.dp else 12.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // A second sheet behind the picture: there are several files in there
        Box(Modifier.padding(top = 5.dp)) {
            Box(
                Modifier.offset(x = 7.dp, y = (-5).dp).size(98.dp, 30.dp).clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.outline),
            )
            GrabThumbnail(group.thumbnail ?: group.downloads.firstNotNullOfOrNull { it.picture }, if (group.downloads.all { it.isAudioOnly }) FileKind.AUDIO else FileKind.VIDEO, arrived = if (done) null else group.overallProgress)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(group.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            Text(
                if (done) plural(R.plurals.files, group.totalCount) else plural(R.plurals.files_here, group.totalCount, group.completedCount),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
