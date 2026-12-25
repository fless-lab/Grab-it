package com.raouf.grabit.ui.components

import com.raouf.grabit.str
import com.raouf.grabit.R
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.raouf.grabit.domain.model.linkIn

/** One field for both: a link opens its preview, words search for videos. Empty, its button pastes and goes. */
@Composable
fun UrlInputBar(url: String, onUrlChange: (String) -> Unit, onSubmit: (String) -> Unit, modifier: Modifier = Modifier) {
    val clipboard = LocalClipboardManager.current
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().height(60.dp).clip(RoundedCornerShape(18.dp)).background(colors.surface).padding(start = 18.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicTextField(
            url, onUrlChange, Modifier.weight(1f), singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface), cursorBrush = SolidColor(colors.primary),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { onSubmit(url) }),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (url.isEmpty()) Text(str(R.string.paste_a_link_or_search), style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
                    inner()
                }
            },
        )
        if (url.isNotEmpty()) IconButton({ onUrlChange("") }) { Icon(Icons.Rounded.Close, str(R.string.clear), tint = colors.onSurfaceVariant) }
        Button(
            onClick = {
                if (url.isNotBlank()) onSubmit(url)
                else clipboard.getText()?.text?.trim()?.takeIf { it.isNotEmpty() }?.let { if (linkIn(it) != null) onSubmit(it) else onUrlChange(it) }
            },
            modifier = Modifier.height(48.dp), shape = RoundedCornerShape(14.dp),
        ) {
            if (url.isBlank()) Text(str(R.string.paste), style = MaterialTheme.typography.labelLarge)
            else if (linkIn(url) != null) Icon(Icons.Rounded.ArrowDownward, str(R.string.download), Modifier.size(22.dp))
            else Icon(Icons.Rounded.Search, str(R.string.search_videos), Modifier.size(22.dp))
        }
    }
}
