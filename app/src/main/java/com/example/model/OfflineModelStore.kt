package com.example.model

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest

data class ModelFileSpec(
    val groupId: String,
    val groupTitle: String,
    val engine: String,
    val relativePath: String,
    val minBytes: Long,
    val required: Boolean,
    val downloadUrl: String,
)

data class ModelFileStatus(
    val spec: ModelFileSpec,
    val exists: Boolean,
    val actualBytes: Long,
    val sha256Prefix: String?,
    val isValid: Boolean,
    val localFile: File,
)

data class ModelInventoryStatus(
    val files: List<ModelFileStatus>,
    val sherpaNativeLoaded: Boolean,
    val sherpaNativeLibName: String?,
    val sherpaNativeError: String?,
    val onnxRuntimeAvailable: Boolean,
    val onnxRuntimeError: String?,
    val deviceAbi: String,
) {
    val asrReady: Boolean
        get() = sherpaNativeLoaded && files.filter { it.spec.groupId == "shenava-fa" && it.spec.required }.all { it.isValid }

    val vadReady: Boolean
        get() = sherpaNativeLoaded && files.filter { it.spec.groupId == "vad" && it.spec.required }.all { it.isValid }

    val ttsReady: Boolean
        get() = onnxRuntimeAvailable && files.filter { it.spec.groupId == "tiny-ava" && it.spec.required }.all { it.isValid }

    val allModelsPresent: Boolean
        get() = files.filter { it.spec.required }.all { it.isValid }

    val missingRequiredCount: Int
        get() = files.count { it.spec.required && !it.isValid }

    val allReadyForSpeech: Boolean
        get() = asrReady && vadReady && ttsReady
}

data class ImportSummary(
    val copiedFilesCount: Int,
    val copiedBytes: Long,
    val skippedFiles: List<String>,
)

class OfflineModelStore(
    private val context: Context,
    private val prefsStore: AppPreferencesStore = AppPreferencesStore(context),
) {

    val modelsRootDir: File
        get() = File(context.filesDir, "models")

    fun getModelFile(relativePath: String): File = File(modelsRootDir, relativePath)

    fun loadManifestSpecs(): List<ModelFileSpec> {
        val raw = context.assets.open("models/model_manifest.json").bufferedReader().use { it.readText() }
        val root = JSONObject(raw)
        val groups = root.optJSONArray("groups") ?: JSONArray()
        val result = mutableListOf<ModelFileSpec>()
        for (i in 0 until groups.length()) {
            val group = groups.getJSONObject(i)
            val groupId = group.getString("id")
            val groupTitle = group.getString("title")
            val engine = group.getString("engine")
            val files = group.getJSONArray("files")
            for (j in 0 until files.length()) {
                val item = files.getJSONObject(j)
                result += ModelFileSpec(
                    groupId = groupId,
                    groupTitle = groupTitle,
                    engine = engine,
                    relativePath = item.getString("relativePath"),
                    minBytes = item.optLong("minBytes", 1L),
                    required = item.optBoolean("required", true),
                    downloadUrl = item.optString("downloadUrl", "")
                )
            }
        }
        return result
    }

    /**
     * Automatically syncs bundled assets, app-private external drop directories,
     * and any persisted SAF download folders into internal storage (`filesDir/models/`).
     * Never accesses the network.
     */
    suspend fun autoSyncLocalModels(): Int = withContext(Dispatchers.IO) {
        var imported = 0
        imported += syncBundledAssetsIfPresent()
        imported += syncAppExternalDirsIfPresent()
        imported += syncPersistedTreeUrisIfPresent()
        imported
    }

    /**
     * Copies any pre-packaged models from APK assets/models/ into internal filesDir/models/
     * only when missing or size-mismatched. Never touches network.
     */
    suspend fun syncBundledAssetsIfPresent(): Int = withContext(Dispatchers.IO) {
        val specs = loadManifestSpecs()
        var copied = 0
        for (spec in specs) {
            val assetPath = "models/${spec.relativePath}"
            val target = getModelFile(spec.relativePath)
            val assetExists = runCatching {
                context.assets.open(assetPath).use { true }
            }.getOrDefault(false)

            if (!assetExists) continue

            if (!target.exists() || target.length() < spec.minBytes) {
                target.parentFile?.mkdirs()
                val tmp = File(target.parentFile, "${target.name}.tmp")
                context.assets.open(assetPath).use { input ->
                    FileOutputStream(tmp).use { output ->
                        input.copyTo(output, bufferSize = 64 * 1024)
                    }
                }
                if (tmp.exists() && tmp.length() > 0L) {
                    if (target.exists()) target.delete()
                    tmp.renameTo(target)
                    copied++
                } else {
                    tmp.delete()
                }
            }
        }
        copied
    }

    private fun syncAppExternalDirsIfPresent(): Int {
        val specs = loadManifestSpecs()
        val candidateRoots = listOfNotNull(
            context.getExternalFilesDir(null),
            context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),
            File(context.filesDir, "downloads")
        ).distinct()

        var copied = 0
        for (root in candidateRoots) {
            if (!root.exists() || !root.isDirectory) continue
            root.walkTopDown().maxDepth(4).filter { it.isFile }.forEach { src ->
                val rel = runCatching { src.relativeTo(root).invariantSeparatorsPath }.getOrNull()
                val matched = matchManifestSpec(specs, src.name, rel) ?: return@forEach
                val dest = getModelFile(matched.relativePath)
                if (!dest.exists() || dest.length() < matched.minBytes) {
                    if (src.length() >= matched.minBytes) {
                        dest.parentFile?.mkdirs()
                        val tmp = File(dest.parentFile, "${dest.name}.tmp")
                        FileInputStream(src).use { input ->
                            FileOutputStream(tmp).use { output ->
                                input.copyTo(output, bufferSize = 64 * 1024)
                            }
                        }
                        if (tmp.exists() && tmp.length() >= matched.minBytes) {
                            if (dest.exists()) dest.delete()
                            tmp.renameTo(dest)
                            copied++
                        } else {
                            tmp.delete()
                        }
                    }
                }
            }
        }
        return copied
    }

    private suspend fun syncPersistedTreeUrisIfPresent(): Int {
        val specs = loadManifestSpecs()
        val missingSpecs = specs.filter { spec ->
            val target = getModelFile(spec.relativePath)
            !target.exists() || target.length() < spec.minBytes
        }
        if (missingSpecs.isEmpty()) return 0

        val treeUris = prefsStore.getPersistedTreeUris()
        if (treeUris.isEmpty()) return 0

        var totalCopied = 0
        for (uriStr in treeUris) {
            val uri = runCatching { Uri.parse(uriStr) }.getOrNull() ?: continue
            val summary = runCatching {
                importFromTreeUriInternal(uri, persistPermission = false, skipExistingValid = true)
            }.getOrNull()
            if (summary == null) {
                // Permission might have been revoked; keep clean
                continue
            }
            totalCopied += summary.copiedFilesCount
        }
        return totalCopied
    }

    /**
     * Imports offline models from a user-selected local directory via zero-permission SAF (OpenDocumentTree).
     * Persists read access so future browser downloads into the same folder are auto-imported into the app.
     */
    suspend fun importFromTreeUri(treeUri: Uri): ImportSummary = withContext(Dispatchers.IO) {
        importFromTreeUriInternal(treeUri, persistPermission = true, skipExistingValid = false)
    }

    private suspend fun importFromTreeUriInternal(
        treeUri: Uri,
        persistPermission: Boolean,
        skipExistingValid: Boolean,
    ): ImportSummary {
        if (persistPermission) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            prefsStore.addPersistedTreeUri(treeUri.toString())
        }

        val specs = loadManifestSpecs()
        var copiedCount = 0
        var copiedBytes = 0L
        val skipped = mutableListOf<String>()

        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val queue = ArrayDeque<Pair<String, String>>()
        queue.add(rootDocId to "")

        while (queue.isNotEmpty()) {
            val (parentDocId, relPrefix) = queue.removeFirst()
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE
            )
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)

                while (cursor.moveToNext()) {
                    val docId = cursor.getString(idIdx)
                    val displayName = cursor.getString(nameIdx) ?: continue
                    val mime = cursor.getString(mimeIdx)
                    val childRel = if (relPrefix.isEmpty()) displayName else "$relPrefix/$displayName"

                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        queue.add(docId to childRel)
                    } else {
                        val matchedSpec = matchManifestSpec(specs, displayName, childRel) ?: continue
                        val dest = getModelFile(matchedSpec.relativePath)
                        if (skipExistingValid && dest.exists() && dest.length() >= matchedSpec.minBytes) {
                            continue
                        }

                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        val bytes = copyUriToTarget(docUri, dest)
                        if (bytes > 0L) {
                            copiedBytes += bytes
                            copiedCount++
                        } else {
                            skipped += displayName
                        }
                    }
                }
            }
        }
        return ImportSummary(copiedCount, copiedBytes, skipped)
    }

    /**
     * Imports one or more downloaded files selected via OpenMultipleDocuments (works directly on Download/).
     */
    suspend fun importFromDocumentUris(uris: List<Uri>): ImportSummary = withContext(Dispatchers.IO) {
        val specs = loadManifestSpecs()
        var copiedCount = 0
        var copiedBytes = 0L
        val skipped = mutableListOf<String>()

        for (uri in uris) {
            val displayName = queryDisplayName(uri)
            if (displayName.isNullOrBlank()) {
                skipped += uri.lastPathSegment ?: "unknown"
                continue
            }
            val matchedSpec = matchManifestSpec(specs, displayName, null)
            if (matchedSpec == null) {
                skipped += displayName
                continue
            }
            val dest = getModelFile(matchedSpec.relativePath)
            val bytes = copyUriToTarget(uri, dest)
            if (bytes > 0L) {
                copiedBytes += bytes
                copiedCount++
            } else {
                skipped += displayName
            }
        }

        ImportSummary(copiedCount, copiedBytes, skipped)
    }

    private fun copyUriToTarget(sourceUri: Uri, dest: File): Long {
        dest.parentFile?.mkdirs()
        val tmp = File(dest.parentFile, "${dest.name}.tmp")
        var copiedBytes = 0L
        val opened = runCatching {
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                FileOutputStream(tmp).use { output ->
                    copiedBytes = input.copyTo(output, bufferSize = 64 * 1024)
                }
                true
            } ?: false
        }.getOrDefault(false)

        if (opened && tmp.exists() && tmp.length() > 0L) {
            if (dest.exists()) dest.delete()
            tmp.renameTo(dest)
            return copiedBytes
        }
        tmp.delete()
        return 0L
    }

    private fun queryDisplayName(uri: Uri): String? {
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) return cursor.getString(idx)
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    internal fun matchManifestSpec(
        specs: List<ModelFileSpec>,
        displayName: String,
        relativePath: String?,
    ): ModelFileSpec? {
        val byRelative = specs.associateBy { it.relativePath.lowercase() }
        val byFilename = specs.associateBy { File(it.relativePath).name.lowercase() }

        if (!relativePath.isNullOrBlank()) {
            byRelative[relativePath.lowercase()]?.let { return it }
        }
        val lowerName = displayName.lowercase()
        byFilename[lowerName]?.let { return it }

        // Handle browser duplicate naming like "model (1).onnx" or "tiny-ava-v2 (2).onnx"
        val cleanedName = lowerName.replace(Regex("\\s*\\(\\d+\\)(?=\\.[^.]+$)"), "")
        return byFilename[cleanedName]
    }

    suspend fun hasPersistedAutoSyncFolder(): Boolean = withContext(Dispatchers.IO) {
        prefsStore.getPersistedTreeUris().isNotEmpty()
    }

    suspend fun inspectInventory(
        sherpaLoaded: Boolean,
        sherpaLibName: String?,
        sherpaError: String?,
        onnxRuntimeAvailable: Boolean,
        onnxRuntimeError: String?,
        computeChecksums: Boolean = false,
    ): ModelInventoryStatus = withContext(Dispatchers.IO) {
        val specs = loadManifestSpecs()
        val statuses = specs.map { spec ->
            val file = getModelFile(spec.relativePath)
            val exists = file.exists() && file.isFile
            val size = if (exists) file.length() else 0L
            val valid = exists && size >= spec.minBytes
            val sha = if (exists && computeChecksums && size > 0L) {
                computeSha256Prefix(file)
            } else {
                null
            }
            ModelFileStatus(
                spec = spec,
                exists = exists,
                actualBytes = size,
                sha256Prefix = sha,
                isValid = valid,
                localFile = file
            )
        }

        val abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"
        ModelInventoryStatus(
            files = statuses,
            sherpaNativeLoaded = sherpaLoaded,
            sherpaNativeLibName = sherpaLibName,
            sherpaNativeError = sherpaError,
            onnxRuntimeAvailable = onnxRuntimeAvailable,
            onnxRuntimeError = onnxRuntimeError,
            deviceAbi = abi
        )
    }

    private fun computeSha256Prefix(file: File): String? = runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        FileInputStream(file).use { fis ->
            var read = fis.read(buf)
            while (read != -1) {
                digest.update(buf, 0, read)
                read = fis.read(buf)
            }
        }
        digest.digest().take(8).joinToString("") { "%02x".format(it) }
    }.getOrNull()
}
