package com.prof18.feedflow.shared.domain.tts

import co.touchlab.kermit.Logger
import com.prof18.feedflow.core.model.TtsModelFile
import com.prof18.feedflow.core.model.TtsModelPack
import com.prof18.feedflow.core.model.TtsPackInstallState
import com.prof18.feedflow.core.utils.DispatcherProvider
import io.ktor.client.HttpClient
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.isSuccess
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap

class JvmTtsModelManager(
    private val modelsRootDir: File,
    private val httpClient: HttpClient,
    private val dispatcherProvider: DispatcherProvider,
    private val logger: Logger,
    private val catalog: List<TtsModelPack> = TtsModelCatalog.packs,
) : TtsModelManager {
    private val scope = CoroutineScope(SupervisorJob() + dispatcherProvider.io)
    private val activeDownloads = ConcurrentHashMap<String, Job>()
    private val mutablePackStates = MutableStateFlow<Map<String, TtsPackInstallState>>(emptyMap())
    override val packStates: StateFlow<Map<String, TtsPackInstallState>> = mutablePackStates.asStateFlow()

    init {
        refreshInstalledStates()
    }

    override fun refreshInstalledStates() {
        val updated = buildMap {
            for (pack in catalog) {
                val existing = mutablePackStates.value[pack.id]
                if (existing is TtsPackInstallState.Downloading || existing is TtsPackInstallState.Extracting) {
                    put(pack.id, existing)
                } else {
                    val dir = resolveInstalledDir(pack)
                    if (dir != null) {
                        put(pack.id, TtsPackInstallState.Installed(calculateDirectorySize(dir)))
                    } else {
                        put(pack.id, TtsPackInstallState.NotInstalled)
                    }
                }
            }
        }
        mutablePackStates.value = updated
    }

    override fun getInstalledPackDirectory(packId: String): String? {
        val pack = catalog.firstOrNull { it.id == packId } ?: return null
        return resolveInstalledDir(pack)?.absolutePath
    }

    override fun downloadPack(pack: TtsModelPack) {
        if (activeDownloads[pack.id]?.isActive == true) return
        val job = scope.launch {
            val packDir = File(modelsRootDir, pack.id)
            val tempDir = File(modelsRootDir, "${pack.id}.tmp")
            try {
                modelsRootDir.mkdirs()
                tempDir.deleteRecursively()
                tempDir.mkdirs()
                updatePackState(pack.id, TtsPackInstallState.Downloading(0f))

                downloadAllFiles(pack, tempDir)

                packDir.deleteRecursively()
                check(tempDir.renameTo(packDir)) { "Could not finalize TTS pack ${pack.id}" }

                val resolved = resolveInstalledDir(pack)
                checkNotNull(resolved) { "Downloaded TTS pack ${pack.id} is missing required files" }
                updatePackState(pack.id, TtsPackInstallState.Installed(calculateDirectorySize(resolved)))
            } catch (cancelled: CancellationException) {
                tempDir.deleteRecursively()
                updatePackState(pack.id, TtsPackInstallState.NotInstalled)
                throw cancelled
            } catch (error: Throwable) {
                logger.e(error) { "Failed to download TTS pack ${pack.id}" }
                tempDir.deleteRecursively()
                updatePackState(
                    pack.id,
                    TtsPackInstallState.Error(error.message ?: "Download failed"),
                )
            } finally {
                activeDownloads.remove(pack.id)
            }
        }
        activeDownloads[pack.id] = job
    }

    override fun cancelDownload(packId: String) {
        activeDownloads.remove(packId)?.cancel()
    }

    override suspend fun deletePack(packId: String) {
        cancelDownload(packId)
        withContext(dispatcherProvider.io) {
            File(modelsRootDir, packId).deleteRecursively()
            File(modelsRootDir, "$packId.tmp").deleteRecursively()
        }
        updatePackState(packId, TtsPackInstallState.NotInstalled)
    }

    private suspend fun downloadAllFiles(pack: TtsModelPack, targetDir: File) {
        val totalBytes = pack.archiveSizeBytes.coerceAtLeast(1L)
        var downloadedTotal = 0L
        var lastReported = -1f
        for (fileSpec in pack.files) {
            val destination = File(targetDir, fileSpec.relativePath)
            destination.parentFile?.mkdirs()
            downloadedTotal = downloadFile(
                packId = pack.id,
                fileSpec = fileSpec,
                destination = destination,
                initialDownloaded = downloadedTotal,
                totalBytes = totalBytes,
                onProgress = { progress ->
                    if (progress - lastReported >= PROGRESS_EMIT_DELTA || progress >= 1f) {
                        lastReported = progress
                        updatePackState(pack.id, TtsPackInstallState.Downloading(progress))
                    }
                },
            )
        }
    }

    private suspend fun downloadFile(
        packId: String,
        fileSpec: TtsModelFile,
        destination: File,
        initialDownloaded: Long,
        totalBytes: Long,
        onProgress: (Float) -> Unit,
    ): Long {
        var downloaded = initialDownloaded
        httpClient.prepareGet(fileSpec.downloadUrl).execute { response ->
            check(response.status.isSuccess()) {
                "HTTP ${response.status.value} while downloading $packId (${fileSpec.relativePath})"
            }
            val channel = response.bodyAsChannel()
            val buffer = ByteArray(DOWNLOAD_BUFFER_BYTES)
            FileOutputStream(destination).use { output ->
                while (!channel.isClosedForRead) {
                    val read = channel.readAvailable(buffer, 0, buffer.size)
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                    downloaded += read
                    onProgress((downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f))
                }
            }
        }
        return downloaded
    }

    private fun resolveInstalledDir(pack: TtsModelPack): File? {
        val baseDir = File(modelsRootDir, pack.id)
        if (!baseDir.isDirectory) return null
        val allPresent = pack.requiredFiles.all { File(baseDir, it).isFile }
        return baseDir.takeIf { allPresent }
    }

    private fun calculateDirectorySize(dir: File): Long =
        dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    private fun updatePackState(packId: String, state: TtsPackInstallState) {
        mutablePackStates.update { current -> current + (packId to state) }
    }

    private companion object {
        const val DOWNLOAD_BUFFER_BYTES = 64 * 1024
        const val PROGRESS_EMIT_DELTA = 0.01f
    }
}
