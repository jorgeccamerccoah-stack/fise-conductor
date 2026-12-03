package com.fise.conductor

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object Api {
    class ApiError(val status: Int, message: String) : Exception(message)

    /** Llama al servidor. Si la respuesta es una lista, se devuelve dentro de "items". */
    fun call(c: Context, method: String, path: String, body: JSONObject? = null, auth: Boolean = true): JSONObject {
        val base = Store.get(c, "server").trim().trimEnd('/')
        val conn = URL(base + path).openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = 10000
        conn.readTimeout = 15000
        conn.setRequestProperty("content-type", "application/json")
        if (auth) conn.setRequestProperty("authorization", "Bearer " + Store.get(c, "token"))
        if (body != null) {
            conn.doOutput = true
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        }
        val code = conn.responseCode
        val stream = if (code < 400) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
        conn.disconnect()
        if (code >= 400) {
            val msg = try { JSONObject(text).optString("message", "Error $code") } catch (e: Exception) { "Error $code" }
            throw ApiError(code, msg)
        }
        val t = text.trim()
        return when {
            t.isEmpty() -> JSONObject()
            t.startsWith("[") -> JSONObject().put("items", JSONArray(t))
            else -> JSONObject(t)
        }
    }
}
