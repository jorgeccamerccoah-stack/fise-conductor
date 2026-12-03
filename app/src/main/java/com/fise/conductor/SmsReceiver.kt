package com.fise.conductor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Cada SMS que llega al teléfono se guarda primero en el teléfono y luego se sube al servidor (así no se pierde sin internet). */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val line = Store.get(c, "line_id")
        if (line.isEmpty()) return
        val msgs = Telephony.Sms.Intents.getMessagesFromIntent(i) ?: return
        val bySender = LinkedHashMap<String, StringBuilder>()
        var ts = System.currentTimeMillis()
        for (m in msgs) {
            bySender.getOrPut(m.originatingAddress ?: "desconocido") { StringBuilder() }.append(m.messageBody ?: "")
            ts = m.timestampMillis
        }
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        for ((from, body) in bySender) {
            val o = JSONObject()
                .put("line_id", line)
                .put("counterpart", from)
                .put("body", body.toString())
                .put("occurred_at", fmt.format(Date(ts)))
                .put("client_msg_id", "$ts-$from-${body.toString().hashCode()}")
            Store.enqueue(c, o)
        }
        try { c.startForegroundService(Intent(c, SyncService::class.java)) } catch (e: Exception) { /* el servicio ya activo lo sube en su próximo ciclo */ }
    }
}
