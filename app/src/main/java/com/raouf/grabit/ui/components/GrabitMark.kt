package com.raouf.grabit.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import com.raouf.grabit.R

/** The app's sign on its own green, a shade away from the dark background so that its shape shows there too. */
@Composable
fun GrabitMark(size: Dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size).clip(RoundedCornerShape(size * 0.28f)).background(Color(0xFF173029)).padding(size * 0.14f)) {
        Image(painterResource(R.drawable.ic_logo), null, Modifier.fillMaxSize())
    }
}
