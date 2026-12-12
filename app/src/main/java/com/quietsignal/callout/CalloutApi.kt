package com.quietsignal.callout

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class CalloutApi(private val endpoint: String = BackendConfig.API_BASE_URL) {
    fun get(action: String, values: Map<String, String> = emptyMap()): JSONObject {
        val params = values + ("action" to action)
        val query = params.entries.joinToString("&") { "${enc(it.key)}=${enc(it.value)}" }
        val connection = (URL("$endpoint?$query").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 20000
            readTimeout = 25000
            instanceFollowRedirects = true
        }
        try {
            val stream = if (connection.responseCode in 200..299) connection.inputStream else connection.errorStream
            val body = stream.bufferedReader().use { it.readText() }
            val result = JSONObject(body)
            if (!result.optBoolean("ok")) throw IllegalStateException(result.optString("error", "Backend request failed"))
            return result.optJSONObject("data") ?: JSONObject()
        } finally {
            connection.disconnect()
        }
    }

    private fun enc(value: String) = URLEncoder.encode(value, Charsets.UTF_8.name())
}
