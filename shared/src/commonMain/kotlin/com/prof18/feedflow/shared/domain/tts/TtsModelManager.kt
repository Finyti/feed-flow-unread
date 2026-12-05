package com.prof18.feedflow.shared.domain.tts

import com.prof18.feedflow.core.model.TtsModelPack
import com.prof18.feedflow.core.model.TtsPackInstallState
import kotlinx.coroutines.flow.StateFlow

interface TtsModelManager {
    val packStates: StateFlow<Map<String, TtsPackInstallState>>

    fun getInstalledPackDirectory(packId: String): String?
    fun downloadPack(pack: TtsModelPack)
    fun cancelDownload(packId: String)
    suspend fun deletePack(packId: String)
    fun refreshInstalledStates()
}
