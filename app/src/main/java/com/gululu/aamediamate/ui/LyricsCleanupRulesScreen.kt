@file:OptIn(ExperimentalMaterial3Api::class)

package com.gululu.aamediamate.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.gululu.aamediamate.R
import com.gululu.aamediamate.SettingsManager
import com.gululu.aamediamate.data.LyricsCleanupAction
import com.gululu.aamediamate.data.LyricsCleanupField
import com.gululu.aamediamate.data.LyricsCleanupRule
import com.gululu.aamediamate.lyrics.LyricsCleanupManager
import com.gululu.aamediamate.models.BridgedApp
import java.util.UUID
import java.util.regex.Pattern

@Composable
fun LyricsCleanupRulesScreen(
    filterPackageName: String? = null,
    filterAppName: String? = null,
    onBack: () -> Unit,
) {
    BackHandler {
        onBack()
    }

    val context = LocalContext.current
    var rules by remember {
        mutableStateOf(SettingsManager.getLyricsCleanupRules(context).toMutableList())
    }
    val bridgedApps = remember(context) {
        SettingsManager.getBridgedApps(context).sortedBy { it.appName.lowercase() }
    }
    val appNamesByPackage = remember(bridgedApps, filterPackageName, filterAppName) {
        buildMap {
            bridgedApps.forEach { put(it.packageName, it.appName) }
            if (!filterPackageName.isNullOrBlank() && !filterAppName.isNullOrBlank()) {
                put(filterPackageName, filterAppName)
            }
        }
    }
    var editorRule by remember { mutableStateOf<LyricsCleanupRule?>(null) }
    var editingIndex by remember { mutableStateOf<Int?>(null) }

    val visibleEntries = remember(rules, filterPackageName) {
        rules.mapIndexedNotNull { index, rule ->
            if (filterPackageName == null || rule.packageName == filterPackageName) {
                index to rule
            } else {
                null
            }
        }
    }

    fun persist(updatedRules: List<LyricsCleanupRule>) {
        rules = updatedRules.toMutableList()
        SettingsManager.saveLyricsCleanupRules(context, updatedRules)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.lyrics_cleanup_rules_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back)
                        )
                    }
                }
            )
        }
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text(
                    text = if (filterPackageName != null) {
                        stringResource(
                            R.string.lyrics_cleanup_rules_app_hint,
                            filterAppName ?: filterPackageName,
                            filterPackageName
                        )
                    } else {
                        stringResource(R.string.lyrics_cleanup_rules_subtitle)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedButton(
                    onClick = {
                        editorRule = LyricsCleanupRule(
                            id = UUID.randomUUID().toString(),
                            name = "",
                            field = if (filterPackageName != null) LyricsCleanupField.TITLE else LyricsCleanupField.ARTIST,
                            pattern = "",
                            isEnabled = true,
                            action = LyricsCleanupAction.REMOVE,
                            packageName = filterPackageName
                        )
                        editingIndex = null
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.lyrics_cleanup_rule_add))
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.lyrics_cleanup_rules_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
            }

            itemsIndexed(
                items = visibleEntries,
                key = { _, entry -> entry.second.id }
            ) { visibleIndex, (actualIndex, rule) ->
                val scopeLabel = rule.packageName?.let { pkg ->
                    val name = appNamesByPackage[pkg]
                    if (name != null && name != pkg) "$name ($pkg)" else pkg
                } ?: stringResource(R.string.lyrics_cleanup_app_all)

                CleanupRuleCard(
                    rule = rule,
                    scopeLabel = scopeLabel,
                    canMoveUp = visibleIndex > 0,
                    canMoveDown = visibleIndex < visibleEntries.lastIndex,
                    onToggleEnabled = { enabled ->
                        val updated = rules.toMutableList()
                        updated[actualIndex] = updated[actualIndex].copy(isEnabled = enabled)
                        persist(updated)
                    },
                    onEdit = {
                        editorRule = rule.copy()
                        editingIndex = actualIndex
                    },
                    onDelete = {
                        val updated = rules.toMutableList()
                        updated.removeAt(actualIndex)
                        persist(updated)
                    },
                    onMoveUp = {
                        if (visibleIndex > 0) {
                            val previousActualIndex = visibleEntries[visibleIndex - 1].first
                            val updated = rules.toMutableList()
                            updated[actualIndex] = updated[previousActualIndex]
                            updated[previousActualIndex] = rule
                            persist(updated)
                        }
                    },
                    onMoveDown = {
                        if (visibleIndex < visibleEntries.lastIndex) {
                            val nextActualIndex = visibleEntries[visibleIndex + 1].first
                            val updated = rules.toMutableList()
                            updated[actualIndex] = updated[nextActualIndex]
                            updated[nextActualIndex] = rule
                            persist(updated)
                        }
                    }
                )
            }

            if (visibleEntries.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    ) {
                        Text(
                            text = stringResource(R.string.lyrics_cleanup_rules_empty),
                            modifier = Modifier.padding(16.dp),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        }
    }

    if (editorRule != null) {
        LyricsCleanupRuleEditorDialog(
            rule = editorRule!!,
            bridgedApps = bridgedApps,
            appNamesByPackage = appNamesByPackage,
            lockedPackageName = filterPackageName,
            onDismiss = {
                editorRule = null
                editingIndex = null
            },
            onSave = { savedRule ->
                val updated = rules.toMutableList()
                val index = editingIndex
                if (index == null) {
                    updated.add(savedRule)
                } else {
                    updated[index] = savedRule
                }
                persist(updated)
                editorRule = null
                editingIndex = null
                Toast.makeText(context, context.getString(R.string.lyrics_cleanup_rule_saved), Toast.LENGTH_SHORT).show()
            }
        )
    }
}

@Composable
private fun CleanupRuleCard(
    rule: LyricsCleanupRule,
    scopeLabel: String,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onToggleEnabled: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
) {
    val actionLabel = stringResource(
        id = when (rule.action) {
            LyricsCleanupAction.REMOVE -> R.string.lyrics_cleanup_action_remove
            LyricsCleanupAction.EXTRACT -> R.string.lyrics_cleanup_action_extract
        }
    )
    val fieldLabel = stringResource(
        id = when (rule.field) {
            LyricsCleanupField.ARTIST -> R.string.lyrics_cleanup_field_artist
            LyricsCleanupField.TITLE -> R.string.lyrics_cleanup_field_title
        }
    )

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (rule.isEnabled) {
                MaterialTheme.colorScheme.surface
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
            }
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = rule.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "$scopeLabel · $actionLabel · $fieldLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Switch(
                    checked = rule.isEnabled,
                    onCheckedChange = onToggleEnabled
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = rule.pattern,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider()
            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onMoveUp,
                        enabled = canMoveUp
                    ) {
                        Icon(Icons.Default.KeyboardArrowUp, contentDescription = stringResource(R.string.lyrics_cleanup_rule_move_up))
                    }
                    IconButton(
                        onClick = onMoveDown,
                        enabled = canMoveDown
                    ) {
                        Icon(Icons.Default.KeyboardArrowDown, contentDescription = stringResource(R.string.lyrics_cleanup_rule_move_down))
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onEdit) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Edit, contentDescription = null)
                            Spacer(modifier = Modifier.size(4.dp))
                            Text(stringResource(R.string.lyrics_cleanup_rule_edit))
                        }
                    }
                    TextButton(onClick = onDelete) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Delete, contentDescription = null)
                            Spacer(modifier = Modifier.size(4.dp))
                            Text(stringResource(R.string.delete))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LyricsCleanupRuleEditorDialog(
    rule: LyricsCleanupRule,
    bridgedApps: List<BridgedApp>,
    appNamesByPackage: Map<String, String>,
    lockedPackageName: String?,
    onDismiss: () -> Unit,
    onSave: (LyricsCleanupRule) -> Unit,
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    var name by remember(rule.id) { mutableStateOf(rule.name) }
    var pattern by remember(rule.id) { mutableStateOf(rule.pattern) }
    var field by remember(rule.id) { mutableStateOf(rule.field) }
    var action by remember(rule.id) { mutableStateOf(rule.action) }
    var packageName by remember(rule.id) { mutableStateOf(lockedPackageName ?: rule.packageName) }
    var enabled by remember(rule.id) { mutableStateOf(rule.isEnabled) }
    var appMenuExpanded by remember { mutableStateOf(false) }
    var actionMenuExpanded by remember { mutableStateOf(false) }
    var fieldMenuExpanded by remember { mutableStateOf(false) }

    val allAppsLabel = stringResource(R.string.lyrics_cleanup_app_all)
    val appOptions = remember(bridgedApps, packageName, appNamesByPackage, allAppsLabel) {
        buildList<Pair<String?, String>> {
            add(null to allAppsLabel)
            val seen = mutableSetOf<String>()
            bridgedApps.forEach { app ->
                if (seen.add(app.packageName)) {
                    val label = if (app.appName != app.packageName) {
                        "${app.appName} (${app.packageName})"
                    } else {
                        app.packageName
                    }
                    add(app.packageName to label)
                }
            }
            val currentPkg = packageName?.trim().orEmpty()
            if (currentPkg.isNotEmpty() && seen.add(currentPkg)) {
                val label = appNamesByPackage[currentPkg]?.takeIf { it != currentPkg }
                    ?.let { "$it ($currentPkg)" } ?: currentPkg
                add(currentPkg to label)
            }
        }
    }

    val extractGroupErrorText = stringResource(R.string.lyrics_cleanup_rule_extract_group_error)
    val regexError = remember(pattern, action, extractGroupErrorText) {
        val syntaxError = runCatching { Pattern.compile(pattern) }.exceptionOrNull()?.message
        when {
            syntaxError != null -> syntaxError
            action == LyricsCleanupAction.EXTRACT &&
                pattern.isNotBlank() &&
                !LyricsCleanupManager.hasExtractNamedGroup(pattern) -> extractGroupErrorText
            else -> null
        }
    }
    val canSave = name.isNotBlank() && pattern.isNotBlank() && regexError == null
    val aiPrompt = stringResource(
        id = when (action) {
            LyricsCleanupAction.REMOVE -> R.string.lyrics_cleanup_ai_prompt_text
            LyricsCleanupAction.EXTRACT -> R.string.lyrics_cleanup_extract_ai_prompt_text
        }
    )

    val selectedAppLabel = appOptions.firstOrNull { it.first == packageName }?.second ?: allAppsLabel

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.lyrics_cleanup_rule_edit_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.lyrics_cleanup_rule_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (lockedPackageName != null) {
                    OutlinedTextField(
                        value = selectedAppLabel,
                        onValueChange = {},
                        readOnly = true,
                        enabled = false,
                        label = { Text(stringResource(R.string.lyrics_cleanup_rule_app)) },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    ExposedDropdownMenuBox(
                        expanded = appMenuExpanded,
                        onExpandedChange = { appMenuExpanded = !appMenuExpanded }
                    ) {
                        OutlinedTextField(
                            value = selectedAppLabel,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text(stringResource(R.string.lyrics_cleanup_rule_app)) },
                            trailingIcon = {
                                ExposedDropdownMenuDefaults.TrailingIcon(expanded = appMenuExpanded)
                            },
                            modifier = Modifier
                                .menuAnchor()
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = appMenuExpanded,
                            onDismissRequest = { appMenuExpanded = false }
                        ) {
                            appOptions.forEach { (pkg, label) ->
                                DropdownMenuItem(
                                    text = { Text(label) },
                                    onClick = {
                                        packageName = pkg
                                        appMenuExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }

                ExposedDropdownMenuBox(
                    expanded = actionMenuExpanded,
                    onExpandedChange = { actionMenuExpanded = !actionMenuExpanded }
                ) {
                    OutlinedTextField(
                        value = stringResource(
                            id = when (action) {
                                LyricsCleanupAction.REMOVE -> R.string.lyrics_cleanup_action_remove
                                LyricsCleanupAction.EXTRACT -> R.string.lyrics_cleanup_action_extract
                            }
                        ),
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(stringResource(R.string.lyrics_cleanup_rule_action)) },
                        trailingIcon = {
                            ExposedDropdownMenuDefaults.TrailingIcon(expanded = actionMenuExpanded)
                        },
                        modifier = Modifier
                            .menuAnchor()
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = actionMenuExpanded,
                        onDismissRequest = { actionMenuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.lyrics_cleanup_action_remove)) },
                            onClick = {
                                action = LyricsCleanupAction.REMOVE
                                actionMenuExpanded = false
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.lyrics_cleanup_action_extract)) },
                            onClick = {
                                action = LyricsCleanupAction.EXTRACT
                                actionMenuExpanded = false
                            }
                        )
                    }
                }

                ExposedDropdownMenuBox(
                    expanded = fieldMenuExpanded,
                    onExpandedChange = { fieldMenuExpanded = !fieldMenuExpanded }
                ) {
                    OutlinedTextField(
                        value = stringResource(
                            id = when (field) {
                                LyricsCleanupField.ARTIST -> R.string.lyrics_cleanup_field_artist
                                LyricsCleanupField.TITLE -> R.string.lyrics_cleanup_field_title
                            }
                        ),
                        onValueChange = {},
                        readOnly = true,
                        label = {
                            Text(
                                stringResource(
                                    id = if (action == LyricsCleanupAction.EXTRACT) {
                                        R.string.lyrics_cleanup_rule_source_field
                                    } else {
                                        R.string.lyrics_cleanup_rule_field
                                    }
                                )
                            )
                        },
                        trailingIcon = {
                            ExposedDropdownMenuDefaults.TrailingIcon(expanded = fieldMenuExpanded)
                        },
                        modifier = Modifier
                            .menuAnchor()
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = fieldMenuExpanded,
                        onDismissRequest = { fieldMenuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.lyrics_cleanup_field_artist)) },
                            onClick = {
                                field = LyricsCleanupField.ARTIST
                                fieldMenuExpanded = false
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.lyrics_cleanup_field_title)) },
                            onClick = {
                                field = LyricsCleanupField.TITLE
                                fieldMenuExpanded = false
                            }
                        )
                    }
                }

                OutlinedTextField(
                    value = pattern,
                    onValueChange = { pattern = it },
                    label = { Text(stringResource(R.string.lyrics_cleanup_rule_pattern)) },
                    supportingText = {
                        Text(
                            stringResource(
                                id = if (action == LyricsCleanupAction.EXTRACT) {
                                    R.string.lyrics_cleanup_rule_extract_pattern_hint
                                } else {
                                    R.string.lyrics_cleanup_rule_pattern_hint
                                }
                            )
                        )
                    },
                    isError = regexError != null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.lyrics_cleanup_ai_prompt_help),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = {
                            clipboardManager.setText(AnnotatedString(aiPrompt))
                            Toast.makeText(
                                context,
                                context.getString(R.string.lyrics_cleanup_ai_prompt_copied),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    ) {
                        Text(stringResource(R.string.lyrics_cleanup_ai_prompt_copy))
                    }
                }

                if (regexError != null) {
                    Text(
                        text = regexError,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(stringResource(R.string.lyrics_cleanup_rule_enabled))
                    Switch(
                        checked = enabled,
                        onCheckedChange = { enabled = it }
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        rule.copy(
                            name = name.trim(),
                            field = field,
                            action = action,
                            pattern = pattern.trim(),
                            isEnabled = enabled,
                            packageName = packageName?.trim()?.takeIf { it.isNotEmpty() }
                        )
                    )
                },
                enabled = canSave
            ) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}
