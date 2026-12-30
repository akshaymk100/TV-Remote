package com.akshaymk100.tvremote.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.akshaymk100.tvremote.BuildConfig
import com.akshaymk100.tvremote.model.AppShortcut

@Composable
fun SettingsScreen(onAddTV: () -> Unit, onClose: () -> Unit) {
    val app = LocalApp.current
    var editedID by rememberSaveable { mutableStateOf<String?>(null) }
    val edited = app.settings.shortcuts.find { it.id == editedID }

    BackHandler { if (edited != null) editedID = null else onClose() }
    if (edited != null) {
        ShortcutEditor(edited, onClose = { editedID = null })
    } else {
        SettingsList(onAddTV, onEdit = { editedID = it.id }, onClose)
    }
}

@Composable
private fun SettingsList(onAddTV: () -> Unit, onEdit: (AppShortcut) -> Unit, onClose: () -> Unit) {
    val app = LocalApp.current
    val settings = app.settings
    var isEditing by rememberSaveable { mutableStateOf(false) }

    Page(
        "Settings", onClose,
        action = { TextButton({ isEditing = !isEditing }) { Text(if (isEditing) "Done" else "Edit") } },
    ) {
        SectionTitle("TVs")
        for (item in settings.tvs) {
            key(item.id) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        item.name, { settings.update(item.copy(name = it)) }, Modifier.weight(1f),
                        label = { Text("Name") },
                        supportingText = { Text(item.host) },
                        singleLine = true,
                    )
                    if (isEditing) DeleteButton(item.name) { app.tv.remove(item) }
                }
            }
        }
        TextButton(onAddTV) { Text("Add a TV") }

        SectionTitle("App shortcuts")
        settings.shortcuts.forEachIndexed { index, shortcut ->
            key(shortcut.id) {
                ShortcutRow(shortcut, isEditing, isFirst = index == 0, isLast = index == settings.shortcuts.lastIndex, onEdit)
            }
        }
        TextButton({
            settings.shortcuts += AppShortcut(name = "New app", target = app.tv.currentApp)
        }) { Text("Add a shortcut") }
        Footnote("A new shortcut starts with the app that is open on the TV.")

        SectionTitle("Touch")
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .toggleable(settings.usesHaptics, role = Role.Switch) { settings.usesHaptics = it },
            Arrangement.SpaceBetween,
            Alignment.CenterVertically,
        ) {
            Text("Vibrate on touch")
            Switch(settings.usesHaptics, onCheckedChange = null)
        }
        Footnote("TV Remote ${BuildConfig.VERSION_NAME}")
    }
}

@Composable
private fun ShortcutRow(
    shortcut: AppShortcut,
    isEditing: Boolean,
    isFirst: Boolean,
    isLast: Boolean,
    onEdit: (AppShortcut) -> Unit,
) {
    val settings = LocalApp.current.settings
    val name = shortcut.name.ifEmpty { "Untitled" }

    fun move(by: Int) {
        val list = settings.shortcuts.toMutableList()
        val index = list.indexOfFirst { it.id == shortcut.id }
        list.add(index + by, list.removeAt(index))
        settings.shortcuts = list
    }

    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(enabled = !isEditing) { onEdit(shortcut) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(name, Modifier.weight(1f))
        if (isEditing) {
            IconButton({ move(-1) }, enabled = !isFirst) { Icon(Icons.Rounded.KeyboardArrowUp, "Move $name up") }
            IconButton({ move(1) }, enabled = !isLast) { Icon(Icons.Rounded.KeyboardArrowDown, "Move $name down") }
            DeleteButton(name) { settings.shortcuts = settings.shortcuts.filter { it.id != shortcut.id } }
        } else {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = Theme.icon)
        }
    }
}

@Composable
private fun DeleteButton(name: String, onClick: () -> Unit) {
    IconButton(onClick) { Icon(Icons.Rounded.Delete, "Delete $name", tint = Theme.error) }
}

@Composable
private fun ShortcutEditor(shortcut: AppShortcut, onClose: () -> Unit) {
    val app = LocalApp.current
    Page(shortcut.name, onClose) {
        OutlinedTextField(
            shortcut.name, { app.settings.update(shortcut.copy(name = it)) }, Modifier.fillMaxWidth(),
            label = { Text("Name") },
            singleLine = true,
        )
        OutlinedTextField(
            shortcut.target, { app.settings.update(shortcut.copy(target = it.trim())) }, Modifier.fillMaxWidth(),
            label = { Text("Android package or link") },
            placeholder = { Text("com.example.app") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri,
            ),
        )
        val open = app.tv.currentApp
        if (open.isNotEmpty() && open != shortcut.target) {
            TextButton({ app.settings.update(shortcut.copy(target = open)) }) { Text("Use the open app: $open") }
        }
        Footnote("If a package name doesn't open the app, try its website instead, such as https://www.example.com.")
    }
}

@Composable
private fun Page(
    title: String,
    onClose: () -> Unit,
    action: @Composable () -> Unit = {},
    content: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TitleBar(title, action) { IconButton(onClose) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
            Arrangement.spacedBy(12.dp),
        ) { content() }
    }
}

@Composable
fun TitleBar(title: String, action: @Composable () -> Unit = {}, navigation: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 8.dp),
        Arrangement.spacedBy(8.dp),
        Alignment.CenterVertically,
    ) {
        navigation()
        Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge, maxLines = 1)
        action()
    }
}

@Composable
fun SectionTitle(text: String) {
    Text(
        text,
        Modifier.padding(top = 8.dp).semantics { heading() },
        style = MaterialTheme.typography.titleSmall,
        color = Theme.accent,
    )
}

@Composable
fun Footnote(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
