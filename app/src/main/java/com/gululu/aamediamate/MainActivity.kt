@file:OptIn(ExperimentalMaterial3Api::class)
package com.gululu.aamediamate

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.os.LocaleList
import android.provider.Settings
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.gululu.aamediamate.billing.BillingManager
import com.gululu.aamediamate.models.MediaInfo
import com.gululu.aamediamate.localhttp.LocalHttpService
import com.gululu.aamediamate.localhttp.LocalHttpSettings
import com.gululu.aamediamate.localhttp.MediaSourceObserver
import com.gululu.aamediamate.ui.BackupRestoreScreen
import com.gululu.aamediamate.ui.BridgedAppsScreen
import com.gululu.aamediamate.ui.DiagnosticLogsScreen
import com.gululu.aamediamate.ui.DonationScreen
import com.gululu.aamediamate.ui.LyricsCleanupRulesScreen
import com.gululu.aamediamate.ui.LyricsEditorScreen
import com.gululu.aamediamate.ui.LyricsManagerScreen
import com.gululu.aamediamate.ui.LyricsProvidersScreen
import com.gululu.aamediamate.ui.LyricsSettingsScreen
import com.gululu.aamediamate.ui.ManualLyricsSearchScreen
import com.gululu.aamediamate.ui.SettingsScreen
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

val DeepPurpleBackground = Color(0xFF1B1B2F)
val CardBackgroundColor = Color(0xFF2B2B40)
val LeftTextColor = Color(0xFFAAAAAA)
val RightTextColor = Color(0xFFFFFFFF)

class MainActivity : ComponentActivity() {
    private lateinit var billingManager: BillingManager

    override fun attachBaseContext(newBase: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Android 13+: LocaleManager handles locale, no override needed
            super.attachBaseContext(newBase)
            return
        }
        val langCode = SettingsManager.getLanguagePreference(newBase).split("_")
        Log.d("mediaBridge", "$langCode")
        val language = langCode[0]
        val country = if (langCode.size <= 1) "" else langCode[1]
        val context = applyLanguage(newBase, language, country)
        super.attachBaseContext(context)
    }

    override fun onResume() {
        super.onResume()
        if (::billingManager.isInitialized) billingManager.refreshPurchases()
    }

    override fun onDestroy() {
        if (::billingManager.isInitialized) billingManager.close()
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        billingManager = BillingManager(this)
        billingManager.startConnection()

        setContent {
            MediaBridgeApp(billingManager = billingManager)
        }
    }
}

fun hasNotificationAccess(context: Context): Boolean {
    val enabledPackages = Settings.Secure.getString(
        context.contentResolver,
        "enabled_notification_listeners"
    ) ?: return false

    val packageName = context.packageName
    return enabledPackages.contains(packageName)
}

fun openNotificationAccessSettings(context: Context) {
    val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
    intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
    context.startActivity(intent)
}

fun applyLanguage(context: Context, language: String, country: String): Context {
    if (language.isEmpty()) return context

    Log.d("Media Bridge", "Setting locale to $language $country")
    val locale = Locale(language, country)
    Locale.setDefault(locale)

    val config = context.resources.configuration
    config.setLocale(locale)
    return context.createConfigurationContext(config)
}

@Preview
@Composable
fun MediaBridgeApp(billingManager: BillingManager? = null) {
    val context = LocalContext.current

    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showLyricsManager by rememberSaveable { mutableStateOf(false) }
    var showLyricsSettings by rememberSaveable { mutableStateOf(false) }
    var showBridgedApps by rememberSaveable { mutableStateOf(false) }
    var showLyricsProviders by rememberSaveable { mutableStateOf(false) }
    var showLyricsCleanupRules by rememberSaveable { mutableStateOf(false) }
    var cleanupRulesFilterPackage by rememberSaveable { mutableStateOf<String?>(null) }
    var cleanupRulesFilterAppName by rememberSaveable { mutableStateOf<String?>(null) }
    var showDisplaySettings by rememberSaveable { mutableStateOf(false) }
    var showDonationScreen by rememberSaveable { mutableStateOf(false) }
    var showBackupRestore by rememberSaveable { mutableStateOf(false) }
    var showDiagnosticLogs by rememberSaveable { mutableStateOf(false) }
    var showLocalHttpSettings by rememberSaveable { mutableStateOf(false) }
    var selectedLyricsKey by rememberSaveable { mutableStateOf<String?>(null) }
    var manualSearchLyricsKey by rememberSaveable { mutableStateOf<String?>(null) }
    var currentMediaInfo by remember { mutableStateOf<MediaInfo?>(null) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val webStatus by LocalHttpService.status.collectAsState()
    var showWebShortcut by remember(context) { mutableStateOf(LocalHttpSettings.homeShortcutEnabled(context)) }
    var requestingNotifications by rememberSaveable { mutableStateOf(false) }
    val notificationPermission = if (LocalActivityResultRegistryOwner.current != null) {
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            requestingNotifications = false
            if (LocalHttpSettings.homeShortcutEnabled(context)) LocalHttpService.start(context)
        }
    } else null
    fun setWebRunning(running: Boolean) {
        if (!running) {
            LocalHttpService.stop(context)
        } else if (!hasNotificationAccess(context)) {
            openNotificationAccessSettings(context)
        } else if (notificationPermission != null && Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestingNotifications = true
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            LocalHttpService.start(context)
        }
    }

    LaunchedEffect(context, lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val observer = MediaSourceObserver(context, decorateArtwork = true) { info, _ ->
                currentMediaInfo = info
            }
            try {
                observer.start()
                while (isActive) {
                    delay(6000)
                    observer.refreshControllers()
                }
            } finally {
                observer.close()
            }
        }
    }

    DisposableEffect(context) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == LocalHttpSettings.HOME_SHORTCUT_KEY) {
                showWebShortcut = LocalHttpSettings.homeShortcutEnabled(context)
            }
        }
        SettingsManager.addChangeListener(context, listener)
        onDispose { SettingsManager.removeChangeListener(context, listener) }
    }

    when {
        manualSearchLyricsKey != null -> ManualLyricsSearchScreen(
            lyricsKey = manualSearchLyricsKey!!,
            onBack = { manualSearchLyricsKey = null }
        )
        selectedLyricsKey != null -> LyricsEditorScreen(
            lyricsKey = selectedLyricsKey!!,
            onBack = { selectedLyricsKey = null },
            onDeleted = {
                selectedLyricsKey = null
            },
            onManualSearch = { key ->
                manualSearchLyricsKey = key
            }
        )
        showLyricsCleanupRules -> LyricsCleanupRulesScreen(
            filterPackageName = cleanupRulesFilterPackage,
            filterAppName = cleanupRulesFilterAppName,
            onBack = {
                showLyricsCleanupRules = false
                cleanupRulesFilterPackage = null
                cleanupRulesFilterAppName = null
            }
        )
        showBridgedApps -> BridgedAppsScreen(
            onOpenLyricsCleanupRules = { packageName, appName ->
                cleanupRulesFilterPackage = packageName
                cleanupRulesFilterAppName = appName
                showLyricsCleanupRules = true
            },
            onBack = { showBridgedApps = false }
        )
        showLyricsProviders -> LyricsProvidersScreen { showLyricsProviders = false }
        showLyricsSettings -> LyricsSettingsScreen(
            onBack = { showLyricsSettings = false },
            onNavigateToProviders = { showLyricsProviders = true },
            onNavigateToCleanupRules = {
                cleanupRulesFilterPackage = null
                cleanupRulesFilterAppName = null
                showLyricsCleanupRules = true
            }
        )
        showDisplaySettings -> com.gululu.aamediamate.ui.DisplaySettingsScreen { showDisplaySettings = false }
        showDonationScreen -> billingManager?.let { DonationScreen(billingManager = it, onBack = { showDonationScreen = false }) }
        showBackupRestore -> BackupRestoreScreen { showBackupRestore = false }
        showDiagnosticLogs -> DiagnosticLogsScreen { showDiagnosticLogs = false }
        showLocalHttpSettings -> com.gululu.aamediamate.ui.LocalHttpSettingsScreen(
            onBack = { showLocalHttpSettings = false },
            onDiagnostics = { showDiagnosticLogs = true },
            shortcutEnabled = showWebShortcut,
            starting = requestingNotifications,
            onSetRunning = ::setWebRunning
        )
        showSettings -> SettingsScreen(
            onBack = { showSettings = false },
            onNavigateToLyricsSettings = { showLyricsSettings = true },
            onNavigateToBridgedApps = { showBridgedApps = true },
            onNavigateToDisplaySettings = { showDisplaySettings = true },
            onNavigateToDiagnosticLogs = { showDiagnosticLogs = true },
            onNavigateToLocalHttp = { showLocalHttpSettings = true }
        )
        showLyricsManager -> LyricsManagerScreen(
            onBack = { showLyricsManager = false },
            onOpenEditor = { lyricsKey -> selectedLyricsKey = lyricsKey },
            onNavigateToBridgedApps = { showBridgedApps = true }
        )
        else -> MainScreen(
            mediaInfo = currentMediaInfo,
            isLyricsEnabled = SettingsManager.getLyricsEnabled(context),
            onOpenSettings = { showSettings = true },
            onOpenLyricsManager = { showLyricsManager = true },
            onOpenDonation = { showDonationScreen = true },
            onOpenBackupRestore = { showBackupRestore = true },
            webControls = if (showWebShortcut || webStatus.running) {
                {
                    MediaInfoRow(
                        leftText = stringResource(R.string.local_http_title),
                        rightComposable = {
                            TextButton(
                                enabled = !requestingNotifications,
                                onClick = { setWebRunning(!webStatus.running) }
                            ) {
                                Text(stringResource(if (webStatus.running) R.string.local_http_stop else R.string.local_http_start),
                                    color = RightTextColor)
                            }
                        }
                    )
                    if (webStatus.running) {
                        TextButton(onClick = { showLocalHttpSettings = true }) {
                            val label = if (webStatus.pairingCode.isEmpty()) stringResource(R.string.local_http_title)
                                else stringResource(R.string.local_http_pairing_code, webStatus.pairingCode)
                            Text(label, color = RightTextColor)
                        }
                    }
                    webStatus.error?.let { Text(it, color = LeftTextColor) }
                }
            } else null,
            onOpenLyricsEditor = { title, artist ->
                selectedLyricsKey = com.gululu.aamediamate.lyrics.LyricsRepository.keyFor(title, artist)
            },
            onOpenApp = { packageName ->
                val intent = context.packageManager.getLaunchIntentForPackage(packageName)
                if (intent != null) {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                }
            }
        )
    }
}

@Composable
fun MainScreen(
    mediaInfo: MediaInfo?,
    isLyricsEnabled: Boolean,
    onOpenSettings: () -> Unit,
    onOpenLyricsManager: () -> Unit,
    onOpenDonation: () -> Unit,
    onOpenBackupRestore: () -> Unit,
    onOpenLyricsEditor: (String, String) -> Unit,
    onOpenApp: (String) -> Unit,
    webControls: (@Composable () -> Unit)? = null
) {
    val context = LocalContext.current
    var hasPermission by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        hasPermission = hasNotificationAccess(context)
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasPermission = hasNotificationAccess(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    var expanded by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_title), color = RightTextColor) },
                actions = {
                    IconButton(onClick = { expanded = true }) {
                        Icon(Icons.Default.MoreVert, contentDescription = "Menu", tint = RightTextColor)
                    }
                    DropdownMenu(
                        expanded = expanded,
                        onDismissRequest = { expanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(id = R.string.settings)) },
                            onClick = {
                                expanded = false
                                onOpenSettings()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(id = R.string.backup_restore_title)) },
                            onClick = {
                                expanded = false
                                onOpenBackupRestore()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(id = R.string.lyrics_manager)) },
                            onClick = {
                                expanded = false
                                onOpenLyricsManager()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(id = R.string.donate)) },
                            onClick = {
                                expanded = false
                                onOpenDonation()
                            }
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = DeepPurpleBackground
                )
            )
        },
        containerColor = DeepPurpleBackground
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(DeepPurpleBackground)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                verticalArrangement = Arrangement.Top,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (!hasPermission) {
                    NotificationAccessBanner {
                        openNotificationAccessSettings(context)
                    }
                }

                webControls?.invoke()
                Spacer(modifier = Modifier.height(32.dp))

                AlbumArtWithShadow(mediaInfo?.albumArt)

                Spacer(modifier = Modifier.height(32.dp))

                MediaInfoRow(
                    leftText = stringResource(id = R.string.playing_from),
                    rightText = mediaInfo?.appName ?: "--",
                    rightIcon = if (!mediaInfo?.appPackageName.isNullOrEmpty()) Icons.AutoMirrored.Filled.KeyboardArrowRight else null,
                    onClick = {
                        mediaInfo?.let { onOpenApp(it.appPackageName) }
                    }
                )

                MediaInfoRow(
                    leftText = stringResource(id = R.string.currently_playing),
                    rightText = if (mediaInfo != null) "${mediaInfo.title} - ${mediaInfo.artist}" else "--"
                )

                MediaInfoRow(
                    leftText = "",
                    rightComposable = {
                        if (isLyricsEnabled && mediaInfo != null) {
                            Row(
                                modifier = Modifier.clickable {
                                    onOpenLyricsEditor(mediaInfo.title, mediaInfo.artist)
                                },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(id = R.string.edit_current_lyrics),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = RightTextColor
                                )
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = RightTextColor
                                )
                            }
                        } else {
                            Text(
                                text = stringResource(id = R.string.lyrics_not_enabled),
                                style = MaterialTheme.typography.bodyMedium,
                                color = LeftTextColor
                            )
                        }
                    }
                )
            }
        }
    }
}

@Composable
fun MediaInfoRow(
    leftText: String,
    rightText: String = "",
    rightIcon: ImageVector? = null,
    rightComposable: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier),
        colors = CardDefaults.cardColors(containerColor = CardBackgroundColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = leftText,
                style = MaterialTheme.typography.bodyMedium,
                color = LeftTextColor
            )
            if (rightComposable != null) {
                rightComposable()
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = rightText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = RightTextColor,
                        softWrap = true
                    )
                    if (rightIcon != null) {
                        Icon(
                            imageVector = rightIcon,
                            contentDescription = null,
                            tint = RightTextColor
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun AlbumArtWithShadow(albumArtBitmap: Bitmap?) {
    if (albumArtBitmap != null) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(240.dp)
                .shadow(
                    elevation = 24.dp,
                    shape = RoundedCornerShape(16.dp),
                    ambientColor = Color(0x66FFFFFF), // 白色浅阴影
                    spotColor = Color(0x66FFFFFF),
                    clip = false
                )
                .clip(RoundedCornerShape(16.dp))
                .background(Color.Black)
        ) {
            Image(
                bitmap = albumArtBitmap.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(16.dp))
            )
        }
    } else {
        Image(
            painter = painterResource(id = R.drawable.app_icon),
            contentDescription = "App icon",
            modifier = Modifier.size(240.dp)
        )
    }
}

@Composable
fun NotificationAccessBanner(onFixClicked: () -> Unit) {
    Surface(
        color = Color(0xFFFFE0B2),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.message_enable_permission),
                color = Color(0xFF5D4037),
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            TextButton(onClick = onFixClicked) {
                Text(stringResource(R.string.direct_to_settings))
            }
        }
    }
}
