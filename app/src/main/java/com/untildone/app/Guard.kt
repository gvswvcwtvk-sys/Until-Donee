package com.untildone.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.telecom.TelecomManager
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray

object Guard {
    fun startPrayer(ctx: Context, name: String, durMs: Long) {
        ctx.startForegroundService(
            Intent(ctx, GuardService::class.java)
                .putExtra("mode", "prayer").putExtra("n", name).putExtra("dur", durMs)
        )
    }

    fun refresh(ctx: Context) {
        val on = ctx.getSharedPreferences("ud", Context.MODE_PRIVATE).getBoolean("focus", false)
        val i = Intent(ctx, GuardService::class.java).putExtra("mode", "focus")
        if (on) ctx.startForegroundService(i) else ctx.startService(i)
    }
}

class GuardService : Service() {
    private val h = Handler(Looper.getMainLooper())
    private var wm: WindowManager? = null
    private var box: LinearLayout? = null
    private var tTitle: TextView? = null
    private var tSub: TextView? = null
    private var tBtn: Button? = null
    private var shown = false
    private var prayerEnd = 0L
    private var prayerName = "Dhuhr"
    private var focus = false
    private var cur: String? = null
    private var lastQ = 0L
    private var player: MediaPlayer? = null
    private var blockedRaw = ""
    private var blocked: Set<String> = emptySet()
    private val loop = object : Runnable {
        override fun run() {
            tick()
            h.postDelayed(this, 800)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startFg()
        val mode = intent?.getStringExtra("mode")
        if (mode == "prayer" && intent != null) {
            prayerName = intent.getStringExtra("n") ?: "Dhuhr"
            prayerEnd = System.currentTimeMillis() + intent.getLongExtra("dur", 300000L)
            wake()
            playAdhan()
        }
        h.removeCallbacks(loop)
        h.post(loop)
        return START_STICKY
    }

    private fun startFg() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("guard", "Until Done", NotificationManager.IMPORTANCE_LOW))
        val pi = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, "guard")
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setContentTitle("Until Done")
            .setContentText("Mission guard is on")
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, n)
        }
    }

    @Suppress("DEPRECATION")
    private fun tick() {
        val now = System.currentTimeMillis()
        val sp = getSharedPreferences("ud", Context.MODE_PRIVATE)
        focus = sp.getBoolean("focus", false)
        val praying = now < prayerEnd
        if (!praying && !focus) {
            hide()
            stopAdhan()
            h.removeCallbacks(loop)
            stopForeground(true)
            stopSelf()
            return
        }
        val raw = sp.getString("blocked", "[]") ?: "[]"
        if (raw != blockedRaw) {
            blockedRaw = raw
            val a = JSONArray(raw)
            val s = HashSet<String>()
            for (i in 0 until a.length()) s.add(a.getString(i))
            blocked = s
        }
        val fg = foreground()
        val block = if (praying) {
            fg == null || !dialers().contains(fg)
        } else {
            fg != null && fg != packageName && blocked.contains(fg)
        }
        if (block) show(praying, prayerEnd - now) else hide()
    }

    @Suppress("DEPRECATION")
    private fun foreground(): String? {
        val um = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        val from = if (lastQ == 0L) now - 60000L else lastQ - 2000L
        val ev = um.queryEvents(from, now)
        val e = UsageEvents.Event()
        while (ev.hasNextEvent()) {
            ev.getNextEvent(e)
            if (e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                cur = e.packageName
            } else if (e.eventType == UsageEvents.Event.MOVE_TO_BACKGROUND && e.packageName == cur) {
                cur = null
            }
        }
        lastQ = now
        return cur
    }

    private fun dialers(): Set<String> {
        val s = hashSetOf(
            "com.android.incallui", "com.google.android.dialer", "com.samsung.android.incallui",
            "com.android.dialer", "com.android.server.telecom"
        )
        try {
            getSystemService(TelecomManager::class.java)?.defaultDialerPackage?.let { s.add(it) }
        } catch (e: Exception) {
        }
        return s
    }

    private fun ar(n: String) = when (n) {
        "Fajr" -> "الفجر"
        "Dhuhr" -> "الظهر"
        "Asr" -> "العصر"
        "Maghrib" -> "المغرب"
        "Isha" -> "العشاء"
        else -> n
    }

    private fun build() {
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val b = LinearLayout(this)
        b.orientation = LinearLayout.VERTICAL
        b.gravity = Gravity.CENTER
        b.setBackgroundColor(Color.parseColor("#060A14"))
        b.setPadding(48, 48, 48, 48)
        val t = TextView(this)
        t.setTextColor(Color.WHITE)
        t.textSize = 44f
        t.gravity = Gravity.CENTER
        val s = TextView(this)
        s.setTextColor(Color.parseColor("#7AA6FF"))
        s.textSize = 22f
        s.gravity = Gravity.CENTER
        s.setPadding(0, 32, 0, 32)
        val bt = Button(this)
        bt.text = "Back to mission"
        bt.setOnClickListener {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        b.addView(t)
        b.addView(s)
        b.addView(bt)
        box = b
        tTitle = t
        tSub = s
        tBtn = bt
    }

    private fun show(praying: Boolean, left: Long) {
        if (!Settings.canDrawOverlays(this)) return
        if (box == null) build()
        if (praying) {
            tTitle?.text = "روح صلي"
            val s = (left / 1000).coerceAtLeast(0)
            tSub?.text = "حان الآن موعد أذان " + ar(prayerName) + "\n" + (s / 60) + ":" + (s % 60).toString().padStart(2, '0')
            tBtn?.visibility = View.GONE
        } else {
            tTitle?.text = "Finish your mission."
            tSub?.text = "This app is covered until you complete it."
            tBtn?.visibility = View.VISIBLE
        }
        if (!shown) {
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                    WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                PixelFormat.OPAQUE
            )
            wm?.addView(box, lp)
            shown = true
        }
    }

    private fun hide() {
        if (shown) {
            try {
                wm?.removeView(box)
            } catch (e: Exception) {
            }
            shown = false
        }
    }

    @Suppress("DEPRECATION")
    private fun wake() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            pm.newWakeLock(PowerManager.FULL_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "ud:adhan").acquire(10000L)
        } catch (e: Exception) {
        }
    }

    private fun playAdhan() {
        stopAdhan()
        try {
            val id = resources.getIdentifier("adhan", "raw", packageName)
            val mp = MediaPlayer()
            if (id != 0) {
                val afd = resources.openRawResourceFd(id)
                mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                afd.close()
            } else {
                mp.setDataSource(this, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM))
            }
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            mp.setOnCompletionListener {
                it.release()
                player = null
            }
            mp.prepare()
            mp.start()
            player = mp
        } catch (e: Exception) {
        }
    }

    private fun stopAdhan() {
        try {
            player?.stop()
            player?.release()
        } catch (e: Exception) {
        }
        player = null
    }

    override fun onDestroy() {
        h.removeCallbacks(loop)
        hide()
        stopAdhan()
        super.onDestroy()
    }
}
