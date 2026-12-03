package com.fise.conductor

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.telephony.SmsManager
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Servicio que mantiene el teléfono conectado al servidor:
 *  1) sube los SMS recibidos,
 *  2) pide los envíos pendientes (solo a números de prueba), los envía y avisa el resultado.
 * Un envío incierto (el teléfono no pudo informar) NO se repite solo.
 */
class SyncService : Service() {
    @Volatile private var running = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("fise", "Conexión con el servidor", NotificationManager.IMPORTANCE_LOW))
        val n = buildNotification("Conectando…")
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(1, n)
        if (!running) {
            running = true
            Thread { loop() }.start()
        }
        return START_STICKY
    }

    override fun onDestroy() { running = false; super.onDestroy() }

    private fun buildNotification(text: String): Notification =
        Notification.Builder(this, "fise").setSmallIcon(android.R.drawable.stat_notify_sync).setContentTitle("FISE Conductor").setContentText(text).setOngoing(true).build()

    private fun status(text: String) {
        Store.put(this, "status", text)
        getSystemService(NotificationManager::class.java).notify(1, buildNotification(text))
    }

    private fun loop() {
        val hour = SimpleDateFormat("HH:mm:ss", Locale.US)
        while (running) {
            try {
                if (Store.get(this, "token").isEmpty()) {
                    status("Abre la app e ingresa")
                } else {
                    cycle()
                    status("Conectado · " + hour.format(Date()))
                }
            } catch (e: Api.ApiError) {
                status(if (e.status == 401) "Sesión vencida: abre la app e ingresa de nuevo" else (e.message ?: "Error"))
            } catch (e: Exception) {
                status("Sin conexión con el servidor (se reintenta solo)")
            }
            try { Thread.sleep(5000) } catch (e: InterruptedException) { return }
        }
    }

    private fun cycle() {
        val c = applicationContext
        // 1) Subir SMS recibidos
        val q = Store.queue(c)
        val rest = JSONArray()
        var failure: Exception? = null
        var i = 0
        while (i < q.length()) {
            val o = q.getJSONObject(i)
            try {
                Api.call(c, "POST", "/device/sms/inbound", o)
            } catch (e: Api.ApiError) {
                if (e.status == 401 || e.status >= 500) { rest.put(o); failure = e }
                else Store.reject(c, o) // el servidor lo rechazó (por ejemplo, línea que no es de este teléfono): se guarda aparte, no se pierde
            } catch (e: Exception) {
                rest.put(o); failure = e
            }
            i++
            if (failure != null) { while (i < q.length()) { rest.put(q.getJSONObject(i)); i++ } }
        }
        Store.setQueue(c, rest)
        if (failure != null) throw failure

        // 2) Enviar lo pendiente (el servidor solo entrega números de prueba autorizados)
        val pend = Api.call(c, "GET", "/device/sms/pending").optJSONArray("items") ?: JSONArray()
        for (k in 0 until pend.length()) {
            val m = pend.getJSONObject(k)
            val id = m.getString("id")
            try {
                val sm = smsManager()
                val parts = sm.divideMessage(m.getString("body"))
                sm.sendMultipartTextMessage(m.getString("to_number"), null, parts, null, null)
                report(id, "sent", null)
            } catch (e: Exception) {
                report(id, "failed", e.message ?: "Falló el envío")
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun smsManager(): SmsManager = if (Build.VERSION.SDK_INT >= 31) getSystemService(SmsManager::class.java) else SmsManager.getDefault()

    private fun report(id: String, status: String, error: String?) {
        val body = org.json.JSONObject().put("status", status)
        if (error != null) body.put("error", error.take(250))
        var tries = 0
        while (tries < 3) {
            try { Api.call(applicationContext, "POST", "/device/sms/$id/result", body); return } catch (e: Exception) { tries++; try { Thread.sleep(1500) } catch (x: InterruptedException) { return } }
        }
    }
}
