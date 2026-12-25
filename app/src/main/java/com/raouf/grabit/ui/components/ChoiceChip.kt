package com.raouf.grabit.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

/** One of several choices, of which one is taken. */
@Composable
fun ChoiceChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    val colors = MaterialTheme.colorScheme
    Text(
        label,
        Modifier.clip(shape)
            .then(if (selected) Modifier.background(colors.primaryContainer).border(1.dp, colors.primary, shape) else Modifier.background(colors.surfaceVariant))
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 40.dp).wrapContentHeight().padding(horizontal = 14.dp).animateContentSize(),
        style = MaterialTheme.typography.labelLarge, color = if (selected) colors.onPrimaryContainer else colors.onSurface,
    )
}
