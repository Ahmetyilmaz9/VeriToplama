package com.yilmazahmet.veritoplama

import android.content.Context
import android.content.Intent
import android.os.Build

object AutoStartHelper {

    // Üretici → Intent eşleştirme tablosu
    private val manufacturerIntents: Map<String, List<Intent>> = mapOf(

        "xiaomi" to listOf(
            Intent().setClassName(
                "com.miui.securitycenter",
                "com.miui.permcenter.autostart.AutoStartManagementActivity"
            )
        ),

        "oppo" to listOf(
            Intent().setClassName(
                "com.coloros.safecenter",
                "com.coloros.safecenter.permission.startup.FakeActivity"
            ),
            Intent().setClassName(
                "com.oppo.safe",
                "com.oppo.safe.permission.startup.FakeActivity"
            )
        ),

        "vivo" to listOf(
            Intent().setClassName(
                "com.vivo.permissionmanager",
                "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"
            )
        ),

        "huawei" to listOf(
            Intent().setClassName(
                "com.huawei.systemmanager",
                "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"
            ),
            // Eski EMUI versiyonları için fallback
            Intent().setClassName(
                "com.huawei.systemmanager",
                "com.huawei.systemmanager.optimize.process.ProtectActivity"
            )
        ),

        "samsung" to listOf(
            Intent().setClassName(
                "com.samsung.android.lool",
                "com.samsung.android.sm.ui.battery.BatteryActivity"
            )
        ),

        "oneplus" to listOf(
            Intent().setClassName(
                "com.oneplus.security",
                "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity"
            )
        ),

        "asus" to listOf(
            Intent().setClassName(
                "com.asus.mobilemanager",
                "com.asus.mobilemanager.powersaver.PowerSaverSettings"
            )
        ),

        "meizu" to listOf(
            Intent().setClassName(
                "com.meizu.safe",
                "com.meizu.safe.permission.SmartPermissionActivity"
            )
        )
    )

    /**
     * Cihazın üreticisine göre otomatik başlatma ayar ekranını açar.
     * Desteklenmeyen cihazlarda null döner.
     */
    fun getAutoStartIntent(context: Context): Intent? {
        val manufacturer = Build.MANUFACTURER.lowercase()

        val intents = manufacturerIntents[manufacturer] ?: return null

        // Hangi Intent çalışıyor? İlk geçerlisini döndür.
        for (intent in intents) {
            val resolveInfo = context.packageManager.resolveActivity(intent, 0)
            if (resolveInfo != null) return intent
        }

        return null
    }

    fun isSupported(context: Context): Boolean =
        getAutoStartIntent(context) != null
}