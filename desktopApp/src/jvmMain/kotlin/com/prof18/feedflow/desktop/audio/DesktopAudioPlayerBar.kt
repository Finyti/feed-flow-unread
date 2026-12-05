@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.prof18.feedflow.desktop.audio

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Forward10
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Replay10
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupProperties
import com.prof18.feedflow.core.model.AudioPlaybackSpeedLimits
import com.prof18.feedflow.core.model.TtsPackInstallState
import com.prof18.feedflow.desktop.ui.LocalFeedFlowStrings
import com.prof18.feedflow.shared.domain.tts.TtsModelCatalog
import com.prof18.feedflow.shared.presentation.AudioSettingsViewModel
import org.jetbrains.jewel.foundation.theme.JewelTheme
import org.jetbrains.jewel.ui.component.CircularProgressIndicator
import org.jetbrains.jewel.ui.component.DefaultButton
import org.jetbrains.jewel.ui.component.Icon
import org.jetbrains.jewel.ui.component.IconButton
import org.jetbrains.jewel.ui.component.OutlinedButton
import org.jetbrains.jewel.ui.component.PopupContainer
import org.jetbrains.jewel.ui.component.Slider
import org.jetbrains.jewel.ui.component.Text
import org.jetbrains.jewel.ui.component.Tooltip
import org.koin.compose.viewmodel.koinViewModel
import java.text.NumberFormat
import kotlin.math.abs

private const val SKIP_DELTA_MS = 15_000L
private const val MILLIS_PER_SECOND = 1_000L
private const val SECONDS_PER_MINUTE = 60L
private const val SPEED_MATCH_EPSILON = 0.02f

@Composable
internal fun DesktopAudioPlayerBar(
    state: DesktopAudioPlaybackState,
    onTogglePlayback: () -> Unit,
    onSeek: (Long) -> Unit,
    onSkipBy: (Long) -> Unit,
    onSpeedChange: (Float) -> Unit,
    onVoiceOrPackChanged: () -> Unit,
    onRetry: () -> Unit,
    onOpenAudioSettings: (() -> Unit)?,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalFeedFlowStrings.current
    var showQuickPopover by remember { mutableStateOf(false) }

    AnimatedVisibility(
        visible = state.isVisible,
        enter = expandVertically(),
        exit = shrinkVertically(),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(JewelTheme.globalColors.panelBackground),
        ) {
            Box(
                Modifier.fillMaxWidth().height(1.dp)
                    .background(JewelTheme.globalColors.borders.normal.copy(alpha = 0.25f)),
            )

            if (state.needsPackDownload) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        painter = rememberVectorPainter(Icons.Outlined.Headphones),
                        contentDescription = null,
                        tint = JewelTheme.globalColors.text.info,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = strings.settingsAudioNoPackInstalled,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (onOpenAudioSettings != null) {
                        DefaultButton(onClick = onOpenAudioSettings) {
                            Text(strings.settingsAudioOpenSettings)
                        }
                    }
                    IconButton(onClick = onClose, modifier = Modifier.size(28.dp)) {
                        Icon(
                            painter = rememberVectorPainter(Icons.Outlined.Close),
                            contentDescription = strings.audioClosePlayer,
                            tint = JewelTheme.globalColors.text.normal,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Tooltip(tooltip = { Text(strings.audioSkipBackward) }) {
                        IconButton(
                            onClick = { onSkipBy(-SKIP_DELTA_MS) },
                            enabled = state.canSeek,
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(
                                painter = rememberVectorPainter(Icons.Outlined.Replay10),
                                contentDescription = strings.audioSkipBackward,
                                tint = JewelTheme.globalColors.text.normal,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    Tooltip(tooltip = { Text(if (state.isPlaying) strings.audioPause else strings.audioPlay) }) {
                        IconButton(
                            onClick = onTogglePlayback,
                            modifier = Modifier.size(30.dp),
                        ) {
                            if (state.isPreparingSpeech && state.preparedSegments == 0) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp))
                            } else {
                                Icon(
                                    painter = rememberVectorPainter(
                                        if (state.isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                                    ),
                                    contentDescription = if (state.isPlaying) strings.audioPause else strings.audioPlay,
                                    tint = JewelTheme.globalColors.text.normal,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }

                    Tooltip(tooltip = { Text(strings.audioSkipForward) }) {
                        IconButton(
                            onClick = { onSkipBy(SKIP_DELTA_MS) },
                            enabled = state.canSeek,
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(
                                painter = rememberVectorPainter(Icons.Outlined.Forward10),
                                contentDescription = strings.audioSkipForward,
                                tint = JewelTheme.globalColors.text.normal,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    Text(
                        text = formatDesktopAudioTime(state.positionMs),
                        color = JewelTheme.globalColors.text.info,
                    )

                    Slider(
                        value = state.positionMs.toFloat(),
                        onValueChange = { onSeek(it.toLong()) },
                        valueRange = 0f..state.durationMs.coerceAtLeast(1L).toFloat(),
                        enabled = state.canSeek,
                        modifier = Modifier.weight(1f),
                    )

                    Text(
                        text = formatDesktopAudioTime(state.durationMs),
                        color = JewelTheme.globalColors.text.info,
                    )

                    if (state.isPreparingSpeech) {
                        val prepLabel = if (state.totalSegments > 0) {
                            strings.readerModeTtsPreparingProgress(state.preparedSegments, state.totalSegments)
                        } else {
                            strings.readerModeTtsPreparing
                        }
                        Text(
                            text = prepLabel,
                            color = JewelTheme.globalColors.text.info,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 170.dp),
                        )
                    } else if (state.failed) {
                        OutlinedButton(onClick = onRetry) {
                            Text(strings.retryButton)
                        }
                    }

                    Box {
                        OutlinedButton(onClick = { showQuickPopover = true }) {
                            Text(formatDesktopSpeed(state.playbackSpeed))
                        }
                        if (showQuickPopover) {
                            DesktopAudioQuickPopover(
                                currentSpeed = state.playbackSpeed,
                                onSpeedChange = onSpeedChange,
                                onVoiceOrPackChanged = onVoiceOrPackChanged,
                                onOpenAudioSettings = onOpenAudioSettings,
                                onDismiss = { showQuickPopover = false },
                            )
                        }
                    }

                    Tooltip(tooltip = { Text(strings.audioQuickSettings) }) {
                        IconButton(
                            onClick = { showQuickPopover = true },
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(
                                painter = rememberVectorPainter(Icons.Outlined.Tune),
                                contentDescription = strings.audioQuickSettings,
                                tint = JewelTheme.globalColors.text.normal,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }

                    Tooltip(tooltip = { Text(strings.audioClosePlayer) }) {
                        IconButton(
                            onClick = onClose,
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(
                                painter = rememberVectorPainter(Icons.Outlined.Close),
                                contentDescription = strings.audioClosePlayer,
                                tint = JewelTheme.globalColors.text.normal,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopAudioQuickPopover(
    currentSpeed: Float,
    onSpeedChange: (Float) -> Unit,
    onVoiceOrPackChanged: () -> Unit,
    onOpenAudioSettings: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val strings = LocalFeedFlowStrings.current
    val audioViewModel = koinViewModel<AudioSettingsViewModel>()
    val uiState by audioViewModel.state.collectAsState()

    PopupContainer(
        onDismissRequest = { onDismiss() },
        horizontalAlignment = Alignment.End,
        popupProperties = PopupProperties(focusable = true),
    ) {
        Column(
            modifier = Modifier
                .width(340.dp)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(strings.audioPlaybackSpeed)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                IconButton(
                    onClick = { onSpeedChange(currentSpeed - AudioPlaybackSpeedLimits.STEP) },
                    enabled = currentSpeed > AudioPlaybackSpeedLimits.MIN + SPEED_MATCH_EPSILON,
                    modifier = Modifier.size(26.dp),
                ) {
                    Icon(
                        painter = rememberVectorPainter(Icons.Outlined.Remove),
                        contentDescription = strings.audioSpeedDecrease,
                        modifier = Modifier.size(16.dp),
                    )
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
                    modifier = Modifier.size(26.dp),
                ) {
                    Icon(
                        painter = rememberVectorPainter(Icons.Outlined.Add),
                        contentDescription = strings.audioSpeedIncrease,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Text(formatDesktopSpeed(currentSpeed))
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                AudioPlaybackSpeedLimits.PRESETS.forEach { preset ->
                    val isSelected = abs(currentSpeed - preset) < SPEED_MATCH_EPSILON
                    if (isSelected) {
                        DefaultButton(onClick = { onSpeedChange(preset) }) {
                            Text(formatDesktopSpeed(preset))
                        }
                    } else {
                        OutlinedButton(onClick = { onSpeedChange(preset) }) {
                            Text(formatDesktopSpeed(preset))
                        }
                    }
                }
            }

            val installedPacks = uiState.packs.filter {
                uiState.packStates[it.id] is TtsPackInstallState.Installed
            }
            if (installedPacks.isNotEmpty()) {
                val activePack = TtsModelCatalog.findPack(uiState.settings.selectedPackId)
                    ?.takeIf { uiState.packStates[it.id] is TtsPackInstallState.Installed }
                    ?: installedPacks.first()

                Text(strings.settingsAudioVoiceLabel)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    activePack.voices.take(MAX_QUICK_VOICES).forEach { voice ->
                        val selected = voice.id == uiState.settings.selectedVoiceId
                        if (selected) {
                            DefaultButton(
                                onClick = {
                                    audioViewModel.selectVoice(voice.id)
                                    onVoiceOrPackChanged()
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(voice.name)
                            }
                        } else {
                            OutlinedButton(
                                onClick = {
                                    audioViewModel.selectVoice(voice.id)
                                    onVoiceOrPackChanged()
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(voice.name)
                            }
                        }
                    }
                }
            }

            if (onOpenAudioSettings != null) {
                OutlinedButton(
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

internal fun formatDesktopSpeed(rate: Float): String = NumberFormat.getNumberInstance().run {
    maximumFractionDigits = 2
    minimumFractionDigits = 0
    "${format(rate)}×"
}

private fun formatDesktopAudioTime(milliseconds: Long): String {
    val seconds = milliseconds.coerceAtLeast(0L) / MILLIS_PER_SECOND
    val minutes = seconds / SECONDS_PER_MINUTE
    return "$minutes:${(seconds % SECONDS_PER_MINUTE).toString().padStart(2, '0')}"
}

private const val MAX_QUICK_VOICES = 6
