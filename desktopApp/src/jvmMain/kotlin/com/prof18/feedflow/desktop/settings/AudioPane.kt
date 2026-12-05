@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.prof18.feedflow.desktop.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.prof18.feedflow.core.model.AudioPlaybackSpeedLimits
import com.prof18.feedflow.core.model.TtsModelPack
import com.prof18.feedflow.core.model.TtsPackInstallState
import com.prof18.feedflow.desktop.audio.DesktopAudioPlayer
import com.prof18.feedflow.desktop.audio.formatDesktopSpeed
import com.prof18.feedflow.desktop.di.DI
import com.prof18.feedflow.desktop.ui.LocalFeedFlowStrings
import com.prof18.feedflow.shared.domain.tts.TtsModelCatalog
import com.prof18.feedflow.shared.presentation.AudioSettingsViewModel
import org.jetbrains.jewel.foundation.theme.JewelTheme
import org.jetbrains.jewel.ui.component.DefaultButton
import org.jetbrains.jewel.ui.component.HorizontalProgressBar
import org.jetbrains.jewel.ui.component.Icon
import org.jetbrains.jewel.ui.component.IconButton
import org.jetbrains.jewel.ui.component.OutlinedButton
import org.jetbrains.jewel.ui.component.Slider
import org.jetbrains.jewel.ui.component.Text
import org.koin.compose.viewmodel.koinViewModel
import kotlin.math.abs

private const val BYTES_PER_MB = 1024.0 * 1024.0
private const val SPEED_EPSILON = 0.02f
private const val PERCENT_SCALE = 100

@Composable
internal fun AudioPane() {
    val strings = LocalFeedFlowStrings.current
    val viewModel = koinViewModel<AudioSettingsViewModel>()
    val audioPlayer = remember { DI.koin.get<DesktopAudioPlayer>() }
    val uiState by viewModel.state.collectAsState()

    SettingsPage(title = strings.settingsAudio) {
        Text(
            text = strings.settingsAudioPacksSubtitle,
            color = JewelTheme.globalColors.text.info,
        )

        Spacer(Modifier.height(8.dp))
        Text(text = strings.settingsAudioPacksTitle, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            uiState.packs.forEach { pack ->
                val installState = uiState.packStates[pack.id] ?: TtsPackInstallState.NotInstalled
                val isActive = uiState.settings.selectedPackId == pack.id &&
                    installState is TtsPackInstallState.Installed
                DesktopPackCard(
                    pack = pack,
                    installState = installState,
                    isActive = isActive,
                    onDownload = { viewModel.downloadPack(pack) },
                    onCancel = { viewModel.cancelDownload(pack.id) },
                    onSelect = { viewModel.selectPack(pack.id) },
                    onDelete = { viewModel.deletePack(pack.id) },
                )
            }
        }

        val activePack = TtsModelCatalog.findPack(uiState.settings.selectedPackId)
            ?.takeIf { uiState.packStates[it.id] is TtsPackInstallState.Installed }
            ?: uiState.packs.firstOrNull { uiState.packStates[it.id] is TtsPackInstallState.Installed }

        if (activePack != null) {
            Spacer(Modifier.height(16.dp))
            Text(text = strings.settingsAudioVoiceLabel, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                activePack.voices.chunked(VOICE_COLUMNS).forEach { rowVoices ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        rowVoices.forEach { voice ->
                            val selected = voice.id == uiState.settings.selectedVoiceId
                            if (selected) {
                                DefaultButton(
                                    onClick = { viewModel.selectVoice(voice.id) },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(voice.name)
                                }
                            } else {
                                OutlinedButton(
                                    onClick = { viewModel.selectVoice(voice.id) },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(voice.name)
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = {
                    audioPlayer.playVoicePreview(
                        sampleText = strings.settingsAudioVoicePreviewSample,
                        packId = activePack.id,
                        voiceId = uiState.settings.selectedVoiceId,
                    )
                },
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        painter = rememberVectorPainter(Icons.Outlined.PlayArrow),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(strings.settingsAudioVoicePreview)
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Text(text = strings.settingsAudioSpeedTitle, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            IconButton(
                onClick = {
                    viewModel.setPlaybackSpeed(uiState.settings.playbackSpeed - AudioPlaybackSpeedLimits.STEP)
                },
                enabled = uiState.settings.playbackSpeed > AudioPlaybackSpeedLimits.MIN + SPEED_EPSILON,
                modifier = Modifier.size(28.dp),
            ) {
                Icon(
                    painter = rememberVectorPainter(Icons.Outlined.Remove),
                    contentDescription = strings.audioSpeedDecrease,
                    modifier = Modifier.size(16.dp),
                )
            }
            Slider(
                value = uiState.settings.playbackSpeed,
                onValueChange = viewModel::setPlaybackSpeed,
                valueRange = AudioPlaybackSpeedLimits.MIN..AudioPlaybackSpeedLimits.MAX,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = {
                    viewModel.setPlaybackSpeed(uiState.settings.playbackSpeed + AudioPlaybackSpeedLimits.STEP)
                },
                enabled = uiState.settings.playbackSpeed < AudioPlaybackSpeedLimits.MAX - SPEED_EPSILON,
                modifier = Modifier.size(28.dp),
            ) {
                Icon(
                    painter = rememberVectorPainter(Icons.Outlined.Add),
                    contentDescription = strings.audioSpeedIncrease,
                    modifier = Modifier.size(16.dp),
                )
            }
            Text(formatDesktopSpeed(uiState.settings.playbackSpeed))
        }

        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AudioPlaybackSpeedLimits.PRESETS.forEach { preset ->
                val selected = abs(uiState.settings.playbackSpeed - preset) < SPEED_EPSILON
                if (selected) {
                    DefaultButton(onClick = { viewModel.setPlaybackSpeed(preset) }) {
                        Text(formatDesktopSpeed(preset))
                    }
                } else {
                    OutlinedButton(onClick = { viewModel.setPlaybackSpeed(preset) }) {
                        Text(formatDesktopSpeed(preset))
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopPackCard(
    pack: TtsModelPack,
    installState: TtsPackInstallState,
    isActive: Boolean,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
) {
    val strings = LocalFeedFlowStrings.current
    val shape = RoundedCornerShape(8.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, JewelTheme.globalColors.borders.normal.copy(alpha = 0.5f), shape)
            .background(JewelTheme.globalColors.panelBackground, shape)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(text = pack.name, fontWeight = FontWeight.SemiBold)
        Text(text = pack.description, color = JewelTheme.globalColors.text.info)

        when (installState) {
            TtsPackInstallState.NotInstalled -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(formatDesktopMb(pack.archiveSizeBytes), color = JewelTheme.globalColors.text.info)
                    DefaultButton(onClick = onDownload) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                painter = rememberVectorPainter(Icons.Outlined.Download),
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(strings.settingsAudioPackDownload)
                        }
                    }
                }
            }

            is TtsPackInstallState.Downloading -> {
                HorizontalProgressBar(progress = installState.progress, modifier = Modifier.fillMaxWidth())
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("${(installState.progress * PERCENT_SCALE).toInt()}%")
                    OutlinedButton(onClick = onCancel) { Text(strings.settingsAudioPackCancel) }
                }
            }

            TtsPackInstallState.Extracting -> {
                Text(strings.settingsAudioPackExtracting, color = JewelTheme.globalColors.text.info)
            }

            is TtsPackInstallState.Installed -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = strings.settingsAudioPackInstalledSize(formatDesktopMb(installState.sizeBytes)),
                        color = JewelTheme.globalColors.text.info,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (isActive) {
                            DefaultButton(onClick = {}) { Text(strings.settingsAudioPackActive) }
                        } else {
                            OutlinedButton(onClick = onSelect) { Text(strings.settingsAudioPackUse) }
                        }
                        IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                            Icon(
                                painter = rememberVectorPainter(Icons.Outlined.Delete),
                                contentDescription = strings.settingsAudioPackDelete,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }

            is TtsPackInstallState.Error -> {
                Text(text = installState.message, color = JewelTheme.globalColors.text.error)
                DefaultButton(onClick = onDownload) { Text(strings.retryButton) }
            }
        }
    }
}

private fun formatDesktopMb(bytes: Long): String =
    String.format(java.util.Locale.US, "%.0f MB", bytes / BYTES_PER_MB)

private const val VOICE_COLUMNS = 3
