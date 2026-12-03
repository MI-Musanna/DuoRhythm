package com.duorhythm.app.worker

import android.content.Context
import android.os.Environment
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.duorhythm.app.data.local.db.DatabaseHelper
import com.duorhythm.app.data.repository.BackupService
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class LocalBackupWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : Worker(appContext, workerParams) {

    override fun doWork(): Result {
        val success = performAutoBackup(applicationContext)
        return if (success) Result.success() else Result.retry()
    }

    companion object {
        const val UNIQUE_WORK_NAME = "DuoRhythm_LocalAutoBackup"
        const val PREFS_NAME = "duorhythm_prefs"
        const val KEY_AUTO_BACKUP_ENABLED = "key_local_auto_backup_enabled"
        const val KEY_AUTO_BACKUP_INTERVAL = "key_local_auto_backup_interval" // "DAILY", "WEEKLY", "MONTHLY"

        fun performAutoBackup(context: Context): Boolean {
            return AutoBackupWorker.performAutoBackup(context)
        }

        fun schedule(context: Context, interval: String) {
            val hours = when (interval.uppercase(Locale.US)) {
                "WEEKLY" -> 168
                "MONTHLY" -> 720
                else -> 24
            }
            AutoBackupWorker.schedulePeriodicBackup(context, hours, replaceExisting = true)
        }

        fun cancel(context: Context) {
            AutoBackupWorker.cancel(context)
        }
    }
}
