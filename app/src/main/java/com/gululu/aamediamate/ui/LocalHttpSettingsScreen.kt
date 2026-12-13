@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.gululu.aamediamate.ui

import android.content.Intent
import android.content.SharedPreferences
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.gululu.aamediamate.R
import com.gululu.aamediamate.SettingsManager
import com.gululu.aamediamate.localhttp.LocalHttpConnectionStage
import com.gululu.aamediamate.localhttp.LocalHttpService
import com.gululu.aamediamate.localhttp.LocalHttpSettings
import java.util.Date
import kotlin.math.roundToInt

/** Controls the opt-in local display and exposes connection information without starting it on composition. */
@Composable
fun LocalHttpSettingsScreen(
    onBack: () -> Unit,
    onDiagnostics: () -> Unit,
    shortcutEnabled: Boolean,
    starting: Boolean,
    onSetRunning: (Boolean) -> Unit
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val status by LocalHttpService.status.collectAsState()
    var settings by remember { mutableStateOf(LocalHttpSettings.read(context)) }
    var portText by remember { mutableStateOf(settings.port.toString()) }
    val port = portText.toIntOrNull()?.takeIf { it in 1024..65535 }
    LaunchedEffect(context) {
        LocalHttpService.syncRememberedDevices(context)
    }
    DisposableEffect(context) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key.startsWith(LocalHttpSettings.PREFIX)) settings = LocalHttpSettings.read(context)
        }
        SettingsManager.addChangeListener(context, listener)
        onDispose { SettingsManager.removeChangeListener(context, listener) }
    }
    fun save(value: LocalHttpSettings) { settings = value; value.save(context) }

    Scaffold(topBar = {
        TopAppBar(title = { Text(stringResource(R.string.local_http_title)) }, navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
        })
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.local_http_description))
            LocalHttpToggle(stringResource(R.string.local_http_home_shortcut), shortcutEnabled) { enabled ->
                LocalHttpSettings.setHomeShortcutEnabled(context, enabled)
                if (!enabled && status.running) onSetRunning(false)
            }
            if (shortcutEnabled || status.running) {
                LocalHttpToggle(stringResource(R.string.local_http_enable), status.running,
                    enabled = status.running || (!starting && port != null), onChange = onSetRunning)
            }
            Text(stringResource(R.string.local_http_session_only), style = MaterialTheme.typography.bodySmall)
            status.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (status.running) {
                Text(if (status.clients > 0) stringResource(R.string.local_http_connected, status.clients) else stringResource(R.string.local_http_waiting))
                if (status.addresses.isEmpty()) Text(stringResource(R.string.local_http_no_network))
                else SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        status.addresses.forEach { address ->
                            Text(address, style = MaterialTheme.typography.titleMedium)
                            Text(stringResource(when (status.contacts[address]) {
                                LocalHttpConnectionStage.TCP -> R.string.local_http_contact_tcp
                                LocalHttpConnectionStage.PAGE -> R.string.local_http_contact_page
                                LocalHttpConnectionStage.PAIRED -> R.string.local_http_contact_paired
                                LocalHttpConnectionStage.STREAM -> R.string.local_http_contact_stream
                                null -> R.string.local_http_contact_none
                            }), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if (status.pairingCode.isNotEmpty()) {
                    SelectionContainer {
                        Text(stringResource(R.string.local_http_pairing_code, status.pairingCode), style = MaterialTheme.typography.headlineSmall)
                    }
                } else {
                    Text(stringResource(R.string.local_http_code_expired), style = MaterialTheme.typography.titleMedium)
                }
                Text(stringResource(R.string.local_http_pairing_help), style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = { LocalHttpService.refreshPairingCode(context) }) {
                    Text(stringResource(R.string.local_http_refresh_code))
                }
                val previewUrl = "http://127.0.0.1:${status.port}"
                val previewText = stringResource(R.string.local_http_phone_preview, status.port)
                val linkColor = MaterialTheme.colorScheme.primary
                val previewAnnotated = remember(previewText, previewUrl, linkColor) {
                    buildAnnotatedString {
                        append(previewText)
                        val start = previewText.indexOf(previewUrl)
                        if (start >= 0) {
                            addStyle(
                                style = SpanStyle(
                                    color = linkColor,
                                    textDecoration = TextDecoration.Underline
                                ),
                                start = start,
                                end = start + previewUrl.length
                            )
                        }
                    }
                }
                Text(
                    text = previewAnnotated,
                    modifier = Modifier.clickable {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, previewUrl.toUri()))
                        }
                    }
                )
            }
            HorizontalDivider()
            Text(
                stringResource(R.string.local_http_remembered_devices, status.rememberedDevices.size),
                style = MaterialTheme.typography.titleMedium
            )
            if (status.rememberedDevices.isEmpty()) {
                Text(stringResource(R.string.local_http_no_remembered_devices), style = MaterialTheme.typography.bodySmall)
            } else {
                val dateFormat = remember(context) { DateFormat.getMediumDateFormat(context) }
                val timeFormat = remember(context) { DateFormat.getTimeFormat(context) }
                status.rememberedDevices.forEach { device ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(device.name, style = MaterialTheme.typography.bodyLarge)
                            if (device.lastSeenAtMs > 0L) {
                                val timestamp = Date(device.lastSeenAtMs)
                                Text(
                                    "${dateFormat.format(timestamp)} ${timeFormat.format(timestamp)}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                        TextButton(onClick = { LocalHttpService.forgetDevice(context, device.id) }) {
                            Text(stringResource(R.string.local_http_forget_device))
                        }
                    }
                }
                OutlinedButton(onClick = { LocalHttpService.resetPairing(context) }) {
                    Text(stringResource(R.string.local_http_forget_all_devices))
                }
            }
            OutlinedButton(onClick = onDiagnostics) { Text(stringResource(R.string.diagnostics_title)) }
            HorizontalDivider()
            OutlinedTextField(value = portText, onValueChange = { value ->
                portText = value.filter(Char::isDigit).take(5)
                portText.toIntOrNull()?.takeIf { it in 1024..65535 }?.let { save(settings.copy(port = it)) }
            },
                enabled = !status.running && !starting, isError = port == null, label = { Text(stringResource(R.string.local_http_port)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
            LocalHttpToggle(stringResource(R.string.local_http_show_artwork), settings.showArtwork) { save(settings.copy(showArtwork = it)) }
            LocalHttpToggle(stringResource(R.string.local_http_show_lyrics), settings.showLyrics) { save(settings.copy(showLyrics = it)) }
            LocalHttpToggle(stringResource(R.string.local_http_large_text), settings.largeText) { save(settings.copy(largeText = it)) }
            LocalHttpToggle(stringResource(R.string.local_http_auto_scroll), settings.autoScroll) { save(settings.copy(autoScroll = it)) }
            Text(stringResource(R.string.local_http_offset, settings.offsetMs))
            Slider(value = settings.offsetMs.toFloat(), onValueChange = { settings = settings.copy(offsetMs = (it / 100).roundToInt() * 100) },
                onValueChangeFinished = { settings.save(context) }, valueRange = -10000f..10000f, steps = 199)
            Text(stringResource(R.string.local_http_offset_help), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun LocalHttpToggle(label: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}
