package com.fise.conductor

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Guarda datos en el teléfono. La cola de mensajes recibidos sobrevive aunque no haya internet o se cierre la app. */
object Store {
    private fun prefs(c: Context) = c.getSharedPreferences("fise", Context.MODE_PRIVATE)

    fun get(c: Context, k: String): String = prefs(c).getString(k, "") ?: ""
    fun put(c: Context, k: String, v: String) { prefs(c).edit().putString(k, v).apply() }

    private fun readArray(c: Context, k: String): JSONArray {
        val raw = get(c, k)
        return try { if (raw.isEmpty()) JSONArray() else JSONArray(raw) } catch (e: Exception) { JSONArray() }
    }

    @Synchronized fun queue(c: Context): JSONArray = readArray(c, "queue")
    @Synchronized fun setQueue(c: Context, a: JSONArray) { put(c, "queue", a.toString()) }
    @Synchronized fun enqueue(c: Context, o: JSONObject) { val a = readArray(c, "queue"); a.put(o); put(c, "queue", a.toString()) }

    /** Mensajes que el servidor rechazó (no se borran: quedan guardados como evidencia local). */
    @Synchronized fun reject(c: Context, o: JSONObject) { val a = readArray(c, "rejected"); a.put(o); put(c, "rejected", a.toString()) }
    @Synchronized fun rejectedCount(c: Context): Int = readArray(c, "rejected").length()
}
