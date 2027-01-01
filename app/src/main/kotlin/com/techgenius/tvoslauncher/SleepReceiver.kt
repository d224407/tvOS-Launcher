package com.techgenius.tvoslauncher

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.techgenius.tvoslauncher.controlpanel.ControlPanelOverlay
import com.techgenius.tvoslauncher.controlpanel.showScreenOff

/**
 * Sleep support for Control Center: Power Off and the Sleep Timer turn the TV screen off through
 * ControlPanelOverlay.showScreenOff() or AccessibilityService sleep.
 */
class SleepReceiver : BroadcastReceiver() {

    public override fun onReceive(c: Context, i: Intent?) {
        c.getSharedPreferences("controls", Context.MODE_PRIVATE)!!
            .edit()!!
            .putLong("sleep_at", 0)!!
            .apply()
        sleepNow(c)
    }

    companion object {

        fun canSleep(c: Context?): Boolean {
            return true
        }

        /**
         * Projector-safe screen-off first (keeps Wanbo projector running); falls back to
         * accessibility sleep.
         */
        fun sleepNow(c: Context?): Boolean {
            if (ControlPanelOverlay.showScreenOff(c)) {
                return true
            }
            return PowerService.sleep()
        }

        fun pending(c: Context?): PendingIntent? {
            return PendingIntent.getBroadcast(
                c,
                0,
                Intent(c, SleepReceiver::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }

        /** Schedules sleep in `minutes` (0 cancels). Survives the launcher being closed. */
        fun setTimer(c: Context, minutes: Int) {
            val am = c.getSystemService(AlarmManager::class.java)
            am!!.cancel(pending(c)!!)
            val at = if (minutes > 0) System.currentTimeMillis() + minutes * 60_000L else 0
            c.getSharedPreferences("controls", Context.MODE_PRIVATE)!!
                .edit()!!
                .putLong("sleep_at", at)!!
                .apply()
            if (minutes > 0) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending(c)!!)
        }

        /** Minutes left on the sleep timer, or 0 when off. */
        fun timerLeft(c: Context): Int {
            val at =
                c.getSharedPreferences("controls", Context.MODE_PRIVATE)!!.getLong("sleep_at", 0)
            val left = at - System.currentTimeMillis()
            return if (left > 0) Math.ceil(left / 60_000.0).toInt() else 0
        }
    }
}
