package com.fise.conductor

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import org.json.JSONObject

/** Pantalla única del conductor: ingresar, elegir la línea de este teléfono y dejar el servicio conectado. */
class MainActivity : Activity() {
    private lateinit var server: EditText
    private lateinit var user: EditText
    private lateinit var pin: EditText
    private lateinit var info: TextView
    private lateinit var spinner: Spinner
    private lateinit var enter: Button
    private val ui = Handler(Looper.getMainLooper())
    private var lineIds = listOf<String>()

    private fun label(t: String) = TextView(this).apply { text = t; textSize = 15f; setPadding(0, 24, 0, 4) }
    private fun field(hint: String, type: Int) = EditText(this).apply { this.hint = hint; inputType = type }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(40, 40, 40, 40) }
        box.addView(TextView(this).apply { text = "FISE Conductor"; textSize = 24f })
        box.addView(TextView(this).apply { text = "Versión de PRUEBA: solo envía a números de prueba autorizados."; textSize = 13f })
        box.addView(label("Dirección del servidor"))
        server = field("http://192.168.1.15:3000", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        box.addView(server)
        box.addView(label("Usuario"))
        user = field("ej. juan.perez", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        box.addView(user)
        box.addView(label("PIN"))
        pin = field("PIN de 4 dígitos", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD)
        box.addView(pin)
        enter = Button(this).apply { text = "Ingresar"; setOnClickListener { login() } }
        box.addView(enter)
        box.addView(label("Línea de este teléfono"))
        spinner = Spinner(this)
        box.addView(spinner)
        info = TextView(this).apply { textSize = 15f; setPadding(0, 24, 0, 0) }
        box.addView(info)
        setContentView(ScrollView(this).apply { addView(box) })

        server.setText(Store.get(this, "server"))
        user.setText(Store.get(this, "username"))
        askPermissions()
        if (Store.get(this, "token").isNotEmpty()) loadLines()
        tick()
    }

    private fun askPermissions() {
        val p = mutableListOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.SEND_SMS)
        if (Build.VERSION.SDK_INT >= 33) p.add(Manifest.permission.POST_NOTIFICATIONS)
        requestPermissions(p.toTypedArray(), 1)
    }

    /** Muestra el estado del servicio cada 2 segundos. */
    private fun tick() {
        val st = Store.get(this, "status")
        val pend = Store.queue(this).length()
        val rej = Store.rejectedCount(this)
        info.text = (if (st.isEmpty()) "" else "Estado: $st\n") + (if (pend > 0) "Mensajes por subir: $pend\n" else "") + (if (rej > 0) "Mensajes rechazados por el servidor (guardados): $rej\n" else "")
        ui.postDelayed({ tick() }, 2000)
    }

    private fun bg(work: () -> Unit) = Thread {
        try { work() } catch (e: Api.ApiError) { toast(e.message ?: "Error") } catch (e: Exception) { toast("No se pudo conectar. Revisa la dirección y el WiFi.") }
    }.start()

    private fun toast(t: String) = runOnUiThread { AlertDialog.Builder(this).setMessage(t).setPositiveButton("Aceptar", null).show() }

    private fun login() {
        val s = server.text.toString().trim().trimEnd('/')
        val u = user.text.toString().trim().lowercase()
        val p = pin.text.toString().trim()
        if (s.isEmpty() || u.isEmpty() || p.isEmpty()) { toast("Completa la dirección, el usuario y el PIN."); return }
        Store.put(this, "server", s); Store.put(this, "username", u)
        bg {
            var r = Api.call(this, "POST", "/auth/login", JSONObject().put("username", u).put("secret", p), auth = false)
            Store.put(this, "token", r.getString("token"))
            if (r.optBoolean("must_change_secret")) {
                runOnUiThread { askNewPin(p, u) }
            } else afterLogin()
        }
    }

    private fun askNewPin(current: String, u: String) {
        val e = EditText(this).apply { hint = "PIN nuevo de 4 dígitos (no 1234, 1111…)"; inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD }
        AlertDialog.Builder(this).setTitle("Elige tu PIN definitivo").setView(e).setCancelable(false)
            .setPositiveButton("Guardar") { _, _ ->
                val n = e.text.toString().trim()
                bg {
                    Api.call(this, "POST", "/auth/change-secret", JSONObject().put("current", current).put("next", n))
                    val r = Api.call(this, "POST", "/auth/login", JSONObject().put("username", u).put("secret", n), auth = false)
                    Store.put(this, "token", r.getString("token"))
                    runOnUiThread { pin.setText("") }
                    afterLogin()
                }
            }.show()
    }

    private fun afterLogin() { loadLines() }

    private fun loadLines() = bg {
        val r = Api.call(this, "GET", "/device/lines")
        val arr = r.getJSONArray("lines")
        val ids = mutableListOf<String>(); val names = mutableListOf<String>()
        for (i in 0 until arr.length()) { val l = arr.getJSONObject(i); ids.add(l.getString("id")); names.add(l.getString("phone_number")) }
        runOnUiThread {
            lineIds = ids
            if (ids.isEmpty()) { info.text = "No tienes ningún teléfono entregado. Pide a un administrador que te lo registre en el panel."; return@runOnUiThread }
            spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, names)
            val saved = ids.indexOf(Store.get(this, "line_id"))
            spinner.setSelection(if (saved >= 0) saved else 0)
            Store.put(this, "line_id", ids[spinner.selectedItemPosition])
            spinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p: android.widget.AdapterView<*>?, v: View?, pos: Int, id: Long) { Store.put(this@MainActivity, "line_id", lineIds[pos]) }
                override fun onNothingSelected(p: android.widget.AdapterView<*>?) {}
            }
            startForegroundService(Intent(this, SyncService::class.java))
        }
    }
}
