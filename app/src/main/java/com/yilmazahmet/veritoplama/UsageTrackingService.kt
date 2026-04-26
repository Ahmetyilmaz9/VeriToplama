package com.yilmazahmet.veritoplama

import android.app.*
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.*
import androidx.core.app.NotificationCompat
import com.yilmazahmet.veritoplama.db.AppDatabase
import com.yilmazahmet.veritoplama.db.AppSession
import kotlinx.coroutines.*

class UsageTrackingService : Service() {

    companion object {
        // Ekran kapalıyken daha seyrek tara, açıkken daha sık
        private const val POLL_ACTIVE   = 3 * 60 * 1000L    // 3 dk  (ekran açık)
        private const val POLL_IDLE     = 15 * 60 * 1000L   // 15 dk (ekran kapalı)
        private const val CHANNEL_ID    = "usage_tracker_channel"
        private const val NOTIF_ID      = 1001
        private const val PREFS_NAME    = "tracker_prefs"
        private const val KEY_LAST_TS   = "last_timestamp"
    }

    private lateinit var db: AppDatabase
    private lateinit var wakeLock: PowerManager.WakeLock
    private val scope   = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val handler = Handler(Looper.getMainLooper())

    // ---------------------------------------------------------------
    // Servis Yaşam Döngüsü
    // ---------------------------------------------------------------
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            handler.removeCallbacksAndMessages(null)
            when (intent.action) {
                Intent.ACTION_SCREEN_ON  -> scheduleNext(POLL_ACTIVE)
                Intent.ACTION_SCREEN_OFF -> scheduleNext(POLL_IDLE)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        db = AppDatabase.getInstance(this)
        setupWakeLock()
        createNotificationChannel()
        startForeground(NOTIF_ID, buildNotification())
        registerScreenReceiver()
        scheduleNext(POLL_ACTIVE) // Başlangıçta aktif modda başla
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY

    override fun onBind(intent: Intent?) = null

    override fun onDestroy() {
        super.onDestroy()
        unregisterReceiver(screenReceiver)
        handler.removeCallbacksAndMessages(null)
        scope.cancel()
        if (wakeLock.isHeld) wakeLock.release()
    }

    // ---------------------------------------------------------------
    // WakeLock — Tarama sırasında CPU'nun uyumasını engeller
    // ---------------------------------------------------------------

    private fun setupWakeLock() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "UsageTracker::WakeLock"
        )
    }

    private fun registerScreenReceiver() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        registerReceiver(screenReceiver, filter)
    }

    // ---------------------------------------------------------------
    // Polling
    // ---------------------------------------------------------------

    private fun scheduleNext(delayMs: Long) {
        handler.postDelayed({
            scope.launch {
                // Sadece tarama süresince WakeLock tut, bırak
                wakeLock.acquire(30_000L) // max 30 saniye
                try {
                    processNewEvents()
                } finally {
                    if (wakeLock.isHeld) wakeLock.release()
                }
            }
            val isScreenOn = (getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive
            scheduleNext(if (isScreenOn) POLL_ACTIVE else POLL_IDLE)
        }, delayMs)
    }

    private suspend fun processNewEvents() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        // İlk çalışmada: son 7 günü tara. Sonrasında: kaldığı yerden devam et.
        val sevenDaysAgo = System.currentTimeMillis() - 7 * 24 * 60 * 60 * 1000L
        val lastTimestamp = prefs.getLong(KEY_LAST_TS, sevenDaysAgo)

        val usm     = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val endTime = System.currentTimeMillis()
        val events  = usm.queryEvents(lastTimestamp, endTime)
        val event   = UsageEvents.Event()

        // Her paketin en son RESUMED zamanını tutar
        val resumedMap     = mutableMapOf<String, Long>()
        var latestTimestamp = lastTimestamp

        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            latestTimestamp = maxOf(latestTimestamp, event.timeStamp)

            when (event.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> {
                    // Uygulamanın ekrana geldiği an
                    resumedMap[event.packageName] = event.timeStamp
                }

                UsageEvents.Event.ACTIVITY_PAUSED -> {
                    // Uygulamanın arka plana geçtiği an → süreyi hesapla
                    val resumedAt = resumedMap.remove(event.packageName) ?: continue
                    val duration  = (event.timeStamp - resumedAt) / 1000  // saniye

                    if (duration > 0) {
                        db.sessionDao().insert(
                            AppSession(
                                packageName = event.packageName,
                                appName = resolveAppName(event.packageName),
                                startTime = resumedAt,
                                endTime = event.timeStamp,
                                durationSeconds = duration
                            )
                        )
                    }
                }
            }
        }

        // Bir sonraki taramanın başlangıç noktasını kaydet
        prefs.edit().putLong(KEY_LAST_TS, latestTimestamp).apply()
    }

    // ---------------------------------------------------------------
    // Yardımcı Fonksiyonlar
    // ---------------------------------------------------------------

    private fun resolveAppName(packageName: String): String =
        try {
            val info = packageManager.getApplicationInfo(packageName, 0)
            packageManager.getApplicationLabel(info).toString()
        } catch (e: Exception) {
            packageName   // Uygulama adı bulunamazsa paket adını kullan
        }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Kullanım Takibi",
                NotificationManager.IMPORTANCE_LOW   // Sessiz bildirim
            )
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Veri Takibi Aktif")
            .setContentText("Uygulama kullanım verileri toplanıyor.")
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
}