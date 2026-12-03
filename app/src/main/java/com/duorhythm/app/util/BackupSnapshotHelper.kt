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

    private const val MAX_AUTO_SNAPSHOTS = 3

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
        val rawFileName: String = file?.name ?: displayName
    )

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
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "DuoRhythm_Backups")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun exportToPublicDownloads(context: Context, jsonContent: String, fileName: String): Uri? {
        val bytes = jsonContent.toByteArray(Charsets.UTF_8)
        if (bytes.isEmpty()) return null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return try {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/DuoRhythm_Backups")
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
            val publicDir = getPublicBackupDirectory()
            val file = File(publicDir, fileName)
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

    private fun extractTimestampKey(fileName: String): String? {
        val stem = fileName.substringBeforeLast(".")
        val raw = when {
            stem.contains("_Snapshot_") -> stem.substringAfter("_Snapshot_")
            stem.contains("DuoRhythm_Backup_") -> stem.substringAfter("DuoRhythm_Backup_")
            stem.contains("DuoRhythm_AutoBackup_") -> stem.substringAfter("DuoRhythm_AutoBackup_")
            stem.contains("StudySync_AutoBackup_") -> stem.substringAfter("StudySync_AutoBackup_")
            else -> ""
        }
        return raw.takeIf { it.isNotBlank() }
    }

    private fun formatSize(sizeBytes: Long): String {
        val kb = (sizeBytes / 1024L).coerceAtLeast(1L)
        return "$kb KB"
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

                val isAuto = forceAuto || file.name.startsWith("Auto_", ignoreCase = true) ||
                    file.name.contains("AutoBackup", ignoreCase = true)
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
                    rawFileName = file.name
                )
                val idx = merged.size
                merged.add(item)
                if (tsKey != null) timestampToIndex[tsKey] = idx
            }
        }

        // 1. Internal DuoRhythm_Snapshots/
        val internalDir = getBackupDirectory(context)
        addLocalFiles(
            internalDir.listFiles { f -> f.extension.equals("json", true) || f.name.endsWith(".duobak", true) },
            defaultLocation = "App Snapshot"
        )

        // 2. Legacy AutoBackups/
        val autoDir = File(context.getExternalFilesDir(null) ?: context.filesDir, "AutoBackups")
        if (autoDir.exists()) {
            addLocalFiles(
                autoDir.listFiles { f -> f.extension.equals("json", true) || f.name.endsWith(".duobak", true) },
                defaultLocation = "Auto Snapshot",
                forceAuto = true
            )
        }

        // 3. Public Download/DuoRhythm_Backups/ via MediaStore.Downloads (API 29+) or public File (API < 29)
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
                val selectionArgs = arrayOf("%DuoRhythm_Backups%", "%.json", "%.duobak")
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
                        if (name.isBlank()) continue
                        if (!name.endsWith(".json", true) && !name.endsWith(".duobak", true)) continue
                        if (relCol >= 0) {
                            val rel = cursor.getString(relCol) ?: ""
                            if (rel.isNotBlank() && !rel.contains("DuoRhythm_Backups", ignoreCase = true)) continue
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
                                    locationLabel = "Synced • Downloads"
                                )
                            }
                            continue
                        }
                        if (!seenNames.add(lowerName)) continue

                        val sizeBytes = if (sizeCol >= 0 && !cursor.isNull(sizeCol)) cursor.getLong(sizeCol).coerceAtLeast(0L) else 0L
                        val modSec = if (modCol >= 0 && !cursor.isNull(modCol)) cursor.getLong(modCol) else 0L
                        val modMillis = if (modSec > 10_000_000_000L) modSec else if (modSec > 0L) modSec * 1000L else System.currentTimeMillis()
                        val isAuto = name.contains("Auto", ignoreCase = true)

                        val idx = merged.size
                        merged.add(
                            SnapshotItem(
                                file = null,
                                contentUri = uri,
                                displayName = if (isAuto) "Automatic Snapshot" else "Downloads Backup",
                                formattedDate = sdf.format(Date(modMillis)),
                                sizeBytes = sizeBytes,
                                sizeFormatted = formatSize(sizeBytes),
                                lastModified = modMillis,
                                isAuto = isAuto,
                                locationLabel = "Downloads/DuoRhythm_Backups",
                                rawFileName = name
                            )
                        )
                        if (tsKey != null) timestampToIndex[tsKey] = idx
                    }
                }
            } catch (_: Throwable) {}
        } else {
            try {
                val publicDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "DuoRhythm_Backups")
                if (publicDir.exists()) {
                    publicDir.listFiles { f -> f.isFile && (f.extension.equals("json", true) || f.name.endsWith(".duobak", true)) }
                        ?.sortedByDescending { it.lastModified() }
                        ?.forEach { file ->
                            if (file.length() <= 0L) return@forEach
                            val tsKey = extractTimestampKey(file.name)
                            if (tsKey != null && timestampToIndex.containsKey(tsKey)) return@forEach
                            if (!seenNames.add(file.name.lowercase(Locale.US))) return@forEach
                            val modTime = file.lastModified()
                            val sizeBytes = file.length()
                            val isAuto = file.name.contains("Auto", ignoreCase = true)
                            val idx = merged.size
                            merged.add(
                                SnapshotItem(
                                    file = file,
                                    contentUri = Uri.fromFile(file),
                                    displayName = if (isAuto) "Automatic Snapshot" else "Downloads Backup",
                                    formattedDate = sdf.format(Date(modTime)),
                                    sizeBytes = sizeBytes,
                                    sizeFormatted = formatSize(sizeBytes),
                                    lastModified = modTime,
                                    isAuto = isAuto,
                                    locationLabel = "Downloads/DuoRhythm_Backups",
                                    rawFileName = file.name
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

            // Retain latest 3 auto snapshots to match Settings summary copy
            if (isAuto) {
                val autoFiles = dir.listFiles { f -> f.isFile && f.name.startsWith("Auto_") }
                    ?.sortedBy { it.lastModified() }
                if (autoFiles != null && autoFiles.size > MAX_AUTO_SNAPSHOTS) {
                    for (i in 0 until (autoFiles.size - MAX_AUTO_SNAPSHOTS)) {
                        try { autoFiles[i].delete() } catch (_: Exception) {}
                    }
                }
                val legacyAutoDir = File(context.getExternalFilesDir(null) ?: context.filesDir, "AutoBackups")
                if (legacyAutoDir.exists()) {
                    val legacyFiles = legacyAutoDir.listFiles { f -> f.isFile && f.name.endsWith(".json", true) }
                        ?.sortedBy { it.lastModified() }
                    if (legacyFiles != null && legacyFiles.size > MAX_AUTO_SNAPSHOTS) {
                        for (i in 0 until (legacyFiles.size - MAX_AUTO_SNAPSHOTS)) {
                            try { legacyFiles[i].delete() } catch (_: Exception) {}
                        }
                    }
                }
            }

            // Public external export via MediaStore.Downloads on API 29+ (no raw File write fallback on Android 11+)
            val publicFileName = "DuoRhythm_Backup_${timestamp}.json"
            val publicUri = exportToPublicDownloads(context, jsonBackup, publicFileName)

            val verified = file.exists() && file.length() > 0L &&
                (publicUri != null || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q)
            if (!verified) {
                return false
            }

            val now = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
            val label = if (isAuto) "$now (Auto)" else now
            BackupService.setLastBackupTimestamp(context, label)

            true
        } catch (_: Exception) {
            false
        }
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

    fun deleteSnapshot(context: Context, item: SnapshotItem): Boolean {
        var deletedAny = false
        item.file?.let { f ->
            if (deleteSnapshot(context, f)) {
                deletedAny = true
            }
        }
        item.contentUri?.let { uri ->
            try {
                if (context.contentResolver.delete(uri, null, null) > 0) {
                    deletedAny = true
                }
            } catch (_: SecurityException) {
            } catch (_: Exception) {}
        }
        return deletedAny
    }

    fun deleteSnapshot(file: File): Boolean = deleteSnapshot(null, file)

    fun deleteSnapshot(context: Context?, file: File): Boolean {
        var deletedInternal = false
        try {
            deletedInternal = file.delete()
        } catch (_: Exception) {}

        // Match public backup file name in Downloads/DuoRhythm_Backups/
        try {
            val timestamp = extractTimestampKey(file.name) ?: ""
            if (timestamp.isNotBlank()) {
                val publicTargetName = "DuoRhythm_Backup_${timestamp}.json"

                try {
                    val publicDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "DuoRhythm_Backups")
                    val publicFile = File(publicDir, publicTargetName)
                    if (publicFile.exists()) {
                        publicFile.delete()
                    }
                } catch (_: Exception) {}

                if (context != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    try {
                        val projection = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME)
                        val selection = "${MediaStore.MediaColumns.DISPLAY_NAME} = ?"
                        val selectionArgs = arrayOf(publicTargetName)
                        context.contentResolver.query(
                            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                            projection,
                            selection,
                            selectionArgs,
                            null
                        )?.use { cursor ->
                            val idCol = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                            if (idCol >= 0) {
                                while (cursor.moveToNext()) {
                                    val id = cursor.getLong(idCol)
                                    val uri = ContentUris.withAppendedId(
                                        MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                                        id
                                    )
                                    try {
                                        context.contentResolver.delete(uri, null, null)
                                    } catch (_: SecurityException) {
                                    } catch (_: Exception) {}
                                }
                            }
                        }
                    } catch (_: Exception) {}
                }
            }
        } catch (_: Exception) {}

        return deletedInternal
    }
}
