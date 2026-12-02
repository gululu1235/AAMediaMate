@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.gululu.aamediamate.ui

import android.content.Intent
import android.content.SharedPreferences
import android.provider.Settings
import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.gululu.aamediamate.R
import com.gululu.aamediamate.SettingsManager
import com.gululu.aamediamate.openNotificationAccessSettings
import com.gululu.aamediamate.tesla.TeslaDisplayService
import com.gululu.aamediamate.tesla.TeslaSettings
import com.gululu.aamediamate.tesla.TeslaConnectionStage
import kotlin.math.roundToInt

/** Controls the opt-in local display and exposes connection information without starting it on composition. */
@Composable
fun TeslaSettingsScreen(
    onBack: () -> Unit,
    onDiagnostics: () -> Unit,
    shortcutEnabled: Boolean,
    starting: Boolean,
    onSetRunning: (Boolean) -> Unit
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val status by TeslaDisplayService.status.collectAsState()
    var settings by remember { mutableStateOf(TeslaSettings.read(context)) }
    var portText by remember { mutableStateOf(settings.port.toString()) }
    val port = portText.toIntOrNull()?.takeIf { it in 1024..65535 }
    DisposableEffect(context) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key.startsWith("tesla_")) settings = TeslaSettings.read(context)
        }
        SettingsManager.addChangeListener(context, listener)
        onDispose { SettingsManager.removeChangeListener(context, listener) }
    }
    fun save(value: TeslaSettings) { settings = value; value.save(context) }

    Scaffold(topBar = {
        TopAppBar(title = { Text(stringResource(R.string.tesla_title)) }, navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
        })
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.tesla_description))
            TeslaToggle(stringResource(R.string.tesla_home_shortcut), shortcutEnabled) { enabled ->
                TeslaSettings.setHomeShortcutEnabled(context, enabled)
                if (!enabled && status.running) onSetRunning(false)
            }
            if (shortcutEnabled || status.running) {
                TeslaToggle(stringResource(R.string.tesla_enable), status.running,
                    enabled = status.running || (!starting && port != null), onChange = onSetRunning)
            }
            Text(stringResource(R.string.tesla_session_only), style = MaterialTheme.typography.bodySmall)
            status.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            OutlinedButton(onClick = { openNotificationAccessSettings(context) }) { Text(stringResource(R.string.tesla_permission)) }
            OutlinedButton(onClick = {
                runCatching { context.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) }
            }) { Text(stringResource(R.string.tesla_hotspot)) }
            if (status.running) {
                Text(if (status.clients > 0) stringResource(R.string.tesla_connected, status.clients) else stringResource(R.string.tesla_waiting))
                if (status.addresses.isEmpty()) Text(stringResource(R.string.tesla_no_network))
                else SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        status.addresses.forEach { address ->
                            Text(address, style = MaterialTheme.typography.titleMedium)
                            Text(stringResource(when (status.contacts[address]) {
                                TeslaConnectionStage.TCP -> R.string.tesla_contact_tcp
                                TeslaConnectionStage.PAGE -> R.string.tesla_contact_page
                                TeslaConnectionStage.PAIRED -> R.string.tesla_contact_paired
                                TeslaConnectionStage.STREAM -> R.string.tesla_contact_stream
                                null -> R.string.tesla_contact_none
                            }), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                SelectionContainer { Text(stringResource(R.string.tesla_pairing_code, status.pairingCode), style = MaterialTheme.typography.headlineSmall) }
                Text(stringResource(R.string.tesla_pairing_help), style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = { TeslaDisplayService.resetPairing(context) }) { Text(stringResource(R.string.tesla_reset_pairing)) }
                SelectionContainer { Text(stringResource(R.string.tesla_phone_preview, status.port)) }
            }
            OutlinedButton(onClick = onDiagnostics) { Text(stringResource(R.string.diagnostics_title)) }
            HorizontalDivider()
            OutlinedTextField(value = portText, onValueChange = { value ->
                portText = value.filter(Char::isDigit).take(5)
                portText.toIntOrNull()?.takeIf { it in 1024..65535 }?.let { save(settings.copy(port = it)) }
            },
                enabled = !status.running && !starting, isError = port == null, label = { Text(stringResource(R.string.tesla_port)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
            TeslaToggle(stringResource(R.string.tesla_show_artwork), settings.showArtwork) { save(settings.copy(showArtwork = it)) }
            TeslaToggle(stringResource(R.string.tesla_show_lyrics), settings.showLyrics) { save(settings.copy(showLyrics = it)) }
            TeslaToggle(stringResource(R.string.tesla_large_text), settings.largeText) { save(settings.copy(largeText = it)) }
            TeslaToggle(stringResource(R.string.tesla_auto_scroll), settings.autoScroll) { save(settings.copy(autoScroll = it)) }
            Text(stringResource(R.string.tesla_offset, settings.offsetMs))
            Slider(value = settings.offsetMs.toFloat(), onValueChange = { settings = settings.copy(offsetMs = (it / 100).roundToInt() * 100) },
                onValueChangeFinished = { settings.save(context) }, valueRange = -10000f..10000f, steps = 199)
            Text(stringResource(R.string.tesla_offset_help), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun TeslaToggle(label: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}
