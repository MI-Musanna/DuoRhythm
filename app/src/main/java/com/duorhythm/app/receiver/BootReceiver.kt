package com.duorhythm.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.duorhythm.app.scheduler.AlarmSyncManager
import com.duorhythm.app.scheduler.BriefingAlarmScheduler
import com.duorhythm.app.util.BriefingScheduler

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }
        AlarmSyncManager.resyncAll(context)
        BriefingScheduler.scheduleDailyBriefing(context)
        BriefingAlarmScheduler.scheduleDailyBriefings(context)
    }
}
