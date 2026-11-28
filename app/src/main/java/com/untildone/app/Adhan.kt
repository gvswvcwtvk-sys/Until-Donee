package com.untildone.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.json.JSONObject

object Adhan {
    private fun pi(ctx: Context, t: Long, name: String): PendingIntent {
        val i = Intent(ctx, AdhanReceiver::class.java).putExtra("n", name)
        return PendingIntent.getBroadcast(
            ctx, (t / 60000L).toInt(), i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun scheduleAll(ctx: Context) {
        val sp = ctx.getSharedPreferences("ud", Context.MODE_PRIVATE)
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        (sp.getString("armed", "") ?: "").split(",").filter { it.isNotEmpty() }
            .forEach { am.cancel(pi(ctx, it.toLong(), "")) }
        val j = JSONObject(sp.getString("sched", "{}") ?: "{}")
        if (!j.optBoolean("on", true)) {
            sp.edit().putString("armed", "").apply()
            return
        }
        sp.edit().putInt("min", j.optInt("min", 5)).apply()
        val arr = j.optJSONArray("t") ?: return
        val now = System.currentTimeMillis()
        val armed = ArrayList<String>()
        val show = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        for (k in 0 until arr.length()) {
            val e = arr.getJSONArray(k)
            val t = e.getLong(1)
            if (t <= now) continue
            am.setAlarmClock(AlarmManager.AlarmClockInfo(t, show), pi(ctx, t, e.getString(0)))
            armed.add(t.toString())
        }
        sp.edit().putString("armed", armed.joinToString(",")).apply()
    }
}

class AdhanReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val n = intent.getStringExtra("n") ?: "Dhuhr"
        val min = ctx.getSharedPreferences("ud", Context.MODE_PRIVATE).getInt("min", 5)
        Guard.startPrayer(ctx, n, min * 60000L)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Adhan.scheduleAll(ctx)
    }
}
