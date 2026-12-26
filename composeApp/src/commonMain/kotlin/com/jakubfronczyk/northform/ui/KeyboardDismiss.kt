package com.jakubfronczyk.northform.ui

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager

/**
 * A tap on empty space takes the focus off the text field, which closes the keyboard. A number pad has no return key,
 * so without this a kg or cm field could never be left. A tap a child handles itself (a button, a field) does not
 * reach this, so tapping another field still moves the focus to it.
 */
fun Modifier.clearFocusOnTap(): Modifier = composed {
    val focus = LocalFocusManager.current
    pointerInput(focus) { detectTapGestures { focus.clearFocus() } }
}
