package com.untildone.app

import android.Manifest
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.webkit.JavascriptInterface
import org.json.JSONArray
import org.json.JSONObject

class Bridge(private val ctx: Context) {
    private val sp = ctx.getSharedPreferences("ud", Context.MODE_PRIVATE)

    @JavascriptInterface
    fun schedule(json: String) {
        sp.edit().putString("sched", json).apply()
        Adhan.scheduleAll(ctx)
    }

    @JavascriptInterface
    fun setBlocked(json: String) {
        sp.edit().putString("blocked", json).apply()
    }

    @JavascriptInterface
    fun focus(on: Boolean) {
        sp.edit().putBoolean("focus", on).apply()
        Guard.refresh(ctx)
    }

    @JavascriptInterface
    fun test() {
        Guard.startPrayer(ctx, "Dhuhr", 10000L)
    }

    @JavascriptInterface
    fun apps(): String {
        val pm = ctx.packageManager
        val q = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val seen = HashSet<String>()
        val arr = JSONArray()
        pm.queryIntentActivities(q, 0)
            .sortedBy { it.loadLabel(pm).toString().lowercase() }
            .forEach {
                val p = it.activityInfo.packageName
                if (p != ctx.packageName && seen.add(p)) {
                    arr.put(JSONObject().put("p", p).put("l", it.loadLabel(pm).toString()))
                }
            }
        return arr.toString()
    }

    @Suppress("DEPRECATION")
    @JavascriptInterface
    fun perms(): String {
        val o = JSONObject()
        val ao = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = ao.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), ctx.packageName)
        o.put("usage", mode == AppOpsManager.MODE_ALLOWED)
        o.put("overlay", Settings.canDrawOverlays(ctx))
        o.put("notif", android.os.Build.VERSION.SDK_INT < 33 ||
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
        val pw = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
        o.put("battery", pw.isIgnoringBatteryOptimizations(ctx.packageName))
        return o.toString()
    }

    @JavascriptInterface
    fun openPerm(name: String) {
        val pkg = Uri.parse("package:" + ctx.packageName)
        val i: Intent? = when (name) {
            "usage" -> Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
            "overlay" -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg)
            "notif" -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
            "battery" -> Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg)
            else -> null
        }
        if (i != null) {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(i)
        }
    }
}
