package com.hadash.kiosk

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class SettingsActivity : Activity() {
    private lateinit var overlayStatus: TextView

    private fun updateOverlayStatus() {
        val ok = Settings.canDrawOverlays(this)
        overlayStatus.text = if (ok) "\"Display over other apps\": allowed (boot start will work)"
        else "\"Display over other apps\": NOT allowed - boot start will be blocked by Android"
    }

    override fun onResume() {
        super.onResume()
        updateOverlayStatus()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val p = Prefs(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(20), dp(24), dp(20))
        }

        fun label(t: String) {
            col.addView(TextView(this).apply {
                text = t; textSize = 14f; setPadding(0, dp(14), 0, dp(2))
            })
        }

        col.addView(TextView(this).apply { text = "HA Dashboard settings"; textSize = 24f })

        label("Home Assistant URL (include your dashboard path if you like)")
        val urlEt = EditText(this).apply {
            setText(p.url)
            hint = "http://192.168.1.10:8123/lovelace/0"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine()
        }
        col.addView(urlEt)

        label("Control server port")
        val portEt = EditText(this).apply {
            setText(p.port.toString())
            inputType = InputType.TYPE_CLASS_NUMBER
            setSingleLine()
        }
        col.addView(portEt)

        label("Access token (Home Assistant sends it as 'Authorization: Bearer <token>')")
        val tokEt = EditText(this).apply { setText(p.token); setSingleLine() }
        col.addView(tokEt)
        col.addView(Button(this).apply {
            text = "Generate new token"
            setOnClickListener { tokEt.setText(Prefs.newToken()) }
        })

        fun sw(t: String, v: Boolean): Switch {
            val s = Switch(this).apply { text = t; isChecked = v; setPadding(0, dp(10), 0, dp(10)) }
            col.addView(s)
            return s
        }
        val awake = sw("Keep screen on", p.keepAwake)
        val immersive = sw("Fullscreen (hide status / navigation bars)", p.immersive)
        val selfSigned = sw("Allow self-signed HTTPS certificates", p.allowSelfSigned)
        val onBoot = sw("Start automatically when the tablet boots", p.startOnBoot)
        overlayStatus = TextView(this).apply { textSize = 13f }
        col.addView(overlayStatus)
        col.addView(Button(this).apply {
            text = "Allow 'Display over other apps' (needed for boot start)"
            setOnClickListener {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                )
            }
        })
        updateOverlayStatus()

        val info = TextView(this).apply {
            textSize = 14f
            setTextIsSelectable(true)
            setPadding(0, dp(16), 0, dp(16))
        }
        col.addView(info)

        fun refreshInfo() {
            val port = portEt.text.toString().toIntOrNull() ?: 8099
            val ips = localIps().ifEmpty { listOf("<tablet-ip>") }
            val tok = tokEt.text.toString()
            info.text = "Control API (use in Home Assistant):\n" +
                ips.joinToString("\n") { "http://$it:$port" } +
                "\n\nToken:\n$tok" +
                "\n\nTest from a computer:\ncurl -X POST -H \"Authorization: Bearer $tok\" " +
                "-H \"Content-Type: application/json\" " +
                "-d '{\"title\":\"Hello\",\"message\":\"It works\"}' http://${ips[0]}:$port/api/notify"
        }
        val watcher = object : TextWatcher {
            override fun afterTextChanged(s: Editable?) { refreshInfo() }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        }
        portEt.addTextChangedListener(watcher)
        tokEt.addTextChangedListener(watcher)
        refreshInfo()

        col.addView(Button(this).apply {
            text = "Save & open dashboard"
            setOnClickListener {
                var u = urlEt.text.toString().trim()
                if (u.isNotEmpty() && !u.contains("://")) u = "http://$u"
                p.url = u
                p.port = (portEt.text.toString().toIntOrNull() ?: 8099).coerceIn(1024, 65535)
                p.token = tokEt.text.toString()
                p.keepAwake = awake.isChecked
                p.immersive = immersive.isChecked
                p.allowSelfSigned = selfSigned.isChecked
                p.startOnBoot = onBoot.isChecked
                Toast.makeText(this@SettingsActivity, "Saved", Toast.LENGTH_SHORT).show()
                startActivity(Intent(this@SettingsActivity, MainActivity::class.java))
                finish()
            }
        })

        col.addView(Button(this).apply {
            text = "Log out / clear web data"
            setOnClickListener {
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()
                WebStorage.getInstance().deleteAllData()
                Toast.makeText(this@SettingsActivity, "Web data cleared", Toast.LENGTH_SHORT).show()
            }
        })

        col.addView(TextView(this).apply {
            text = "Tip: with the dashboard open, touch the screen with 3 fingers to come back here."
            textSize = 13f
            setPadding(0, dp(16), 0, 0)
        })

        setContentView(ScrollView(this).apply { addView(col) })
    }
}
