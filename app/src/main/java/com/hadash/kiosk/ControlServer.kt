package com.hadash.kiosk

import fi.iki.elonen.NanoHTTPD
import fi.iki.elonen.NanoHTTPD.IHTTPSession
import fi.iki.elonen.NanoHTTPD.Response
import org.json.JSONObject
import java.security.MessageDigest

/** What Home Assistant can ask the tablet to do. Called from the HTTP thread. */
interface ControlHandler {
    fun navigate(target: String)
    fun popup(title: String, message: String, button: String)
    fun dismiss()
    fun reload()
    fun brightness(value: Int)
    fun status(): JSONObject
}

class ControlServer(
    port: Int,
    private val token: String,
    private val handler: ControlHandler
) : NanoHTTPD(port) {

    private fun reply(status: Response.Status, obj: JSONObject): Response =
        NanoHTTPD.newFixedLengthResponse(status, "application/json", obj.toString())

    private fun ok() = reply(Response.Status.OK, JSONObject().put("ok", true))
    private fun err(status: Response.Status, msg: String) =
        reply(status, JSONObject().put("ok", false).put("error", msg))

    override fun serve(session: IHTTPSession): Response {
        val args = HashMap<String, String>()
        try {
            val files = HashMap<String, String>()
            session.parseBody(files)
            args.putAll(session.parms)
            files["postData"]?.let { body ->
                try {
                    val j = JSONObject(body)
                    for (k in j.keys()) args[k] = j.optString(k)
                } catch (_: Exception) {
                }
            }
        } catch (e: Exception) {
            return err(Response.Status.BAD_REQUEST, "bad request")
        }

        val given = session.headers["authorization"]?.removePrefix("Bearer ")?.trim()
            ?: args["token"] ?: ""
        if (!MessageDigest.isEqual(given.toByteArray(), token.toByteArray())) {
            return err(Response.Status.UNAUTHORIZED, "invalid token")
        }

        return when (session.uri.trimEnd('/')) {
            "/api/status" -> reply(Response.Status.OK, handler.status())

            "/api/navigate" -> {
                val target = args["path"] ?: args["url"] ?: ""
                if (target.isBlank()) return err(Response.Status.BAD_REQUEST, "path required")
                handler.navigate(target.trim())
                ok()
            }

            "/api/notify", "/api/popup" -> {
                val title = args["title"] ?: ""
                val message = args["message"] ?: ""
                if (title.isBlank() && message.isBlank()) {
                    return err(Response.Status.BAD_REQUEST, "title or message required")
                }
                handler.popup(title, message, args["button"] ?: "Close")
                ok()
            }

            "/api/dismiss" -> { handler.dismiss(); ok() }
            "/api/reload" -> { handler.reload(); ok() }

            "/api/brightness" -> {
                val v = args["value"]?.toIntOrNull()
                    ?: return err(Response.Status.BAD_REQUEST, "value 0-255 (or -1 for system default)")
                handler.brightness(v)
                ok()
            }

            else -> err(Response.Status.NOT_FOUND, "unknown endpoint")
        }
    }
}
