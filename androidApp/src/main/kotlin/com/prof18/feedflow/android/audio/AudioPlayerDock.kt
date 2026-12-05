package com.prof18.feedflow.android.audio

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.prof18.feedflow.android.ui.utils.LocalFeedFlowStrings
import com.prof18.feedflow.android.ui.utils.exposeTestTagsAsResourceIds
import com.prof18.feedflow.core.model.AudioPlaybackSpeedLimits
import com.prof18.feedflow.core.model.TtsEngineType
import com.prof18.feedflow.core.model.TtsPackInstallState
import com.prof18.feedflow.shared.domain.tts.TtsModelCatalog
import com.prof18.feedflow.shared.presentation.AudioSettingsViewModel
import org.koin.compose.viewmodel.koinViewModel
import java.text.NumberFormat
import kotlin.math.abs

private const val SKIP_DELTA_MS = 15_000L
private const val MILLIS_PER_SECOND = 1000
private const val SECONDS_PER_MINUTE = 60
private const val SPEED_MATCH_EPSILON = 0.02f

@Suppress("CyclomaticComplexMethod")
@Composable
internal fun AudioPlayerDock(
    state: AudioPlaybackState,
    onToggle: () -> Unit,
    onClose: () -> Unit,
    onSeek: (Long) -> Unit,
    onSkipBy: (Long) -> Unit = {},
    onPlaybackSpeedChange: (AudioPlaybackSpeed) -> Unit = {},
    onPlaybackSpeedRateChange: (Float) -> Unit = { rate ->
        val nearest = AudioPlaybackSpeed.entries.minByOrNull { abs(it.rate - rate) } ?: AudioPlaybackSpeed.NORMAL
        onPlaybackSpeedChange(nearest)
    },
    onVoiceOrEngineChanged: () -> Unit = {},
    onOpenAudioSettings: (() -> Unit)? = null,
    onOpenEpisode: ((AudioEpisode) -> Unit)?,
    onOpenExternal: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val episode = state.episode ?: return
    val strings = LocalFeedFlowStrings.current
    var seekPosition by remember(episode.playbackId) { mutableStateOf<Float?>(null) }
    var showQuickSettingsSheet by remember { mutableStateOf(false) }

    Column(modifier = modifier.testTag("audio_player")) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(44.dp).clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            ) {
                Icon(Icons.Default.Headphones, null, tint = MaterialTheme.colorScheme.primary)
                episode.artworkUrl?.let { artwork ->
                    AsyncImage(
                        model = artwork,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(44.dp),
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f).then(
                    if (onOpenEpisode != null) {
                        Modifier.testTag("audio_dock_return_to_episode")
                            .clickable(onClickLabel = strings.audioReturnToEpisode) { onOpenEpisode(episode) }
                    } else {
                        Modifier
                    },
                ).padding(horizontal = 12.dp),
            ) {
                Text(
                    text = episode.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.testTag("audio_player_title"),
                )
                episode.feedName?.let { feed ->
                    Text(
                        text = feed,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (state.isLoading || state.isPreparingSpeech) {
                    val statusText = when {
                        state.isPreparingSpeech && state.totalSegments > 0 ->
                            strings.readerModeTtsPreparingProgress(state.preparedSegments, state.totalSegments)
                        state.isPreparingSpeech -> strings.readerModeTtsPreparing
                        else -> strings.audioLoading
                    }
                    Text(statusText, style = MaterialTheme.typography.labelSmall)
                }
            }
            if (state.canSeek) {
                IconButton(
                    onClick = { onSkipBy(-SKIP_DELTA_MS) },
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(Icons.Default.Replay10, contentDescription = strings.audioSkipBackward)
                }
            }
            IconButton(
                onClick = onToggle,
                modifier = Modifier
                    .testTag(if (state.isPlaying) "audio_pause" else "audio_play")
                    .semantics {
                        contentDescription = if (state.isPlaying) strings.audioPause else strings.audioPlay
                    },
            ) {
                if (state.isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(
                        imageVector = if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (state.isPlaying) strings.audioPause else strings.audioPlay,
                    )
                }
            }
            if (state.canSeek) {
                IconButton(
                    onClick = { onSkipBy(SKIP_DELTA_MS) },
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(Icons.Default.Forward10, contentDescription = strings.audioSkipForward)
                }
            }
            IconButton(onClick = onClose, modifier = Modifier.testTag("audio_close_player")) {
                Icon(Icons.Default.Close, strings.audioClosePlayer)
            }
        }
        if (state.failed) {
            AudioFailureRow(episode, onToggle, onOpenExternal)
        }
        Slider(
            value = seekPosition ?: state.positionMs.toFloat(),
            onValueChange = { seekPosition = it },
            onValueChangeFinished = {
                seekPosition?.let { onSeek(it.toLong()) }
                seekPosition = null
            },
            valueRange = 0f..state.durationMs.coerceAtLeast(1).toFloat(),
            enabled = state.canSeek,
            modifier = Modifier.padding(horizontal = 16.dp).testTag("audio_seek")
                .semantics { contentDescription = strings.audioSeek },
        )
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                audioTime(state.positionMs),
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.testTag("audio_position"),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                TextButton(
                    onClick = { showQuickSettingsSheet = true },
                    modifier = Modifier.testTag("audio_speed")
                        .semantics { contentDescription = strings.audioPlaybackSpeed },
                ) {
                    Text(formatSpeedRate(state.playbackSpeedRate))
                }
                IconButton(
                    onClick = { showQuickSettingsSheet = true },
                    modifier = Modifier.size(36.dp).testTag("audio_quick_settings"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Tune,
                        contentDescription = strings.audioQuickSettings,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Text(
                audioTime(state.durationMs),
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.testTag("audio_duration"),
            )
        }
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
    }

    if (showQuickSettingsSheet) {
        AudioQuickSettingsBottomSheet(
            isSpeech = episode.kind == AudioSourceKind.SPEECH,
            currentSpeed = state.playbackSpeedRate,
            onSpeedChange = onPlaybackSpeedRateChange,
            onVoiceOrEngineChanged = onVoiceOrEngineChanged,
            onOpenAudioSettings = onOpenAudioSettings,
            onDismiss = { showQuickSettingsSheet = false },
        )
    }
}

@Composable
private fun AudioQuickSettingsBottomSheet(
    isSpeech: Boolean,
    currentSpeed: Float,
    onSpeedChange: (Float) -> Unit,
    onVoiceOrEngineChanged: () -> Unit,
    onOpenAudioSettings: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val strings = LocalFeedFlowStrings.current
    val audioViewModel = koinViewModel<AudioSettingsViewModel>()
    val uiState by audioViewModel.state.collectAsState()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        contentWindowInsets = { WindowInsets(0) },
    ) {
        Column(
            modifier = Modifier
                .exposeTestTagsAsResourceIds()
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = strings.audioPlaybackSpeed,
                style = MaterialTheme.typography.titleMedium,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                IconButton(
                    onClick = { onSpeedChange(currentSpeed - AudioPlaybackSpeedLimits.STEP) },
                    enabled = currentSpeed > AudioPlaybackSpeedLimits.MIN + SPEED_MATCH_EPSILON,
                ) {
                    Icon(Icons.Default.Remove, contentDescription = strings.audioSpeedDecrease)
                }
                Slider(
                    value = currentSpeed,
                    onValueChange = onSpeedChange,
                    valueRange = AudioPlaybackSpeedLimits.MIN..AudioPlaybackSpeedLimits.MAX,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = { onSpeedChange(currentSpeed + AudioPlaybackSpeedLimits.STEP) },
                    enabled = currentSpeed < AudioPlaybackSpeedLimits.MAX - SPEED_MATCH_EPSILON,
                ) {
                    Icon(Icons.Default.Add, contentDescription = strings.audioSpeedIncrease)
                }
                Text(
                    text = formatSpeedRate(currentSpeed),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(start = 4.dp),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AudioPlaybackSpeedLimits.PRESETS.forEach { preset ->
                    FilterChip(
                        selected = abs(currentSpeed - preset) < SPEED_MATCH_EPSILON,
                        onClick = { onSpeedChange(preset) },
                        label = { Text(formatSpeedRate(preset)) },
                    )
                }
            }

            if (isSpeech) {
                HorizontalDivider()
                Text(
                    text = strings.settingsAudioEngineTitle,
                    style = MaterialTheme.typography.titleMedium,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = uiState.settings.engine == TtsEngineType.SYSTEM,
                        onClick = {
                            audioViewModel.setEngine(TtsEngineType.SYSTEM)
                            onVoiceOrEngineChanged()
                        },
                        label = { Text(strings.settingsAudioEngineSystem) },
                    )
                    FilterChip(
                        selected = uiState.settings.engine == TtsEngineType.PHONON,
                        onClick = {
                            audioViewModel.setEngine(TtsEngineType.PHONON)
                            onVoiceOrEngineChanged()
                        },
                        label = { Text(strings.settingsAudioEngineNeural) },
                    )
                }

                if (uiState.settings.engine == TtsEngineType.PHONON) {
                    val installedPacks = uiState.packs.filter {
                        uiState.packStates[it.id] is TtsPackInstallState.Installed
                    }
                    if (installedPacks.isEmpty()) {
                        Text(
                            text = strings.settingsAudioNoPackInstalled,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        val activePack = TtsModelCatalog.findPack(uiState.settings.selectedPackId)
                            ?.takeIf { uiState.packStates[it.id] is TtsPackInstallState.Installed }
                            ?: installedPacks.first()
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            installedPacks.forEach { pack ->
                                FilterChip(
                                    selected = pack.id == activePack.id,
                                    onClick = {
                                        audioViewModel.selectPack(pack.id)
                                        onVoiceOrEngineChanged()
                                    },
                                    label = { Text(pack.name) },
                                )
                            }
                        }
                        Text(
                            text = strings.settingsAudioVoiceLabel,
                            style = MaterialTheme.typography.labelLarge,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            activePack.voices.forEach { voice ->
                                FilterChip(
                                    selected = voice.id == uiState.settings.selectedVoiceId,
                                    onClick = {
                                        audioViewModel.selectVoice(voice.id)
                                        onVoiceOrEngineChanged()
                                    },
                                    label = { Text(voice.name) },
                                )
                            }
                        }
                    }
                }
            }

            if (onOpenAudioSettings != null) {
                Spacer(Modifier.height(4.dp))
                TextButton(
                    onClick = {
                        onDismiss()
                        onOpenAudioSettings()
                    },
                    modifier = Modifier.align(Alignment.End),
                ) {
                    Text(strings.settingsAudioOpenSettings)
                }
            }
        }
    }
}

@Composable
private fun AudioFailureRow(
    episode: AudioEpisode,
    onRetry: () -> Unit,
    onOpenExternal: (String) -> Unit,
) {
    val strings = LocalFeedFlowStrings.current
    val isSpeech = episode.kind == AudioSourceKind.SPEECH
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (isSpeech) strings.readerModeTtsError else strings.audioPlaybackFailed,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f),
        )
        if (isSpeech) {
            TextButton(onClick = onRetry) { Text(strings.retryButton) }
        } else {
            TextButton(onClick = { onOpenExternal(episode.url) }) { Text(strings.audioOpenExternal) }
        }
    }
}

internal fun formatSpeedRate(rate: Float): String = NumberFormat.getNumberInstance().run {
    maximumFractionDigits = 2
    minimumFractionDigits = 0
    "${format(rate)}×"
}

private fun audioTime(milliseconds: Long): String {
    val seconds = milliseconds.coerceAtLeast(0) / MILLIS_PER_SECOND
    val minutes = seconds / SECONDS_PER_MINUTE
    return "$minutes:${(seconds % SECONDS_PER_MINUTE).toString().padStart(2, '0')}"
}

internal fun readerAudioDockContent(
    state: AudioPlaybackState,
    player: AndroidAudioPlayer,
    onOpenExternal: (String) -> Unit,
    onOpenEpisode: ((AudioEpisode) -> Unit)? = null,
    onOpenAudioSettings: (() -> Unit)? = null,
): (@Composable () -> Unit)? {
    if (state.episode == null) return null
    return {
        AudioPlayerDock(
            state = state,
            onToggle = player::togglePlayback,
            onClose = player::close,
            onSeek = player::seek,
            onSkipBy = player::skipBy,
            onPlaybackSpeedChange = player::setPlaybackSpeed,
            onPlaybackSpeedRateChange = player::setPlaybackSpeedRate,
            onVoiceOrEngineChanged = player::restartSpeechWithCurrentVoice,
            onOpenAudioSettings = onOpenAudioSettings,
            onOpenEpisode = onOpenEpisode,
            onOpenExternal = onOpenExternal,
        )
    }
}
