package com.prof18.feedflow.shared.domain.tts

import com.prof18.feedflow.core.model.TtsModelPack
import com.prof18.feedflow.core.model.TtsPackInstallState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class NoOpTtsModelManager : TtsModelManager {
    private val mutablePackStates = MutableStateFlow<Map<String, TtsPackInstallState>>(emptyMap())
    override val packStates: StateFlow<Map<String, TtsPackInstallState>> = mutablePackStates.asStateFlow()

    override fun getInstalledPackDirectory(packId: String): String? = null
    override fun downloadPack(pack: TtsModelPack) = Unit
    override fun cancelDownload(packId: String) = Unit
    override suspend fun deletePack(packId: String) = Unit
    override fun refreshInstalledStates() = Unit
}
