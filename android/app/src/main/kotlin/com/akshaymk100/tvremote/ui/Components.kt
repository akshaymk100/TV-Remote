package com.akshaymk100.tvremote.ui

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.akshaymk100.tvremote.TVRemoteApp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

object Theme {
    val background = Color(0xFF1E1E1E)
    val pad = Color(0xFF2E2E2E)
    val button = Color(0xFF333333)
    val icon = Color(0xFFDBDBDB)
    val accent = Color(0xFF3885BD)
    val on = Color(0xFF4DBD5C)
    val warning = Color(0xFFFFD60A)
    val error = Color(0xFFFF6961)

    val colors = darkColorScheme(
        primary = accent,
        onPrimary = Color.White,
        background = background,
        onBackground = Color.White,
        surface = background,
        onSurface = Color.White,
        onSurfaceVariant = Color(0xFFB0B0B0),
        surfaceContainerLow = Color(0xFF262626),
        surfaceContainer = pad,
        surfaceContainerHigh = pad,
        surfaceContainerHighest = button,
        error = error,
    )
}

val LocalApp = staticCompositionLocalOf<TVRemoteApp> { error("No app") }

/** Returns what to call when a button is touched. It vibrates, unless that is turned off here or in Android. */
@Composable
fun rememberHaptics(): () -> Unit {
    val view = LocalView.current
    val settings = LocalApp.current.settings
    return remember(view, settings) {
        { if (settings.usesHaptics) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY) }
    }
}

/** Acts when touched, and keeps acting while held if [repeats] is set. */
@Composable
fun PressArea(
    name: String,
    onPress: () -> Unit,
    modifier: Modifier = Modifier,
    repeats: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val haptics = rememberHaptics()
    val currentOnPress by rememberUpdatedState(onPress)
    val scope = rememberCoroutineScope()
    var isTouching by remember { mutableStateOf(false) }

    fun perform() {
        haptics()
        currentOnPress()
    }

    Box(
        modifier
            .pointerInput(repeats) {
                awaitEachGesture {
                    awaitFirstDown().consume()
                    isTouching = true
                    perform()
                    val repetition = if (repeats) {
                        scope.launch {
                            delay(400)
                            while (true) {
                                perform()
                                delay(120)
                            }
                        }
                    } else {
                        null
                    }
                    try {
                        do {
                            val event = awaitPointerEvent()
                            event.changes.forEach { it.consume() }
                        } while (event.changes.any { it.pressed })
                    } finally {
                        repetition?.cancel()
                        isTouching = false
                    }
                }
            }
            .clearAndSetSemantics {
                contentDescription = name
                role = Role.Button
                onClick {
                    perform()
                    true
                }
            }
            .alpha(if (isTouching) 0.45f else 1f),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

@Composable
fun RoundButton(
    name: String,
    icon: ImageVector,
    size: Dp = 60.dp,
    tint: Color = Theme.icon,
    onPress: () -> Unit,
) {
    PressArea(name, onPress, Modifier.size(size)) {
        Box(Modifier.size(size).background(Theme.button, CircleShape), Alignment.Center) {
            Icon(icon, contentDescription = null, Modifier.size(28.dp), tint)
        }
    }
}

/** A tall pill with a button at each end, used for volume and channels. */
@Composable
fun Rocker(
    upName: String,
    upIcon: ImageVector,
    onUp: () -> Unit,
    downName: String,
    downIcon: ImageVector,
    onDown: () -> Unit,
    width: Dp,
    height: Dp,
    /** How much of the pill is filled, from 0 to 1. */
    level: Float = 0f,
    middle: @Composable () -> Unit,
) {
    val shownLevel by animateFloatAsState(level.coerceIn(0f, 1f), label = "level")
    Column(
        Modifier
            .size(width, height)
            .clip(CircleShape)
            .background(Theme.button)
            .drawBehind {
                val top = size.height * (1 - shownLevel)
                val colors = listOf(Theme.accent.copy(alpha = 0.55f), Theme.accent)
                drawRect(
                    Brush.verticalGradient(colors, startY = top, endY = size.height),
                    Offset(0f, top), Size(size.width, size.height - top),
                )
            },
    ) {
        PressArea(upName, onUp, Modifier.weight(1f).fillMaxWidth(), repeats = true) {
            Icon(upIcon, contentDescription = null, tint = Color.White)
        }
        Column(
            Modifier.width(width).height(48.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) { middle() }
        PressArea(downName, onDown, Modifier.weight(1f).fillMaxWidth(), repeats = true) {
            Icon(downIcon, contentDescription = null, tint = Color.White)
        }
    }
}
