package com.hadash.kiosk

import android.content.Context
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.UUID

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("hadash", Context.MODE_PRIVATE)

    var url: String
        get() = sp.getString("url", "") ?: ""
        set(v) { sp.edit().putString("url", v.trim()).apply() }

    var port: Int
        get() = sp.getInt("port", 8099)
        set(v) { sp.edit().putInt("port", v).apply() }

    var token: String
        get() {
            val t = sp.getString("token", null)
            if (!t.isNullOrBlank()) return t
            val n = newToken()
            sp.edit().putString("token", n).apply()
            return n
        }
        set(v) { sp.edit().putString("token", v.trim().ifEmpty { newToken() }).apply() }

    var keepAwake: Boolean
        get() = sp.getBoolean("keepAwake", true)
        set(v) { sp.edit().putBoolean("keepAwake", v).apply() }

    var immersive: Boolean
        get() = sp.getBoolean("immersive", true)
        set(v) { sp.edit().putBoolean("immersive", v).apply() }

    var startOnBoot: Boolean
        get() = sp.getBoolean("startOnBoot", true)
        set(v) { sp.edit().putBoolean("startOnBoot", v).apply() }

    var allowSelfSigned: Boolean
        get() = sp.getBoolean("selfSigned", false)
        set(v) { sp.edit().putBoolean("selfSigned", v).apply() }

    companion object {
        fun newToken(): String = UUID.randomUUID().toString().replace("-", "")
    }
}

fun localIps(): List<String> = try {
    NetworkInterface.getNetworkInterfaces().toList()
        .flatMap { it.inetAddresses.toList() }
        .filter { !it.isLoopbackAddress && it is Inet4Address }
        .mapNotNull { it.hostAddress }
} catch (e: Exception) {
    emptyList()
}
