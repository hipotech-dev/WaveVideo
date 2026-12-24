package com.hipotech.wavevideo.ui

import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Makes an element reachable by remote or touch, with a clear focused state. */
fun Modifier.tvClickable(
    corner: Dp = 14.dp,
    color: Color = Wave.Elevated,
    zoom: Float = 1.05f,
    onClick: () -> Unit,
): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val context = LocalContext.current
    // Respect the system "remove animations" accessibility setting.
    val reduceMotion = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val scale by animateFloatAsState(if (focused) zoom else 1f, if (reduceMotion) snap() else spring(), label = "focus")
    val shape = RoundedCornerShape(corner)
    this
        .onFocusChanged { focused = it.isFocused }
        .scale(scale)
        .clip(shape)
        .background(if (focused) Wave.Violet.copy(alpha = 0.35f) else color)
        .border(2.dp, if (focused) Wave.Cyan else Color.Transparent, shape)
        .clickable(onClick = onClick)
}

/** Remembers which item had focus so returning to a screen lands on the same place. */
class FocusMemory(initial: String?) {
    var key: String? = initial
    var restored = false
}

@Composable
fun rememberFocusMemory(): FocusMemory {
    val saved = rememberSaveable { mutableStateOf<String?>(null) }
    val memory = remember { FocusMemory(saved.value) }
    androidx.compose.runtime.DisposableEffect(memory) { onDispose { saved.value = memory.key } }
    return memory
}

/** Put before tvClickable. [isDefault] takes focus on first entry to the screen. */
fun Modifier.remembersFocus(memory: FocusMemory, key: String, isDefault: Boolean = false): Modifier = composed {
    val requester = remember { FocusRequester() }
    LaunchedEffect(key) {
        if (!memory.restored && (memory.key == key || (memory.key == null && isDefault))) {
            memory.restored = true
            runCatching { requester.requestFocus() }
        }
    }
    this.focusRequester(requester).onFocusChanged { if (it.isFocused) memory.key = key }
}
