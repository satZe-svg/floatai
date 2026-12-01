package com.example.floatai

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.*
import android.view.*
import android.widget.*
import kotlin.math.abs

class OverlayService : Service() {
    private lateinit var wm: WindowManager
    private lateinit var bubble: TextView
    private var panel: Panel? = null
    private val ui = Handler(Looper.getMainLooper())
    private val histories = HashMap<String, MutableList<Pair<String, String>>>()
    private var current: Agent? = null
    private var busy = false
    private lateinit var list: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var chips: LinearLayout

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun bg(color: Int, r: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(r).toFloat() }

    /** Container yang menangkap tombol Back untuk menutup panel. */
    private class Panel(c: Context, val onBack: () -> Unit) : LinearLayout(c) {
        override fun dispatchKeyEvent(e: KeyEvent): Boolean {
            if (e.keyCode == KeyEvent.KEYCODE_BACK) { if (e.action == KeyEvent.ACTION_UP) onBack(); return true }
            return super.dispatchKeyEvent(e)
        }
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("float", "FloatAI", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "float").setContentTitle("FloatAI aktif")
            .setContentText("Tombol melayang sedang berjalan").setSmallIcon(android.R.drawable.ic_dialog_info).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, n)
        buildBubble()
    }

    private fun buildBubble() {
        bubble = TextView(this).apply {
            text = "AI"; setTextColor(Color.WHITE); textSize = 16f; gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF6750A4.toInt()) }
            elevation = dp(6).toFloat()
        }
        val lp = WindowManager.LayoutParams(dp(56), dp(56), WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.START; x = dp(8); y = dp(200)
        }
        var sx = 0f; var sy = 0f; var ox = 0; var oy = 0; var moved = false
        bubble.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; ox = lp.x; oy = lp.y; moved = false; true }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - sx).toInt(); val dy = (e.rawY - sy).toInt()
                    if (abs(dx) > dp(4) || abs(dy) > dp(4)) moved = true
                    lp.x = ox + dx; lp.y = oy + dy; wm.updateViewLayout(v, lp); true
                }
                MotionEvent.ACTION_UP -> { if (!moved) openPanel(); true }
                else -> false
            }
        }
        wm.addView(bubble, lp)
    }

    private fun openPanel() {
        if (panel != null) return
        val agents = Store.load(this)
        val p = Panel(this) { closePanel() }.apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(10), dp(10), dp(10), dp(10))
            background = bg(0xF21E1E24.toInt(), 20)
        }
        // Header: chip agent + hapus riwayat + tutup
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        header.addView(HorizontalScrollView(this).apply { addView(chips) },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        fun btn(t: String, a: () -> Unit) = TextView(this).apply {
            text = t; textSize = 18f; setTextColor(Color.WHITE); setPadding(dp(10), dp(4), dp(10), dp(4)); setOnClickListener { a() }
        }
        header.addView(btn("🗑") { current?.let { histories[it.name]?.clear(); render() } })
        header.addView(btn("✕") { closePanel() })
        p.addView(header)

        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll = ScrollView(this).apply { addView(list) }
        p.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(8); bottomMargin = dp(8) })

        val input = EditText(this).apply {
            hint = "Tulis pesan…"; setTextColor(Color.WHITE); setHintTextColor(0xFF999999.toInt()); maxLines = 4
            background = bg(0xFF33333B.toInt(), 16); setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        val send = TextView(this).apply {
            text = "Kirim"; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            background = bg(0xFF6750A4.toInt(), 16); setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        row.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(send, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(8) })
        p.addView(row)

        send.setOnClickListener {
            val t = input.text.toString().trim(); val a = current
            if (t.isEmpty() || busy || a == null) return@setOnClickListener
            input.setText("")
            val h = histories.getOrPut(a.name) { mutableListOf() }
            h.add("user" to t); addMsg(t, true)
            val ph = addMsg("…", false); busy = true
            Thread {
                val r = try { AiClient.chat(a, h.toList()) } catch (e: Exception) { null to (e.message ?: "gagal") }
                ui.post {
                    busy = false
                    if (r is String) { ph.text = r; h.add("assistant" to r) }
                    else { ph.text = "⚠ " + (r as Pair<*, *>).second; h.removeAt(h.size - 1) }
                    scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
                }
            }.start()
        }

        agents.forEach { a ->
            chips.addView(TextView(this).apply {
                text = a.name; setTextColor(Color.WHITE); setPadding(dp(12), dp(6), dp(12), dp(6)); tag = a.name
                setOnClickListener { current = a; refreshChips(); render() }
            }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(6) })
        }
        current = agents.firstOrNull()
        if (current == null) addMsg("Belum ada agent. Buka aplikasi FloatAI untuk menambahkan.", false)
        refreshChips(); render()

        val lp = WindowManager.LayoutParams(resources.displayMetrics.widthPixels - dp(16),
            (resources.displayMetrics.heightPixels * 0.6).toInt(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; y = dp(8)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }
        wm.addView(p, lp); panel = p
        bubble.visibility = View.GONE
    }

    private fun refreshChips() {
        for (i in 0 until chips.childCount) {
            val c = chips.getChildAt(i) as TextView
            c.background = bg(if (c.tag == current?.name) 0xFF6750A4.toInt() else 0xFF33333B.toInt(), 14)
        }
    }

    private fun render() {
        list.removeAllViews()
        current?.let { a -> histories[a.name]?.forEach { addMsg(it.second, it.first == "user") } }
    }

    private fun addMsg(text: String, user: Boolean): TextView {
        val tv = TextView(this).apply {
            this.text = text; setTextColor(Color.WHITE); textSize = 14f; setTextIsSelectable(true)
            background = bg(if (user) 0xFF6750A4.toInt() else 0xFF33333B.toInt(), 14)
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        list.addView(tv, LinearLayout.LayoutParams(-2, -2).apply {
            gravity = if (user) Gravity.END else Gravity.START; topMargin = dp(6)
            if (user) leftMargin = dp(40) else rightMargin = dp(40)
        })
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
        return tv
    }

    private fun closePanel() {
        panel?.let { wm.removeView(it) }; panel = null; bubble.visibility = View.VISIBLE
    }

    override fun onDestroy() {
        closePanel(); wm.removeView(bubble); super.onDestroy()
    }
}
