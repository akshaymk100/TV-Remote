package com.akshaymk100.tvremote.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.automirrored.rounded.Input
import androidx.compose.material.icons.automirrored.rounded.KeyboardReturn
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.akshaymk100.tvremote.protocol.KeyCode

@Composable
fun KeyboardSheet() {
    val tv = LocalApp.current.tv
    var text by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    fun send() {
        if (!tv.isConnected) return
        tv.type(text)
        text = ""
    }

    Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 20.dp), Arrangement.spacedBy(16.dp)) {
        Text(
            "Select a text field on the TV first, then type here.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                text, { text = it }, Modifier.weight(1f).focusRequester(focus),
                placeholder = { Text("Text for the TV") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send() }),
            )
            Button(::send, enabled = text.isNotEmpty()) { Text("Send") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            WideKey("Delete on TV", Icons.AutoMirrored.Rounded.Backspace, Modifier.weight(1f), repeats = true) {
                tv.press(KeyCode.DELETE)
            }
            WideKey("Enter on TV", Icons.AutoMirrored.Rounded.KeyboardReturn, Modifier.weight(1f)) {
                tv.press(KeyCode.ENTER)
            }
        }
    }
}

@Composable
private fun WideKey(name: String, icon: ImageVector, modifier: Modifier, repeats: Boolean = false, onPress: () -> Unit) {
    PressArea(name, onPress, modifier, repeats) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).background(Theme.button, RoundedCornerShape(12.dp)),
            Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, Modifier.size(20.dp))
            Text(name, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
fun NumberPadSheet() {
    val tv = LocalApp.current.tv
    Column(
        Modifier.fillMaxWidth().padding(bottom = 24.dp),
        Arrangement.spacedBy(14.dp),
        Alignment.CenterHorizontally,
    ) {
        for (first in listOf(1, 4, 7)) {
            KeyRow { for (value in first..first + 2) Digit(value) }
        }
        KeyRow {
            RoundButton("Input", Icons.AutoMirrored.Rounded.Input) { tv.press(KeyCode.TV_INPUT) }
            Digit(0)
            RoundButton("Enter", Icons.AutoMirrored.Rounded.KeyboardReturn) { tv.press(KeyCode.ENTER) }
        }
        HorizontalDivider(Modifier.width(228.dp))
        KeyRow {
            RoundButton("Rewind", Icons.Rounded.FastRewind) { tv.press(KeyCode.REWIND) }
            PlayPauseButton { tv.press(KeyCode.PLAY_PAUSE) }
            RoundButton("Fast forward", Icons.Rounded.FastForward) { tv.press(KeyCode.FAST_FORWARD) }
        }
    }
}

@Composable
private fun KeyRow(content: @Composable () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) { content() }
}

@Composable
private fun Digit(value: Int) {
    val tv = LocalApp.current.tv
    PressArea("$value", { tv.press(KeyCode.digit(value)) }) {
        Box(Modifier.size(60.dp).background(Theme.button, CircleShape), Alignment.Center) {
            Text("$value", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun PlayPauseButton(onPress: () -> Unit) {
    PressArea("Play or pause", onPress) {
        Row(
            Modifier.size(60.dp).background(Theme.button, CircleShape),
            Arrangement.Center,
            Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.PlayArrow, contentDescription = null, Modifier.size(24.dp), Theme.icon)
            Icon(Icons.Rounded.Pause, contentDescription = null, Modifier.size(20.dp), Theme.icon)
        }
    }
}
