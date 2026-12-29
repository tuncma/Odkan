package com.odkan.android.agent.runtime.audio

import android.content.Context
import com.odkan.android.agent.engine.AgentLogger
import com.odkan.android.agent.engine.LogCategory
import com.odkan.android.agent.settings.AgentPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

object VoskModelManager {

    private const val MODEL_URL_TR = "https://alphacephei.com/vosk/models/vosk-model-small-tr-0.3.zip"
    private const val MODEL_URL_EN = "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip"

    fun getModelDir(context: Context, lang: String = AgentPreferences(context).appLanguage): File {
        val dirName = if (lang == "tr") "vosk-model-small-tr" else "vosk-model-small-en"
        return File(context.filesDir, dirName)
    }

    fun isModelReady(context: Context, lang: String = AgentPreferences(context).appLanguage): Boolean {
        return isValidModelRoot(getModelDir(context, lang))
    }

    private fun isValidModelRoot(dir: File): Boolean {
        if (!dir.exists() || !dir.isDirectory) return false
        return File(dir, "am/final.mdl").exists() ||
            File(dir, "final.mdl").exists() ||
            File(dir, "conf/model.conf").exists()
    }

    private fun findModelRoot(stagingDir: File): File? {
        if (isValidModelRoot(stagingDir)) return stagingDir
        stagingDir.listFiles()?.forEach { child ->
            if (child.isDirectory && isValidModelRoot(child)) return child
        }
        return null
    }

    suspend fun downloadAndExtractModel(
        context: Context,
        lang: String = AgentPreferences(context).appLanguage,
        onProgress: (Int) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        val modelUrl = if (lang == "tr") MODEL_URL_TR else MODEL_URL_EN
        val targetDir = getModelDir(context, lang)
        val stagingDir = File(context.cacheDir, "vosk_staging_$lang")
        val tempZip = File(context.cacheDir, "vosk_$lang.zip")

        var connection: HttpURLConnection? = null
        try {
            connection = (URL(modelUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20000
                readTimeout = 60000
                instanceFollowRedirects = true
            }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                val errMsg = if (lang == "tr") {
                    "İndirme hatası: HTTP ${connection.responseCode}"
                } else {
                    "Download error: HTTP ${connection.responseCode}"
                }
                return@withContext Result.failure(IllegalStateException(errMsg))
            }

            val totalBytes = connection.contentLength.toLong().coerceAtLeast(1L)
            var downloaded = 0L

            BufferedInputStream(connection.inputStream).use { input ->
                FileOutputStream(tempZip).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        val pct = ((downloaded * 85) / totalBytes).toInt().coerceIn(0, 85)
                        onProgress(pct)
                    }
                }
            }

            if (stagingDir.exists()) stagingDir.deleteRecursively()
            stagingDir.mkdirs()

            ZipInputStream(BufferedInputStream(tempZip.inputStream())).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val outFile = File(stagingDir, entry.name)
                    if (outFile.canonicalPath.startsWith(stagingDir.canonicalPath + File.separator)) {
                        if (entry.isDirectory) {
                            outFile.mkdirs()
                        } else {
                            outFile.parentFile?.mkdirs()
                            FileOutputStream(outFile).use { fos ->
                                zis.copyTo(fos)
                            }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }

            onProgress(95)
            val detectedRoot = findModelRoot(stagingDir)
            if (detectedRoot == null) {
                val topItems = stagingDir.listFiles()?.joinToString { it.name } ?: "empty"
                AgentLogger.log(
                    LogCategory.ERROR,
                    if (lang == "tr") "Vosk model kökü bulunamadı" else "Vosk model root not found",
                    if (lang == "tr") "İçerik: $topItems" else "Contents: $topItems"
                )
                tempZip.delete()
                stagingDir.deleteRecursively()
                val errMsg = if (lang == "tr") {
                    "Model yapısı tanınamadı ($topItems)."
                } else {
                    "Unrecognized model structure ($topItems)."
                }
                return@withContext Result.failure(IllegalStateException(errMsg))
            }

            if (targetDir.exists()) targetDir.deleteRecursively()
            if (!detectedRoot.renameTo(targetDir)) {
                detectedRoot.copyRecursively(targetDir, overwrite = true)
            }

            tempZip.delete()
            stagingDir.deleteRecursively()
            onProgress(100)

            if (isModelReady(context, lang)) {
                AgentLogger.log(LogCategory.SESSION, "Offline Voice Model Ready ($lang)", targetDir.absolutePath)
                Result.success(targetDir)
            } else {
                Result.failure(IllegalStateException("Model files could not be verified."))
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            tempZip.delete()
            stagingDir.deleteRecursively()
            AgentLogger.log(LogCategory.ERROR, "Vosk model error", e.localizedMessage ?: e.javaClass.simpleName)
            Result.failure(e)
        } finally {
            try { connection?.disconnect() } catch (_: Exception) {}
        }
    }
}
