package com.duorhythm.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.duorhythm.app.widget.WidgetSyncHelper
import java.util.TimeZone

class TimezoneChangeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_TIMEZONE_CHANGED &&
            action != Intent.ACTION_TIME_CHANGED &&
            action != Intent.ACTION_DATE_CHANGED
        ) {
            return
        }
        Log.d("DUO_TIMEZONE", "System clock/timezone event captured: $action | Current Timezone: ${TimeZone.getDefault().id}")
        WidgetSyncHelper.refreshAllWidgets(context)
    }
}
