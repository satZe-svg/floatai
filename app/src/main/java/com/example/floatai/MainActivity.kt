package com.example.floatai

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.Gravity
import android.widget.*

class MainActivity : Activity() {
    private class Preset(val name: String, val type: String, val url: String, val model: String)

    private val presets = listOf(
        Preset("Kustom", "openai", "", ""),
        Preset("Gemini", "openai", "https://generativelanguage.googleapis.com/v1beta/openai", "gemini-flash-latest"),
        Preset("Groq", "openai", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile"),
        Preset("OpenRouter", "openai", "https://openrouter.ai/api/v1", "meta-llama/llama-3.3-70b-instruct:free"),
        Preset("Claude (Anthropic)", "anthropic", "https://api.anthropic.com", "claude-haiku-5-5"),
        Preset("OpenAI", "openai", "https://api.openai.com/v1", "gpt-4o-mini"),
        Preset("DeepSeek", "openai", "https://api.deepseek.com", "deepseek-chat"),
        Preset("Cerebras", "openai", "https://api.cerebras.ai/v1", "llama-3.3-70b"),
        Preset("Mistral", "openai", "https://api.mistral.ai/v1", "mistral-small-latest")
    )
    private val navIcons = listOf("home", "bot", "music", "gear")
    private val navNames = listOf("Beranda", "Agent", "Suara", "Pengaturan")
    private lateinit var content: FrameLayout
    private lateinit var nav: LinearLayout
    private var page = 0
    private val h = Handler(Looper.getMainLooper())
    private fun d(v: Number) = Ui.dp(this, v)
    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_SHORT).show()
    private fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    private fun lp(w: Int, hh: Int, ml: Int = 0) = LinearLayout.LayoutParams(w, hh).apply { leftMargin = ml }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.statusBarColor = T.bg; window.navigationBarColor = T.surface
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(T.bg) }
        content = FrameLayout(this)
        nav = LinearLayout(this).apply { setBackgroundColor(T.surface); setPadding(0, d(6), 0, d(6)) }
        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f)); root.addView(nav, LinearLayout.LayoutParams(-1, -2))
        setContentView(root)
        if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS))
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
    }

    override fun onResume() { super.onResume(); show(page) }
    override fun onRequestPermissionsResult(rq: Int, p: Array<out String>, r: IntArray) { super.onRequestPermissionsResult(rq, p, r); show(page) }

    private fun show(i: Int) {
        page = i; content.removeAllViews(); nav.removeAllViews()
        navIcons.forEachIndexed { k, ic ->
            val sel = k == i; val col = if (sel) T.a1(this) else T.text2
            nav.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(0, d(4), 0, d(4))
                addView(Ui.icon(this@MainActivity, ic, 24, col), LinearLayout.LayoutParams(d(24), d(24)))
                addView(Ui.tv(this@MainActivity, navNames[k], 11f, col, sel).apply { gravity = Gravity.CENTER })
                setOnClickListener { show(k) }
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(d(18), d(22), d(18), d(24)) }
        when (i) { 0 -> home(col); 1 -> agents(col); 2 -> soundPage(col); else -> settings(col) }
        content.addView(ScrollView(this).apply { addView(col); isVerticalScrollBarEnabled = false; alpha = 0f; animate().alpha(1f).setDuration(180).start() })
    }

    private fun title(col: LinearLayout, t: String, sub: String) {
        col.put(Ui.tv(this, t, 28f, T.text, true))
        col.put(Ui.tv(this, sub, 14f, T.text2), mt = d(2), mb = d(18))
    }

    private fun section(card: LinearLayout, t: String) { card.put(Ui.tv(this, t, 16f, T.text, true), mb = d(6)) }

    // ---------------------------------------------------------------- BERANDA
    private fun status(card: LinearLayout, t: String, ok: Boolean, act: () -> Unit) {
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, d(7), 0, d(7)) }
        row.addView(android.view.View(this).apply { background = Ui.oval(if (ok) T.ok else T.danger) }, lp(d(10), d(10)))
        row.addView(Ui.tv(this, t, 15f), LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = d(12) })
        if (!ok) row.addView(Ui.chip(this, "Atur", true, 12f) { act() })
        card.addView(row)
    }

    private fun home(col: LinearLayout) {
        title(col, "FloatAI", "Asisten AI di atas semua aplikasi")
        val st = Ui.card(this); val n = Prefs.agents(this).size
        status(st, "Tampil di atas aplikasi lain", Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        status(st, "Mikrofon (bicara ke AI)", granted(Manifest.permission.RECORD_AUDIO)) { requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 2) }
        if (Build.VERSION.SDK_INT >= 33) status(st, "Notifikasi", granted(Manifest.permission.POST_NOTIFICATIONS)) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        status(st, if (n > 0) "$n agent AI terpasang" else "Belum ada agent AI", n > 0) { show(1) }
        col.put(st, mb = d(14))
        val svc = Intent(this, OverlayService::class.java)
        col.put(if (OverlayService.running) Ui.ghost(this, "Hentikan tombol melayang", T.danger) {
            stopService(svc); h.postDelayed({ if (page == 0) show(0) }, 400)
        } else Ui.primary(this, "Mulai tombol melayang") {
            if (!Settings.canDrawOverlays(this)) toast("Beri izin 'tampil di atas aplikasi lain' dulu")
            else { startForegroundService(svc); h.postDelayed({ if (page == 0) show(0) }, 500) }
        }, mb = d(14))
        val tips = Ui.card(this); section(tips, "Cara pakai")
        listOf(
            "Ketuk tombol melayang untuk membuka menu: Chat, Tanya layar, Bicara, Soundboard.",
            "Tahan dan geser untuk memindahkan. Lepaskan dekat tepi agar menempel.",
            "Kamera: screenshot layar lalu tanyakan ke AI. 'Layar live' mengirim layar di setiap pesan.",
            "Sembunyikan tombol dari menu, tampilkan lagi lewat notifikasi.",
            "Xiaomi/Oppo/Vivo: izinkan 'pop-up saat berjalan di latar belakang' dan matikan penghemat baterai untuk FloatAI."
        ).forEach { tips.put(Ui.tv(this, "•  $it", 13f, T.text2), mb = d(5)) }
        col.put(tips)
    }

    // ---------------------------------------------------------------- AGENT
    private fun agents(col: LinearLayout) {
        title(col, "Agent AI", "Hubungkan model AI lewat API key")
        val form = Ui.card(this); section(form, "Tambah / ubah agent")
        var type = "openai"
        val name = Ui.input(this, "Nama (tampil di chip)"); val url = Ui.input(this, "Base URL")
        val model = Ui.input(this, "Model"); val key = Ui.input(this, "API key (tempel hanya kodenya)", pw = true)
        val chipRow = LinearLayout(this); val chipViews = ArrayList<TextView>()
        presets.forEachIndexed { i, p ->
            val c = Ui.chip(this, p.name, i == 0, 13f) {
                chipViews.forEachIndexed { j, v -> Ui.chipStyle(this, v, j == i) }
                type = p.type; url.setText(p.url); model.setText(p.model)
                if (i > 0) name.setText(p.name.substringBefore(" ("))
            }
            chipViews.add(c); chipRow.addView(c, lp(-2, -2, if (i == 0) 0 else d(6)))
        }
        form.put(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chipRow) }, mb = d(10))
        form.put(name, mb = d(8)); form.put(url, mb = d(8)); form.put(model, mb = d(8)); form.put(key, mb = d(12))
        form.put(Ui.primary(this, "Simpan agent") {
            val k = Prefs.cleanKey(key.text.toString()); val nm = name.text.toString().trim()
            if (nm.isEmpty() || url.text.isBlank() || model.text.isBlank() || k.isEmpty()) { toast("Lengkapi semua kolom"); return@primary }
            val l = Prefs.agents(this).filter { it.name != nm }.toMutableList()
            l.add(Agent(nm, type, url.text.toString().trim(), model.text.toString().trim(), k))
            Prefs.saveAgents(this, l); toast("Agent disimpan"); show(1)
        })
        col.put(form, mb = d(16))

        val saved = Prefs.agents(this)
        col.put(Ui.tv(this, "Agent tersimpan", 16f, T.text, true), mb = d(8))
        if (saved.isEmpty()) col.put(Ui.tv(this, "Belum ada. Pilih penyedia di atas, isi API key, lalu simpan.", 13f, T.text2))
        saved.forEach { a ->
            val card = Ui.card(this)
            val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
            val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            info.addView(Ui.tv(this, a.name, 16f, T.text, true)); info.addView(Ui.tv(this, a.model, 12f, T.text2))
            row.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(Ui.chip(this, "Tes", false, 12f) { testAgent(a) })
            row.addView(Ui.iconBtn(this, "edit", 36) {
                type = a.type; name.setText(a.name); url.setText(a.baseUrl); model.setText(a.model); key.setText(a.apiKey)
                (content.getChildAt(0) as ScrollView).smoothScrollTo(0, 0)
            }, lp(d(36), d(36), d(8)))
            row.addView(Ui.iconBtn(this, "trash", 36, T.danger) {
                Prefs.saveAgents(this, Prefs.agents(this).filter { it.name != a.name }); show(1)
            }, lp(d(36), d(36), d(6)))
            card.addView(row); col.put(card, mb = d(8))
        }
    }

    private fun testAgent(a: Agent) {
        toast("Menguji ${a.name}…")
        Thread {
            val r = try { AiClient.chat(a, listOf(Msg("user", "Balas hanya dengan kata: OK")), "").take(80) } catch (e: Exception) { "Gagal: ${e.message}" }
            runOnUiThread { Toast.makeText(this, "${a.name}: $r", Toast.LENGTH_LONG).show() }
        }.start()
    }

    // ---------------------------------------------------------------- SOUNDBOARD
    private fun soundPage(col: LinearLayout) {
        title(col, "Soundboard", "Tombolnya ada di menu tombol melayang")
        val b = Ui.card(this); section(b, "Suara bawaan")
        Sounds.builtin.forEach { b.put(soundRow(it, false), mb = d(2)) }
        col.put(b, mb = d(14))
        val m = Ui.card(this); section(m, "Suara saya")
        val mine = Prefs.sounds(this)
        if (mine.isEmpty()) m.put(Ui.tv(this, "Belum ada. Tambahkan file audio (mp3, wav, m4a, ogg).", 13f, T.text2), mb = d(10))
        mine.forEach { m.put(soundRow(it, true), mb = d(2)) }
        m.put(Ui.primary(this, "Tambah suara") {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*")
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), 21)
        }, mt = d(8))
        col.put(m)
    }

    private fun soundRow(s: Sound, deletable: Boolean): LinearLayout {
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, d(5), 0, d(5)) }
        row.addView(Ui.iconBtn(this, "play", 36) { Sounds.play(this, s) })
        row.addView(Ui.tv(this, s.name, 15f), LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = d(12) })
        if (deletable) row.addView(Ui.iconBtn(this, "trash", 36, T.danger) {
            Prefs.saveSounds(this, Prefs.sounds(this).filter { it.uri != s.uri }); show(2)
        })
        return row
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(rq: Int, rc: Int, data: Intent?) {
        super.onActivityResult(rq, rc, data)
        if (rq != 21 || rc != RESULT_OK || data == null) return
        val uris = ArrayList<Uri>()
        data.clipData?.let { cd -> for (i in 0 until cd.itemCount) uris.add(cd.getItemAt(i).uri) }
        data.data?.let { uris.add(it) }
        val l = Prefs.sounds(this)
        uris.forEach { u ->
            try { contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
            var nm = "Suara"
            contentResolver.query(u, null, null, null, null)?.use { c ->
                val ix = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (c.moveToFirst() && ix >= 0) nm = c.getString(ix).substringBeforeLast('.')
            }
            if (l.none { it.uri == u.toString() }) l.add(Sound(nm.take(24), u.toString()))
        }
        Prefs.saveSounds(this, l); show(2)
    }

    // ---------------------------------------------------------------- PENGATURAN
    private fun applyService() {
        if (OverlayService.running) startService(Intent(this, OverlayService::class.java).setAction(OverlayService.A_REFRESH))
    }

    private fun choice(card: LinearLayout, labels: List<String>, current: Int, onPick: (Int) -> Unit) {
        val row = LinearLayout(this); val views = ArrayList<TextView>()
        labels.forEachIndexed { i, t ->
            val c = Ui.chip(this, t, i == current, 13f) { views.forEachIndexed { j, v -> Ui.chipStyle(this, v, j == i) }; onPick(i) }
            views.add(c); row.addView(c, lp(-2, -2, if (i == 0) 0 else d(6)))
        }
        card.put(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(row) }, mt = d(4), mb = d(4))
    }

    private fun settings(col: LinearLayout) {
        title(col, "Pengaturan", "Atur tampilan dan perilaku FloatAI")

        // --- tombol melayang
        val bc = Ui.card(this); section(bc, "Tombol melayang")
        val prev = android.view.View(this).apply { background = Ui.gradOval(this@MainActivity) }
        val stage = FrameLayout(this).apply { background = Ui.rect(this@MainActivity, T.surface2, 16) }
        fun refreshPrev() {
            val s = d(Prefs.int(this, "bubbleSize", 56))
            prev.layoutParams = FrameLayout.LayoutParams(s, s, Gravity.CENTER); prev.alpha = Prefs.int(this, "alpha", 100) / 100f
        }
        stage.addView(prev); refreshPrev()
        bc.put(stage, h = d(110), mb = d(6))
        bc.put(Ui.sliderRow(this, "Ukuran", 36, 96, Prefs.int(this, "bubbleSize", 56), " dp",
            { Prefs.put(this, "bubbleSize", it); refreshPrev() }, { applyService() }))
        bc.put(Ui.sliderRow(this, "Transparansi (kejelasan)", 20, 100, Prefs.int(this, "alpha", 100), "%",
            { Prefs.put(this, "alpha", it); refreshPrev() }, { applyService() }))
        bc.put(Ui.tv(this, "Sembunyikan otomatis jika tidak dipakai", 15f), mt = d(8))
        val ahv = listOf(0, 5, 10, 30)
        choice(bc, listOf("Mati", "5 dtk", "10 dtk", "30 dtk"), ahv.indexOf(Prefs.int(this, "autoHide", 0)).coerceAtLeast(0)) {
            Prefs.put(this, "autoHide", ahv[it]); applyService()
        }
        bc.put(Ui.switchRow(this, "Menempel ke tepi layar", "Tombol otomatis merapat ke kiri/kanan", Prefs.bool(this, "snap", true)) { Prefs.put(this, "snap", it) })
        bc.put(Ui.switchRow(this, "Getaran halus", "Umpan balik saat tombol diketuk", Prefs.bool(this, "haptic", true)) { Prefs.put(this, "haptic", it) })
        col.put(bc, mb = d(14))

        // --- tampilan
        val ac = Ui.card(this); section(ac, "Tampilan")
        ac.put(Ui.tv(this, "Warna aksen", 15f))
        choice(ac, T.accentNames, Prefs.int(this, "accent", 0)) { Prefs.put(this, "accent", it); applyService(); show(3) }
        ac.put(Ui.sliderRow(this, "Tinggi panel chat", 40, 90, Prefs.int(this, "panelH", 62), "%", {}, { Prefs.put(this, "panelH", it); applyService() }))
        ac.put(Ui.sliderRow(this, "Ukuran teks chat", 12, 20, Prefs.int(this, "textSize", 14), " sp", {}, { Prefs.put(this, "textSize", it) }))
        col.put(ac, mb = d(14))

        // --- suara
        val vc = Ui.card(this); section(vc, "Suara & mikrofon")
        vc.put(Ui.tv(this, "Bahasa bicara", 15f))
        val codes = listOf("id-ID", "en-US", "ms-MY", "zh-CN")
        choice(vc, listOf("Indonesia", "English", "Melayu", "中文"), codes.indexOf(Prefs.str(this, "lang", "id-ID")).coerceAtLeast(0)) { Prefs.put(this, "lang", codes[it]) }
        vc.put(Ui.switchRow(this, "Kirim otomatis setelah bicara", "Hasil suara langsung dikirim ke AI", Prefs.bool(this, "voiceSend", true)) { Prefs.put(this, "voiceSend", it) })
        vc.put(Ui.switchRow(this, "Bacakan balasan", "AI membalas dengan suara", Prefs.bool(this, "speak", false)) { Prefs.put(this, "speak", it) })
        col.put(vc, mb = d(14))

        // --- layar
        val sc = Ui.card(this); section(sc, "Layar")
        sc.put(Ui.switchRow(this, "Layar live", "Kirim tampilan layar terbaru di setiap pesan", Prefs.bool(this, "live", false)) { Prefs.put(this, "live", it) })
        sc.put(Ui.tv(this, "Layar hanya diambil saat Anda mengirim pesan atau menekan kamera, lalu dikirim ke agent yang Anda pilih. Panel FloatAI disembunyikan sesaat agar tidak ikut tertangkap.", 12f, T.text2), mt = d(4))
        col.put(sc, mb = d(14))

        // --- AI
        val ic = Ui.card(this); section(ic, "Perilaku AI")
        val sys = Ui.input(this, "Instruksi sistem (opsional), mis. 'Jawab singkat dalam Bahasa Indonesia'", multi = true)
        sys.setText(Prefs.str(this, "system", ""))
        ic.put(sys, mb = d(8))
        ic.put(Ui.ghost(this, "Simpan instruksi") { Prefs.put(this, "system", sys.text.toString().trim()); toast("Disimpan") }, mb = d(8))
        ic.put(Ui.ghost(this, "Hapus semua riwayat chat", T.danger) { Prefs.clearHistory(this); applyService(); toast("Riwayat dihapus") })
        col.put(ic)
    }
}
