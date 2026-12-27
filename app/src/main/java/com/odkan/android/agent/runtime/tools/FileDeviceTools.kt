package com.odkan.android.agent.runtime.tools

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

object ListFilesTool : AgentTool {
    override val name = "list_files"
    override val description = "Lists files and folders under a given directory path (relative to app files dir or absolute if allowed)."
    override val parametersSchema = schema(
        properties = mapOf(
            "path" to prop("STRING", "Directory path to list (default: app files directory).")
        )
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val requestedPath = args.optString("path", "").trim()
        val dir = resolveDirectory(ctx.appContext, requestedPath)
        return if (dir == null || !dir.exists() || !dir.isDirectory) {
            ToolExecutionOutcome.Continue(
                responsePayload = JSONObject().apply {
                    put("success", false)
                    put("error", "Directory not found or not accessible: $requestedPath")
                }
            )
        } else {
            val files = dir.listFiles() ?: emptyArray()
            val arr = JSONArray()
            files.sortedBy { it.name }.forEach { file ->
                arr.put(JSONObject().apply {
                    put("name", file.name)
                    put("path", file.absolutePath)
                    put("is_directory", file.isDirectory)
                    put("size", file.length())
                    put("last_modified", file.lastModified())
                })
            }
            ToolExecutionOutcome.Continue(
                responsePayload = JSONObject().apply {
                    put("success", true)
                    put("path", dir.absolutePath)
                    put("count", arr.length())
                    put("files", arr)
                },
                statusMessage = "${arr.length()} öğe listelendi"
            )
        }
    }

    private fun resolveDirectory(context: Context, path: String): File? {
        return resolveAgentFile(context, path)
    }
}

private fun resolveAgentFile(context: Context, path: String): File {
    val trimmed = path.trim()
    return when {
        trimmed.isBlank() || trimmed == "." || trimmed == "~" -> context.filesDir
        trimmed.startsWith("~/") -> File(context.filesDir, trimmed.removePrefix("~/"))
        trimmed.startsWith("~") -> File(trimmed.replaceFirst("~", context.filesDir.absolutePath))
        trimmed.startsWith("/") -> File(trimmed)
        else -> File(context.filesDir, trimmed)
    }
}

object ReadTextFileTool : AgentTool {
    override val name = "read_text_file"
    override val description = "Reads the full text content of a file."
    override val parametersSchema = schema(
        properties = mapOf(
            "path" to prop("STRING", "Full path to the text file.")
        ),
        required = listOf("path")
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val path = args.getString("path").trim()
        val file = resolveAgentFile(ctx.appContext, path)
        return if (!file.exists() || file.isDirectory) {
            ToolExecutionOutcome.Continue(
                responsePayload = JSONObject().apply {
                    put("success", false)
                    put("error", "File not found: $path")
                }
            )
        } else {
            try {
                val content = BufferedReader(InputStreamReader(FileInputStream(file))).use { it.readText() }
                ToolExecutionOutcome.Continue(
                    responsePayload = JSONObject().apply {
                        put("success", true)
                        put("path", path)
                        put("content", content)
                        put("size", file.length())
                    },
                    statusMessage = "Dosya okundu: ${file.name}"
                )
            } catch (e: Exception) {
                ToolExecutionOutcome.Continue(
                    responsePayload = JSONObject().apply {
                        put("success", false)
                        put("error", e.localizedMessage ?: "Read failed")
                    }
                )
            }
        }
    }
}

object WriteTextFileTool : AgentTool {
    override val name = "write_text_file"
    override val description = "Writes text content to a file (creates or overwrites)."
    override val parametersSchema = schema(
        properties = mapOf(
            "path" to prop("STRING", "Full path to the file to write."),
            "content" to prop("STRING", "Text content to write."),
            "append" to prop("BOOLEAN", "If true, append to existing file instead of overwriting.")
        ),
        required = listOf("path", "content")
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val path = args.getString("path").trim()
        val content = args.getString("content")
        val append = args.optBoolean("append", false)
        val file = resolveAgentFile(ctx.appContext, path)

        return try {
            file.parentFile?.mkdirs()
            FileOutputStream(file, append).use { fos ->
                fos.write(content.toByteArray())
            }
            ToolExecutionOutcome.Continue(
                responsePayload = JSONObject().apply {
                    put("success", true)
                    put("path", path)
                    put("appended", append)
                    put("size", file.length())
                },
                statusMessage = if (append) "Dosyaya eklendi: ${file.name}" else "Dosya yazıldı: ${file.name}"
            )
        } catch (e: Exception) {
            ToolExecutionOutcome.Continue(
                responsePayload = JSONObject().apply {
                    put("success", false)
                    put("error", e.localizedMessage ?: "Write failed")
                }
            )
        }
    }
}

object OpenFileTool : AgentTool {
    override val name = "open_file"
    override val description = "Opens a file with the appropriate default app using a FileProvider URI."
    override val parametersSchema = schema(
        properties = mapOf(
            "path" to prop("STRING", "Full path to the file to open.")
        ),
        required = listOf("path")
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val path = args.getString("path").trim()
        val file = resolveAgentFile(ctx.appContext, path)
        return if (!file.exists() || file.isDirectory) {
            ToolExecutionOutcome.Continue(
                responsePayload = JSONObject().apply {
                    put("success", false)
                    put("error", "File not found: $path")
                }
            )
        } else {
            try {
                val authority = "${ctx.appContext.packageName}.fileprovider"
                val contentUri: Uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    FileProvider.getUriForFile(ctx.appContext, authority, file)
                } else {
                    Uri.fromFile(file)
                }

                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(contentUri, ctx.appContext.contentResolver.getType(contentUri) ?: "*/*")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                ctx.appContext.startActivity(intent)
                ToolExecutionOutcome.Continue(
                    responsePayload = JSONObject().apply {
                        put("success", true)
                        put("path", path)
                    },
                    statusMessage = "Dosya açıldı: ${file.name}",
                    voiceMessage = "Dosya açıldı"
                )
            } catch (e: Exception) {
                ToolExecutionOutcome.Continue(
                    responsePayload = JSONObject().apply {
                        put("success", false)
                        put("error", e.localizedMessage ?: "Open file failed")
                    }
                )
            }
        }
    }
}

object DownloadFileTool : AgentTool {
    override val name = "download_file"
    override val description = "Downloads a file from an HTTP/HTTPS URL to the app files or specified path."
    override val parametersSchema = schema(
        properties = mapOf(
            "url" to prop("STRING", "HTTP or HTTPS URL of the file to download."),
            "destination_path" to prop("STRING", "Optional destination file path (defaults to app downloads folder).")
        ),
        required = listOf("url")
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val urlStr = args.optString("url", "").trim()
        if (urlStr.isBlank()) {
            return ToolExecutionOutcome.Continue(
                responsePayload = JSONObject().apply {
                    put("success", false)
                    put("error", "URL is required.")
                }
            )
        }
        val customPath = args.optString("destination_path", "").trim()
        val destFile = if (customPath.isNotEmpty()) {
            resolveAgentFile(ctx.appContext, customPath)
        } else {
            val downloadsDir = ctx.appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: ctx.appContext.filesDir
            val rawName = Uri.parse(urlStr).lastPathSegment?.takeIf { it.isNotBlank() } ?: "download_${System.currentTimeMillis()}"
            File(downloadsDir, rawName)
        }

        return withContext(Dispatchers.IO) {
            var conn: HttpURLConnection? = null
            try {
                destFile.parentFile?.mkdirs()
                conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 15_000
                    readTimeout = 30_000
                }
                val code = conn.responseCode
                if (code !in 200..299) {
                    return@withContext ToolExecutionOutcome.Continue(
                        responsePayload = JSONObject().apply {
                            put("success", false)
                            put("error", "HTTP $code")
                        }
                    )
                }
                conn.inputStream.use { input ->
                    FileOutputStream(destFile).use { output ->
                        input.copyTo(output)
                    }
                }
                ToolExecutionOutcome.Continue(
                    responsePayload = JSONObject().apply {
                        put("success", true)
                        put("path", destFile.absolutePath)
                        put("size", destFile.length())
                    },
                    statusMessage = "Dosya indirildi: ${destFile.name}",
                    voiceMessage = "Dosya indirildi"
                )
            } catch (e: Exception) {
                ToolExecutionOutcome.Continue(
                    responsePayload = JSONObject().apply {
                        put("success", false)
                        put("error", e.localizedMessage ?: "Download failed")
                    }
                )
            } finally {
                conn?.disconnect()
            }
        }
    }
}

object DeleteFileTool : AgentTool {
    override val name = "delete_file"
    override val description = "Deletes a file or directory."
    override val parametersSchema = schema(
        properties = mapOf(
            "path" to prop("STRING", "Path to the file or directory to delete."),
            "recursive" to prop("BOOLEAN", "If true, deletes non-empty directories recursively.")
        ),
        required = listOf("path")
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val path = args.optString("path", "").trim()
        val recursive = args.optBoolean("recursive", false)
        val file = resolveAgentFile(ctx.appContext, path)
        if (!file.exists()) {
            return ToolExecutionOutcome.Continue(
                responsePayload = JSONObject().apply {
                    put("success", false)
                    put("error", "File not found: $path")
                }
            )
        }
        val deleted = if (file.isDirectory && recursive) file.deleteRecursively() else file.delete()
        return ToolExecutionOutcome.Continue(
            responsePayload = JSONObject().apply {
                put("success", deleted)
                put("path", file.absolutePath)
                if (!deleted) put("error", "Could not delete file or directory.")
            },
            statusMessage = if (deleted) "Silindi: ${file.name}" else null
        )
    }
}

object MoveFileTool : AgentTool {
    override val name = "move_file"
    override val description = "Moves or renames a file from source_path to destination_path."
    override val parametersSchema = schema(
        properties = mapOf(
            "source_path" to prop("STRING", "Existing file path."),
            "destination_path" to prop("STRING", "Target file path.")
        ),
        required = listOf("source_path", "destination_path")
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val src = resolveAgentFile(ctx.appContext, args.optString("source_path", "").trim())
        val dst = resolveAgentFile(ctx.appContext, args.optString("destination_path", "").trim())
        if (!src.exists() || src.isDirectory) {
            return ToolExecutionOutcome.Continue(
                responsePayload = JSONObject().apply {
                    put("success", false)
                    put("error", "Source file not found: ${src.absolutePath}")
                }
            )
        }
        return try {
            dst.parentFile?.mkdirs()
            val moved = src.renameTo(dst) || run {
                src.copyTo(dst, overwrite = true)
                src.delete()
            }
            ToolExecutionOutcome.Continue(
                responsePayload = JSONObject().apply {
                    put("success", moved)
                    put("source_path", src.absolutePath)
                    put("destination_path", dst.absolutePath)
                },
                statusMessage = if (moved) "Dosya taşındı: ${dst.name}" else null
            )
        } catch (e: Exception) {
            ToolExecutionOutcome.Continue(
                responsePayload = JSONObject().apply {
                    put("success", false)
                    put("error", e.localizedMessage ?: "Move failed")
                }
            )
        }
    }
}

object GetStorageInfoTool : AgentTool {
    override val name = "get_storage_info"
    override val description = "Returns app files directory, downloads directory, and available storage space."
    override val parametersSchema = schema()

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val filesDir = ctx.appContext.filesDir
        val downloadsDir = ctx.appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: filesDir
        val stat = StatFs(filesDir.absolutePath)
        val freeBytes = stat.availableBytes
        val totalBytes = stat.totalBytes

        return ToolExecutionOutcome.Continue(
            responsePayload = JSONObject().apply {
                put("success", true)
                put("app_files_dir", filesDir.absolutePath)
                put("downloads_dir", downloadsDir.absolutePath)
                put("free_bytes", freeBytes)
                put("total_bytes", totalBytes)
                put("free_mb", freeBytes / (1024 * 1024))
                put("total_mb", totalBytes / (1024 * 1024))
            }
        )
    }
}