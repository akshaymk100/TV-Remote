package com.akshaymk100.tvremote.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.akshaymk100.tvremote.connection.PairingController
import com.akshaymk100.tvremote.connection.PairingController.Phase
import com.akshaymk100.tvremote.protocol.PairingCode
import kotlinx.coroutines.launch

private data class Target(val name: String, val host: String, val serviceName: String? = null)

/** Finds a TV and pairs with it. */
@Composable
fun AddTVScreen(onClose: () -> Unit) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val currentOnClose by rememberUpdatedState(onClose)
    var target by remember { mutableStateOf<Target?>(null) }
    val pairing = remember {
        PairingController(app, app.network, scope, onPaired = {
            target?.let { app.tv.select(app.settings.add(it.name, it.host, it.serviceName)) }
            currentOnClose()
        })
    }
    DisposableEffect(Unit) {
        app.discovery.start()
        onDispose {
            app.discovery.stop()
            pairing.cancel()
        }
    }

    fun pair(with: Target) {
        target = with
        pairing.start(with.host)
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TitleBar(target?.name ?: "Add a TV") {
            IconButton(onClose) { Icon(Icons.Rounded.Close, "Cancel") }
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
            Arrangement.spacedBy(12.dp),
        ) {
            val current = target
            if (current == null) {
                TVList(::pair)
            } else {
                PairingForm(pairing, onRetry = { pair(current) }, onChooseAnother = {
                    pairing.cancel()
                    target = null
                })
            }
        }
    }
}

@Composable
private fun ColumnScope.TVList(onPair: (Target) -> Unit) {
    val discovery = LocalApp.current.discovery
    val scope = rememberCoroutineScope()
    var resolving by remember { mutableStateOf<String?>(null) }
    var unresolved by remember { mutableStateOf<String?>(null) }
    var address by rememberSaveable { mutableStateOf("") }

    SectionTitle("On this Wi-Fi")
    for (name in discovery.found) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(enabled = resolving == null) {
                resolving = name
                unresolved = null
                scope.launch {
                    val host = discovery.resolve(name)
                    resolving = null
                    if (host != null) onPair(Target(name, host, name)) else unresolved = name
                }
            },
            Arrangement.spacedBy(16.dp),
            Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Tv, contentDescription = null, tint = Theme.accent)
            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            if (resolving == name) Spinner()
        }
    }
    if (discovery.found.isEmpty()) Progress("Looking for TVs…")
    unresolved?.let { Footnote("Couldn't get the address of $it. Enter it below instead.") }

    // Some regions' number pads have a comma in place of the full stop.
    val cleaned = address.trim().replace(',', '.')
    val isValid = isIPv4Address(cleaned)
    fun connect() {
        if (isValid) onPair(Target("TV", cleaned))
    }
    SectionTitle("Or enter its IP address")
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            address, { address = it }, Modifier.weight(1f),
            placeholder = { Text("192.168.1.20") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { connect() }),
        )
        Button(::connect, enabled = isValid) { Text("Connect") }
    }
    Footnote("On the TV: Settings › Network & Internet › your Wi-Fi network.")
}

@Composable
private fun ColumnScope.PairingForm(pairing: PairingController, onRetry: () -> Unit, onChooseAnother: () -> Unit) {
    when (val phase = pairing.phase) {
        Phase.Connecting, Phase.Paired -> Progress("Connecting…")
        Phase.Checking -> Progress("Pairing…")
        Phase.EnteringCode -> {
            var code by rememberSaveable { mutableStateOf("") }
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { focus.requestFocus() }
            OutlinedTextField(
                code,
                { new ->
                    val cleaned = new.filter(PairingCode::isDigit).uppercase().take(PairingCode.LENGTH)
                    if (cleaned != code) {
                        code = cleaned
                        if (cleaned.length == PairingCode.LENGTH) pairing.submit(cleaned)
                    }
                },
                Modifier.fillMaxWidth().focusRequester(focus),
                textStyle = MaterialTheme.typography.headlineMedium.copy(fontFamily = FontFamily.Monospace),
                label = { Text("Code") },
                isError = pairing.codeWasWrong,
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    KeyboardCapitalization.Characters, autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii,
                ),
            )
            if (pairing.codeWasWrong) {
                Text(
                    "That code doesn't match the one on the TV. Check it and try again.",
                    color = MaterialTheme.colorScheme.error,
                )
            } else {
                Footnote("Enter the 6-character code shown on the TV.")
            }
        }
        is Phase.Failed -> {
            Text(phase.message)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onRetry) { Text("Try again") }
                TextButton(onChooseAnother) { Text("Choose another TV") }
            }
        }
    }
}

@Composable
private fun Progress(text: String) {
    Row(
        Modifier.heightIn(min = 52.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spinner()
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Spinner() = CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.5.dp)

private fun isIPv4Address(text: String): Boolean {
    val parts = text.split('.')
    return parts.size == 4 && parts.all { part ->
        part.length in 1..3 && part.all { it in '0'..'9' } && part.toInt() <= 255
    }
}
