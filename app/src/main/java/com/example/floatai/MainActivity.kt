package com.example.floatai

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.widget.*

class MainActivity : Activity() {
    private data class Preset(val name: String, val type: String, val url: String, val model: String)
    private val presets = listOf(
        Preset("Kustom", "openai", "", ""),
        Preset("OpenAI", "openai", "https://api.openai.com/v1", "gpt-4o-mini"),
        Preset("Anthropic (Claude)", "anthropic", "https://api.anthropic.com", "claude-sonnet-4-5"),
        Preset("Gemini", "openai", "https://generativelanguage.googleapis.com/v1beta/openai", "gemini-2.0-flash"),
        Preset("OpenRouter", "openai", "https://openrouter.ai/api/v1", "openai/gpt-4o-mini"),
        Preset("Groq", "openai", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile"),
        Preset("DeepSeek", "openai", "https://api.deepseek.com", "deepseek-chat")
    )
    private lateinit var listBox: LinearLayout
    private var type = "openai"
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(24), dp(16), dp(16)) }
        fun label(t: String, size: Float = 14f) = TextView(this).apply { text = t; textSize = size; setPadding(0, dp(8), 0, dp(4)) }
        fun edit(h: String, pw: Boolean = false) = EditText(this).apply {
            hint = h; setSingleLine()
            if (pw) inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }

        root.addView(label("FloatAI", 24f))
        val status = label("")
        root.addView(status)
        root.addView(Button(this).apply {
            text = "1. Beri izin 'Tampil di atas aplikasi lain'"
            setOnClickListener { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) }
        })
        root.addView(Button(this).apply {
            text = "2. Mulai tombol melayang"
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) { status.text = "Izin overlay belum diberikan."; return@setOnClickListener }
                startForegroundService(Intent(this@MainActivity, OverlayService::class.java)); status.text = "Tombol melayang aktif."
            }
        })
        root.addView(Button(this).apply {
            text = "Hentikan tombol melayang"
            setOnClickListener { stopService(Intent(this@MainActivity, OverlayService::class.java)); status.text = "Dihentikan." }
        })

        root.addView(label("Tambah AI agent", 18f))
        val spin = Spinner(this).apply { adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, presets.map { it.name }) }
        val name = edit("Nama (tampil di chip)"); val url = edit("Base URL"); val model = edit("Model"); val key = edit("API key", true)
        spin.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, i: Int, id: Long) {
                val pr = presets[i]; type = pr.type; url.setText(pr.url); model.setText(pr.model)
                if (i > 0) name.setText(pr.name.substringBefore(" ("))
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        listOf(spin, name, url, model, key).forEach { root.addView(it) }
        root.addView(Button(this).apply {
            text = "Simpan agent"
            setOnClickListener {
                if (name.text.isBlank() || url.text.isBlank() || model.text.isBlank() || key.text.isBlank()) {
                    Toast.makeText(context, "Lengkapi semua kolom", Toast.LENGTH_SHORT).show(); return@setOnClickListener
                }
                val l = Store.load(context).filter { it.name != name.text.toString().trim() }.toMutableList()
                l.add(Agent(name.text.toString().trim(), type, url.text.toString().trim(), model.text.toString().trim(), key.text.toString().trim()))
                Store.save(context, l); key.setText(""); refresh()
            }
        })
        root.addView(label("Agent tersimpan", 18f))
        listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(listBox)
        setContentView(ScrollView(this).apply { addView(root) })
        refresh()
    }

    private fun refresh() {
        listBox.removeAllViews()
        Store.load(this).forEach { a ->
            listBox.addView(Button(this).apply {
                text = "🗑 ${a.name} — ${a.model}"; isAllCaps = false
                setOnClickListener { Store.save(context, Store.load(context).filter { it.name != a.name }); refresh() }
            })
        }
    }
}
