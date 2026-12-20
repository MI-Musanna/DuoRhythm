package com.duorhythm.app.util

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.duorhythm.app.data.local.db.DatabaseHelper
import com.duorhythm.app.data.repository.BackupService
import com.duorhythm.app.data.repository.DataBackupHelper
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object BackupSnapshotHelper {

    const val MAX_AUTO_SNAPSHOTS = 3
    const val CATEGORY_AUTO = "AUTO"
    const val CATEGORY_MANUAL = "MANUAL"
    const val CATEGORY_LEGACY = "LEGACY"

    private const val PUBLIC_ROOT_FOLDER = "DuoRhythm_Backups"
    private const val AUTO_SUBFOLDER = "Auto"
    private const val MANUAL_SUBFOLDER = "Manual"

    data class SnapshotItem(
        val file: File? = null,
        val contentUri: Uri? = null,
        val displayName: String,
        val formattedDate: String,
        val sizeBytes: Long,
        val sizeFormatted: String,
        val lastModified: Long,
        val isAuto: Boolean,
        val locationLabel: String = "App Snapshot",
        val rawFileName: String = file?.name ?: displayName,
        val isLegacy: Boolean = false,
        val category: String = when {
            isAuto -> CATEGORY_AUTO
            isLegacy -> CATEGORY_LEGACY
            else -> CATEGORY_MANUAL
        }
    )

    data class CleanupSummary(
        val deletedCount: Int,
        val skippedUris: List<Uri>,
        val failedCount: Int
    )

    sealed class SnapshotDeleteResult {
        object Deleted : SnapshotDeleteResult()
        data class NeedsPermission(val uris: List<Uri>) : SnapshotDeleteResult()
        object Failed : SnapshotDeleteResult()
    }

    fun getBackupDirectory(context: Context): File {
        val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, "DuoRhythm_Snapshots")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun getAutoBackupDirectory(context: Context): File {
        val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, "AutoBackups")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun getPublicBackupDirectory(): File {
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), PUBLIC_ROOT_FOLDER)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun getPublicSubdirectory(isAuto: Boolean): File {
        val sub = File(getPublicBackupDirectory(), if (isAuto) AUTO_SUBFOLDER else MANUAL_SUBFOLDER)
        if (!sub.exists()) sub.mkdirs()
        return sub
    }

    private fun isBackupExtension(name: String): Boolean {
        return name.endsWith(".json", ignoreCase = true) || name.endsWith(".duobak", ignoreCase = true)
    }

    private fun isInDuoRhythmBackupsPath(relPath: String): Boolean {
        val norm = relPath.replace('\\', '/')
        return norm.contains(PUBLIC_ROOT_FOLDER, ignoreCase = true)
    }

    private fun isAutoSubfolderPath(relPath: String): Boolean {
        val norm = relPath.replace('\\', '/')
        return norm.contains("$PUBLIC_ROOT_FOLDER/$AUTO_SUBFOLDER", ignoreCase = true)
    }

    private fun isManualSubfolderPath(relPath: String): Boolean {
        val norm = relPath.replace('\\', '/')
        return norm.contains("$PUBLIC_ROOT_FOLDER/$MANUAL_SUBFOLDER", ignoreCase = true)
    }

    private fun isAutoFileName(name: String): Boolean {
        return name.startsWith("Auto_", ignoreCase = true) ||
            name.startsWith("DuoRhythm_Auto_", ignoreCase = true) ||
            name.contains("AutoBackup", ignoreCase = true)
    }

    private fun isManualFileName(name: String): Boolean {
        return name.startsWith("Manual_", ignoreCase = true) ||
            name.startsWith("DuoRhythm_Manual_", ignoreCase = true)
    }

    private fun isLegacyRootFileName(name: String): Boolean {
        return name.startsWith("DuoRhythm_Backup_", ignoreCase = true)
    }

    fun exportToPublicDownloads(
        context: Context,
        jsonContent: String,
        fileName: String,
        isAuto: Boolean = false
    ): Uri? {
        val bytes = jsonContent.toByteArray(Charsets.UTF_8)
        if (bytes.isEmpty()) return null

        val subFolder = if (isAuto) AUTO_SUBFOLDER else MANUAL_SUBFOLDER

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return try {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$PUBLIC_ROOT_FOLDER/$subFolder")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
                var bytesWritten = 0
                try {
                    resolver.openOutputStream(uri)?.use { os ->
                        os.write(bytes)
                        os.flush()
                        bytesWritten = bytes.size
                    }
                    if (bytesWritten <= 0) {
                        try { resolver.delete(uri, null, null) } catch (_: Throwable) {}
                        return null
                    }
                    val finishValues = ContentValues().apply {
                        put(MediaStore.MediaColumns.IS_PENDING, 0)
                    }
                    resolver.update(uri, finishValues, null, null)
                    uri
                } catch (e: Throwable) {
                    try { resolver.delete(uri, null, null) } catch (_: Throwable) {}
                    e.printStackTrace()
                    null
                }
            } catch (e: Throwable) {
                e.printStackTrace()
                null
            }
        }

        // Legacy raw File fallback strictly for API < 29
        return try {
            val publicSubDir = getPublicSubdirectory(isAuto)
            val file = File(publicSubDir, fileName)
            FileOutputStream(file).use { os ->
                os.write(bytes)
                os.flush()
            }
            if (file.exists() && file.length() > 0L) Uri.fromFile(file) else null
        } catch (e: Throwable) {
            e.printStackTrace()
            null
        }
    }

    fun extractTimestampKey(fileName: String): String? {
        val stem = fileName.substringBeforeLast(".")
        val raw = when {
            stem.contains("_Snapshot_") -> stem.substringAfter("_Snapshot_")
            stem.contains("DuoRhythm_Auto_") -> stem.substringAfter("DuoRhythm_Auto_")
            stem.contains("DuoRhythm_Manual_") -> stem.substringAfter("DuoRhythm_Manual_")
            stem.contains("DuoRhythm_Backup_") -> stem.substringAfter("DuoRhythm_Backup_")
            stem.contains("DuoRhythm_AutoBackup_") -> stem.substringAfter("DuoRhythm_AutoBackup_")
            stem.contains("StudySync_AutoBackup_") -> stem.substringAfter("StudySync_AutoBackup_")
            else -> ""
        }
        return raw.takeIf { it.isNotBlank() }
    }

    fun formatSize(sizeBytes: Long): String {
        val kb = (sizeBytes / 1024L).coerceAtLeast(1L)
        return "$kb KB"
    }

    private fun parseModMillis(rawMod: Long): Long {
        return when {
            rawMod > 10_000_000_000L -> rawMod
            rawMod > 0L -> rawMod * 1000L
            else -> System.currentTimeMillis()
        }
    }

    fun listAvailableSnapshots(context: Context): List<SnapshotItem> {
        val sdf = SimpleDateFormat("MMM d, yyyy • hh:mm a", Locale.ENGLISH)
        val merged = mutableListOf<SnapshotItem>()
        val seenNames = mutableSetOf<String>()
        val timestampToIndex = mutableMapOf<String, Int>()

        fun addLocalFiles(files: Array<File>?, defaultLocation: String, forceAuto: Boolean = false) {
            files?.sortedByDescending { it.lastModified() }?.forEach { file ->
                if (!file.isFile || file.length() <= 0L) return@forEach
                val key = file.name.lowercase(Locale.US)
                if (!seenNames.add(key)) return@forEach
                val tsKey = extractTimestampKey(file.name)
                if (tsKey != null && timestampToIndex.containsKey(tsKey)) return@forEach

                val isAuto = forceAuto || isAutoFileName(file.name)
                val cleanName = if (isAuto) "Automatic Snapshot" else "Manual Snapshot"
                val modTime = file.lastModified()
                val sizeBytes = file.length()
                val item = SnapshotItem(
                    file = file,
                    contentUri = null,
                    displayName = cleanName,
                    formattedDate = sdf.format(Date(modTime)),
                    sizeBytes = sizeBytes,
                    sizeFormatted = formatSize(sizeBytes),
                    lastModified = modTime,
                    isAuto = isAuto,
                    locationLabel = defaultLocation,
                    rawFileName = file.name,
                    isLegacy = false,
                    category = if (isAuto) CATEGORY_AUTO else CATEGORY_MANUAL
                )
                val idx = merged.size
                merged.add(item)
                if (tsKey != null) timestampToIndex[tsKey] = idx
            }
        }

        // 1. Internal DuoRhythm_Snapshots/
        val internalDir = getBackupDirectory(context)
        addLocalFiles(
            internalDir.listFiles { f -> isBackupExtension(f.name) },
            defaultLocation = "App Snapshot"
        )

        // 2. Legacy internal AutoBackups/
        val autoDir = File(context.getExternalFilesDir(null) ?: context.filesDir, "AutoBackups")
        if (autoDir.exists()) {
            addLocalFiles(
                autoDir.listFiles { f -> isBackupExtension(f.name) },
                defaultLocation = "Auto Snapshot",
                forceAuto = true
            )
        }

        // 3. Public Download/DuoRhythm_Backups/ (including Auto/, Manual/, and legacy root)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val projection = arrayOf(
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.SIZE,
                    MediaStore.MediaColumns.DATE_MODIFIED,
                    MediaStore.MediaColumns.RELATIVE_PATH
                )
                val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? AND (${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ? OR ${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?)"
                val selectionArgs = arrayOf("%$PUBLIC_ROOT_FOLDER%", "%.json", "%.duobak")
                val sortOrder = "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
                context.contentResolver.query(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    projection,
                    selection,
                    selectionArgs,
                    sortOrder
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                    val nameCol = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                    val sizeCol = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                    val modCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                    val relCol = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)

                    while (cursor.moveToNext()) {
                        val id = if (idCol >= 0) cursor.getLong(idCol) else continue
                        val name = if (nameCol >= 0) cursor.getString(nameCol) ?: "" else ""
                        if (name.isBlank() || !isBackupExtension(name)) continue
                        val rel = if (relCol >= 0) cursor.getString(relCol) ?: "" else ""
                        if (rel.isNotBlank() && !isInDuoRhythmBackupsPath(rel)) continue

                        val inAutoFolder = isAutoSubfolderPath(rel)
                        val inManualFolder = isManualSubfolderPath(rel)
                        val isAutoEntry = inAutoFolder || isAutoFileName(name)
                        val isManualEntry = !isAutoEntry && (inManualFolder || isManualFileName(name))
                        val isLegacyEntry = !isAutoEntry && !isManualEntry && isLegacyRootFileName(name)

                        val publicLocation = when {
                            isAutoEntry -> "Downloads/Auto"
                            isManualEntry -> "Downloads/Manual"
                            isLegacyEntry -> "Downloads (Legacy)"
                            else -> "Downloads/DuoRhythm_Backups"
                        }
                        val category = when {
                            isAutoEntry -> CATEGORY_AUTO
                            isLegacyEntry -> CATEGORY_LEGACY
                            else -> CATEGORY_MANUAL
                        }
                        val displayName = when {
                            isAutoEntry -> "Automatic Snapshot"
                            isLegacyEntry -> "Legacy Backup"
                            else -> "Manual Snapshot"
                        }

                        val uri = ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id)
                        val lowerName = name.lowercase(Locale.US)
                        val tsKey = extractTimestampKey(name)

                        if (tsKey != null && timestampToIndex.containsKey(tsKey)) {
                            val existingIdx = timestampToIndex[tsKey]!!
                            val existing = merged[existingIdx]
                            if (existing.contentUri == null) {
                                merged[existingIdx] = existing.copy(
                                    contentUri = uri,
                                    locationLabel = "Synced • $publicLocation",
                                    isLegacy = existing.isLegacy || isLegacyEntry,
                                    category = if (existing.isAuto || isAutoEntry) CATEGORY_AUTO else category
                                )
                            }
                            continue
                        }
                        if (!seenNames.add(lowerName)) continue

                        val sizeBytes = if (sizeCol >= 0 && !cursor.isNull(sizeCol)) cursor.getLong(sizeCol).coerceAtLeast(0L) else 0L
                        val modSec = if (modCol >= 0 && !cursor.isNull(modCol)) cursor.getLong(modCol) else 0L
                        val modMillis = parseModMillis(modSec)

                        val idx = merged.size
                        merged.add(
                            SnapshotItem(
                                file = null,
                                contentUri = uri,
                                displayName = displayName,
                                formattedDate = sdf.format(Date(modMillis)),
                                sizeBytes = sizeBytes,
                                sizeFormatted = formatSize(sizeBytes),
                                lastModified = modMillis,
                                isAuto = isAutoEntry,
                                locationLabel = publicLocation,
                                rawFileName = name,
                                isLegacy = isLegacyEntry,
                                category = category
                            )
                        )
                        if (tsKey != null) timestampToIndex[tsKey] = idx
                    }
                }
            } catch (_: Throwable) {}
        } else {
            try {
                val publicDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), PUBLIC_ROOT_FOLDER)
                val folders = listOf(
                    Triple(File(publicDir, AUTO_SUBFOLDER), true, "Downloads/Auto"),
                    Triple(File(publicDir, MANUAL_SUBFOLDER), false, "Downloads/Manual"),
                    Triple(publicDir, false, "Downloads (Legacy)")
                )
                for ((folder, forceAuto, defaultLoc) in folders) {
                    if (!folder.exists()) continue
                    val isRootFolder = folder.absolutePath == publicDir.absolutePath
                    folder.listFiles { f -> f.isFile && isBackupExtension(f.name) }
                        ?.sortedByDescending { it.lastModified() }
                        ?.forEach { file ->
                            if (file.length() <= 0L) return@forEach
                            val isAutoEntry = forceAuto || isAutoFileName(file.name)
                            val isManualEntry = !isAutoEntry && (!isRootFolder || isManualFileName(file.name))
                            val isLegacyEntry = isRootFolder && !isAutoEntry && !isManualEntry
                            val publicLocation = when {
                                isAutoEntry -> "Downloads/Auto"
                                isManualEntry -> "Downloads/Manual"
                                else -> defaultLoc
                            }
                            val category = when {
                                isAutoEntry -> CATEGORY_AUTO
                                isLegacyEntry -> CATEGORY_LEGACY
                                else -> CATEGORY_MANUAL
                            }
                            val tsKey = extractTimestampKey(file.name)
                            if (tsKey != null && timestampToIndex.containsKey(tsKey)) {
                                val existingIdx = timestampToIndex[tsKey]!!
                                val existing = merged[existingIdx]
                                if (existing.contentUri == null) {
                                    merged[existingIdx] = existing.copy(
                                        contentUri = Uri.fromFile(file),
                                        locationLabel = "Synced • $publicLocation"
                                    )
                                }
                                return@forEach
                            }
                            if (!seenNames.add(file.name.lowercase(Locale.US))) return@forEach
                            val modTime = file.lastModified()
                            val sizeBytes = file.length()
                            val idx = merged.size
                            merged.add(
                                SnapshotItem(
                                    file = file,
                                    contentUri = Uri.fromFile(file),
                                    displayName = when {
                                        isAutoEntry -> "Automatic Snapshot"
                                        isLegacyEntry -> "Legacy Backup"
                                        else -> "Manual Snapshot"
                                    },
                                    formattedDate = sdf.format(Date(modTime)),
                                    sizeBytes = sizeBytes,
                                    sizeFormatted = formatSize(sizeBytes),
                                    lastModified = modTime,
                                    isAuto = isAutoEntry,
                                    locationLabel = publicLocation,
                                    rawFileName = file.name,
                                    isLegacy = isLegacyEntry,
                                    category = category
                                )
                            )
                            if (tsKey != null) timestampToIndex[tsKey] = idx
                        }
                }
            } catch (_: Throwable) {}
        }

        return merged.sortedByDescending { it.lastModified }
    }

    fun createInstantSnapshot(context: Context, isAuto: Boolean): Boolean {
        return try {
            val db = DatabaseHelper.getInstance(context)
            val jsonBackup = db.exportFullDatabaseAsJson()
            if (jsonBackup.isBlank()) return false

            val dir = getBackupDirectory(context)
            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val prefix = if (isAuto) "Auto" else "Manual"
            val file = File(dir, "${prefix}_Snapshot_${timestamp}.json")
            val jsonBytes = jsonBackup.toByteArray(Charsets.UTF_8)

            FileOutputStream(file).use { out ->
                out.write(jsonBytes)
                out.flush()
            }
            if (!file.exists() || file.length() <= 0L) {
                return false
            }

            // Export to public Downloads/DuoRhythm_Backups/Auto or /Manual with distinct filenames
            val publicFileName = if (isAuto) {
                "DuoRhythm_Auto_${timestamp}.json"
            } else {
                "DuoRhythm_Manual_${timestamp}.json"
            }
            val publicUri = exportToPublicDownloads(context, jsonBackup, publicFileName, isAuto = isAuto)

            val verified = file.exists() && file.length() > 0L &&
                (publicUri != null || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q)
            if (!verified) {
                return false
            }

            // Prune ONLY after new snapshot + public export are both verified
            if (isAuto) {
                pruneAutoSnapshots(context, MAX_AUTO_SNAPSHOTS)
            }

            val now = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
            val label = if (isAuto) "$now (Auto)" else now
            BackupService.setLastBackupTimestamp(context, label)

            true
        } catch (_: Exception) {
            false
        }
    }

    fun getExcessAutoBackupCount(context: Context, maxKeep: Int = MAX_AUTO_SNAPSHOTS): Int {
        val keep = maxKeep.coerceAtLeast(1)
        var excess = 0

        val internalDir = getBackupDirectory(context)
        val internalCount = internalDir.listFiles { f -> f.isFile && f.name.startsWith("Auto_") }?.size ?: 0
        if (internalCount > keep) excess += (internalCount - keep)

        val legacyAutoDir = File(context.getExternalFilesDir(null) ?: context.filesDir, "AutoBackups")
        if (legacyAutoDir.exists()) {
            val legacyCount = legacyAutoDir.listFiles { f -> f.isFile && isBackupExtension(f.name) }?.size ?: 0
            if (legacyCount > keep) excess += (legacyCount - keep)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val projection = arrayOf(
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.RELATIVE_PATH
                )
                val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? AND (${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ? OR ${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?)"
                val selectionArgs = arrayOf("%$PUBLIC_ROOT_FOLDER%", "%.json", "%.duobak")
                context.contentResolver.query(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    projection,
                    selection,
                    selectionArgs,
                    null
                )?.use { cursor ->
                    val nameCol = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                    val relCol = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                    var pubAutoCount = 0
                    while (cursor.moveToNext()) {
                        val name = if (nameCol >= 0) cursor.getString(nameCol) ?: "" else ""
                        val rel = if (relCol >= 0) cursor.getString(relCol) ?: "" else ""
                        if (isInDuoRhythmBackupsPath(rel) && isBackupExtension(name) &&
                            (isAutoSubfolderPath(rel) || isAutoFileName(name))
                        ) {
                            pubAutoCount++
                        }
                    }
                    if (pubAutoCount > keep) excess += (pubAutoCount - keep)
                }
            } catch (_: Throwable) {}
        } else {
            val pubAutoDir = File(getPublicBackupDirectory(), AUTO_SUBFOLDER)
            if (pubAutoDir.exists()) {
                val pubAutoCount = pubAutoDir.listFiles { f -> f.isFile && isBackupExtension(f.name) }?.size ?: 0
                if (pubAutoCount > keep) excess += (pubAutoCount - keep)
            }
        }
        return excess
    }

    /**
     * Retains only the newest [maxKeep] Auto snapshots across internal DuoRhythm_Snapshots/,
     * legacy AutoBackups/, and public Downloads/DuoRhythm_Backups/Auto/.
     * NEVER deletes Manual/ backups or ambiguous legacy root DuoRhythm_Backup_*.json files.
     */
    fun pruneAutoSnapshots(context: Context, maxKeep: Int = MAX_AUTO_SNAPSHOTS): CleanupSummary {
        val keep = maxKeep.coerceAtLeast(1)
        var deletedCount = 0
        var failedCount = 0
        val skippedUris = mutableListOf<Uri>()

        // 1. Internal DuoRhythm_Snapshots/Auto_*
        val internalDir = getBackupDirectory(context)
        val internalAuto = internalDir.listFiles { f -> f.isFile && f.name.startsWith("Auto_") }
            ?.sortedWith(compareByDescending<File> { it.lastModified() }.thenByDescending { it.name })
        if (internalAuto != null && internalAuto.size > keep) {
            for (i in keep until internalAuto.size) {
                try {
                    if (internalAuto[i].delete()) deletedCount++ else failedCount++
                } catch (_: Exception) {
                    failedCount++
                }
            }
        }

        // 2. Legacy internal AutoBackups/*.json
        val legacyAutoDir = File(context.getExternalFilesDir(null) ?: context.filesDir, "AutoBackups")
        if (legacyAutoDir.exists()) {
            val legacyFiles = legacyAutoDir.listFiles { f -> f.isFile && isBackupExtension(f.name) }
                ?.sortedWith(compareByDescending<File> { it.lastModified() }.thenByDescending { it.name })
            if (legacyFiles != null && legacyFiles.size > keep) {
                for (i in keep until legacyFiles.size) {
                    try {
                        if (legacyFiles[i].delete()) deletedCount++ else failedCount++
                    } catch (_: Exception) {
                        failedCount++
                    }
                }
            }
        }

        // 3. Public Downloads/DuoRhythm_Backups/Auto/ ONLY
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                data class AutoMediaRow(val id: Long, val modMillis: Long, val name: String, val uri: Uri)
                val rows = mutableListOf<AutoMediaRow>()
                val projection = arrayOf(
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.DATE_MODIFIED,
                    MediaStore.MediaColumns.RELATIVE_PATH
                )
                val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? AND (${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ? OR ${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?)"
                val selectionArgs = arrayOf("%$PUBLIC_ROOT_FOLDER%", "%.json", "%.duobak")
                val sortOrder = "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
                context.contentResolver.query(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    projection,
                    selection,
                    selectionArgs,
                    sortOrder
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                    val nameCol = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                    val modCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                    val relCol = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                    while (cursor.moveToNext()) {
                        val id = if (idCol >= 0) cursor.getLong(idCol) else continue
                        val name = if (nameCol >= 0) cursor.getString(nameCol) ?: "" else ""
                        val rel = if (relCol >= 0) cursor.getString(relCol) ?: "" else ""
                        if (!isBackupExtension(name)) continue
                        if (rel.isNotBlank() && !isInDuoRhythmBackupsPath(rel)) continue
                        // Strict Auto-only filter: never touch Manual/ or root DuoRhythm_Backup_*.json
                        val isStrictAuto = isAutoSubfolderPath(rel) || isAutoFileName(name)
                        if (!isStrictAuto) continue
                        val modSec = if (modCol >= 0 && !cursor.isNull(modCol)) cursor.getLong(modCol) else 0L
                        val uri = ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id)
                        rows.add(AutoMediaRow(id, parseModMillis(modSec), name, uri))
                    }
                }
                val sorted = rows.sortedWith(
                    compareByDescending<AutoMediaRow> { it.modMillis }
                        .thenByDescending { it.name }
                        .thenByDescending { it.id }
                )
                if (sorted.size > keep) {
                    for (i in keep until sorted.size) {
                        val targetUri = sorted[i].uri
                        try {
                            if (context.contentResolver.delete(targetUri, null, null) > 0) {
                                deletedCount++
                            } else {
                                failedCount++
                            }
                        } catch (_: SecurityException) {
                            skippedUris.add(targetUri)
                        } catch (_: Exception) {
                            failedCount++
                        }
                    }
                }
            } catch (_: Throwable) {}
        } else {
            try {
                val pubAutoDir = File(getPublicBackupDirectory(), AUTO_SUBFOLDER)
                if (pubAutoDir.exists()) {
                    val pubAutoFiles = pubAutoDir.listFiles { f -> f.isFile && isBackupExtension(f.name) }
                        ?.sortedWith(compareByDescending<File> { it.lastModified() }.thenByDescending { it.name })
                    if (pubAutoFiles != null && pubAutoFiles.size > keep) {
                        for (i in keep until pubAutoFiles.size) {
                            try {
                                if (pubAutoFiles[i].delete()) deletedCount++ else failedCount++
                            } catch (_: Exception) {
                                failedCount++
                            }
                        }
                    }
                }
            } catch (_: Throwable) {}
        }

        return CleanupSummary(
            deletedCount = deletedCount,
            skippedUris = skippedUris,
            failedCount = failedCount
        )
    }

    fun getLegacyRootBackups(context: Context): List<SnapshotItem> {
        return listAvailableSnapshots(context).filter { it.isLegacy }
    }

    fun cleanupLegacyRootBackups(context: Context): CleanupSummary {
        var deletedCount = 0
        var failedCount = 0
        val skippedUris = mutableListOf<Uri>()
        for (item in getLegacyRootBackups(context)) {
            when (val res = deleteSnapshotDetailed(context, item)) {
                is SnapshotDeleteResult.Deleted -> deletedCount++
                is SnapshotDeleteResult.NeedsPermission -> skippedUris.addAll(res.uris)
                is SnapshotDeleteResult.Failed -> failedCount++
            }
        }
        return CleanupSummary(deletedCount, skippedUris.distinct(), failedCount)
    }

    fun restoreSnapshot(context: Context, item: SnapshotItem): Boolean {
        return try {
            val content = when {
                item.file != null && item.file.exists() -> item.file.readText(Charsets.UTF_8)
                item.contentUri != null -> {
                    context.contentResolver.openInputStream(item.contentUri)?.bufferedReader(Charsets.UTF_8)?.use {
                        it.readText()
                    }
                }
                else -> null
            } ?: return false
            restoreFromJsonString(context, content)
        } catch (_: Exception) {
            false
        }
    }

    fun restoreSnapshotFromFile(context: Context, file: File): Boolean {
        return try {
            if (!file.exists()) return false
            restoreFromJsonString(context, file.readText(Charsets.UTF_8))
        } catch (_: Exception) {
            false
        }
    }

    private fun restoreFromJsonString(context: Context, content: String): Boolean {
        if (content.isBlank()) return false
        val db = DatabaseHelper.getInstance(context)
        val success = db.importFullDatabaseFromJson(content)
        if (success) {
            try {
                val root = JSONObject(content)
                DataBackupHelper.restoreProfileAvatarsFromJson(context, root)
                DataBackupHelper.restoreAttachmentsFromJson(context, root)
                DataBackupHelper.restoreUiPreferencesFromJson(context, root)
            } catch (_: Exception) {}
            try {
                com.duorhythm.app.data.local.pref.ProfileManager.invalidateCache()
                val activeId = com.duorhythm.app.data.local.pref.ProfileManager.getActiveProfileId(context)
                val allProfiles = db.getAllProfiles()
                val activeProfile = allProfiles.firstOrNull { it.id == activeId } ?: allProfiles.firstOrNull()
                if (activeProfile != null) {
                    com.duorhythm.app.data.local.pref.ProfileManager.setActiveProfileId(context, activeProfile.id)
                    com.duorhythm.app.data.local.pref.ProfileManager.syncUserProfile(context, activeProfile)
                }
            } catch (_: Exception) {}
            DatabaseHelper.reactivateAllAlarms(context)
            val now = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
            BackupService.setLastBackupTimestamp(context, "$now (Restored)")
        }
        return success
    }

    fun deleteSnapshotDetailed(context: Context, item: SnapshotItem): SnapshotDeleteResult {
        var deletedAny = false
        val permissionUris = mutableListOf<Uri>()

        val itemFile = item.file
        if (itemFile != null) {
            val fileRes = deleteSnapshotFileDetailed(context, itemFile)
            if (fileRes is SnapshotDeleteResult.Deleted) deletedAny = true
            if (fileRes is SnapshotDeleteResult.NeedsPermission) permissionUris.addAll(fileRes.uris)
        }
        val uri = item.contentUri
        if (uri != null) {
            if (uri.scheme == "file") {
                try {
                    val path = uri.path
                    if (path != null && File(path).exists() && File(path).delete()) {
                        deletedAny = true
                    }
                } catch (_: Exception) {}
            } else {
                try {
                    if (context.contentResolver.delete(uri, null, null) > 0) {
                        deletedAny = true
                    }
                } catch (_: SecurityException) {
                    permissionUris.add(uri)
                } catch (_: Exception) {}
            }
        }

        val distinctUris = permissionUris.distinct()
        return when {
            distinctUris.isNotEmpty() -> SnapshotDeleteResult.NeedsPermission(distinctUris)
            deletedAny -> SnapshotDeleteResult.Deleted
            else -> SnapshotDeleteResult.Failed
        }
    }

    fun deleteSnapshot(context: Context, item: SnapshotItem): Boolean {
        return deleteSnapshotDetailed(context, item) is SnapshotDeleteResult.Deleted
    }

    fun deleteSnapshot(file: File): Boolean = deleteSnapshot(null, file)

    fun deleteSnapshot(context: Context?, file: File): Boolean {
        return deleteSnapshotFileDetailed(context, file) is SnapshotDeleteResult.Deleted
    }

    private fun deleteSnapshotFileDetailed(context: Context?, file: File): SnapshotDeleteResult {
        var deletedInternal = false
        val permissionUris = mutableListOf<Uri>()

        try {
            if (file.exists()) {
                deletedInternal = file.delete()
            }
        } catch (_: Exception) {}

        // Match matching public backup files in Auto/, Manual/, and legacy root DuoRhythm_Backups/
        try {
            val timestamp = extractTimestampKey(file.name) ?: ""
            if (timestamp.isNotBlank()) {
                val targetNames = setOf(
                    "DuoRhythm_Auto_${timestamp}.json",
                    "DuoRhythm_Manual_${timestamp}.json",
                    "DuoRhythm_Backup_${timestamp}.json"
                )

                val publicRoot = try {
                    File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), PUBLIC_ROOT_FOLDER)
                } catch (_: Exception) {
                    null
                }
                if (publicRoot != null) {
                    val folders = listOf(
                        File(publicRoot, AUTO_SUBFOLDER),
                        File(publicRoot, MANUAL_SUBFOLDER),
                        publicRoot
                    )
                    for (folder in folders) {
                        for (name in targetNames) {
                            try {
                                val candidate = File(folder, name)
                                if (candidate.exists()) {
                                    if (candidate.delete()) deletedInternal = true
                                }
                            } catch (_: Exception) {}
                        }
                    }
                }

                if (context != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    try {
                        val projection = arrayOf(
                            MediaStore.MediaColumns._ID,
                            MediaStore.MediaColumns.DISPLAY_NAME,
                            MediaStore.MediaColumns.RELATIVE_PATH
                        )
                        val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? AND (${MediaStore.MediaColumns.DISPLAY_NAME} = ? OR ${MediaStore.MediaColumns.DISPLAY_NAME} = ? OR ${MediaStore.MediaColumns.DISPLAY_NAME} = ?)"
                        val args = arrayOf(
                            "%$PUBLIC_ROOT_FOLDER%",
                            "DuoRhythm_Auto_${timestamp}.json",
                            "DuoRhythm_Manual_${timestamp}.json",
                            "DuoRhythm_Backup_${timestamp}.json"
                        )
                        context.contentResolver.query(
                            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                            projection,
                            selection,
                            args,
                            null
                        )?.use { cursor ->
                            val idCol = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                            val nameCol = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                            val relCol = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                            if (idCol >= 0) {
                                while (cursor.moveToNext()) {
                                    val id = cursor.getLong(idCol)
                                    val name = if (nameCol >= 0) cursor.getString(nameCol) ?: "" else ""
                                    val rel = if (relCol >= 0) cursor.getString(relCol) ?: "" else ""
                                    if (rel.isNotBlank() && !isInDuoRhythmBackupsPath(rel)) continue
                                    if (name !in targetNames) continue
                                    val uri = ContentUris.withAppendedId(
                                        MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                                        id
                                    )
                                    try {
                                        if (context.contentResolver.delete(uri, null, null) > 0) {
                                            deletedInternal = true
                                        }
                                    } catch (_: SecurityException) {
                                        permissionUris.add(uri)
                                    } catch (_: Exception) {}
                                }
                            }
                        }
                    } catch (_: Exception) {}
                }
            }
        } catch (_: Exception) {}

        val distinctUris = permissionUris.distinct()
        return when {
            distinctUris.isNotEmpty() -> SnapshotDeleteResult.NeedsPermission(distinctUris)
            deletedInternal -> SnapshotDeleteResult.Deleted
            else -> SnapshotDeleteResult.Failed
        }
    }
}
