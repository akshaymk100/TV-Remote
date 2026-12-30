package com.akshaymk100.tvremote.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.akshaymk100.tvremote.TVRemoteApp
import com.akshaymk100.tvremote.connection.TVController.Status
import com.akshaymk100.tvremote.connection.TVController.Voice
import com.akshaymk100.tvremote.protocol.KeyCode

private enum class Screen { REMOTE, ADD_TV, SETTINGS, ADD_TV_FROM_SETTINGS }

private enum class Sheet { KEYBOARD, NUMBERS }

@Composable
fun TVRemoteUI(app: TVRemoteApp, askForMicrophone: () -> Unit) {
    var screen by rememberSaveable { mutableStateOf(Screen.REMOTE) }
    CompositionLocalProvider(LocalApp provides app, LocalContentColor provides Color.White) {
        MaterialTheme(Theme.colors) {
            Box(Modifier.fillMaxSize().background(Theme.background)) {
                when (screen) {
                    Screen.REMOTE -> RemoteScreen(
                        onAddTV = { screen = Screen.ADD_TV },
                        onSettings = { screen = Screen.SETTINGS },
                        askForMicrophone,
                    )
                    Screen.SETTINGS -> SettingsScreen(
                        onAddTV = { screen = Screen.ADD_TV_FROM_SETTINGS },
                        onClose = { screen = Screen.REMOTE },
                    )
                    Screen.ADD_TV, Screen.ADD_TV_FROM_SETTINGS -> {
                        val previous = if (screen == Screen.ADD_TV) Screen.REMOTE else Screen.SETTINGS
                        BackHandler { screen = previous }
                        AddTVScreen(onClose = { screen = previous })
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RemoteScreen(onAddTV: () -> Unit, onSettings: () -> Unit, askForMicrophone: () -> Unit) {
    val tv = LocalApp.current.tv
    var sheet by rememberSaveable { mutableStateOf<Sheet?>(null) }

    BoxWithConstraints(
        // Leaves out the keyboard, which would squash the remote behind the keyboard sheet.
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout)),
    ) {
        // On a small phone, everything else shrinks to leave enough room for the pad.
        val isShort = maxHeight < 680.dp
        Column(
            Modifier.fillMaxSize().padding(vertical = if (isShort) 4.dp else 12.dp),
            verticalArrangement = Arrangement.spacedBy(if (isShort) 8.dp else 16.dp),
        ) {
            Header(onAddTV, onSettings)
            Shortcuts(isShort)
            Pad(onAddTV, Modifier.weight(1f))
            Controls(isShort, { sheet = it }, askForMicrophone)
        }
    }

    sheet?.let { current ->
        ModalBottomSheet(
            onDismissRequest = { sheet = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            when (current) {
                Sheet.KEYBOARD -> KeyboardSheet()
                Sheet.NUMBERS -> NumberPadSheet()
            }
        }
    }

    tv.launchProblem?.let { problem ->
        AlertDialog(
            onDismissRequest = { tv.launchProblem = null },
            confirmButton = { TextButton(onClick = { tv.launchProblem = null }) { Text("OK") } },
            title = { Text(problem.title) },
            text = { Text(problem.message) },
        )
    }
}

@Composable
private fun Header(onAddTV: () -> Unit, onSettings: () -> Unit) {
    val tv = LocalApp.current.tv
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onSettings, Modifier.size(48.dp)) {
            Icon(Icons.Rounded.Settings, "Settings", Modifier.size(30.dp), Theme.icon)
        }
        TVMenu(onAddTV, Modifier.weight(1f, fill = false))
        PressArea("Power", { tv.press(KeyCode.POWER) }, Modifier.size(48.dp)) {
            Icon(
                Icons.Rounded.PowerSettingsNew, contentDescription = null, Modifier.size(30.dp),
                if (tv.isConnected && tv.isOn) Theme.on else Theme.icon,
            )
        }
    }
}

@Composable
private fun TVMenu(onAddTV: () -> Unit, modifier: Modifier) {
    val app = LocalApp.current
    var isOpen by remember { mutableStateOf(false) }
    val statusColor = when (app.tv.status) {
        Status.CONNECTED -> Theme.on
        Status.CONNECTING -> Theme.warning
        Status.NO_TV -> Color.Gray
        Status.UNREACHABLE, Status.NOT_PAIRED -> Theme.error
    }
    Box(modifier) {
        Row(
            Modifier
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClickLabel = "Choose a TV") { isOpen = true }
                .semantics { stateDescription = if (app.tv.isConnected) "Connected" else "Not connected" }
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(8.dp).background(statusColor, CircleShape))
            Text(
                app.settings.selectedTV?.name ?: "No TV",
                Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(Icons.Rounded.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(isOpen, onDismissRequest = { isOpen = false }) {
            for (item in app.settings.tvs) {
                DropdownMenuItem(
                    text = { Text(item.name) },
                    onClick = {
                        isOpen = false
                        app.tv.select(item)
                    },
                    leadingIcon = {
                        if (item.id == app.settings.selectedTV?.id) Icon(Icons.Rounded.Check, "Selected")
                    },
                )
            }
            DropdownMenuItem(
                text = { Text("Add a TV") },
                onClick = {
                    isOpen = false
                    onAddTV()
                },
                leadingIcon = { Icon(Icons.Rounded.Add, contentDescription = null) },
            )
        }
    }
}

@Composable
private fun Shortcuts(isShort: Boolean) {
    val app = LocalApp.current
    val haptics = rememberHaptics()
    Row(
        Modifier.fillMaxWidth().height(if (isShort) 92.dp else 122.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        for (shortcut in app.settings.shortcuts) {
            ShortcutTile(shortcut, if (isShort) 64.dp else 80.dp) {
                haptics()
                app.tv.launch(shortcut)
            }
        }
    }
}

@Composable
private fun Pad(onAddTV: () -> Unit, modifier: Modifier) {
    val app = LocalApp.current
    Column(modifier.padding(horizontal = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (app.settings.showsArrows) {
                DirectionPad(Modifier.fillMaxSize(), app.tv::press)
            } else {
                TouchPad(Modifier.fillMaxSize(), app.tv::press)
            }
            Notice(onAddTV)
        }
        Row {
            PageDot("Show touchpad", isSelected = !app.settings.showsArrows) { app.settings.showsArrows = false }
            PageDot("Show arrow buttons", isSelected = app.settings.showsArrows) { app.settings.showsArrows = true }
        }
    }
}

@Composable
private fun PageDot(name: String, isSelected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(36.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .semantics {
                contentDescription = name
                selected = isSelected
            },
        Alignment.Center,
    ) {
        Box(Modifier.size(8.dp).background(if (isSelected) Theme.icon else Color(0xFF595959), CircleShape))
    }
}

/** Explains why the remote isn't working, on top of the pad that wouldn't do anything anyway. */
@Composable
private fun Notice(onAddTV: () -> Unit) {
    val tv = LocalApp.current.tv
    when (tv.status) {
        Status.CONNECTED, Status.CONNECTING -> {}
        Status.NO_TV -> NoticeCard("Add your TV to get started.", "Add a TV", onAddTV)
        Status.UNREACHABLE -> NoticeCard(
            "Can't reach the TV. Check that it's on and on the same Wi-Fi as this phone.", "Try again", tv::connectAfresh,
        )
        Status.NOT_PAIRED -> NoticeCard("The TV needs to be paired with this phone again.", "Pair", onAddTV)
    }
}

@Composable
private fun NoticeCard(text: String, button: String, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .background(Theme.pad, RoundedCornerShape(32.dp))
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text, textAlign = TextAlign.Center)
        Button(onClick) { Text(button) }
    }
}

@Composable
private fun Controls(isShort: Boolean, onSheet: (Sheet) -> Unit, askForMicrophone: () -> Unit) {
    val tv = LocalApp.current.tv
    val volume = tv.volume
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Five buttons side by side have to fit on narrow phones too.
        val isNarrow = maxWidth < 380.dp
        val size = if (isNarrow) 54.dp else 60.dp
        val gap = if (isNarrow) 8.dp else 12.dp
        val height = if (isShort) 150.dp else 180.dp
        Row(
            Modifier.fillMaxWidth().padding(horizontal = if (isNarrow) 18.dp else 24.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Rocker(
                "Volume up", Icons.Rounded.Add, { tv.press(KeyCode.VOLUME_UP) },
                "Volume down", Icons.Rounded.Remove, { tv.press(KeyCode.VOLUME_DOWN) },
                size, height,
                level = if (volume == null || volume.maximum <= 0 || volume.isMuted) 0f else volume.level.toFloat() / volume.maximum,
            ) {
                Text("VOL", fontSize = 15.sp, lineHeight = 18.sp)
                if (volume != null && volume.maximum > 0) Text("${volume.level}", fontSize = 15.sp, lineHeight = 18.sp)
            }
            Column(verticalArrangement = Arrangement.spacedBy(if (isShort) 16.dp else 24.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    RoundButton("Keyboard", Icons.Rounded.Keyboard, size) { onSheet(Sheet.KEYBOARD) }
                    RoundButton("Home", Icons.Outlined.Home, size) { tv.press(KeyCode.HOME) }
                    RoundButton("Number pad", Icons.Rounded.Apps, size) { onSheet(Sheet.NUMBERS) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    val isMuted = volume?.isMuted == true
                    RoundButton(
                        if (isMuted) "Unmute" else "Mute",
                        if (isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                        size,
                    ) { tv.press(KeyCode.VOLUME_MUTE) }
                    Pulsing(tv.voice == Voice.LISTENING) {
                        RoundButton(
                            if (tv.voice == Voice.IDLE) "Voice search" else "Stop listening", Icons.Rounded.Mic, size,
                            if (tv.voice == Voice.IDLE) Theme.icon else Theme.error,
                        ) { tv.toggleVoice(askForMicrophone) }
                    }
                    RoundButton("Back", Icons.AutoMirrored.Rounded.Undo, size) { tv.press(KeyCode.BACK) }
                }
            }
            Rocker(
                "Channel up", Icons.Rounded.KeyboardArrowUp, { tv.press(KeyCode.CHANNEL_UP) },
                "Channel down", Icons.Rounded.KeyboardArrowDown, { tv.press(KeyCode.CHANNEL_DOWN) },
                size, height,
            ) {
                Text("CH", fontSize = 15.sp)
            }
        }
    }
}

@Composable
private fun Pulsing(isActive: Boolean, content: @Composable () -> Unit) {
    val alpha = if (isActive) {
        rememberInfiniteTransition(label = "pulse")
            .animateFloat(1f, 0.5f, infiniteRepeatable(tween(600), RepeatMode.Reverse), label = "pulse")
    } else {
        null
    }
    Box(Modifier.graphicsLayer { this.alpha = alpha?.value ?: 1f }) { content() }
}
