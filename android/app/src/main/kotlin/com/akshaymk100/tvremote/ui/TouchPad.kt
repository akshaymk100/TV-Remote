package com.akshaymk100.tvremote.ui

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import com.akshaymk100.tvremote.protocol.KeyCode
import com.akshaymk100.tvremote.protocol.KeyDirection
import kotlin.math.abs

private const val LONG_PRESS = 500L
private val SWIPE_DISTANCE = 24.dp

/** Swipe to move the selection by exactly one step, however long the swipe is. Tap to select, hold for a long press. */
@Composable
fun TouchPad(modifier: Modifier = Modifier, press: (KeyCode, KeyDirection) -> Unit) {
    val settings = LocalApp.current.settings
    val haptics = rememberHaptics()
    val currentPress by rememberUpdatedState(press)

    fun send(key: KeyCode, direction: KeyDirection = KeyDirection.SHORT) {
        haptics()
        currentPress(key, direction)
    }

    Box(
        modifier
            .background(Theme.pad, RoundedCornerShape(32.dp))
            // Otherwise a swipe that starts near the side of the screen is taken for Android's back gesture.
            .systemGestureExclusion()
            .semantics {
                contentDescription = "Touchpad"
                onClick("Select") {
                    send(KeyCode.DPAD_CENTER)
                    true
                }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    var hasMoved = false
                    var isLongPress = false
                    try {
                        while (true) {
                            val event = if (hasMoved || isLongPress) {
                                awaitPointerEvent()
                            } else {
                                val held = SystemClock.uptimeMillis() - down.uptimeMillis
                                withTimeoutOrNull(maxOf(LONG_PRESS - held, 1)) { awaitPointerEvent() }
                            }
                            if (event == null) {
                                isLongPress = true
                                send(KeyCode.DPAD_CENTER, KeyDirection.START_LONG)
                                continue
                            }
                            val finger = event.changes.find { it.id == down.id } ?: break
                            if (!finger.pressed) {
                                // Compose marks the end of a touch that Android interrupted as consumed.
                                if (!hasMoved && !isLongPress && !finger.isConsumed) send(KeyCode.DPAD_CENTER)
                                break
                            }
                            val moved = finger.position - down.position
                            if (!hasMoved && !isLongPress && maxOf(abs(moved.x), abs(moved.y)) >= SWIPE_DISTANCE.toPx()) {
                                hasMoved = true
                                send(
                                    when {
                                        abs(moved.x) > abs(moved.y) -> if (moved.x > 0) KeyCode.DPAD_RIGHT else KeyCode.DPAD_LEFT
                                        else -> if (moved.y > 0) KeyCode.DPAD_DOWN else KeyCode.DPAD_UP
                                    },
                                )
                            }
                            finger.consume()
                        }
                    } finally {
                        if (isLongPress) currentPress(KeyCode.DPAD_CENTER, KeyDirection.END_LONG)
                        settings.hasUsedTouchPad = true
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (!settings.hasUsedTouchPad) {
            Text(
                "Swipe to move\nTap to select",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** Arrow buttons around an OK button, for people who prefer them to swiping. */
@Composable
fun DirectionPad(modifier: Modifier = Modifier, press: (KeyCode, KeyDirection) -> Unit) {
    BoxWithConstraints(modifier, Alignment.Center) {
        val size = min(maxWidth, maxHeight)
        Box(Modifier.size(size).background(Theme.pad, CircleShape), Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Arrow("Up", Icons.Rounded.KeyboardArrowUp, size) { press(KeyCode.DPAD_UP, KeyDirection.SHORT) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Arrow("Left", Icons.AutoMirrored.Rounded.KeyboardArrowLeft, size) {
                        press(KeyCode.DPAD_LEFT, KeyDirection.SHORT)
                    }
                    PressArea("OK", { press(KeyCode.DPAD_CENTER, KeyDirection.SHORT) }) {
                        Box(Modifier.size(size * 0.36f).background(Theme.background, CircleShape), Alignment.Center) {
                            Text("OK", style = MaterialTheme.typography.titleLarge)
                        }
                    }
                    Arrow("Right", Icons.AutoMirrored.Rounded.KeyboardArrowRight, size) {
                        press(KeyCode.DPAD_RIGHT, KeyDirection.SHORT)
                    }
                }
                Arrow("Down", Icons.Rounded.KeyboardArrowDown, size) { press(KeyCode.DPAD_DOWN, KeyDirection.SHORT) }
            }
        }
    }
}

@Composable
private fun Arrow(name: String, icon: ImageVector, padSize: Dp, onPress: () -> Unit) {
    PressArea(name, onPress, Modifier.size(padSize * 0.32f), repeats = true) {
        Icon(icon, contentDescription = null, Modifier.size(40.dp), Theme.icon)
    }
}
