package com.example.system

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import com.example.domain.DeletionResult
import com.example.domain.DiagnosticsCalculator
import com.example.domain.ScanProgress
import com.example.domain.ScannedFileItem
import com.example.domain.StorageScanResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream

class StorageAnalyzerEngine(
    private val context: Context,
    private val systemHealthRepository: SystemHealthRepository
) {
    companion object {
        private const val LARGE_FILE_THRESHOLD_BYTES = 25L * 1024 * 1024 // 25 MB
        private const val MIN_DUPLICATE_BYTES = 4L * 1024 // 4 KB
        private const val THIRTY_DAYS_MS = 30L * 86_400_000L
        private const val MAX_SIMILAR_PHOTOS_TO_HASH = 500
    }

    suspend fun runFullScan(
        safTreeUriString: String?,
        onProgress: (ScanProgress) -> Unit
    ): StorageScanResult = withContext(Dispatchers.IO) {
        val nowMs = System.currentTimeMillis()
        val allCandidates = mutableListOf<ScannedFileItem>()

        onProgress(ScanProgress(0, "Indexing accessible storage..."))

        if (PermissionHelper.hasAllFilesOrLegacyStoragePermission(context)) {
            val root = Environment.getExternalStorageDirectory()
            if (root != null && root.exists() && root.canRead()) {
                traverseFileTree(root, allCandidates) { count ->
                    if (count % 75 == 0) {
                        onProgress(ScanProgress(count, "Indexing files ($count examined)..."))
                    }
                }
            }
        } else if (!safTreeUriString.isNullOrBlank()) {
            val treeUri = runCatching { Uri.parse(safTreeUriString) }.getOrNull()
            if (treeUri != null) {
                traverseSafTree(treeUri, allCandidates) { count ->
                    if (count % 50 == 0) {
                        onProgress(ScanProgress(count, "Indexing selected folder ($count examined)..."))
                    }
                }
            }
        }

        // 1. Large files (>= 25 MB)
        val largeFiles = allCandidates
            .filter { it.sizeBytes >= LARGE_FILE_THRESHOLD_BYTES }
            .sortedByDescending { it.sizeBytes }

        // 2. Old screenshots (> 30 days)
        val oldScreenshots = allCandidates
            .filter { item ->
                val lowerPath = item.path.lowercase()
                val lowerName = item.name.lowercase()
                val isImage = item.mimeType.startsWith("image/") || isImageExtension(item.name)
                val looksLikeScreenshot = lowerPath.contains("screenshot") || lowerName.startsWith("screenshot")
                isImage && looksLikeScreenshot && (nowMs - item.lastModifiedMs) >= THIRTY_DAYS_MS
            }
            .sortedByDescending { it.sizeBytes }

        // 3. True duplicate files using size bucketing + prefix signature + full SHA-256 content hash
        onProgress(ScanProgress(allCandidates.size, "Computing SHA-256 hashes for duplicates..."))
        val hashedCandidates = computeDuplicateContentHashes(allCandidates)
        val duplicateGroups = DiagnosticsCalculator.groupDuplicates(hashedCandidates)
        val exactDuplicateIds = duplicateGroups.flatMap { g -> g.items.map { it.id } }.toSet()

        // 4. Similar photos using 64-bit dHash
        onProgress(ScanProgress(allCandidates.size, "Analyzing visual photo similarity..."))
        val photoCandidates = allCandidates
            .filter { it.mimeType.startsWith("image/") || isImageExtension(it.name) }
            .filter { it.sizeBytes in 10_240L..50_000_000L && it.id !in exactDuplicateIds }
            .sortedByDescending { it.lastModifiedMs }
            .take(MAX_SIMILAR_PHOTOS_TO_HASH)
            .mapNotNull { item ->
                val dHash = computePerceptualHash(item) ?: return@mapNotNull null
                item.copy(perceptualHash = dHash)
            }
        val similarPhotoGroups = DiagnosticsCalculator.groupSimilarPhotos(
            photos = photoCandidates,
            exactDuplicateIds = exactDuplicateIds
        )

        // 5. App caches via StorageStatsManager
        onProgress(ScanProgress(allCandidates.size, "Reading app cache sizes..."))
        val appCaches = systemHealthRepository.getAppCaches()

        StorageScanResult(
            scannedAtMs = nowMs,
            filesScannedCount = allCandidates.size,
            largeFiles = largeFiles,
            duplicateGroups = duplicateGroups,
            similarPhotoGroups = similarPhotoGroups,
            oldScreenshots = oldScreenshots,
            appCaches = appCaches
        )
    }

    private fun traverseFileTree(
        dir: File,
        out: MutableList<ScannedFileItem>,
        onCount: (Int) -> Unit
    ) {
        val children = dir.listFiles() ?: return
        for (child in children) {
            if (child.isDirectory) {
                val rel = child.absolutePath
                // Skip restricted Android/data and Android/obb directories and hidden trash dirs
                if (rel.endsWith("/Android/data") || rel.endsWith("/Android/obb") || child.name.startsWith(".")) {
                    continue
                }
                traverseFileTree(child, out, onCount)
            } else if (child.isFile && child.canRead()) {
                val size = child.length()
                if (size > 0L) {
                    val mime = guessMimeType(child.name)
                    out.add(
                        ScannedFileItem(
                            id = child.absolutePath,
                            name = child.name,
                            path = child.absolutePath,
                            contentUri = null,
                            sizeBytes = size,
                            lastModifiedMs = child.lastModified(),
                            mimeType = mime
                        )
                    )
                    onCount(out.size)
                }
            }
        }
    }

    private fun traverseSafTree(
        treeUri: Uri,
        out: MutableList<ScannedFileItem>,
        onCount: (Int) -> Unit
    ) {
        val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: return
        val queue = ArrayDeque<Pair<String, String>>()
        queue.add(rootDocId to "")

        while (queue.isNotEmpty() && out.size < 4000) {
            val (docId, parentPath) = queue.removeFirst()
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED
            )

            runCatching {
                context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                    while (cursor.moveToNext()) {
                        val childDocId = cursor.getString(idIdx) ?: continue
                        val name = cursor.getString(nameIdx) ?: "Unnamed"
                        val mime = cursor.getString(mimeIdx) ?: ""
                        val size = if (sizeIdx >= 0) cursor.getLong(sizeIdx) else 0L
                        val mod = if (modIdx >= 0) cursor.getLong(modIdx) else 0L
                        val displayPath = if (parentPath.isEmpty()) name else "$parentPath/$name"

                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            if (!name.startsWith(".")) {
                                queue.add(childDocId to displayPath)
                            }
                        } else if (size > 0L) {
                            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childDocId)
                            out.add(
                                ScannedFileItem(
                                    id = docUri.toString(),
                                    name = name,
                                    path = displayPath,
                                    contentUri = docUri.toString(),
                                    sizeBytes = size,
                                    lastModifiedMs = mod,
                                    mimeType = mime
                                )
                            )
                            onCount(out.size)
                        }
                    }
                }
            }
        }
    }

    private fun computeDuplicateContentHashes(items: List<ScannedFileItem>): List<ScannedFileItem> {
        val bySize = items.filter { it.sizeBytes >= MIN_DUPLICATE_BYTES }.groupBy { it.sizeBytes }
        val candidates = bySize.values.filter { it.size >= 2 }.flatten()
        if (candidates.isEmpty()) return emptyList()

        // Pre-filter file-backed items by fast 8KB head+tail signature before computing full SHA-256
        val prefixBuckets = candidates.groupBy { item ->
            if (item.contentUri == null) {
                val file = File(item.path)
                if (file.exists() && file.canRead()) {
                    runCatching { "${item.sizeBytes}_${DiagnosticsCalculator.computeQuickSignature(file)}" }.getOrNull()
                } else null
            } else {
                // SAF items: group by exact size first
                "saf_${item.sizeBytes}"
            }
        }

        val fullHashed = mutableListOf<ScannedFileItem>()
        prefixBuckets.forEach { (key, group) ->
            if (key == null || group.size < 2) return@forEach
            group.forEach { item ->
                val sha = computeFullSha256(item)
                if (sha != null) {
                    fullHashed.add(item.copy(contentHash = sha))
                }
            }
        }
        return fullHashed
    }

    private fun computeFullSha256(item: ScannedFileItem): String? {
        return runCatching {
            if (item.contentUri != null) {
                context.contentResolver.openInputStream(Uri.parse(item.contentUri))?.use { stream ->
                    DiagnosticsCalculator.computeSha256(stream)
                }
            } else {
                val file = File(item.path)
                if (file.exists() && file.canRead()) {
                    FileInputStream(file).use { stream ->
                        DiagnosticsCalculator.computeSha256(stream)
                    }
                } else null
            }
        }.getOrNull()
    }

    private fun computePerceptualHash(item: ScannedFileItem): Long? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            openStream(item)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            var sample = 1
            while (maxDim / sample > 128) {
                sample *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bitmap = openStream(item)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
                ?: return@runCatching null
            val hash = DiagnosticsCalculator.computeDHash64(bitmap)
            bitmap.recycle()
            hash
        }.getOrNull()
    }

    private fun openStream(item: ScannedFileItem) = if (item.contentUri != null) {
        context.contentResolver.openInputStream(Uri.parse(item.contentUri))
    } else {
        FileInputStream(File(item.path))
    }

    suspend fun deleteConfirmedItems(
        items: List<ScannedFileItem>,
        duplicateItemIds: Set<String>
    ): DeletionResult = withContext(Dispatchers.IO) {
        var deletedCount = 0
        var freedBytes = 0L
        var duplicatesRemoved = 0
        val failed = mutableListOf<String>()

        for (item in items) {
            val success = runCatching {
                if (item.contentUri != null) {
                    val uri = Uri.parse(item.contentUri)
                    DocumentsContract.deleteDocument(context.contentResolver, uri) ||
                        context.contentResolver.delete(uri, null, null) > 0
                } else {
                    val file = File(item.path)
                    file.exists() && file.delete()
                }
            }.getOrDefault(false)

            if (success) {
                deletedCount++
                freedBytes += item.sizeBytes
                if (item.id in duplicateItemIds) {
                    duplicatesRemoved++
                }
            } else {
                failed.add(item.name)
            }
        }

        DeletionResult(
            deletedCount = deletedCount,
            freedBytes = freedBytes,
            duplicatesRemovedCount = duplicatesRemoved,
            failedNames = failed
        )
    }

    private fun guessMimeType(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: ""
    }

    private fun isImageExtension(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in setOf("jpg", "jpeg", "png", "webp", "heic", "heif")
    }
}
