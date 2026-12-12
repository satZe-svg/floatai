package com.example.floatai

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.*
import java.io.File

class MainActivity : Activity() {
    private class Preset(val name: String, val type: String, val url: String, val model: String)
    private class ReleaseNote(val ver: String, val tag: String, val date: String, val items: List<String>)

    private val changelog = listOf(
         ReleaseNote(
            "v8.0", "TERBARU • GAMING & GESTURE UPDATE", "Desember 2026",
            listOf(
                "Karakter Roshidere (`RoshidereAvatarView.kt`): mengganti daftar karakter menjadi **Yuki** (manja & jail), **Masha** (keibuan & hangat), dan **Alya** (tsundere).",
                "Reaksi Ketuk Lokal: mengetuk karakter memunculkan gelembung ucapan di atas kepala karakter secara lokal tanpa memakai kuota API AI.",
                "Tata Letak Terpisah & Chat Transparan: karakter berdiri di sisi kiri/kanan dengan kotak chat berlatar transparan agar tidak menutupi avatar, serta otomatis nonaktif saat Landscape atau 'Mode Game'.",
                "Perbaikan Sentuhan Layar: layar di luar tombol/menu kembali bisa digerakkan normal saat float apps menyala.",
                "Pengaturan Terkategori: memisahkan kategori 'Menu UI', 'Karakter Roshidere & Mode Game', 'Tombol Float Apps', dan 'Tombol Soundboard'."
            )
        ),
        ReleaseNote(
            "v7.0", "TERBARU • GAMING & GESTURE UPDATE", "Desember 2026",
            listOf(
                "One-Motion Swipe Menu: Geser langsung dari tombol utama ke ikon pilihan & lepas tanpa perlu klik dua kali.",
                "Floating Soundboard Terpisah: Tombol musik melayang khusus—geser ke nama suara & lepas untuk langsung memutar efek suara di dalam game.",
                "Multi-Touch Game Support (FLAG_SPLIT_TOUCH): Buka menu atau soundboard tanpa melepas jari dari analog game.",
                "Mode Landscape Setengah Layar + Resize Handle: Panel AI & Soundboard otomatis menempel di sisi kanan layar dan bisa ditarik lebar-sempitnya.",
                "Tombol Cepat On/Off Avatar langsung di header chat & Beranda.",
                "Pembaruan desain Beranda dengan Dashboard Aksi Cepat & Riwayat Versi."
            )
        ),
        ReleaseNote(
            "v6.0", "WAIFU COMPANION & CROP SCREEN", "November 2026",
            listOf(
                "Potong Layar (Crop): Sorot area tertentu di layar untuk ditanyakan ke AI.",
                "Mini-Waifu Bubble: Tampilkan wajah karakter aktif langsung pada gelembung melayang.",
                "Template Kepribadian Instan (Tsundere, Onee-san, Genki, Kuudere).",
                "Mode Walkie-Talkie & Pantau Clipboard otomatis."
            )
        ),
        ReleaseNote(
            "v5.0", "SOUNDBOARD & MULTI-AGENT", "Oktober 2026",
            listOf(
                "Dukungan banyak penyedia AI (Gemini, Groq, OpenAI, Claude, DeepSeek, OpenRouter).",
                "Soundboard terintegrasi dengan dukungan audio kustom & warna tombol.",
                "Tata letak menu radial fleksibel (Kipas, Lingkaran, Vertikal, Horizontal, Kotak, Diagonal)."
            )
        ),
        ReleaseNote(
            "v1.0", "RILIS PERDANA", "September 2026",
            listOf(
                "Gelembung asisten AI melayang di atas aplikasi lain.",
                "Tangkapan layar penuh & input suara (Speech-to-Text)."
            )
        )
    )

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
    private val navIcons = listOf("home", "bot", "user", "music", "image", "gear")
    private val navNames = listOf("Beranda", "Agent", "Karakter", "Suara", "Tampilan", "Atur")
    private lateinit var content: FrameLayout
    private lateinit var nav: LinearLayout
    private lateinit var wall: ImageView
    private lateinit var dim: View
    private var page = 0
    private var editId = ""
    private var advOpen = false
    private var preview: Avatar? = null
    private var pickState = "idle"; private var pickChar = ""
    private var scName = "FloatAI"
    private val h = Handler(Looper.getMainLooper())
    private fun d(v: Number) = Ui.dp(this, v)
    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_SHORT).show()
    private fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    private fun lp(w: Int, hh: Int, ml: Int = 0) = LinearLayout.LayoutParams(w, hh).apply { leftMargin = ml }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.statusBarColor = T.bg; window.navigationBarColor = T.surface
        val root = FrameLayout(this).apply { setBackgroundColor(T.bg) }
        wall = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        dim = View(this).apply { setBackgroundColor(Color.BLACK) }
        root.addView(wall, FrameLayout.LayoutParams(-1, -1)); root.addView(dim, FrameLayout.LayoutParams(-1, -1))
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content = FrameLayout(this)
        nav = LinearLayout(this).apply { setPadding(0, d(6), 0, d(6)) }
        column.addView(content, LinearLayout.LayoutParams(-1, 0, 1f)); column.addView(nav, LinearLayout.LayoutParams(-1, -2))
        root.addView(column, LinearLayout.LayoutParams(-1, -1))
        setContentView(root)
        applyWallpaper()
        if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS))
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
    }

    override fun onResume() { super.onResume(); show(page) }
    override fun onPause() { super.onPause(); preview?.release(); preview = null }
    override fun onRequestPermissionsResult(rq: Int, p: Array<out String>, r: IntArray) { super.onRequestPermissionsResult(rq, p, r); show(page) }

    private fun applyWallpaper() {
        if (Build.VERSION.SDK_INT >= 31) wall.setRenderEffect(null)
        when (Prefs.str(this, "wallKind", "plain")) {
            "grad" -> {
                wall.setImageDrawable(GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(T.mix(T.a1(this), T.bg, .5f), T.mix(T.a2(this), T.bg, .25f), T.bg)))
                wall.visibility = View.VISIBLE; dim.alpha = 0f
            }
            "image" -> {
                val f = File(filesDir, "wall.jpg")
                if (f.exists()) {
                    wall.setImageBitmap(BitmapFactory.decodeFile(f.path)); wall.visibility = View.VISIBLE
                    dim.alpha = Prefs.int(this, "wallDim", 35) / 100f
                    val br = Prefs.int(this, "wallBlur", 0)
                    if (Build.VERSION.SDK_INT >= 31 && br > 0) wall.setRenderEffect(RenderEffect.createBlurEffect(br.toFloat(), br.toFloat(), Shader.TileMode.CLAMP))
                } else { wall.visibility = View.GONE; dim.alpha = 0f }
            }
            else -> { wall.setImageDrawable(null); wall.visibility = View.GONE; dim.alpha = 0f }
        }
        nav.setBackgroundColor((T.surface and 0xFFFFFF) or 0xE6000000.toInt())
    }

    private fun show(i: Int) {
        page = i; content.removeAllViews(); nav.removeAllViews()
        navIcons.forEachIndexed { k, ic ->
            val sel = k == i; val col = if (sel) T.a1(this) else T.text2
            nav.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(0, d(4), 0, d(4))
                addView(Ui.icon(this@MainActivity, ic, 24, col), LinearLayout.LayoutParams(d(24), d(24)))
                addView(Ui.tv(this@MainActivity, navNames[k], 10f, col, sel).apply { gravity = Gravity.CENTER })
                setOnClickListener { show(k) }
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(d(16), d(18), d(16), d(24)) }
        preview?.release(); preview = null
        when (i) { 0 -> home(col); 1 -> agents(col); 2 -> charPage(col); 3 -> soundPage(col); 4 -> look(col); else -> settings(col) }
        content.addView(ScrollView(this).apply { addView(col); isVerticalScrollBarEnabled = false; alpha = 0f; animate().alpha(1f).setDuration(180).start() })
    }

    private fun title(col: LinearLayout, t: String, sub: String) {
        col.put(Ui.tv(this, t, 26f, T.text, true))
        col.put(Ui.tv(this, sub, 13f, T.text2), mt = d(2), mb = d(16))
    }
    private fun section(card: LinearLayout, t: String) { card.put(Ui.tv(this, t, 15f, T.text, true), mb = d(6)) }
    private fun note(card: LinearLayout, t: String) { card.put(Ui.tv(this, t, 12f, T.text2), mt = d(4), mb = d(2)) }
    private fun label(card: LinearLayout, t: String) { card.put(Ui.tv(this, t, 14f, T.text), mt = d(8), mb = d(2)) }
    private fun applyService() {
        if (OverlayService.running) startService(Intent(this, OverlayService::class.java).setAction(OverlayService.A_REFRESH))
    }
    private fun slider(card: LinearLayout, title: String, key: String, min: Int, max: Int, def: Int, unit: String, svc: Boolean = true) {
        card.put(Ui.sliderRow(this, title, min, max, Prefs.int(this, key, def), unit, { Prefs.put(this, key, it) }, { if (svc) applyService() }))
    }
    private fun sw(card: LinearLayout, title: String, sub: String?, key: String, def: Boolean, svc: Boolean = false) {
        card.put(Ui.switchRow(this, title, sub, Prefs.bool(this, key, def)) { Prefs.put(this, key, it); if (svc) applyService() })
    }

    // ================================================================ BERANDA (MODERN DASHBOARD + CHANGELOG)
    private fun permRow(card: LinearLayout, t: String, ok: Boolean, act: () -> Unit) {
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, d(6), 0, d(6)) }
        row.addView(View(this).apply { background = Ui.oval(if (ok) T.ok else T.danger) }, lp(d(9), d(9)))
        row.addView(Ui.tv(this, t, 14f, if (ok) T.text else T.text), LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = d(10) })
        if (ok) {
            row.addView(Ui.tv(this, "Siap", 12f, T.ok, true))
        } else {
            row.addView(Ui.chip(this, "Izinkan", true, 12f, 5) { act() })
        }
        card.addView(row)
    }

    private fun quickTile(iconName: String, titleText: String, subText: String, active: Boolean, onClick: () -> Unit): LinearLayout {
        val accent = T.a1(this)
        val bgCol = if (active) (accent and 0xFFFFFF) or 0x26000000 else T.surfaceA(this)
        val strokeCol = if (active) accent else T.stroke
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.rect(this@MainActivity, bgCol, 18, strokeCol)
            setPadding(d(14), d(12), d(14), d(12))
            val top = LinearLayout(this@MainActivity).apply { gravity = Gravity.CENTER_VERTICAL }
            top.addView(Ui.iconBtn(this@MainActivity, iconName, 34, if (active) Color.WHITE else T.text, if (active) accent else T.surface2) { onClick() })
            top.addView(View(this@MainActivity), LinearLayout.LayoutParams(0, 1, 1f))
            if (active) {
                top.addView(Ui.tv(this@MainActivity, "ON", 10f, accent, true).apply {
                    background = Ui.rect(this@MainActivity, (accent and 0xFFFFFF) or 0x33000000, 8)
                    setPadding(d(6), d(2), d(6), d(2))
                })
            }
            addView(top)
            addView(Ui.tv(this@MainActivity, titleText, 14f, T.text, true), LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(10) })
            addView(Ui.tv(this@MainActivity, subText, 11f, T.text2), LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(2) })
            setOnClickListener { onClick() }
            Ui.press(this)
        }
    }

    private fun home(col: LinearLayout) {
        val isRunning = OverlayService.running
        val agentsList = Prefs.agents(this)
        val activeAgent = agentsList.firstOrNull { it.name == Prefs.str(this, "lastAgent") } ?: agentsList.firstOrNull()
        val activeChar = Chars.active(this)

        // 1. HERO BANNER CARD
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(T.mix(T.a1(this@MainActivity), T.surface, 0.28f), T.surfaceA(this@MainActivity))
            ).apply {
                cornerRadius = d(22).toFloat()
                setStroke(d(1), if (isRunning) T.a1(this@MainActivity) else T.stroke)
            }
            setPadding(d(16), d(16), d(16), d(16))
        }

        val topRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        topRow.addView(Logo.view(this, 50), lp(d(50), d(50)))
        val titleCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val nameBadgeRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        nameBadgeRow.addView(Ui.tv(this, "FloatAI", 22f, T.text, true))
        nameBadgeRow.addView(Ui.tv(this, "v7.0", 11f, Color.WHITE, true).apply {
            background = Ui.grad(this@MainActivity, 10)
            setPadding(d(8), d(2), d(8), d(2))
        }, lp(-2, -2, d(8)))
        titleCol.addView(nameBadgeRow)

        val statusLine = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        statusLine.addView(View(this).apply { background = Ui.oval(if (isRunning) T.ok else T.text2) }, lp(d(8), d(8)))
        statusLine.addView(
            Ui.tv(this, if (isRunning) "Overlay Aktif • Siap Digunakan" else "Overlay Nonaktif", 12f, if (isRunning) T.ok else T.text2, isRunning),
            lp(-2, -2, d(6))
        )
        titleCol.addView(statusLine, LinearLayout.LayoutParams(-2, -2).apply { topMargin = d(3) })
        topRow.addView(titleCol, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = d(12) })
        hero.addView(topRow)

        // Info ringkas Agent & Karakter saat ini
        val infoStrip = LinearLayout(this).apply {
            background = Ui.rect(this@MainActivity, 0x33000000, 12)
            setPadding(d(12), d(8), d(12), d(8))
            gravity = Gravity.CENTER_VERTICAL
        }
        val agentTxt = activeAgent?.name ?: "Belum ada Agent"
        val charTxt = if (Prefs.bool(this, "avatarOn", true) && activeChar != null) activeChar.name else "Avatar Mati"
        infoStrip.addView(Ui.tv(this, "AI: $agentTxt", 12f, T.text, true), LinearLayout.LayoutParams(0, -2, 1f))
        infoStrip.addView(Ui.tv(this, "Karakter: $charTxt", 12f, T.text2), LinearLayout.LayoutParams(-2, -2))
        hero.addView(infoStrip, LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(12) })

        // Tombol Aksi Utama (Mulai / Hentikan + Pratinjau)
        val btnRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val svc = Intent(this, OverlayService::class.java)
        val mainBtn = if (isRunning) {
            Ui.ghost(this, "Hentikan Overlay", T.danger) {
                stopService(svc); h.postDelayed({ if (page == 0) show(0) }, 350)
            }
        } else {
            Ui.primary(this, "Mulai Overlay") {
                if (!Settings.canDrawOverlays(this)) toast("Beri izin 'Tampil di atas aplikasi lain' dulu")
                else { startForegroundService(svc); h.postDelayed({ if (page == 0) show(0) }, 450) }
            }
        }
        btnRow.addView(mainBtn, LinearLayout.LayoutParams(0, -2, 1f))
        if (isRunning) {
            btnRow.addView(Ui.iconBtn(this, "chat", 46, Color.WHITE, T.a1(this)) {
                startService(Intent(this, OverlayService::class.java).setAction(OverlayService.A_CHAT))
            }, lp(d(46), d(46), d(8)))
            btnRow.addView(Ui.iconBtn(this, "sparkle", 46) {
                startService(Intent(this, OverlayService::class.java).setAction(OverlayService.A_PREVIEW))
            }, lp(d(46), d(46), d(8)))
        }
        hero.addView(btnRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(12) })
        col.put(hero, mb = d(14))

        // 2. DASHBOARD KONTROL CEPAT (2x2 GRID)
        col.put(Ui.tv(this, "Kontrol Cepat", 15f, T.text, true), mb = d(8))
        val sbFloatOn = Prefs.bool(this, "sbFloat", false)
        val avOn = Prefs.bool(this, "avatarOn", true)
        val liveOn = Prefs.bool(this, "live", false)

        val grid1 = LinearLayout(this)
        grid1.addView(quickTile(
            "music", "Floating Soundboard",
            if (sbFloatOn) "Tombol musik aktif" else "Tombol terpisah mati",
            sbFloatOn
        ) {
            val next = !sbFloatOn
            Prefs.put(this, "sbFloat", next); applyService(); show(0)
            toast(if (next) "Tombol Soundboard terpisah diaktifkan" else "Tombol Soundboard terpisah dimatikan")
        }, LinearLayout.LayoutParams(0, -2, 1f))
        grid1.addView(quickTile(
            "user", "Avatar Chat",
            if (avOn) "Tampil di jendela AI" else "Disembunyikan (hemat layar)",
            avOn
        ) {
            val next = !avOn
            Prefs.put(this, "avatarOn", next); applyService(); show(0)
            toast(if (next) "Avatar chat dinyalakan" else "Avatar chat dimatikan")
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = d(10) })
        col.put(grid1, mb = d(10))

        val grid2 = LinearLayout(this)
        grid2.addView(quickTile(
            "camera", "Layar Live AI",
            if (liveOn) "Otomatis baca layar" else "Manual lewat tombol",
            liveOn
        ) {
            val next = !liveOn
            Prefs.put(this, "live", next); applyService(); show(0)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        grid2.addView(quickTile(
            "gear", "Atur Gesture & UI",
            "Ukuran, kipas & panel",
            false
        ) { show(4) }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = d(10) })
        col.put(grid2, mb = d(14))

        // 3. STATUS IZIN & KESIAPAN SISTEM
        val st = Ui.card(this); section(st, "Status & Izin Sistem")
        permRow(st, "Tampil di atas aplikasi lain", Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        permRow(st, "Izin Mikrofon (Voice AI)", granted(Manifest.permission.RECORD_AUDIO)) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 2)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            permRow(st, "Izin Notifikasi Layanan", granted(Manifest.permission.POST_NOTIFICATIONS)) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
            }
        }
        permRow(st, if (agentsList.isNotEmpty()) "${agentsList.size} Agent AI terpasang" else "Agent AI belum diatur", agentsList.isNotEmpty()) { show(1) }
        col.put(st, mb = d(14))

        // 4. CHANGELOG VERSI TERBARU
        val clCard = Ui.card(this)
        val latest = changelog.first()
        val clHead = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        clHead.addView(Ui.tv(this, "Changelog ${latest.ver}", 16f, T.text, true), LinearLayout.LayoutParams(0, -2, 1f))
        clHead.addView(Ui.chip(this, "Semua Versi", false, 11f, 5) { showFullChangelog() })
        clCard.put(clHead, mb = d(4))
        clCard.put(Ui.tv(this, "${latest.tag} • ${latest.date}", 11f, T.a1(this), true), mb = d(8))
        latest.items.forEach { item ->
            val r = LinearLayout(this).apply { setPadding(0, d(3), 0, d(3)) }
            r.addView(Ui.tv(this, "✦", 12f, T.a1(this), true))
            r.addView(Ui.tv(this, item, 13f, T.text2), LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = d(8) })
            clCard.addView(r)
        }
        col.put(clCard)
    }

    private fun showFullChangelog() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(d(18), d(12), d(18), d(12)) }
        changelog.forEachIndexed { idx, rel ->
            if (idx > 0) {
                box.addView(View(this).apply { setBackgroundColor(T.stroke) }, LinearLayout.LayoutParams(-1, d(1)).apply { topMargin = d(10); bottomMargin = d(10) })
            }
            box.addView(Ui.tv(this, "${rel.ver} — ${rel.tag}", 15f, if (idx == 0) T.a1(this) else T.text, true))
            box.addView(Ui.tv(this, rel.date, 11f, T.text2), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = d(6) })
            rel.items.forEach { it0 ->
                box.addView(Ui.tv(this, "• $it0", 13f, T.text2), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = d(4) })
            }
        }
        val sc = ScrollView(this).apply { addView(box) }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Riwayat Pembaruan FloatAI")
            .setView(sc)
            .setPositiveButton("Tutup", null)
            .show()
    }

    // ================================================================ AGENT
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

    // ================================================================ KARAKTER
    private fun thumb(f: File): Bitmap? = try { BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = 4 }) } catch (_: Throwable) { null }

    private fun imageSection(card: LinearLayout, ch: Chara, st: String, label: String) {
        val files = ch.images[st].orEmpty()
        card.put(Ui.tv(this, "$label (${files.size}/${Chars.MAX})", 15f, T.text, true), mt = d(12), mb = d(6))
        val row = LinearLayout(this)
        files.forEach { fn ->
            val cell = FrameLayout(this).apply { background = Ui.rect(this@MainActivity, T.surface2, 12) }
            val iv = ImageView(this).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER; setPadding(d(4), d(4), d(4), d(4))
                thumb(File(Chars.dir(this@MainActivity, ch.id), fn))?.let { setImageBitmap(it) }
            }
            cell.addView(iv, FrameLayout.LayoutParams(-1, -1))
            cell.addView(Ui.iconBtn(this, "close", 28, Color.WHITE, T.danger) { Chars.removeImage(this, ch.id, st, fn); show(2) },
                FrameLayout.LayoutParams(d(28), d(28), Gravity.TOP or Gravity.END).apply { setMargins(0, d(2), d(2), 0) })
            row.addView(cell, lp(d(76), d(76), d(8)))
        }
        if (files.isNotEmpty()) card.put(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(row) }, mb = d(8))
        card.put(Ui.ghost(this, "Tambah gambar (bisa banyak sekaligus)") {
            if (files.size >= Chars.MAX) toast("Maksimal ${Chars.MAX} gambar per status")
            else {
                pickState = st; pickChar = ch.id
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
                    .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), 41)
            }
        })
    }

    private fun charPage(col: LinearLayout) {
        title(col, "Karakter", "Avatar waifu / anime yang menemani chat AI")
        val chars = Chars.all(this)
        val gc = Ui.card(this); section(gc, "Avatar di chat & gelembung")
        sw(gc, "Tampilkan karakter di chat", "Matikan untuk chat biasa tanpa avatar", "avatarOn", true, true)
        sw(gc, "Wajah karakter di gelembung melayang", "Ganti ikon bulat melayang menjadi foto karakter aktif", "waifuBubble", false, true)
        label(gc, "Karakter aktif")
        val activeId = Prefs.str(this, "charId").ifEmpty { chars.firstOrNull()?.id ?: "" }
        if (chars.isEmpty()) note(gc, "Belum ada karakter. Pilih template cepat atau buat karakter baru di bawah.")
        else gc.put(Ui.choice(this, chars.map { it.name }, chars.indexOfFirst { it.id == activeId }.coerceAtLeast(0)) {
            Prefs.put(this, "charId", chars[it].id); editId = chars[it].id; applyService(); show(2)
        })
        label(gc, "Buat instan dari template kepribadian")
        val presetRow = LinearLayout(this)
        Chars.PRESETS.forEachIndexed { idx, pr ->
            val chip = Ui.chip(this, "+ ${pr.title}", false, 12f) {
                val c = Chars.create(this, pr.name, pr)
                editId = c.id; Prefs.put(this, "charId", c.id); applyService()
                toast("Karakter ${pr.name} (${pr.title}) dibuat!")
                show(2)
            }
            presetRow.addView(chip, lp(-2, -2, if (idx == 0) 0 else d(6)))
        }
        gc.put(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(presetRow) }, mt = d(4), mb = d(8))
        gc.put(Ui.primary(this, "Tambah karakter kosong") {
            val c = Chars.create(this, "Karakter ${chars.size + 1}"); editId = c.id; Prefs.put(this, "charId", c.id); applyService(); show(2)
        }, mt = d(4))
        col.put(gc, mb = d(14))

        val ed = chars.firstOrNull { it.id == editId.ifEmpty { activeId } } ?: chars.firstOrNull()
        if (ed != null) {
            val ec = Ui.card(this); section(ec, "Edit karakter")
            val nameEt = Ui.input(this, "Nama karakter"); nameEt.setText(ed.name)
            val personaEt = Ui.input(this, "Kepribadian / peran (dikirim ke AI)", multi = true); personaEt.setText(ed.persona)
            val greetEt = Ui.input(this, "Sapaan awal (tampil saat chat dibuka)"); greetEt.setText(ed.greeting)
            var pitch = ed.pitch; var rate = ed.rate
            ec.put(nameEt, mb = d(8)); ec.put(personaEt, mb = d(8)); ec.put(greetEt, mb = d(4))
            ec.put(Ui.sliderRow(this, "Nada suara (saat dibacakan)", 50, 200, pitch, "%", { pitch = it }, {}))
            ec.put(Ui.sliderRow(this, "Kecepatan bicara", 50, 200, rate, "%", { rate = it }, {}))
            ec.put(Ui.primary(this, "Simpan karakter") {
                Chars.update(this, ed.copy(name = nameEt.text.toString().trim().ifEmpty { ed.name }, persona = personaEt.text.toString().trim(),
                    greeting = greetEt.text.toString().trim(), pitch = pitch, rate = rate))
                applyService(); toast("Karakter disimpan"); show(2)
            }, mt = d(8))
            ec.put(Ui.ghost(this, "Hapus karakter ini", T.danger) { Chars.delete(this, ed.id); editId = ""; applyService(); show(2) }, mt = d(8))
            col.put(ec, mb = d(14))

            val ic = Ui.card(this); section(ic, "Gambar karakter")
            note(ic, "Unggah banyak gambar per status. Standby tampil saat AI diam (diacak bila lebih dari satu). Berbicara digilir cepat saat AI menjawab. PNG transparan paling bagus.")
            val shown = if (advOpen) Chars.STATES.indices.toList() else listOf(0, 1)
            shown.forEach { i -> imageSection(ic, ed, Chars.STATES[i], Chars.LABELS[i]) }
            if (advOpen) note(ic, "Gambar emosi (senang, sedih, marah, terkejut) dipakai menggantikan gambar Berbicara + animasi mikro otomatis.")
            ic.put(Ui.ghost(this, if (advOpen) "Sembunyikan status lainnya" else "Status lainnya (berpikir, mendengarkan, emosi)") { advOpen = !advOpen; show(2) }, mt = d(12))
            col.put(ic, mb = d(14))

            val pc = Ui.card(this); section(pc, "Pratinjau animasi")
            val stage = FrameLayout(this).apply { background = Ui.rect(this@MainActivity, T.surface2, 16) }
            val av = Avatar(this); preview = av
            stage.addView(av.view, FrameLayout.LayoutParams(-1, -1))
            pc.put(stage, h = d(200), mb = d(8))
            av.load(ed) {}
            val row = LinearLayout(this); val views = ArrayList<TextView>()
            Chars.STATES.forEachIndexed { i, st ->
                val c = Ui.chip(this, Chars.LABELS[i], i == 0, 12f) {
                    views.forEachIndexed { j, v -> Ui.chipStyle(this, v, j == i) }
                    if (i < 4) av.setState(st) else av.setState("talk", st)
                }
                views.add(c); row.addView(c, lp(-2, -2, if (i == 0) 0 else d(6)))
            }
            pc.put(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(row) })
            col.put(pc, mb = d(14))
        }

        val vc = Ui.card(this); section(vc, "Tampilan & animasi avatar")
        vc.put(Ui.choice(this, listOf("Di atas chat", "Latar belakang chat"), Prefs.int(this, "avMode", 0)) { Prefs.put(this, "avMode", it) })
        slider(vc, "Tinggi avatar (mode di atas)", "avH", 90, 280, 130, " dp", false)
        slider(vc, "Kejelasan avatar (mode latar belakang)", "avAlpha", 30, 100, 70, "%", false)
        slider(vc, "Pergantian gambar saat bicara", "avFrameMs", 100, 500, 200, " ms", false)
        slider(vc, "Ganti gambar standby tiap", "avIdleSec", 2, 15, 5, " dtk", false)
        sw(vc, "Animasi bernapas", "Avatar bergerak halus saat diam", "avBreathe", true)
        sw(vc, "Animasi memantul saat bicara", null, "avBounce", true)
        sw(vc, "Efek mengetik", "Balasan muncul bertahap sambil avatar berbicara", "typewriter", true)
        slider(vc, "Kecepatan mengetik", "typeSpeed", 1, 8, 3, "", false)
        sw(vc, "Mode percakapan suara", "Setelah Anda bicara dan AI selesai menjawab, mikrofon menyala lagi otomatis", "voiceConv", false)
        note(vc, "Di chat: ketuk avatar untuk menyapa, tahan avatar untuk ganti karakter.")
        col.put(vc)
    }

    // ================================================================ SUARA
    private fun soundPage(col: LinearLayout) {
        title(col, "Soundboard", "Kelola suara, tombol cepat melayang, dan tata letak")
        val fc = Ui.card(this); section(fc, "Tombol Melayang Soundboard (Gaming)")
        sw(fc, "Aktifkan tombol melayang terpisah", "Sentuh & geser tombol musik ke nama suara lalu lepas untuk putar instan", "sbFloat", false, true)
        slider(fc, "Ukuran tombol musik melayang", "sbBubbleSize", 38, 76, 50, " dp", true)
        note(fc, "6 suara teratas akan muncul melingkar saat tombol musik digeser.")
        col.put(fc, mb = d(14))

        val m = Ui.card(this); section(m, "Daftar suara")
        val l = Prefs.sounds(this)
        if (l.isEmpty()) note(m, "Daftar kosong. Tambahkan file audio atau pulihkan suara bawaan.")
        l.forEachIndexed { i, s -> m.put(soundRow(s, i, l.size), mb = d(2)) }
        m.put(Ui.primary(this, "Tambah suara") {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*")
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), 21)
        }, mt = d(10))
        m.put(Ui.ghost(this, "Pulihkan suara bawaan") {
            val n = Prefs.restoreBuiltin(this); toast(if (n > 0) "$n suara dipulihkan" else "Semua suara bawaan sudah ada"); show(3)
        }, mt = d(8))
        col.put(m, mb = d(14))

        val lc = Ui.card(this); section(lc, "Tata letak panel soundboard")
        slider(lc, "Jumlah kolom", "sbCols", 2, 5, 3, "")
        slider(lc, "Tinggi tombol", "sbPadH", 44, 120, 64, " dp")
        slider(lc, "Ukuran teks tombol", "sbFont", 11, 18, 13, " sp")
        slider(lc, "Tinggi panel soundboard (Portrait)", "sbH", 30, 80, 45, "%")
        slider(lc, "Volume", "sbVol", 0, 100, 100, "%", false)
        label(lc, "Cara memutar")
        lc.put(Ui.choice(this, listOf("Boleh tumpuk", "Satu per satu"), if (Prefs.str(this, "sbMode", "stack") == "single") 1 else 0) {
            Prefs.put(this, "sbMode", if (it == 1) "single" else "stack")
        })
        col.put(lc)
    }

    private fun soundRow(s: Sound, i: Int, n: Int): LinearLayout {
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, d(4), 0, d(4)) }
        row.addView(Ui.iconBtn(this, "play", 32) { Sounds.play(this, s) })
        val dot = View(this).apply {
            background = if (s.color <= 0) Ui.oval(T.surface2, T.text2, d(1))
            else GradientDrawable(GradientDrawable.Orientation.TL_BR, T.pair(s.color - 1)).apply { shape = GradientDrawable.OVAL }
        }
        row.addView(dot, lp(d(10), d(10), d(10)))
        row.addView(Ui.tv(this, s.name, 14f).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = d(8) })
        if (i > 0) row.addView(Ui.iconBtn(this, "up", 30) { moveSound(i, i - 1) }, lp(d(30), d(30), d(4)))
        else row.addView(View(this), lp(d(30), d(30), d(4)))
        if (i < n - 1) row.addView(Ui.iconBtn(this, "down", 30) { moveSound(i, i + 1) }, lp(d(30), d(30), d(4)))
        else row.addView(View(this), lp(d(30), d(30), d(4)))
        row.addView(Ui.iconBtn(this, "edit", 30) { editSound(s) }, lp(d(30), d(30), d(4)))
        row.addView(Ui.iconBtn(this, "trash", 30, T.danger) { Prefs.saveSounds(this, Prefs.sounds(this).filter { it.uri != s.uri }); show(3) }, lp(d(30), d(30), d(4)))
        return row
    }

    private fun moveSound(a: Int, b: Int) {
        val l = Prefs.sounds(this); if (a !in l.indices || b !in l.indices) return
        val x = l.removeAt(a); l.add(b, x); Prefs.saveSounds(this, l); show(3)
    }

    private fun editSound(s: Sound) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(d(20), d(8), d(20), 0) }
        val et = EditText(this).apply { setText(s.name); setSingleLine() }
        var colorIdx = s.color
        val dots = ArrayList<View>(); val row = LinearLayout(this)
        for (i in 0..5) {
            val dot = View(this).apply {
                background = if (i == 0) Ui.oval(T.surface2, T.text2, d(1))
                else GradientDrawable(GradientDrawable.Orientation.TL_BR, T.pair(i - 1)).apply { shape = GradientDrawable.OVAL }
                alpha = if (i == s.color) 1f else .35f
                setOnClickListener { colorIdx = i; dots.forEachIndexed { j, v -> v.alpha = if (j == i) 1f else .35f } }
            }
            dots.add(dot); row.addView(dot, lp(d(32), d(32), if (i == 0) 0 else d(10)))
        }
        box.addView(et); box.addView(row, LinearLayout.LayoutParams(-2, -2).apply { topMargin = d(14) })
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("Ubah suara").setView(box)
            .setPositiveButton("Simpan") { _, _ ->
                val nm = et.text.toString().trim().ifEmpty { s.name }.take(24)
                Prefs.saveSounds(this, Prefs.sounds(this).map { if (it.uri == s.uri) it.copy(name = nm, color = colorIdx) else it }); show(3)
            }.setNegativeButton("Batal", null).show()
    }

    // ================================================================ TAMPILAN
    private fun look(col: LinearLayout) {
        title(col, "Tampilan", "Personalisasi logo, menu, wallpaper, dan ikon")

        val lc = Ui.card(this); section(lc, "Logo tombol melayang")
        val stage = FrameLayout(this).apply { background = Ui.rect(this@MainActivity, T.surface2, 16) }
        stage.addView(Logo.view(this, 64), FrameLayout.LayoutParams(d(64), d(64), Gravity.CENTER))
        lc.put(stage, h = d(100), mb = d(8))
        val kinds = listOf("icon", "text", "image"); val kind = Prefs.str(this, "logoKind", "icon")
        lc.put(Ui.choice(this, listOf("Simbol", "Teks / emoji", "Gambar"), kinds.indexOf(kind).coerceAtLeast(0)) {
            Prefs.put(this, "logoKind", kinds[it]); applyService(); show(4)
        })
        when (kind) {
            "icon" -> {
                label(lc, "Pilih simbol")
                lc.put(Ui.choice(this, Logo.symbolNames, Logo.symbols.indexOf(Prefs.str(this, "logoIcon", "chat")).coerceAtLeast(0)) {
                    Prefs.put(this, "logoIcon", Logo.symbols[it]); applyService(); show(4)
                })
            }
            "text" -> {
                label(lc, "Teks atau emoji (maks. 3 karakter)")
                val et = Ui.input(this, "mis. AI atau 🤖"); et.setText(Prefs.str(this, "logoText", "AI"))
                lc.put(et, mb = d(8))
                lc.put(Ui.ghost(this, "Terapkan") { Prefs.put(this, "logoText", et.text.toString().trim().take(3)); applyService(); show(4) })
            }
            else -> {
                label(lc, "Gambar dari galeri (dipotong persegi)")
                lc.put(Ui.ghost(this, "Pilih gambar") { pickImage(31) })
            }
        }
        col.put(lc, mb = d(14))

        val mc = Ui.card(this); section(mc, "Menu & Gesture Tombol")
        mc.put(Ui.choice(this, listOf("Vertikal", "Horizontal", "Kipas", "Lingkaran", "Kotak", "Diagonal"), Prefs.int(this, "menuLayout", 2)) {
            Prefs.put(this, "menuLayout", it); applyService()
        })
        note(mc, "Geser cepat tombol melayang untuk langsung memilih menu; tahan sebentar untuk memindahkan posisi.")
        slider(mc, "Ukuran tombol menu", "miniSize", 32, 60, 44, " dp")
        slider(mc, "Jarak antar tombol", "menuGap", 0, 20, 8, " dp")
        slider(mc, "Jarak menu dari tombol utama (garis/kotak/diagonal)", "menuDist", 0, 80, 0, " dp")
        slider(mc, "Radius kipas/lingkaran (0 = otomatis)", "menuRadius", 0, 200, 0, " dp")
        slider(mc, "Sudut kipas", "fanSpan", 60, 300, 150, "°")
        mc.put(Ui.ghost(this, "Tampilkan menu sekarang (pratinjau)") {
            if (OverlayService.running) startService(Intent(this, OverlayService::class.java).setAction(OverlayService.A_PREVIEW))
            else toast("Mulai overlay dulu di tab Beranda")
        }, mt = d(8))
        label(mc, "Tombol yang ditampilkan")
        val keys = listOf("chat", "screen", "crop", "mic", "sound", "quick", "hide", "app")
        val names = listOf("Chat", "Tanya layar penuh", "Potong layar (Crop)", "Bicara (mikrofon)", "Soundboard", "Pengaturan cepat", "Sembunyikan tombol", "Buka aplikasi")
        val cur = Prefs.str(this, "menuItems", Prefs.DEFAULT_MENU).split(",").toSet()
        keys.forEachIndexed { i, k ->
            mc.put(Ui.switchRow(this, names[i], null, k in cur) { on ->
                val s = Prefs.str(this, "menuItems", Prefs.DEFAULT_MENU).split(",").toMutableSet()
                if (on) s.add(k) else s.remove(k)
                Prefs.put(this, "menuItems", keys.filter { it in s }.joinToString(",")); applyService()
            })
        }
        col.put(mc, mb = d(14))

        val pc = Ui.card(this); section(pc, "Panel melayang & Landscape")
        slider(pc, "Lebar panel saat Landscape (setengah kanan)", "panelWLand", 30, 80, 48, "%")
        slider(pc, "Tinggi panel saat Portrait", "panelH", 40, 90, 68, "%")
        slider(pc, "Transparansi latar panel", "panelA", 20, 100, 96, "%")
        sw(pc, "Blur latar panel", "Android 12+, tergantung dukungan perangkat", "blur", false, true)
        label(pc, "Warna aksen")
        pc.put(Ui.choice(this, T.accentNames, Prefs.int(this, "accent", 0)) { Prefs.put(this, "accent", it); applyWallpaper(); applyService(); show(4) })
        col.put(pc, mb = d(14))

        val wc = Ui.card(this); section(wc, "Wallpaper aplikasi")
        val wk = listOf("plain", "grad", "image"); val cw = Prefs.str(this, "wallKind", "plain")
        wc.put(Ui.choice(this, listOf("Polos", "Gradien", "Gambar"), wk.indexOf(cw).coerceAtLeast(0)) {
            Prefs.put(this, "wallKind", wk[it]); applyWallpaper(); show(4)
        })
        if (cw == "image") {
            wc.put(Ui.ghost(this, if (File(filesDir, "wall.jpg").exists()) "Ganti gambar" else "Pilih gambar") { pickImage(32) }, mt = d(8))
            wc.put(Ui.sliderRow(this, "Gelapkan gambar", 0, 80, Prefs.int(this, "wallDim", 35), "%", { Prefs.put(this, "wallDim", it); dim.alpha = it / 100f }, {}))
            if (Build.VERSION.SDK_INT >= 31) wc.put(Ui.sliderRow(this, "Blur gambar", 0, 25, Prefs.int(this, "wallBlur", 0), "", { Prefs.put(this, "wallBlur", it) }, { applyWallpaper() }))
        }
        wc.put(Ui.sliderRow(this, "Transparansi kartu", 30, 100, Prefs.int(this, "cardA", 100), "%", { Prefs.put(this, "cardA", it) }, { show(4) }))
        col.put(wc, mb = d(14))

        val ic = Ui.card(this); section(ic, "Ikon aplikasi")
        val tiles = LinearLayout(this); val syms = listOf("chat", "bot", "bolt", "star", "heart"); val curIcon = Prefs.int(this, "appIcon", 1)
        for (i in 0..4) {
            val sel = curIcon == i + 1
            val t = FrameLayout(this).apply {
                background = GradientDrawable(GradientDrawable.Orientation.TL_BR, T.pair(i)).apply { cornerRadius = d(14).toFloat(); if (sel) setStroke(d(3), Color.WHITE) }
                addView(Ui.icon(this@MainActivity, syms[i], 26, Color.WHITE), FrameLayout.LayoutParams(d(26), d(26), Gravity.CENTER))
                setOnClickListener { setLauncherIcon(i + 1) }; Ui.press(this)
            }
            tiles.addView(t, lp(d(52), d(52), if (i == 0) 0 else d(10)))
        }
        ic.put(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(tiles) }, mb = d(6))
        note(ic, "Ikon di layar utama bisa butuh beberapa detik untuk berubah, tergantung launcher.")
        label(ic, "Pintasan dengan ikon & nama sendiri")
        val nameEt = Ui.input(this, "Nama pintasan"); nameEt.setText(scName)
        ic.put(nameEt, mb = d(8))
        ic.put(Ui.ghost(this, "Pilih gambar & buat pintasan") { scName = nameEt.text.toString().trim().ifEmpty { "FloatAI" }; pickImage(33) })
        col.put(ic, mb = d(14))

        val nc = Ui.card(this); section(nc, "Notifikasi")
        sw(nc, "Notifikasi berwarna", "Memakai warna aksen sebagai latar notifikasi", "notifColor", true, true)
        note(nc, "Notifikasi menampilkan logo, agent aktif, status layar live, serta tombol Chat / Sembunyikan / Berhenti.")
        col.put(nc)
    }

    private fun setLauncherIcon(i: Int) {
        val pm = packageManager
        pm.setComponentEnabledSetting(ComponentName(this, "com.example.floatai.Icon$i"), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        for (k in 1..5) if (k != i) pm.setComponentEnabledSetting(ComponentName(this, "com.example.floatai.Icon$k"), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        Prefs.put(this, "appIcon", i); toast("Ikon diganti"); show(4)
    }

    private fun pinShortcut(bmp: Bitmap) {
        val sm = getSystemService(ShortcutManager::class.java)
        if (sm == null || !sm.isRequestPinShortcutSupported) { toast("Launcher tidak mendukung pintasan"); return }
        val info = ShortcutInfo.Builder(this, "custom_${System.currentTimeMillis()}").setShortLabel(scName).setIcon(Icon.createWithBitmap(bmp))
            .setIntent(Intent(this, MainActivity::class.java).setAction(Intent.ACTION_MAIN)).build()
        sm.requestPinShortcut(info, null)
    }

    private fun pickImage(code: Int) {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), code)
    }

    private fun importAsync(uri: Uri, f: File, px: Int, square: Boolean, ok: () -> Unit) {
        Thread {
            val r = Imgs.import(this, uri, f, px, square)
            runOnUiThread { if (r) ok() else toast("Gagal membaca gambar") }
        }.start()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(rq: Int, rc: Int, data: Intent?) {
        super.onActivityResult(rq, rc, data)
        if (rc != RESULT_OK || data == null) return
        when (rq) {
            21 -> addSounds(data)
            41 -> {
                val uris = uriList(data); val st = pickState; val id = pickChar
                Thread {
                    var n = 0
                    for (u in uris) {
                        val have = Chars.all(this).firstOrNull { it.id == id }?.images?.get(st).orEmpty().size
                        if (have >= Chars.MAX) break
                        val name = "${st}_${System.currentTimeMillis()}_$n.png"
                        if (Imgs.import(this, u, File(Chars.dir(this, id), name), 768, false, true)) { Chars.addImage(this, id, st, name); n++ }
                    }
                    runOnUiThread { toast("$n gambar ditambahkan"); applyService(); show(2) }
                }.start()
            }
            31 -> data.data?.let { importAsync(it, Logo.file(this), 256, true) { Prefs.put(this, "logoKind", "image"); applyService(); show(4) } }
            32 -> data.data?.let { importAsync(it, File(filesDir, "wall.jpg"), 1600, false) { Prefs.put(this, "wallKind", "image"); applyWallpaper(); show(4) } }
            33 -> data.data?.let {
                val f = File(cacheDir, "shortcut.png")
                importAsync(it, f, 192, true) { BitmapFactory.decodeFile(f.path)?.let { b -> pinShortcut(b) } }
            }
        }
    }

    private fun uriList(data: Intent): List<Uri> {
        val uris = ArrayList<Uri>()
        data.clipData?.let { cd -> for (i in 0 until cd.itemCount) uris.add(cd.getItemAt(i).uri) }
        data.data?.let { if (it !in uris) uris.add(it) }
        return uris
    }

    private fun addSounds(data: Intent) {
        val uris = uriList(data)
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
        Prefs.saveSounds(this, l); show(3)
    }

    // ================================================================ PENGATURAN
    private fun settings(col: LinearLayout) {
        title(col, "Pengaturan", "Atur perilaku FloatAI")

        val bc = Ui.card(this); section(bc, "Tombol melayang")
        val prev = Logo.view(this, Prefs.int(this, "bubbleSize", 56))
        val stage = FrameLayout(this).apply { background = Ui.rect(this@MainActivity, T.surface2, 16) }
        fun refreshPrev() {
            val s = d(Prefs.int(this, "bubbleSize", 56))
            prev.layoutParams = FrameLayout.LayoutParams(s, s, Gravity.CENTER); prev.alpha = Prefs.int(this, "alpha", 100) / 100f
        }
        stage.addView(prev); refreshPrev()
        bc.put(stage, h = d(110), mb = d(6))
        bc.put(Ui.sliderRow(this, "Ukuran", 36, 96, Prefs.int(this, "bubbleSize", 56), " dp", { Prefs.put(this, "bubbleSize", it); refreshPrev() }, { applyService() }))
        bc.put(Ui.sliderRow(this, "Transparansi tombol", 20, 100, Prefs.int(this, "alpha", 100), "%", { Prefs.put(this, "alpha", it); refreshPrev() }, { applyService() }))
        label(bc, "Sembunyikan otomatis jika tidak dipakai")
        val ahv = listOf(0, 5, 10, 30)
        bc.put(Ui.choice(this, listOf("Mati", "5 dtk", "10 dtk", "30 dtk"), ahv.indexOf(Prefs.int(this, "autoHide", 0)).coerceAtLeast(0)) {
            Prefs.put(this, "autoHide", ahv[it]); applyService()
        })
        sw(bc, "Menempel ke tepi layar", "Tombol otomatis merapat ke kiri/kanan", "snap", true)
        sw(bc, "Getaran halus", "Umpan balik saat tombol diketuk atau digeser", "haptic", true)
        sw(bc, "Pantau clipboard", "Tawarkan bantuan dengan animasi saat Anda menyalin teks", "clipWatch", false)
        col.put(bc, mb = d(14))

        val pc = Ui.card(this); section(pc, "Panel chat")
        slider(pc, "Tinggi panel (Portrait)", "panelH", 40, 90, 68, "%")
        slider(pc, "Lebar panel (Landscape)", "panelWLand", 30, 80, 48, "%")
        slider(pc, "Ukuran tombol kontrol di chat", "ctrlSize", 36, 64, 44, " dp")
        slider(pc, "Ukuran teks", "textSize", 12, 20, 14, " sp", false)
        col.put(pc, mb = d(14))

        val vc = Ui.card(this); section(vc, "Suara & mikrofon")
        label(vc, "Bahasa bicara")
        val codes = listOf("id-ID", "en-US", "ms-MY", "zh-CN")
        vc.put(Ui.choice(this, listOf("Indonesia", "English", "Melayu", "中文"), codes.indexOf(Prefs.str(this, "lang", "id-ID")).coerceAtLeast(0)) { Prefs.put(this, "lang", codes[it]) })
        sw(vc, "Kirim otomatis setelah bicara", "Hasil suara langsung dikirim ke AI", "voiceSend", true)
        sw(vc, "Mode Walkie-Talkie", "Tahan tombol mic untuk bicara, lepas untuk langsung kirim", "walkie", false)
        sw(vc, "Bacakan balasan", "AI membalas dengan suara", "speak", false)
        col.put(vc, mb = d(14))

        val sc = Ui.card(this); section(sc, "Layar")
        sw(sc, "Layar live", "Kirim tampilan layar terbaru di setiap pesan", "live", false, true)
        note(sc, "Layar hanya diambil saat Anda mengirim pesan atau menekan kamera, lalu dikirim ke agent yang Anda pilih. Panel FloatAI disembunyikan sesaat agar tidak ikut tertangkap.")
        col.put(sc, mb = d(14))

        val ac = Ui.card(this); section(ac, "Perilaku AI")
        val sys = Ui.input(this, "Instruksi sistem, mis. 'Jawab singkat dalam Bahasa Indonesia'", multi = true)
        sys.setText(Prefs.str(this, "system", ""))
        ac.put(sys, mb = d(8))
        label(ac, "Prompt cepat (tombol di chat)")
        val pr = Ui.input(this, "Nama = isi prompt (satu per baris)", multi = true)
        pr.setText(Prefs.str(this, "prompts", "").ifBlank { Prefs.DEFAULT_PROMPTS })
        ac.put(pr, mb = d(4))
        note(ac, "'Nama = isi' mengirim bersama screenshot layar. 'Nama => isi' mengirim teks saja.")
        ac.put(Ui.ghost(this, "Simpan") {
            Prefs.put(this, "system", sys.text.toString().trim()); Prefs.put(this, "prompts", pr.text.toString().trim()); toast("Disimpan")
        }, mt = d(8), mb = d(8))
        ac.put(Ui.ghost(this, "Hapus semua riwayat chat", T.danger) { Prefs.clearHistory(this); applyService(); toast("Riwayat dihapus") })
        col.put(ac)
    }
}
