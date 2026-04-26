package com.yilmazahmet.veritoplama

import android.app.AppOpsManager
import android.content.*
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.yilmazahmet.veritoplama.db.AppDatabase
import kotlinx.coroutines.*
import java.io.*
import java.text.SimpleDateFormat
import java.util.*
import android.os.PowerManager

class MainActivity : AppCompatActivity() {
    private val PREFS_NAME    = "tracker_prefs"
    private val KEY_AUTOSTART = "autostart_prompted"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        checkAndRequestAllPermissions()

        findViewById<Button>(R.id.btnSend).setOnClickListener {
            if (!allPermissionsGranted()) {
                checkAndRequestAllPermissions()
            } else {
                lifecycleScope.launch {
                    val csv = buildCSV()
                    if (csv.lines().size <= 1) {
                        Toast.makeText(this@MainActivity, "Henüz veri yok", Toast.LENGTH_SHORT).show()
                    } else {
                        shareCSVFile(csv)
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Kullanıcı ayarlardan her dönüşünde sıradaki adımı kontrol et
        checkAndRequestAllPermissions()
    }

    // ---------------------------------------------------------------
    // İzin Akışı (Sıralı)
    // ---------------------------------------------------------------

    private fun allPermissionsGranted(): Boolean =
        hasUsageStatsPermission() &&
                isBatteryOptimizationIgnored() &&
                isAutoStartEnabled()

    private fun checkAndRequestAllPermissions() {
        when {
            !hasUsageStatsPermission() -> {
                showPermissionDialog(
                    title   = "Kullanım İstatistikleri İzni",
                    message = "Uygulama kullanım verilerini toplayabilmek için bu izin gereklidir.",
                    action  = { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
                )
            }

            !isBatteryOptimizationIgnored() -> {
                showPermissionDialog(
                    title   = "Arka Plan İzni",
                    message = "Veriler ekran kapalıyken de kaydedilebilsin diye bu izni onaylayın.",
                    action  = { requestBatteryOptimizationExemption() }
                )
            }

            AutoStartHelper.isSupported(this) && !isAutoStartEnabled() -> {
                showAutoStartDialog()
            }

            else -> {
                // Tüm izinler tamam → servisi başlat
                startTrackingService()
            }
        }
    }

    // ---------------------------------------------------------------
    // Servis
    // ---------------------------------------------------------------

    private fun startTrackingService() {
        val intent = Intent(this, UsageTrackingService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            startForegroundService(intent)
        else
            startService(intent)
    }

    // ---------------------------------------------------------------
    // İzin Kontrolleri
    // ---------------------------------------------------------------

    private fun hasUsageStatsPermission(): Boolean {
        val appOps = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode   = appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            packageName
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun isBatteryOptimizationIgnored(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(packageName)
    }

    private fun isAutoStartEnabled(): Boolean =
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_AUTOSTART, false)

    private fun showPermissionDialog(title: String, message: String, action: () -> Unit) {
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("Ayarlara Git") { _, _ -> action() }
            .setNegativeButton("Şimdi Değil", null)
            .setCancelable(false)
            .show()
    }

    private fun requestBatteryOptimizationExemption() {
        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:$packageName")
        }
        startActivity(intent)
    }

    private fun showAutoStartDialog() {
        val manufacturer = Build.MANUFACTURER.replaceFirstChar { it.uppercase() }

        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("$manufacturer: Otomatik Başlatma")
            .setMessage(
                "Arka planda çalışmaya devam edebilmek için " +
                        "uygulamayı otomatik başlatma listesine ekleyin.\n\n" +
                        "Açılan ekranda \"${getAppName()}\" uygulamasını bulup " +
                        "yanındaki anahtarı açın."
            )
            .setPositiveButton("Ayarlara Git") { _, _ ->
                markAutoStartSeen()
                val intent = AutoStartHelper.getAutoStartIntent(this)
                try {
                    startActivity(intent ?: Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.parse("package:$packageName")
                    })
                } catch (e: Exception) {
                    startTrackingService()
                }
            }
            .setNegativeButton("Atla") { _, _ ->
                markAutoStartSeen()
                startTrackingService()
            }
            .setCancelable(false)
            .show()
    }

    private fun markAutoStartSeen() {
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_AUTOSTART, true).apply()
    }

    private fun getAppName(): String =
        packageManager.getApplicationLabel(applicationInfo).toString()

    private suspend fun buildCSV(): String = withContext(Dispatchers.IO) {
        val sessions   = AppDatabase.getInstance(applicationContext).sessionDao().getAllSessions()
        val dayFormat  = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault())
        val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

        buildString {
            append("Tarih,Uygulama_Adi,Paket_Adi,Baslangic,Bitis,Sure_Saniye\n")
            for (s in sessions) {
                append("${dayFormat.format(Date(s.startTime))},${s.appName},${s.packageName}," +
                        "${timeFormat.format(Date(s.startTime))},${timeFormat.format(Date(s.endTime))}," +
                        "${s.durationSeconds}\n")
            }
        }
    }

    private fun shareCSVFile(csvContent: String) {
        try {
            val file = File(cacheDir, "kullanim_verileri_${System.currentTimeMillis()}.csv")
            FileOutputStream(file).use { it.write(csvContent.toByteArray()) }

            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)

            startActivity(Intent.createChooser(
                Intent(Intent.ACTION_SEND).apply {
                    type = "text/csv"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }, "Veriyi Gönder"
            ))
        } catch (e: Exception) {
            Toast.makeText(this, "Hata: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }
}