package com.hadash.kiosk

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Launches the dashboard after the tablet boots.
 * On Android 10+ a background app may only start an activity if it holds the
 * "Display over other apps" permission, which the settings screen asks for.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val a = intent.action
        if (a != Intent.ACTION_BOOT_COMPLETED &&
            a != "android.intent.action.QUICKBOOT_POWERON" &&
            a != Intent.ACTION_MY_PACKAGE_REPLACED
        ) return
        val prefs = Prefs(context)
        if (!prefs.startOnBoot || prefs.url.isBlank()) return
        try {
            context.startActivity(
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) {
        }
    }
}
