package com.example.floatai

import android.Manifest
import android.animation.*
import android.app.*
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.*
import android.graphics.drawable.Icon
import android.os.*
import android.provider.Settings
import android.text.InputType
import android.util.Base64
import android.view.*
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.*
import java.io.ByteArrayOutputStream
import kotlin.math.abs

class OverlayService : Service() {
    companion object {
        @Volatile var running = false
        const val A_TOGGLE = "floatai.TOGGLE"; const val A_STOP = "floatai.STOP"; const val A_PROJ = "floatai.PROJ"
        const val A_MIC = "floatai.MIC"; const val A_REFRESH = "floatai.REFRESH"
    }

    private class Shot(val b64: String, val thumb: Bitmap)
    private class Panel(c: Context, val onBack: () -> Unit) : LinearLayout(c) {
        override fun dispatchKeyEvent(e: KeyEvent): Boolean {
            if (e.keyCode == KeyEvent.KEYCODE_BACK) { if (e.action == KeyEvent.ACTION_UP) onBack(); return true }
            return super.dispatchKeyEvent(e)
        }
    }

    private lateinit var wm: WindowManager
    private val ui = Handler(Looper.getMainLooper())
    private lateinit var grabber: ScreenGrabber
    private lateinit var voice: Voice
    private var alive = true

    // dock (tombol melayang + menu)
    private lateinit var dock: LinearLayout
    private lateinit var main: FrameLayout
    private lateinit var menu: LinearLayout
    private val menuBtns = ArrayList<View>()
    private lateinit var dockLp: WindowManager.LayoutParams
    private var dockReady = false
    private var expanded = false; private var up = false; private var peeked = false
    private var preY = 0; private var homeX = 0; private var dockHidden = false
    private var miniPx = 0; private var gapPx = 0
    private val idle = Runnable { peek() }
    private val autoCollapse = Runnable { collapse() }

    // panel chat & soundboard
    private var panel: Panel? = null
    private var soundPanel: Panel? = null
    private lateinit var list: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var chips: LinearLayout
    private lateinit var quick: LinearLayout
    private lateinit var input: EditText
    private lateinit var micBtn: View
    private lateinit var ttsBtn: View
    private lateinit var shotRow: LinearLayout
    private lateinit var shotImg: ImageView
    private var current: Agent? = null
    private val histories = HashMap<String, MutableList<Msg>>()
    private var busy = false
    private var shot: Shot? = null
    private var pendingGrant: (() -> Unit)? = null
    private var micAnim: ObjectAnimator? = null

    // ------------------------------------------------------------------ util
    private fun dp(v: Number) = Ui.dp(this, v)
    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_SHORT).show()
    private fun baseAlpha() = Prefs.int(this, "alpha", 100) / 100f
    private fun lpL(w: Int, h: Int, ml: Int = 0) = LinearLayout.LayoutParams(w, h).apply { leftMargin = ml }
    private fun screen(): Point {
        val p = Point()
        if (Build.VERSION.SDK_INT >= 30) { val b = wm.currentWindowMetrics.bounds; p.set(b.width(), b.height()) }
        else @Suppress("DEPRECATION") wm.defaultDisplay.getRealSize(p)
        return p
    }
    private fun sbH(): Int {
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else dp(24)
    }
    private fun upd() { try { if (dock.isAttachedToWindow) wm.updateViewLayout(dock, dockLp) } catch (_: Exception) {} }
    private fun hist(a: Agent) = histories.getOrPut(a.name) { Prefs.history(this, a.name) }
    private fun lang() = Prefs.str(this, "lang", "id-ID")

    override fun onBind(i: Intent?): IBinder? = null

    // ------------------------------------------------------------------ lifecycle
    override fun onCreate() {
        super.onCreate()
        running = true
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("float", "FloatAI", NotificationManager.IMPORTANCE_LOW))
        goForeground(false)
        grabber = ScreenGrabber(this).also { it.onStopped = { ui.post { onGrabStopped() } } }
        voice = Voice(this,
            onPartial = { t -> if (panel != null) { input.setText(t); input.setSelection(t.length) } },
            onFinal = { t -> if (panel != null) { input.setText(t); input.setSelection(t.length); if (Prefs.bool(this, "voiceSend", true)) onSend() } },
            onState = { on -> setMicState(on) },
            onFail = { m -> toast(m) })
        if (!Settings.canDrawOverlays(this)) { toast("Izin 'tampil di atas aplikasi lain' belum diberikan"); stopSelf(); return }
        buildDock()
    }

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (i != null) when (i.action) {
            A_TOGGLE -> setHidden(!dockHidden)
            A_STOP -> stopSelf()
            A_REFRESH -> rebuild()
            A_PROJ -> onProjection(i.getIntExtra("rc", 0), parcelIntent(i))
            A_MIC -> { restorePanels(); if (i.getBooleanExtra("ok", false)) startVoice() else toast("Izin mikrofon ditolak") }
        }
        return START_NOT_STICKY
    }

    @Suppress("DEPRECATION")
    private fun parcelIntent(i: Intent): Intent? =
        if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra("data", Intent::class.java) else i.getParcelableExtra("data")

    override fun onConfigurationChanged(n: Configuration) {
        super.onConfigurationChanged(n)
        if (!dockReady) return
        val sz = screen()
        dockLp.x = dockLp.x.coerceIn(-dp(60), sz.x); dockLp.y = dockLp.y.coerceIn(sbH(), maxOf(sbH(), sz.y - dp(120))); upd()
        for (p in listOfNotNull(panel, soundPanel)) {
            val lp = p.layoutParams as WindowManager.LayoutParams
            lp.width = minOf(sz.x - dp(16), dp(560))
            lp.height = if (p === panel) (sz.y * Prefs.int(this, "panelH", 62) / 100f).toInt() else (sz.y * 0.45f).toInt()
            try { wm.updateViewLayout(p, lp) } catch (_: Exception) {}
        }
    }

    override fun onDestroy() {
        alive = false; running = false
        ui.removeCallbacksAndMessages(null)
        if (::voice.isInitialized) voice.shutdown()
        if (::grabber.isInitialized) grabber.stop()
        Sounds.stopAll()
        panel?.let { try { wm.removeView(it) } catch (_: Exception) {} }; panel = null
        soundPanel?.let { try { wm.removeView(it) } catch (_: Exception) {} }; soundPanel = null
        if (dockReady) try { wm.removeView(dock) } catch (_: Exception) {}
        super.onDestroy()
    }

    private fun notif(): Notification {
        fun pi(a: String) = PendingIntent.getService(this, a.hashCode(), Intent(this, OverlayService::class.java).setAction(a), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        fun act(t: String, a: String) = Notification.Action.Builder(Icon.createWithResource(this, android.R.drawable.ic_menu_view), t, pi(a)).build()
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, "float").setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("FloatAI aktif").setContentText(if (dockHidden) "Tombol disembunyikan" else "Tombol melayang berjalan")
            .setContentIntent(open).setOngoing(true)
            .addAction(act(if (dockHidden) "Tampilkan tombol" else "Sembunyikan tombol", A_TOGGLE))
            .addAction(act("Berhenti", A_STOP)).build()
    }

    private fun goForeground(proj: Boolean) {
        val n = notif()
        if (Build.VERSION.SDK_INT >= 34) {
            var t = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            if (proj) t = t or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            startForeground(1, n, t)
        } else if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MANIFEST)
        else startForeground(1, n)
    }

    // ------------------------------------------------------------------ dock
    private fun buildDock() {
        val s = Prefs.int(this, "bubbleSize", 56); val S = dp(s)
        val miniDp = minOf(50, maxOf(34, (s * 0.8f).toInt())); miniPx = dp(miniDp); gapPx = dp(8)
        dock = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; alpha = baseAlpha() }
        main = FrameLayout(this).apply {
            background = Ui.gradOval(this@OverlayService).apply { setStroke(dp(2), 0x55FFFFFF) }
            addView(Ui.icon(this@OverlayService, "chat", s * 0.46f, Color.WHITE), FrameLayout.LayoutParams(dp(s * 0.46f), dp(s * 0.46f), Gravity.CENTER))
        }
        class Item(val icon: String, val label: String, val act: () -> Unit)
        val items = listOf(
            Item("chat", "Chat") { openChat() },
            Item("camera", "Tanya layar") { openChat { askScreen() } },
            Item("mic", "Bicara") { startVoice() },
            Item("music", "Soundboard") { openSound() },
            Item("hide", "Sembunyikan") { setHidden(true) },
            Item("gear", "Pengaturan") { startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) })
        menuBtns.clear()
        menu = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; visibility = View.GONE }
        items.forEach { it0 ->
            menuBtns.add(FrameLayout(this).apply {
                background = Ui.oval(T.surface, T.a1(this@OverlayService), dp(2))
                addView(Ui.icon(this@OverlayService, it0.icon, miniDp * 0.46f, T.text), FrameLayout.LayoutParams(dp(miniDp * 0.46f), dp(miniDp * 0.46f), Gravity.CENTER))
                setOnClickListener { collapse(); it0.act() }
                setOnLongClickListener { toast(it0.label); true }
                Ui.press(this)
            })
        }
        dock.addView(main, LinearLayout.LayoutParams(S, S))
        val sz = screen()
        homeX = Prefs.int(this, "bubbleX", sz.x - S - dp(4)).coerceIn(0, sz.x - S)
        val y0 = Prefs.int(this, "bubbleY", (sz.y * 0.4f).toInt()).coerceIn(sbH(), maxOf(sbH(), sz.y - S - dp(24)))
        dockLp = WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START; x = homeX; y = y0 }
        dock.setOnTouchListener { _, e -> if (e.action == MotionEvent.ACTION_OUTSIDE && expanded) collapse(); false }

        var sx = 0f; var sy = 0f; var ox = 0; var oy = 0; var drag = false
        main.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    sx = e.rawX; sy = e.rawY; ox = dockLp.x; oy = dockLp.y; drag = false
                    ui.removeCallbacks(idle); v.animate().scaleX(.92f).scaleY(.92f).setDuration(90).start(); true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - sx).toInt(); val dy = (e.rawY - sy).toInt()
                    if (!drag && (abs(dx) > dp(6) || abs(dy) > dp(6))) {
                        drag = true
                        if (expanded) { collapse(); ox = dockLp.x; oy = dockLp.y }
                        if (peeked) { peeked = false; dock.alpha = baseAlpha() }
                    }
                    if (drag) { dockLp.x = ox + dx; dockLp.y = oy + dy; upd() }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
                    if (e.action == MotionEvent.ACTION_UP) { if (drag) endDrag() else onTap() }
                    scheduleIdle(); true
                }
                else -> false
            }
        }
        wm.addView(dock, dockLp); dockReady = true
        applyDock(); scheduleIdle()
    }

    private fun rebuild() {
        histories.clear()
        closeChat(false); closeSound(false); collapse()
        if (dockReady) { try { wm.removeView(dock) } catch (_: Exception) {}; dockReady = false; peeked = false }
        if (Settings.canDrawOverlays(this)) buildDock()
        try { getSystemService(NotificationManager::class.java).notify(1, notif()) } catch (_: Exception) {}
    }

    private fun applyDock() {
        if (dockReady) dock.visibility = if (dockHidden || panel != null || soundPanel != null) View.GONE else View.VISIBLE
    }

    private fun setHidden(h: Boolean) {
        dockHidden = h
        if (h) { collapse(); toast("Tombol disembunyikan. Tampilkan lewat notifikasi.") }
        applyDock()
        try { getSystemService(NotificationManager::class.java).notify(1, notif()) } catch (_: Exception) {}
    }

    private fun scheduleIdle() {
        ui.removeCallbacks(idle)
        val sec = Prefs.int(this, "autoHide", 0)
        if (sec > 0 && !expanded) ui.postDelayed(idle, sec * 1000L)
    }

    private fun onTap() {
        if (Prefs.bool(this, "haptic", true)) main.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        ui.post { if (peeked) unpeek { expand() } else if (expanded) collapse() else expand() }
    }

    private fun animateTo(tx: Int, ty: Int, end: (() -> Unit)? = null) {
        val fx = dockLp.x; val fy = dockLp.y
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 220; interpolator = DecelerateInterpolator()
            addUpdateListener { val f = it.animatedValue as Float; dockLp.x = fx + ((tx - fx) * f).toInt(); dockLp.y = fy + ((ty - fy) * f).toInt(); upd() }
            addListener(object : AnimatorListenerAdapter() { override fun onAnimationEnd(a: Animator) { end?.invoke() } })
            start()
        }
    }

    private fun endDrag() {
        val sz = screen(); val S = dp(Prefs.int(this, "bubbleSize", 56))
        val tx = if (Prefs.bool(this, "snap", true)) { if (dockLp.x + S / 2 < sz.x / 2) dp(4) else sz.x - S - dp(4) } else dockLp.x.coerceIn(0, sz.x - S)
        val ty = dockLp.y.coerceIn(sbH(), maxOf(sbH(), sz.y - S - dp(24)))
        homeX = tx; Prefs.put(this, "bubbleX", tx); Prefs.put(this, "bubbleY", ty)
        animateTo(tx, ty)
    }

    private fun peek() {
        if (Prefs.int(this, "autoHide", 0) <= 0 || expanded || peeked || dockHidden || panel != null || soundPanel != null || !dockReady) return
        peeked = true
        val sz = screen(); val S = dp(Prefs.int(this, "bubbleSize", 56))
        val left = dockLp.x + S / 2 < sz.x / 2
        homeX = dockLp.x
        animateTo(if (left) -(S * 0.55f).toInt() else sz.x - (S * 0.45f).toInt(), dockLp.y)
        dock.animate().alpha(minOf(baseAlpha(), 0.4f)).setDuration(250).start()
    }

    private fun unpeek(then: (() -> Unit)? = null) {
        if (!peeked) { then?.invoke(); return }
        peeked = false
        dock.animate().alpha(baseAlpha()).setDuration(200).start()
        animateTo(homeX, dockLp.y, then)
    }

    private fun expand() {
        if (expanded || !dockReady) return
        val sz = screen(); val S = dp(Prefs.int(this, "bubbleSize", 56))
        val n = ((sz.y * 0.85f - S) / (miniPx + gapPx)).toInt().coerceIn(2, menuBtns.size)
        val mh = n * (miniPx + gapPx)
        up = dockLp.y + S / 2 > sz.y / 2
        menu.removeAllViews()
        (if (up) menuBtns.take(n).reversed() else menuBtns.take(n)).forEach {
            menu.addView(it, LinearLayout.LayoutParams(miniPx, miniPx).apply { topMargin = gapPx })
        }
        dock.removeAllViews()
        if (up) { dock.addView(menu); dock.addView(main, LinearLayout.LayoutParams(S, S)) } else { dock.addView(main, LinearLayout.LayoutParams(S, S)); dock.addView(menu) }
        menu.visibility = View.VISIBLE
        preY = dockLp.y
        dockLp.y = if (up) maxOf(0, preY - mh) else minOf(preY, maxOf(0, sz.y - S - mh - dp(24)))
        upd(); expanded = true
        menuBtns.take(n).forEachIndexed { i, b ->
            b.alpha = 0f; b.scaleX = .6f; b.scaleY = .6f
            b.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(i * 30L).setDuration(170).setInterpolator(OvershootInterpolator()).start()
        }
        ui.removeCallbacks(idle); ui.removeCallbacks(autoCollapse); ui.postDelayed(autoCollapse, 8000)
    }

    private fun collapse() {
        if (!expanded || !dockReady) return
        expanded = false
        ui.removeCallbacks(autoCollapse)
        val S = dp(Prefs.int(this, "bubbleSize", 56))
        menu.visibility = View.GONE; menu.removeAllViews()
        dock.removeAllViews(); dock.addView(main, LinearLayout.LayoutParams(S, S))
        dockLp.y = preY; upd(); scheduleIdle()
    }

    // ------------------------------------------------------------------ izin / layar
    private fun hidePanels() { listOfNotNull<View>(panel, soundPanel).forEach { it.visibility = View.INVISIBLE } }
    private fun restorePanels() { listOfNotNull<View>(panel, soundPanel).forEach { it.visibility = View.VISIBLE } }

    private fun askProjection(then: (() -> Unit)?) {
        pendingGrant = then; hidePanels()
        startActivity(Intent(this, HelperActivity::class.java).putExtra("mode", "capture").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun onProjection(rc: Int, d: Intent?) {
        restorePanels()
        if (rc != Activity.RESULT_OK || d == null) {
            toast("Izin rekam layar ditolak"); pendingGrant = null
            Prefs.put(this, "live", false); if (panel != null) buildQuick(); return
        }
        try {
            goForeground(true); grabber.start(rc, d)
            toast("Penangkapan layar aktif")
            pendingGrant?.let { pendingGrant = null; ui.postDelayed({ if (alive) it() }, 600) }
            if (panel != null) buildQuick()
        } catch (e: Exception) {
            toast("Gagal mengaktifkan penangkapan layar: ${e.message}"); Prefs.put(this, "live", false)
        }
    }

    private fun onGrabStopped() {
        if (!alive) return
        toast("Penangkapan layar berhenti"); Prefs.put(this, "live", false)
        try { goForeground(false) } catch (_: Exception) {}
        if (panel != null) buildQuick()
    }

    private fun capture(done: (Shot?) -> Unit) {
        if (!grabber.active) { done(null); return }
        val hide = ArrayList<View>()
        listOfNotNull<View>(panel, soundPanel).forEach { if (it.visibility == View.VISIBLE) hide.add(it) }
        if (dockReady && dock.visibility == View.VISIBLE) hide.add(dock)
        hide.forEach { it.visibility = View.INVISIBLE }
        try { (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(panel?.windowToken, 0) } catch (_: Exception) {}
        ui.postDelayed({
            val bmp = try { grabber.grab() } catch (_: Exception) { null }
            hide.forEach { it.visibility = View.VISIBLE }
            applyDock()
            if (bmp == null || !alive) done(null) else {
                Thread {
                    val os = ByteArrayOutputStream(); bmp.compress(Bitmap.CompressFormat.JPEG, 75, os)
                    val th = Bitmap.createScaledBitmap(bmp, 160, (160f * bmp.height / bmp.width).toInt().coerceAtLeast(1), true)
                    bmp.recycle()
                    val b64 = Base64.encodeToString(os.toByteArray(), Base64.NO_WRAP)
                    ui.post { done(Shot(b64, th)) }
                }.start()
            }
        }, 380)
    }

    private fun askScreen() { if (!grabber.active) askProjection { takeShot() } else takeShot() }
    private fun takeShot() { capture { s -> if (s == null) toast("Gagal menangkap layar") else setShot(s) } }
    private fun setShot(s: Shot) {
        shot = s; if (panel == null) return
        shotImg.setImageBitmap(s.thumb); shotRow.visibility = View.VISIBLE; scrollDown()
    }
    private fun clearShot() { shot = null; if (panel != null) shotRow.visibility = View.GONE }

    private fun toggleLive() {
        val on = !Prefs.bool(this, "live", false)
        Prefs.put(this, "live", on); buildQuick()
        if (on && !grabber.active) askProjection(null)
    }

    // ------------------------------------------------------------------ chat
    private fun openChat(after: (() -> Unit)? = null) {
        if (panel != null) { after?.invoke(); return }
        closeSound(false)
        val agents = Prefs.agents(this)
        val p = Panel(this) { closeChat() }.apply {
            orientation = LinearLayout.VERTICAL; background = Ui.rect(this@OverlayService, T.glass, 26, T.stroke)
            setPadding(dp(12), dp(12), dp(12), dp(10))
        }
        // header
        chips = LinearLayout(this)
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) }, LinearLayout.LayoutParams(0, -2, 1f))
        ttsBtn = Ui.iconBtn(this, if (Prefs.bool(this, "speak", false)) "speaker" else "speaker_off", 34) { toggleSpeak() }
        header.addView(ttsBtn, lpL(dp(34), dp(34), dp(6)))
        header.addView(Ui.iconBtn(this, "music", 34) { openSound() }, lpL(dp(34), dp(34), dp(6)))
        header.addView(Ui.iconBtn(this, "trash", 34) { clearChat() }, lpL(dp(34), dp(34), dp(6)))
        header.addView(Ui.iconBtn(this, "close", 34) { closeChat() }, lpL(dp(34), dp(34), dp(6)))
        p.addView(header)
        // pesan
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(4), 0, dp(4)) }
        scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(list) }
        p.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(8) })
        // chip cepat
        quick = LinearLayout(this)
        p.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(quick) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        // lampiran screenshot
        shotImg = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; Ui.clip(this, dp(8).toFloat()) }
        shotRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; visibility = View.GONE; background = Ui.rect(this@OverlayService, T.surface2, 14, T.stroke)
            setPadding(dp(8), dp(6), dp(8), dp(6))
            addView(shotImg, LinearLayout.LayoutParams(dp(40), dp(40)))
            addView(Ui.tv(this@OverlayService, "Screenshot terlampir", 13f, T.text2), LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(10) })
            addView(Ui.iconBtn(this@OverlayService, "close", 28) { clearShot() }, lpL(dp(28), dp(28)))
        }
        p.addView(shotRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        // input
        input = Ui.input(this, "Tulis pesan…").apply {
            setSingleLine(false); maxLines = 4
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        micBtn = Ui.iconBtn(this, "mic", 42) { onMic() }
        val send = Ui.iconBtn(this, "send", 42, Color.WHITE) { onSend() }.apply { background = Ui.gradOval(this@OverlayService) }
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        row.addView(Ui.iconBtn(this, "camera", 42) { askScreen() })
        row.addView(input, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(8) })
        row.addView(micBtn, lpL(dp(42), dp(42), dp(8)))
        row.addView(send, lpL(dp(42), dp(42), dp(8)))
        p.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        val sz = screen()
        val lp = WindowManager.LayoutParams(minOf(sz.x - dp(16), dp(560)), (sz.y * Prefs.int(this, "panelH", 62) / 100f).toInt(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; y = dp(10)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }
        current = agents.firstOrNull { it.name == Prefs.str(this, "lastAgent") } ?: agents.firstOrNull()
        wm.addView(p, lp); panel = p; Ui.animIn(p); applyDock()
        buildChips(agents); buildQuick(); render()
        shot?.let { setShot(it) }
        after?.invoke()
    }

    private fun closeChat(anim: Boolean = true) {
        val p = panel ?: return
        panel = null
        voice.cancel(); voice.stopSpeaking()
        try { (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(p.windowToken, 0) } catch (_: Exception) {}
        val fin = { try { wm.removeView(p) } catch (_: Exception) {}; applyDock(); scheduleIdle() }
        if (anim) p.animate().alpha(0f).translationY(30f).setDuration(140).withEndAction { fin() }.start() else fin()
    }

    private fun buildChips(agents: List<Agent>) {
        chips.removeAllViews()
        agents.forEach { a ->
            val c = Ui.chip(this, a.name, a.name == current?.name, 13f) { switchAgent(a) }
            c.tag = a.name; chips.addView(c, lpL(-2, -2, dp(6)))
        }
    }

    private fun switchAgent(a: Agent) {
        current = a; Prefs.put(this, "lastAgent", a.name)
        for (i in 0 until chips.childCount) Ui.chipStyle(this, chips.getChildAt(i) as TextView, chips.getChildAt(i).tag == a.name)
        render()
    }

    private fun buildQuick() {
        if (panel == null) return
        quick.removeAllViews()
        val live = Prefs.bool(this, "live", false)
        quick.addView(Ui.chip(this, if (live) "● Layar live" else "○ Layar live", live, 12f) { toggleLive() }, lpL(-2, -2, dp(6)))
        listOf(
            "Jelaskan layar" to "Jelaskan apa yang ada di layar ini.",
            "Terjemahkan" to "Terjemahkan teks yang terlihat di layar ke bahasa Indonesia.",
            "Ringkas" to "Ringkas isi layar ini.",
            "Balas pesan" to "Buatkan balasan yang sesuai untuk pesan di layar ini."
        ).forEach { (l, q) -> quick.addView(Ui.chip(this, l, false, 12f) { if (!busy) sendWith(q, true) }, lpL(-2, -2, dp(6))) }
    }

    private fun render() {
        list.removeAllViews()
        val a = current
        if (a == null) { addMsg("Belum ada agent. Buka FloatAI → tab Agent untuk menambahkan.", false); return }
        val h = hist(a)
        if (h.isEmpty()) addMsg("Halo! Ada yang bisa saya bantu? Gunakan kamera untuk menanyakan isi layar, atau mikrofon untuk bicara.", false)
        h.forEach { addMsg(if (it.role == "user") it.text else Md.render(it.text), it.role == "user") }
    }

    private fun addMsg(text: CharSequence, user: Boolean, thumb: Bitmap? = null): TextView {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = if (user) Ui.grad(this@OverlayService, 16) else Ui.rect(this@OverlayService, T.surface2, 16, T.stroke)
            setPadding(dp(12), dp(9), dp(12), dp(9))
        }
        if (thumb != null) {
            val iv = ImageView(this).apply { setImageBitmap(thumb); scaleType = ImageView.ScaleType.CENTER_CROP; Ui.clip(this, dp(10).toFloat()) }
            col.addView(iv, LinearLayout.LayoutParams(dp(120), maxOf(dp(40), dp(120) * thumb.height / thumb.width)).apply { bottomMargin = dp(6) })
        }
        val tv = Ui.tv(this, text, Prefs.int(this, "textSize", 14).toFloat(), if (user) Color.WHITE else T.text)
        col.addView(tv)
        col.setOnLongClickListener {
            (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("AI", tv.text))
            toast("Pesan disalin"); true
        }
        list.addView(col, LinearLayout.LayoutParams(-2, -2).apply {
            gravity = if (user) Gravity.END else Gravity.START; topMargin = dp(6)
            if (user) marginStart = dp(36) else marginEnd = dp(36)
        })
        scrollDown()
        return tv
    }

    private fun scrollDown() { scroll.post { scroll.smoothScrollTo(0, list.height) } }

    private fun onSend() {
        if (busy) return
        val t = input.text.toString().trim()
        if (t.isEmpty() && shot == null) return
        input.setText("")
        sendWith(t, false)
    }

    private fun sendWith(text: String, forceShot: Boolean) {
        if (current == null) { toast("Tambahkan agent dulu di aplikasi"); return }
        if ((forceShot || Prefs.bool(this, "live", false)) && shot == null) {
            if (!grabber.active) { askProjection { sendWith(text, forceShot) }; return }
            capture { s -> if (s == null) { toast("Gagal menangkap layar"); doSend(text, null) } else doSend(text, s) }
            return
        }
        doSend(text, shot)
    }

    private fun doSend(text: String, s: Shot?) {
        val a = current ?: return
        val t = text.ifBlank { "Jelaskan gambar ini." }
        val h = hist(a)
        h.add(Msg("user", t, s?.b64))
        clearShot()
        addMsg(t, true, s?.thumb)
        val ph = addMsg("Berpikir…", false)
        val an = ObjectAnimator.ofFloat(ph, "alpha", .35f, 1f).apply { duration = 700; repeatMode = ValueAnimator.REVERSE; repeatCount = ValueAnimator.INFINITE; start() }
        busy = true
        val sys = Prefs.str(this, "system", "")
        Thread {
            var ok: String? = null; var err: String? = null
            try { ok = AiClient.chat(a, h.toList(), sys) } catch (e: Exception) { err = e.message ?: "Gagal" }
            ui.post {
                an.cancel(); ph.alpha = 1f; busy = false
                if (!alive) return@post
                val o = ok; val e = err
                if (o != null) {
                    // gambar tidak disimpan di riwayat (hemat memori & token)
                    h[h.lastIndex] = h.last().copy(image = null)
                    h.add(Msg("assistant", o))
                    Prefs.saveHistory(this, a.name, h)
                    ph.text = Md.render(o); scrollDown()
                    if (Prefs.bool(this, "speak", false)) voice.speak(o, lang())
                } else {
                    h.removeAt(h.size - 1)
                    ph.text = "⚠ $e"; ph.setTextColor(T.danger); scrollDown()
                }
            }
        }.start()
    }

    private fun clearChat() {
        val a = current ?: return
        hist(a).clear(); Prefs.saveHistory(this, a.name, emptyList()); clearShot(); render()
    }

    private fun toggleSpeak() {
        val on = !Prefs.bool(this, "speak", false)
        Prefs.put(this, "speak", on); Ui.style(ttsBtn, name = if (on) "speaker" else "speaker_off")
        if (!on) voice.stopSpeaking()
        toast(if (on) "Balasan akan dibacakan" else "Suara balasan mati")
    }

    // ------------------------------------------------------------------ mikrofon
    private fun onMic() { if (voice.listening) voice.stop() else startVoice() }

    private fun startVoice() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            hidePanels()
            startActivity(Intent(this, HelperActivity::class.java).putExtra("mode", "mic").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        openChat { voice.start(lang()) }
    }

    private fun setMicState(on: Boolean) {
        if (panel == null) return
        micAnim?.cancel(); micBtn.alpha = 1f
        if (on) {
            Ui.style(micBtn, tint = Color.WHITE, bg = T.danger); input.hint = "Mendengarkan…"
            micAnim = ObjectAnimator.ofFloat(micBtn, "alpha", .5f, 1f).apply { duration = 600; repeatMode = ValueAnimator.REVERSE; repeatCount = ValueAnimator.INFINITE; start() }
        } else { Ui.style(micBtn, tint = T.text, bg = T.surface2); input.hint = "Tulis pesan…" }
    }

    // ------------------------------------------------------------------ soundboard
    private fun openSound() {
        if (soundPanel != null) return
        closeChat(false)
        val p = Panel(this) { closeSound() }.apply {
            orientation = LinearLayout.VERTICAL; background = Ui.rect(this@OverlayService, T.glass, 26, T.stroke)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(Ui.tv(this, "Soundboard", 17f, T.text, true), LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(4) })
        header.addView(Ui.iconBtn(this, "stop", 34) { Sounds.stopAll() }, lpL(dp(34), dp(34), dp(6)))
        header.addView(Ui.iconBtn(this, "chat", 34) { openChat() }, lpL(dp(34), dp(34), dp(6)))
        header.addView(Ui.iconBtn(this, "close", 34) { closeSound() }, lpL(dp(34), dp(34), dp(6)))
        p.addView(header)
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val all = Sounds.builtin + Prefs.sounds(this)
        all.chunked(3).forEach { rowItems ->
            val row = LinearLayout(this)
            for (k in 0 until 3) {
                if (k < rowItems.size) {
                    val s = rowItems[k]
                    val pad = Ui.tv(this, s.name, 13f, T.text, true).apply {
                        gravity = Gravity.CENTER; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
                        background = Ui.rect(this@OverlayService, T.surface2, 16, T.stroke); setPadding(dp(6), dp(6), dp(6), dp(6))
                        setOnClickListener { Sounds.play(this@OverlayService, s); performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY) }
                        Ui.press(this)
                    }
                    row.addView(pad, LinearLayout.LayoutParams(0, dp(64), 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
                } else row.addView(View(this), LinearLayout.LayoutParams(0, dp(64), 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
            }
            grid.addView(row)
        }
        if (Prefs.sounds(this).isEmpty()) grid.addView(Ui.tv(this, "Tambahkan suara sendiri di aplikasi: tab Suara.", 12f, T.text2).apply { setPadding(dp(4), dp(8), 0, 0) })
        p.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(grid) }, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(8) })

        val sz = screen()
        val lp = WindowManager.LayoutParams(minOf(sz.x - dp(16), dp(560)), (sz.y * 0.45f).toInt(), WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT)
            .apply { gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; y = dp(10) }
        wm.addView(p, lp); soundPanel = p; Ui.animIn(p); applyDock()
    }

    private fun closeSound(anim: Boolean = true) {
        val p = soundPanel ?: return
        soundPanel = null
        val fin = { try { wm.removeView(p) } catch (_: Exception) {}; applyDock(); scheduleIdle() }
        if (anim) p.animate().alpha(0f).translationY(30f).setDuration(140).withEndAction { fin() }.start() else fin()
    }
}
