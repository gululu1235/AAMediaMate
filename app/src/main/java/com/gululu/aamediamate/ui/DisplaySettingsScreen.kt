package com.gululu.aamediamate.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gululu.aamediamate.LyricsArtworkRenderer
import com.gululu.aamediamate.MediaBridgeSessionManager
import com.gululu.aamediamate.MediaInformationRetriever
import com.gululu.aamediamate.R
import com.gululu.aamediamate.SettingsManager
import com.gululu.aamediamate.lyrics.LyricLine

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DisplaySettingsScreen(onBack: () -> Unit) {
    BackHandler {
        onBack()
    }

    val context = LocalContext.current
    var combineAppIconAndAlbumArt by remember { mutableStateOf(SettingsManager.getCombineAppIconAndAlbumArt(context)) }
    var showAlbumName by remember { mutableStateOf(SettingsManager.getShowAlbumName(context)) }
    var showNextLyricLine by remember { mutableStateOf(SettingsManager.getShowNextLyricLine(context)) }
    var lyricsArtworkMode by remember { mutableStateOf(SettingsManager.getLyricsArtworkMode(context)) }
    var lyricsTextScale by remember { mutableStateOf(SettingsManager.getLyricsArtworkTextScale(context)) }
    var lyricsSafeWidth by remember { mutableStateOf(SettingsManager.getLyricsArtworkSafeWidth(context)) }
    var lyricsLinesBefore by remember {
        mutableStateOf(SettingsManager.getLyricsArtworkLinesBefore(context).toFloat())
    }
    var lyricsLinesAfter by remember {
        mutableStateOf(SettingsManager.getLyricsArtworkLinesAfter(context).toFloat())
    }
    var showSourceApp by remember { mutableStateOf(SettingsManager.getShowSourceApp(context)) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(id = R.string.display_settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(id = R.string.back)
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Combine App Icon & Album Art Toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(id = R.string.combine_app_icon_and_album_art_title),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = stringResource(id = R.string.combine_app_icon_and_album_art_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = combineAppIconAndAlbumArt,
                    onCheckedChange = {
                        combineAppIconAndAlbumArt = it
                        SettingsManager.setCombineAppIconAndAlbumArt(context, it)
                        MediaBridgeSessionManager.refreshCurrentSession(forceLyricsResync = true)
                    }
                )
            }

            HorizontalDivider()

            // Show Album Name Toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(id = R.string.show_album_name_title),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = stringResource(id = R.string.show_album_name_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = showAlbumName,
                    onCheckedChange = {
                        showAlbumName = it
                        SettingsManager.setShowAlbumName(context, it)
                        MediaBridgeSessionManager.refreshCurrentSession(forceLyricsResync = true)
                    }
                )
            }

            HorizontalDivider()

            // Show Source App Toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(id = R.string.show_source_app_title),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = stringResource(id = R.string.show_source_app_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = showSourceApp,
                    onCheckedChange = {
                        showSourceApp = it
                        SettingsManager.setShowSourceApp(context, it)
                        MediaBridgeSessionManager.refreshCurrentSession(forceLyricsResync = true)
                    }
                )
            }

            HorizontalDivider()

            // Show Next Lyric Line Toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(id = R.string.show_next_lyric_line_title),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = stringResource(id = R.string.show_next_lyric_line_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = showNextLyricLine,
                    onCheckedChange = {
                        showNextLyricLine = it
                        SettingsManager.setShowNextLyricLine(context, it)
                        MediaBridgeSessionManager.refreshCurrentSession(forceLyricsResync = true)
                    }
                )
            }

            HorizontalDivider()

            // Spotify-style Lyrics in Artwork Toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(id = R.string.lyrics_artwork_mode_title),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = stringResource(id = R.string.lyrics_artwork_mode_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = lyricsArtworkMode,
                    onCheckedChange = {
                        lyricsArtworkMode = it
                        SettingsManager.setLyricsArtworkMode(context, it)
                        MediaBridgeSessionManager.refreshCurrentSession(forceLyricsResync = true)
                    }
                )
            }

            if (lyricsArtworkMode) {
                HorizontalDivider()

                Text(
                    text = stringResource(id = R.string.lyrics_artwork_tuning_title),
                    style = MaterialTheme.typography.titleMedium
                )

                val previewArt: Bitmap? = remember {
                    MediaInformationRetriever.refreshCurrentMediaInfo(context)?.albumArt
                }
                val previewLyrics = remember {
                    listOf(
                        LyricLine(0f, "Soft light through the window pane"),
                        LyricLine(3f, "Spinning slow in the midnight rain"),
                        LyricLine(6f, "Every word feels brand new tonight"),
                        LyricLine(9f, "Dancing underneath the neon light"),
                        LyricLine(12f, "Hold on till the morning comes")
                    )
                }
                val previewBitmap = remember(
                    previewArt,
                    lyricsTextScale,
                    lyricsSafeWidth,
                    lyricsLinesBefore,
                    lyricsLinesAfter
                ) {
                    LyricsArtworkRenderer.render(
                        lyrics = previewLyrics,
                        currentIndex = 2,
                        albumArt = previewArt,
                        lineStartedAtMs = 0L,
                        playbackSpeed = 1f,
                        textScale = lyricsTextScale,
                        safeWidthRatio = lyricsSafeWidth,
                        linesBefore = lyricsLinesBefore.toInt(),
                        linesAfter = lyricsLinesAfter.toInt()
                    )
                }
                Image(
                    bitmap = previewBitmap.asImageBitmap(),
                    contentDescription = "Lyrics artwork preview",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(16.dp))
                )

                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = stringResource(id = R.string.lyrics_artwork_text_scale_title) +
                            " (${(lyricsTextScale * 10).toInt() / 10f}x)",
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Slider(
                        value = lyricsTextScale,
                        onValueChange = {
                            lyricsTextScale = it
                            SettingsManager.setLyricsArtworkTextScale(context, it)
                        },
                        onValueChangeFinished = {
                            MediaBridgeSessionManager.refreshCurrentSession(forceLyricsResync = true)
                        },
                        valueRange = 0.6f..1.6f,
                        steps = 5
                    )
                }

                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = stringResource(id = R.string.lyrics_artwork_safe_width_title) +
                            " (${(lyricsSafeWidth * 100).toInt()}%)",
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Slider(
                        value = lyricsSafeWidth,
                        onValueChange = {
                            lyricsSafeWidth = it
                            SettingsManager.setLyricsArtworkSafeWidth(context, it)
                        },
                        onValueChangeFinished = {
                            MediaBridgeSessionManager.refreshCurrentSession(forceLyricsResync = true)
                        },
                        valueRange = 0.4f..0.9f,
                        steps = 5
                    )
                }

                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = stringResource(id = R.string.lyrics_artwork_lines_before_title) +
                            " (${lyricsLinesBefore.toInt()})",
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Slider(
                        value = lyricsLinesBefore,
                        onValueChange = {
                            lyricsLinesBefore = it
                            SettingsManager.setLyricsArtworkLinesBefore(context, it.toInt())
                        },
                        onValueChangeFinished = {
                            MediaBridgeSessionManager.refreshCurrentSession(forceLyricsResync = true)
                        },
                        valueRange = 0f..3f,
                        steps = 3
                    )
                }

                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = stringResource(id = R.string.lyrics_artwork_lines_after_title) +
                            " (${lyricsLinesAfter.toInt()})",
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Slider(
                        value = lyricsLinesAfter,
                        onValueChange = {
                            lyricsLinesAfter = it
                            SettingsManager.setLyricsArtworkLinesAfter(context, it.toInt())
                        },
                        onValueChangeFinished = {
                            MediaBridgeSessionManager.refreshCurrentSession(forceLyricsResync = true)
                        },
                        valueRange = 0f..3f,
                        steps = 3
                    )
                }
            }
        }
    }
}
