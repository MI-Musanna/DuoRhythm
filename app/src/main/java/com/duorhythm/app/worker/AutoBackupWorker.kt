package com.duorhythm.app.worker

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.duorhythm.app.util.BackupSnapshotHelper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class AutoBackupWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : Worker(appContext, workerParams) {

    override fun doWork(): Result {
        val success = performAutoBackup(applicationContext)
        return if (success) Result.success() else Result.retry()
    }

    companion object {
        const val UNIQUE_WORK_NAME = "DUORHYTHM_AUTO_BACKUP"
        const val PREFS_NAME = "duorhythm_prefs"
        const val KEY_AUTO_BACKUP_ENABLED = "pref_auto_backup_enabled"
        const val KEY_AUTO_BACKUP_INTERVAL_HOURS = "pref_auto_backup_interval_hours"
        const val KEY_BACKUP_INCLUDE_ATTACHMENTS = "pref_backup_include_attachments"

        fun performAutoBackup(context: Context): Boolean {
            return try {
                BackupSnapshotHelper.createInstantSnapshot(context, isAuto = true)
            } catch (e: Throwable) {
                e.printStackTrace()
                false
            }
        }

        internal fun buildPeriodicRequest(intervalHours: Int): androidx.work.PeriodicWorkRequest {
            val safeHours = if (intervalHours > 0) intervalHours else 24
            return PeriodicWorkRequestBuilder<AutoBackupWorker>(safeHours.toLong(), TimeUnit.HOURS)
                .setInitialDelay(safeHours.toLong(), TimeUnit.HOURS)
                .build()
        }

        @JvmOverloads
        fun schedulePeriodicBackup(context: Context, intervalHours: Int, replaceExisting: Boolean = true) {
            val request = buildPeriodicRequest(intervalHours)

            val policy = if (replaceExisting) {
                ExistingPeriodicWorkPolicy.UPDATE
            } else {
                ExistingPeriodicWorkPolicy.KEEP
            }

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                policy,
                request
            )
        }

        fun cancel(context: Context) {
            val wm = WorkManager.getInstance(context)
            wm.cancelUniqueWork(UNIQUE_WORK_NAME)
            wm.cancelUniqueWork(LocalBackupWorker.UNIQUE_WORK_NAME)
        }

        @Deprecated("Use schedulePeriodicBackup with intervalHours instead")
        fun schedule(context: Context, interval: String = "DAILY") {
            val hours = when (interval.uppercase(Locale.US)) {
                "WEEKLY" -> 168
                "MONTHLY" -> 720
                else -> 24
            }
            schedulePeriodicBackup(context, hours, replaceExisting = true)
        }
    }
}
