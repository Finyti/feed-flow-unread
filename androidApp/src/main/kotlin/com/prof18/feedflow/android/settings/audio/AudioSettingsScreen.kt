package com.prof18.feedflow.android.settings.audio

import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.prof18.feedflow.android.audio.DelegatingSpeechAudioGenerator
import com.prof18.feedflow.android.audio.SystemTtsDiscovery
import com.prof18.feedflow.android.audio.formatSpeedRate
import com.prof18.feedflow.android.ui.settings.SettingsSectionHeader
import com.prof18.feedflow.android.ui.utils.LocalFeedFlowStrings
import com.prof18.feedflow.core.model.AudioPlaybackSpeedLimits
import com.prof18.feedflow.core.model.SystemTtsEngineInfo
import com.prof18.feedflow.core.model.SystemTtsVoiceInfo
import com.prof18.feedflow.core.model.TtsEngineType
import com.prof18.feedflow.core.model.TtsModelPack
import com.prof18.feedflow.core.model.TtsPackInstallState
import com.prof18.feedflow.shared.domain.tts.TtsModelCatalog
import com.prof18.feedflow.shared.presentation.AudioSettingsViewModel
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import kotlin.math.abs

private const val BYTES_PER_MB = 1024.0 * 1024.0
private const val SPEED_EPSILON = 0.02f

@Composable
internal fun AudioSettingsScreen(
    navigateBack: () -> Unit,
) {
    val viewModel = koinViewModel<AudioSettingsViewModel>()
    val speechGenerator = koinInject<DelegatingSpeechAudioGenerator>()
    val uiState by viewModel.state.collectAsState()
    val context = LocalContext.current
    val strings = LocalFeedFlowStrings.current
    val scope = rememberCoroutineScope()

    var systemEngines by remember { mutableStateOf<List<SystemTtsEngineInfo>>(emptyList()) }
    var systemVoices by remember { mutableStateOf<List<SystemTtsVoiceInfo>>(emptyList()) }
    var isPreviewing by remember { mutableStateOf(false) }

    LaunchedEffect(uiState.settings.systemEnginePackage) {
        val (engines, voices) = SystemTtsDiscovery.loadEnginesAndVoices(
            context = context,
            enginePackage = uiState.settings.systemEnginePackage,
        )
        systemEngines = engines
        systemVoices = voices
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(strings.settingsAudio) },
                navigationIcon = {
                    IconButton(onClick = navigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Default.ArrowBack,
                            contentDescription = null,
                        )
                    }
                },
            )
        },
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                SettingsSectionHeader(title = strings.settingsAudioEngineTitle)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    EngineOptionRow(
                        title = strings.settingsAudioEngineNeural,
                        subtitle = strings.settingsAudioEngineNeuralDescription,
                        selected = uiState.settings.engine == TtsEngineType.PHONON,
                        onClick = { viewModel.setEngine(TtsEngineType.PHONON) },
                    )
                    EngineOptionRow(
                        title = strings.settingsAudioEngineSystem,
                        subtitle = strings.settingsAudioEngineSystemDescription,
                        selected = uiState.settings.engine == TtsEngineType.SYSTEM,
                        onClick = { viewModel.setEngine(TtsEngineType.SYSTEM) },
                    )
                }
            }

            if (uiState.settings.engine == TtsEngineType.PHONON) {
                item {
                    SettingsSectionHeader(title = strings.settingsAudioPacksTitle)
                    Text(
                        text = strings.settingsAudioPacksSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                items(uiState.packs, key = { it.id }) { pack ->
                    val installState = uiState.packStates[pack.id] ?: TtsPackInstallState.NotInstalled
                    val isActive = uiState.settings.selectedPackId == pack.id &&
                        installState is TtsPackInstallState.Installed
                    NeuralPackCard(
                        pack = pack,
                        installState = installState,
                        isActive = isActive,
                        onDownload = { viewModel.downloadPack(pack) },
                        onCancel = { viewModel.cancelDownload(pack.id) },
                        onSelect = { viewModel.selectPack(pack.id) },
                        onDelete = { viewModel.deletePack(pack.id) },
                    )
                }

                val activePack = TtsModelCatalog.findPack(uiState.settings.selectedPackId)
                    ?.takeIf { uiState.packStates[it.id] is TtsPackInstallState.Installed }
                    ?: uiState.packs.firstOrNull { uiState.packStates[it.id] is TtsPackInstallState.Installed }

                if (activePack != null) {
                    item {
                        SettingsSectionHeader(title = strings.settingsAudioVoiceLabel)
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            activePack.voices.forEach { voice ->
                                FilterChip(
                                    selected = voice.id == uiState.settings.selectedVoiceId,
                                    onClick = { viewModel.selectVoice(voice.id) },
                                    label = { Text(voice.name) },
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            enabled = !isPreviewing,
                            onClick = {
                                scope.launch {
                                    isPreviewing = true
                                    runCatching {
                                        val file = speechGenerator.synthesizeNeuralPreview(
                                            sampleText = strings.settingsAudioVoicePreviewSample,
                                            packId = activePack.id,
                                            voiceId = uiState.settings.selectedVoiceId,
                                        )
                                        SystemTtsDiscovery.playWavFileOnce(file)
                                    }
                                    isPreviewing = false
                                }
                            },
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(strings.settingsAudioVoicePreview, modifier = Modifier.padding(start = 6.dp))
                        }
                    }
                }
            } else {
                item {
                    SettingsSectionHeader(title = strings.settingsAudioSystemEngineLabel)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = uiState.settings.systemEnginePackage == null,
                            onClick = { viewModel.setSystemEngine(null) },
                            label = { Text(strings.settingsAudioSystemEngineDefault) },
                        )
                        systemEngines.forEach { engine ->
                            FilterChip(
                                selected = uiState.settings.systemEnginePackage == engine.packageName,
                                onClick = { viewModel.setSystemEngine(engine.packageName) },
                                label = { Text(engine.label) },
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Text(strings.settingsAudioVoiceLabel, style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = uiState.settings.systemVoiceName == null,
                            onClick = { viewModel.setSystemVoice(null) },
                            label = { Text(strings.settingsAudioVoiceDefault) },
                        )
                        systemVoices.take(MAX_SYSTEM_VOICES_SHOWN).forEach { voice ->
                            FilterChip(
                                selected = uiState.settings.systemVoiceName == voice.name,
                                onClick = { viewModel.setSystemVoice(voice.name) },
                                label = { Text(voice.displayName) },
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                SystemTtsDiscovery.previewSystemVoice(
                                    context = context,
                                    text = strings.settingsAudioVoicePreviewSample,
                                    enginePackage = uiState.settings.systemEnginePackage,
                                    voiceName = uiState.settings.systemVoiceName,
                                    speed = uiState.settings.playbackSpeed,
                                )
                            }
                        },
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(strings.settingsAudioVoicePreview, modifier = Modifier.padding(start = 6.dp))
                    }
                }
            }

            item {
                SettingsSectionHeader(title = strings.settingsAudioSpeedTitle)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    IconButton(
                        onClick = {
                            viewModel.setPlaybackSpeed(uiState.settings.playbackSpeed - AudioPlaybackSpeedLimits.STEP)
                        },
                        enabled = uiState.settings.playbackSpeed > AudioPlaybackSpeedLimits.MIN + SPEED_EPSILON,
                    ) {
                        Icon(Icons.Default.Remove, contentDescription = strings.audioSpeedDecrease)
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
                    ) {
                        Icon(Icons.Default.Add, contentDescription = strings.audioSpeedIncrease)
                    }
                    Text(
                        text = formatSpeedRate(uiState.settings.playbackSpeed),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AudioPlaybackSpeedLimits.PRESETS.forEach { preset ->
                        FilterChip(
                            selected = abs(uiState.settings.playbackSpeed - preset) < SPEED_EPSILON,
                            onClick = { viewModel.setPlaybackSpeed(preset) },
                            label = { Text(formatSpeedRate(preset)) },
                        )
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun EngineOptionRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RadioButton(selected = selected, onClick = onClick)
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleSmall)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun NeuralPackCard(
    pack: TtsModelPack,
    installState: TtsPackInstallState,
    isActive: Boolean,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
) {
    val strings = LocalFeedFlowStrings.current
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (isActive) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = pack.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = pack.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            when (installState) {
                TtsPackInstallState.NotInstalled -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = formatMegabytes(pack.archiveSizeBytes),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(onClick = onDownload) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(strings.settingsAudioPackDownload, modifier = Modifier.padding(start = 6.dp))
                        }
                    }
                }

                is TtsPackInstallState.Downloading -> {
                    LinearProgressIndicator(
                        progress = { installState.progress },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "${(installState.progress * PERCENT_SCALE).toInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                        )
                        TextButton(onClick = onCancel) {
                            Text(strings.settingsAudioPackCancel)
                        }
                    }
                }

                TtsPackInstallState.Extracting -> {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(strings.settingsAudioPackExtracting, style = MaterialTheme.typography.labelSmall)
                }

                is TtsPackInstallState.Installed -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = strings.settingsAudioPackInstalledSize(formatMegabytes(installState.sizeBytes)),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (isActive) {
                                FilterChip(
                                    selected = true,
                                    onClick = {},
                                    label = { Text(strings.settingsAudioPackActive) },
                                )
                            } else {
                                OutlinedButton(onClick = onSelect) {
                                    Text(strings.settingsAudioPackUse)
                                }
                            }
                            IconButton(onClick = onDelete) {
                                Icon(
                                    imageVector = Icons.Default.DeleteOutline,
                                    contentDescription = strings.settingsAudioPackDelete,
                                )
                            }
                        }
                    }
                }

                is TtsPackInstallState.Error -> {
                    Text(
                        text = installState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Button(onClick = onDownload) {
                        Text(strings.retryButton)
                    }
                }
            }
        }
    }
}

private fun formatMegabytes(bytes: Long): String =
    String.format(java.util.Locale.US, "%.0f MB", bytes / BYTES_PER_MB)

private const val PERCENT_SCALE = 100
private const val MAX_SYSTEM_VOICES_SHOWN = 30
