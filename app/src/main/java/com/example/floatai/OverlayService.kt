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
import android.graphics.drawable.GradientDrawable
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
import kotlin.math.*

class OverlayService : Service() {
    companion object {
        @Volatile var running = false
        const val A_TOGGLE = "floatai.TOGGLE"; const val A_STOP = "floatai.STOP"; const val A_PROJ = "floatai.PROJ"
        const val A_MIC = "floatai.MIC"; const val A_REFRESH = "floatai.REFRESH"; const val A_CHAT = "floatai.CHAT"; const val A_PREVIEW = "floatai.PREVIEW"
    }

    private class Shot(val b64: String, val thumb: Bitmap)
    private class ItemDef(val key: String, val icon: String, val label: String, val act: () -> Unit)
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

    // dock: tombol melayang + menu + mini-waifu companion
    private lateinit var dock: FrameLayout
    private lateinit var main: View
    private var waifuBubble: FrameLayout? = null
    private var waifuAv: Avatar? = null
    private val menuBtns = ArrayList<View>()
    private lateinit var dockLp: WindowManager.LayoutParams
    private var dockReady = false
    private var expanded = false; private var peeked = false
    private var preX = 0; private var preY = 0; private var homeX = 0; private var dockHidden = false
    private var miniPx = 0; private var gapPx = 0
    private val idle = Runnable { peek() }
    private val autoCollapse = Runnable { collapse() }

    // panel & crop overlay
    private var panel: Panel? = null
    private var soundPanel: Panel? = null
    private var quickPanel: Panel? = null
    private var cropView: CropOverlay? = null
    private lateinit var list: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var chips: LinearLayout
    private lateinit var quick: LinearLayout
    private lateinit var input: EditText
    private lateinit var micBtn: View
    private lateinit var ttsBtn: View
    private lateinit var shotRow: LinearLayout
    private lateinit var shotImg: ImageView
    private var sbScroll: ScrollView? = null
    private var sbEdit = false
    private var current: Agent? = null
    private val histories = HashMap<String, MutableList<Msg>>()
    private var busy = false
    private var shot: Shot? = null
    private var pendingGrant: (() -> Unit)? = null
    private var micAnim: ObjectAnimator? = null
    private var avatar: Avatar? = null
    private var avLabel: TextView? = null
    private var subTv: TextView? = null
    private var talkTyping = false; private var talkTts = false; private var timedTalk = false
    private var talkEmotion: String? = null
    private var timedRun: Runnable? = null
    private var typer: Runnable? = null; private var typerTv: TextView? = null; private var typerFull = ""
    private var lastWasVoice = false
    private var convRun: Runnable? = null
    private var walkieHeld = false
    private val emotionRx = Regex("^\\s*\\[(happy|sad|angry|surprised|neutral)\\]\\s*", RegexOption.IGNORE_CASE)

    // clipboard watcher
    private var cbm: ClipboardManager? = null
    private var lastClipText = ""
    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        if (!alive || !Prefs.bool(this, "clipWatch", false) || dockHidden || panel != null) return@OnPrimaryClipChangedListener
        val txt = try {
            cbm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()?.trim()
        } catch (_: Exception) { null }
        if (!txt.isNullOrBlank() && txt != lastClipText && txt.length in 2..3000) {
            lastClipText = txt
            if (dockReady) {
                unpeek()
                main.animate().scaleX(1.18f).scaleY(1.18f).setDuration(160).withEndAction {
                    main.animate().scaleX(1f).scaleY(1f).setDuration(160).start()
                }.start()
                toast("Teks disalin • Buka chat untuk 'Tempel'")
            }
        }
    }

    // ------------------------------------------------------------------ util
    private fun dp(v: Number) = Ui.dp(this, v)
    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_SHORT).show()
    private fun baseAlpha() = Prefs.int(this, "alpha", 100) / 100f
    private fun lpL(w: Int, h: Int, ml: Int = 0) = LinearLayout.LayoutParams(w, h).apply { leftMargin = ml }
    private fun bubblePx() = dp(Prefs.int(this, "bubbleSize", 56))
    private fun lang() = Prefs.str(this, "lang", "id-ID")
    private fun hkey(a: Agent): String { val ch = Chars.active(this); return if (ch == null) a.name else "${a.name}|${ch.id}" }
    private fun hist(a: Agent): MutableList<Msg> { val k = hkey(a); return histories.getOrPut(k) { Prefs.history(this, k) } }
    private fun ctrl() = dp(Prefs.int(this, "ctrlSize", 46))
    private fun chipSp() = 11f + Prefs.int(this, "ctrlSize", 46) / 16f
    private fun chipVp() = Prefs.int(this, "ctrlSize", 46) / 5
    private fun nm() = getSystemService(NotificationManager::class.java)
    private fun refreshNotif() { try { nm().notify(1, notif()) } catch (_: Exception) {} }
    private fun upd() { try { if (dock.isAttachedToWindow) wm.updateViewLayout(dock, dockLp) } catch (_: Exception) {} }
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
    private fun panelLp(heightPx: Int, focusable: Boolean): WindowManager.LayoutParams {
        val sz = screen()
        var flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        if (!focusable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        return WindowManager.LayoutParams(minOf(sz.x - dp(16), dp(560)), heightPx, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; y = dp(10)
            if (focusable) softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            if (Build.VERSION.SDK_INT >= 31 && Prefs.bool(this@OverlayService, "blur", false) && wm.isCrossWindowBlurEnabled) {
                this.flags = this.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND; blurBehindRadius = 40
            }
        }
    }
    private fun chatH() = (screen().y * Prefs.int(this, "panelH", 70) / 100f).toInt()
    private fun soundH() = (screen().y * Prefs.int(this, "sbH", 45) / 100f).toInt()
    private fun quickH() = (screen().y * 0.58f).toInt()
    private fun applyGlass() { listOfNotNull(panel, soundPanel, quickPanel).forEach { it.background = Ui.glass(this) } }

    override fun onBind(i: Intent?): IBinder? = null

    // ------------------------------------------------------------------ lifecycle
    override fun onCreate() {
        super.onCreate()
        running = true
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        cbm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        try { cbm?.addPrimaryClipChangedListener(clipListener) } catch (_: Exception) {}
        nm().createNotificationChannel(NotificationChannel("float", "FloatAI", NotificationManager.IMPORTANCE_LOW))
        goForeground(false)
        grabber = ScreenGrabber(this).also { it.onStopped = { ui.post { onGrabStopped() } } }
        voice = Voice(this,
            onPartial = { t -> if (panel != null) { input.setText(t); input.setSelection(t.length) } },
            onFinal = { t -> if (panel != null) { input.setText(t); input.setSelection(t.length); if (Prefs.bool(this, "voiceSend", true)) onSend(true) } },
            onState = { on -> setMicState(on); avatarSync() },
            onFail = { m -> toast(m) })
        voice.onSpeakEnd = { ui.post { talkTts = false; avatarSync(); checkConv() } }
        if (!Settings.canDrawOverlays(this)) { toast("Izin 'tampil di atas aplikasi lain' belum diberikan"); stopSelf(); return }
        buildDock()
    }

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (i != null) when (i.action) {
            A_TOGGLE -> setHidden(!dockHidden)
            A_STOP -> stopSelf()
            A_CHAT -> { if (dockHidden) setHidden(false); openChat() }
            A_PREVIEW -> {
                if (dockHidden) setHidden(false)
                closeChat(false); closeSound(false); closeQuick(false); closeCrop()
                ui.postDelayed({ if (alive && dockReady) unpeek { expand() } }, 250)
            }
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
        collapse()
        val sz = screen()
        dockLp.x = dockLp.x.coerceIn(-dp(60), sz.x); dockLp.y = dockLp.y.coerceIn(sbH(), maxOf(sbH(), sz.y - dp(120))); upd()
        listOf(panel to chatH(), soundPanel to soundH(), quickPanel to quickH()).forEach { (p, h) ->
            if (p != null) {
                val lp = p.layoutParams as WindowManager.LayoutParams
                lp.width = minOf(sz.x - dp(16), dp(560)); lp.height = h
                try { wm.updateViewLayout(p, lp) } catch (_: Exception) {}
            }
        }
    }

    override fun onDestroy() {
        alive = false; running = false
        try { cbm?.removePrimaryClipChangedListener(clipListener) } catch (_: Exception) {}
        ui.removeCallbacksAndMessages(null)
        waifuAv?.release(); waifuAv = null
        if (::voice.isInitialized) voice.shutdown()
        if (::grabber.isInitialized) grabber.stop()
        Sounds.stopAll()
        closeCrop()
        listOfNotNull(panel, soundPanel, quickPanel).forEach { try { wm.removeView(it) } catch (_: Exception) {} }
        panel = null; soundPanel = null; quickPanel = null
        if (dockReady) try { wm.removeView(dock) } catch (_: Exception) {}
        super.onDestroy()
    }

    // ------------------------------------------------------------------ notifikasi
    private fun notif(): Notification {
        fun pi(a: String) = PendingIntent.getService(this, a.hashCode(), Intent(this, OverlayService::class.java).setAction(a), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        fun act(t: String, a: String) = Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_stat), t, pi(a)).build()
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val agent = current?.name ?: Prefs.str(this, "lastAgent").ifBlank { "belum dipilih" }
        val live = if (Prefs.bool(this, "live", false)) "aktif" else "mati"
        val layouts = listOf("Vertikal", "Horizontal", "Kipas", "Lingkaran", "Kotak", "Diagonal")
        val big = "Agent: $agent\nLayar live: $live\nKarakter: ${Chars.active(this)?.name ?: "tidak ada"}\nTata letak menu: ${layouts[Prefs.int(this, "menuLayout", 0).coerceIn(0, 5)]}\nKetuk untuk membuka pengaturan"
        val b = Notification.Builder(this, "float").setSmallIcon(R.drawable.ic_stat).setLargeIcon(Logo.bitmap(this, 128))
            .setContentTitle(if (dockHidden) "FloatAI • tombol disembunyikan" else "FloatAI aktif")
            .setContentText("Agent: $agent  •  Layar live $live")
            .setStyle(Notification.BigTextStyle().bigText(big))
            .setColor(T.a1(this)).setShowWhen(false).setOngoing(true).setCategory(Notification.CATEGORY_SERVICE)
            .setContentIntent(open)
            .addAction(act("Chat", A_CHAT))
            .addAction(act(if (dockHidden) "Tampilkan" else "Sembunyikan", A_TOGGLE))
            .addAction(act("Berhenti", A_STOP))
        if (Prefs.bool(this, "notifColor", true)) b.setColorized(true)
        return b.build()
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

    // ------------------------------------------------------------------ dock & mini-waifu
    private fun itemDefs() = listOf(
        ItemDef("chat", "chat", "Chat") { openChat() },
        ItemDef("screen", "camera", "Tanya layar penuh") { openChat { askScreen(crop = false) } },
        ItemDef("crop", "crop", "Potong layar (Crop)") { askScreen(crop = true) },
        ItemDef("mic", "mic", "Bicara") { startVoice() },
        ItemDef("sound", "music", "Soundboard") { openSound() },
        ItemDef("quick", "gear", "Pengaturan cepat") { openQuick() },
        ItemDef("hide", "hide", "Sembunyikan") { setHidden(true) },
        ItemDef("app", "home", "Buka aplikasi") { startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) })

    private fun runLong() {
        when (Prefs.int(this, "longPress", 0)) {
            1 -> openChat(); 2 -> startVoice(); 3 -> openSound(); 4 -> openChat { askScreen(crop = false) }; 5 -> openQuick(); 6 -> askScreen(crop = true)
        }
    }

    private fun buildMainBubble(s: Int): View {
        waifuAv?.release(); waifuAv = null; waifuBubble = null
        val ch = Chars.active(this)
        if (ch != null && Prefs.bool(this, "waifuBubble", false)) {
            val fl = FrameLayout(this).apply {
                background = Ui.oval(T.surface, T.a1(this@OverlayService), dp(2))
            }
            val av = Avatar(this)
            av.view.scaleType = ImageView.ScaleType.CENTER_CROP
            Ui.clipOval(av.view)
            fl.addView(av.view, FrameLayout.LayoutParams(-1, -1))
            av.load(ch) { av.setState("idle") }
            waifuAv = av
            waifuBubble = fl
            return fl
        }
        return Logo.view(this, s)
    }

    private fun buildDock() {
        val s = Prefs.int(this, "bubbleSize", 56); val S = dp(s)
        val miniDp = Prefs.int(this, "miniSize", 44); miniPx = dp(miniDp); gapPx = dp(Prefs.int(this, "menuGap", 8))
        dock = FrameLayout(this).apply { alpha = baseAlpha() }
        main = buildMainBubble(s)
        val enabled = Prefs.str(this, "menuItems", Prefs.DEFAULT_MENU).split(",")
        val defs = itemDefs(); val active = defs.filter { it.key in enabled }.ifEmpty { defs.take(1) }
        menuBtns.clear()
        active.forEach { it0 ->
            menuBtns.add(FrameLayout(this).apply {
                background = Ui.oval(T.surface, T.a1(this@OverlayService), dp(2))
                addView(Ui.icon(this@OverlayService, it0.icon, miniDp * 0.46f, T.text), FrameLayout.LayoutParams(dp(miniDp * 0.46f), dp(miniDp * 0.46f), Gravity.CENTER))
                setOnClickListener { collapse(); it0.act() }
                setOnLongClickListener { toast(it0.label); true }
                Ui.press(this)
            })
        }
        dock.addView(main, FrameLayout.LayoutParams(S, S).apply { gravity = Gravity.TOP or Gravity.START })
        val sz = screen()
        homeX = Prefs.int(this, "bubbleX", sz.x - S - dp(4)).coerceIn(0, maxOf(0, sz.x - S))
        val y0 = Prefs.int(this, "bubbleY", (sz.y * 0.4f).toInt()).coerceIn(sbH(), maxOf(sbH(), sz.y - S - dp(24)))
        dockLp = WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START; x = homeX; y = y0 }
        dock.setOnTouchListener { _, e ->
            if (expanded && (e.action == MotionEvent.ACTION_OUTSIDE || e.action == MotionEvent.ACTION_DOWN)) { collapse(); true } else false
        }
        var sx = 0f; var sy = 0f; var ox = 0; var oy = 0; var drag = false; var longFired = false
        val longRun = Runnable { if (!drag) { longFired = true; main.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); runLong() } }
        main.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    sx = e.rawX; sy = e.rawY; ox = dockLp.x; oy = dockLp.y; drag = false; longFired = false
                    ui.removeCallbacks(idle); v.animate().scaleX(.92f).scaleY(.92f).setDuration(90).start()
                    if (Prefs.int(this, "longPress", 0) > 0 && !expanded) ui.postDelayed(longRun, 550)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - sx).toInt(); val dy = (e.rawY - sy).toInt()
                    if (!drag && (abs(dx) > dp(6) || abs(dy) > dp(6))) {
                        drag = true; ui.removeCallbacks(longRun)
                        if (expanded) { collapse(); ox = dockLp.x; oy = dockLp.y }
                        if (peeked) { peeked = false; dock.alpha = baseAlpha() }
                    }
                    if (drag) { dockLp.x = ox + dx; dockLp.y = oy + dy; upd() }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    ui.removeCallbacks(longRun)
                    v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
                    if (e.action == MotionEvent.ACTION_UP && !longFired) { if (drag) endDrag() else onTap() }
                    scheduleIdle(); true
                }
                else -> false
            }
        }
        wm.addView(dock, dockLp); dockReady = true
        applyDock(); scheduleIdle()
    }

    private fun rebuildDock() {
        collapse()
        waifuAv?.release(); waifuAv = null
        if (dockReady) { try { wm.removeView(dock) } catch (_: Exception) {}; dockReady = false; peeked = false }
        if (Settings.canDrawOverlays(this)) buildDock()
        refreshNotif()
    }

    private fun rebuild() {
        histories.clear()
        closeChat(false); closeSound(false); closeQuick(false); closeCrop()
        rebuildDock()
    }

    private fun applyDock() {
        if (dockReady) dock.visibility = if (dockHidden || panel != null || soundPanel != null || quickPanel != null || cropView != null) View.GONE else View.VISIBLE
    }

    private fun setHidden(h: Boolean) {
        dockHidden = h
        if (h) { collapse(); toast("Tombol disembunyikan. Tampilkan lewat notifikasi.") }
        applyDock(); refreshNotif()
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
        val sz = screen(); val S = bubblePx()
        val tx = if (Prefs.bool(this, "snap", true)) { if (dockLp.x + S / 2 < sz.x / 2) dp(4) else sz.x - S - dp(4) } else dockLp.x.coerceIn(0, maxOf(0, sz.x - S))
        val ty = dockLp.y.coerceIn(sbH(), maxOf(sbH(), sz.y - S - dp(24)))
        homeX = tx; Prefs.put(this, "bubbleX", tx); Prefs.put(this, "bubbleY", ty)
        animateTo(tx, ty)
    }

    private fun peek() {
        if (Prefs.int(this, "autoHide", 0) <= 0 || expanded || peeked || dockHidden || panel != null || soundPanel != null || quickPanel != null || cropView != null || !dockReady) return
        peeked = true
        val sz = screen(); val S = bubblePx()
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

    private fun layoutOffsets(n: Int): List<PointF> {
        val sz = screen(); val S = bubblePx(); val m = miniPx.toFloat(); val g = gapPx.toFloat()
        val bcx = dockLp.x + S / 2f; val bcy = dockLp.y + S / 2f
        val top = sbH().toFloat(); val bottom = sz.y - dp(6).toFloat(); val left = dp(4).toFloat(); val right = sz.x - dp(4).toFloat()
        val start = S / 2f + g + m / 2f + dp(Prefs.int(this, "menuDist", 0)); val step = m + g
        val sx = if (bcx > sz.x / 2f) -1f else 1f; val sy = if (bcy > sz.y / 2f) -1f else 1f
        fun over(l: List<PointF>): Float {
            var o = 0f
            l.forEach {
                val x = bcx + it.x; val y = bcy + it.y
                o += max(0f, left - (x - m / 2)) + max(0f, (x + m / 2) - right) + max(0f, top - (y - m / 2)) + max(0f, (y + m / 2) - bottom)
            }
            return o
        }
        fun arc(span: Double, base: Double): List<PointF> {
            val b = Math.toRadians(base); val sp = Math.toRadians(span); val full = span >= 359
            val da = if (n <= 1) 0.0 else if (full) sp / n else sp / (n - 1)
            val minR = (S / 2f + m / 2f + dp(2)).toDouble(); val uR = dp(Prefs.int(this, "menuRadius", 0)).toDouble()
            var r = (S / 2f + g + m / 2f).toDouble()
            if (n > 1) r = max(r, (m + g) / (2 * sin(da / 2)))
            if (uR > 0) r = max(minR, uR)
            return List(n) { i -> val a = if (full) b + i * da else b - sp / 2 + i * da; PointF((r * cos(a)).toFloat(), (r * sin(a)).toFloat()) }
        }
        val ctr = Math.toDegrees(atan2((sz.y / 2f - bcy).toDouble(), (sz.x / 2f - bcx).toDouble()))
        val turns = listOf(0.0, 15.0, -15.0, 30.0, -30.0, 45.0, -45.0, 60.0, -60.0, 90.0, -90.0, 135.0, -135.0, 180.0)
        val signs = listOf(sx to sy, -sx to sy, sx to -sy, -sx to -sy)
        val cands = ArrayList<List<PointF>>()
        when (Prefs.int(this, "menuLayout", 0)) {
            0 -> listOf(sy, -sy).forEach { d -> cands.add(List(n) { PointF(0f, d * (start + it * step)) }) }
            1 -> listOf(sx, -sx).forEach { d -> cands.add(List(n) { PointF(d * (start + it * step), 0f) }) }
            2 -> turns.forEach { cands.add(arc(Prefs.int(this, "fanSpan", 150).toDouble(), ctr + it)) }
            3 -> { cands.add(arc(360.0, 0.0)); turns.forEach { cands.add(arc(200.0, ctr + it)) }; turns.forEach { cands.add(arc(Prefs.int(this, "fanSpan", 150).toDouble(), ctr + it)) } }
            4 -> {
                val cols = if (n <= 4) 2 else 3
                signs.forEach { (a, b) -> cands.add(List(n) { PointF(a * (start + (it % cols) * step), b * (start + (it / cols) * step)) }) }
            }
            else -> {
                val d0 = 0.7071f * S + m / 2f + g
                signs.forEach { (a, b) -> cands.add(List(n) { val d = d0 + it * step; PointF(a * d * 0.7071f, b * d * 0.7071f) }) }
            }
        }
        return cands.firstOrNull { over(it) == 0f } ?: cands.minByOrNull { over(it) } ?: emptyList()
    }

    private fun expand() {
        if (expanded || !dockReady) return
        val S = bubblePx(); val m = miniPx; val n = menuBtns.size
        preX = dockLp.x; preY = dockLp.y
        val offs = layoutOffsets(n)
        if (offs.size < n) return
        val lefts = IntArray(n) { (S / 2f + offs[it].x - m / 2f).roundToInt() }
        val tops = IntArray(n) { (S / 2f + offs[it].y - m / 2f).roundToInt() }
        val minX = min(0, lefts.minOrNull() ?: 0); val minY = min(0, tops.minOrNull() ?: 0)
        dock.removeAllViews()
        menuBtns.forEachIndexed { i, b ->
            dock.addView(b, FrameLayout.LayoutParams(m, m).apply { gravity = Gravity.TOP or Gravity.START; leftMargin = lefts[i] - minX; topMargin = tops[i] - minY })
        }
        dock.addView(main, FrameLayout.LayoutParams(S, S).apply { gravity = Gravity.TOP or Gravity.START; leftMargin = -minX; topMargin = -minY })
        dockLp.x = preX + minX; dockLp.y = preY + minY
        upd(); expanded = true
        menuBtns.forEachIndexed { i, b ->
            b.alpha = 0f; b.scaleX = .4f; b.scaleY = .4f; b.translationX = -offs[i].x; b.translationY = -offs[i].y
            b.animate().alpha(1f).scaleX(1f).scaleY(1f).translationX(0f).translationY(0f)
                .setStartDelay(i * 25L).setDuration(220).setInterpolator(OvershootInterpolator(1.1f)).start()
        }
        ui.removeCallbacks(idle); ui.removeCallbacks(autoCollapse); ui.postDelayed(autoCollapse, 8000)
    }

    private fun collapse() {
        if (!expanded || !dockReady) return
        expanded = false; ui.removeCallbacks(autoCollapse)
        menuBtns.forEach { it.animate().cancel(); it.alpha = 1f; it.scaleX = 1f; it.scaleY = 1f; it.translationX = 0f; it.translationY = 0f }
        dock.removeAllViews()
        dock.addView(main, FrameLayout.LayoutParams(bubblePx(), bubblePx()).apply { gravity = Gravity.TOP or Gravity.START })
        dockLp.x = preX; dockLp.y = preY; upd(); scheduleIdle()
    }

    // ------------------------------------------------------------------ izin / layar / crop
    private fun hidePanels() { listOfNotNull<View>(panel, soundPanel, quickPanel).forEach { it.visibility = View.INVISIBLE } }
    private fun restorePanels() { listOfNotNull<View>(panel, soundPanel, quickPanel).forEach { it.visibility = View.VISIBLE } }

    private fun askProjection(then: (() -> Unit)?) {
        pendingGrant = then; hidePanels()
        startActivity(Intent(this, HelperActivity::class.java).putExtra("mode", "capture").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun onProjection(rc: Int, d: Intent?) {
        restorePanels()
        if (rc != Activity.RESULT_OK || d == null) {
            toast("Izin rekam layar ditolak"); pendingGrant = null
            Prefs.put(this, "live", false); if (panel != null) buildQuick(); refreshNotif(); return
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

    private fun captureBitmap(done: (Bitmap?) -> Unit) {
        if (!grabber.active) { done(null); return }
        val hide = ArrayList<View>()
        listOfNotNull<View>(panel, soundPanel, quickPanel).forEach { if (it.visibility == View.VISIBLE) hide.add(it) }
        if (dockReady && dock.visibility == View.VISIBLE) hide.add(dock)
        hide.forEach { it.visibility = View.INVISIBLE }
        try { (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(panel?.windowToken, 0) } catch (_: Exception) {}
        ui.postDelayed({
            val bmp = try { grabber.grab() } catch (_: Exception) { null }
            hide.forEach { it.visibility = View.VISIBLE }
            applyDock()
            done(if (alive) bmp else { bmp?.recycle(); null })
        }, 380)
    }

    private fun encodeShot(bmp: Bitmap, done: (Shot) -> Unit) {
        Thread {
            val os = ByteArrayOutputStream(); bmp.compress(Bitmap.CompressFormat.JPEG, 78, os)
            val th = Bitmap.createScaledBitmap(bmp, 160, (160f * bmp.height / bmp.width).toInt().coerceAtLeast(1), true)
            bmp.recycle()
            val b64 = Base64.encodeToString(os.toByteArray(), Base64.NO_WRAP)
            ui.post { done(Shot(b64, th)) }
        }.start()
    }

    private fun capture(done: (Shot?) -> Unit) {
        captureBitmap { bmp ->
            if (bmp == null) done(null) else encodeShot(bmp) { done(it) }
        }
    }

    private fun askScreen(crop: Boolean = false) {
        if (!grabber.active) askProjection { if (crop) openCropper() else takeShot() }
        else if (crop) openCropper() else takeShot()
    }

    private fun takeShot() { capture { s -> if (s == null) toast("Gagal menangkap layar") else setShot(s) } }

    private fun openCropper() {
        if (cropView != null) return
        captureBitmap { bmp ->
            if (bmp == null) { toast("Gagal menangkap layar"); return@captureBitmap }
            hidePanels()
            val cv = CropOverlay(this, bmp,
                onDone = { cropped ->
                    closeCrop()
                    encodeShot(cropped) { s ->
                        openChat { setShot(s) }
                    }
                },
                onCancel = {
                    closeCrop()
                    restorePanels()
                }
            )
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            )
            wm.addView(cv, lp)
            cropView = cv
            applyDock()
        }
    }

    private fun closeCrop() {
        val cv = cropView ?: return
        cropView = null
        try { wm.removeView(cv) } catch (_: Exception) {}
        restorePanels()
        applyDock()
    }

    private fun setShot(s: Shot) {
        shot = s; if (panel == null) return
        shotImg.setImageBitmap(s.thumb); shotRow.visibility = View.VISIBLE; scrollDown()
    }
    private fun clearShot() { shot = null; if (panel != null) shotRow.visibility = View.GONE }

    private fun toggleLive() {
        val on = !Prefs.bool(this, "live", false)
        Prefs.put(this, "live", on); buildQuick(); refreshNotif()
        if (on && !grabber.active) askProjection(null)
    }

    // ------------------------------------------------------------------ chat
    private fun openChat(after: (() -> Unit)? = null) {
        if (panel != null) { after?.invoke(); return }
        closeSound(false); closeQuick(false); closeCrop()
        val agents = Prefs.agents(this)
        val cs = ctrl(); val ch = Chars.active(this); val mode = Prefs.int(this, "avMode", 0)
        val p = Panel(this) { closeChat() }.apply {
            orientation = LinearLayout.VERTICAL; background = Ui.glass(this@OverlayService)
            setPadding(dp(12), dp(12), dp(12), dp(10))
        }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(Ui.iconBtn(this, "back", cs) { closeChat() }, lpL(cs, cs))
        val ttl = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        ttl.addView(Ui.tv(this, ch?.name ?: "FloatAI Chat", 16f, T.text, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        subTv = Ui.tv(this, "", 11f, T.text2).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        ttl.addView(subTv)
        header.addView(ttl, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(10) })
        ttsBtn = Ui.iconBtn(this, if (Prefs.bool(this, "speak", false)) "speaker" else "speaker_off", cs) { toggleSpeak() }
        header.addView(ttsBtn, lpL(cs, cs, dp(6)))
        header.addView(Ui.iconBtn(this, "music", cs) { openSound() }, lpL(cs, cs, dp(6)))
        header.addView(Ui.iconBtn(this, "trash", cs) { clearChat() }, lpL(cs, cs, dp(6)))
        p.addView(header)
        // agent
        chips = LinearLayout(this)
        p.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        // avatar
        avatar = null; avLabel = null
        if (ch != null) {
            val av = Avatar(this); avatar = av
            av.view.setOnClickListener { poke() }
            av.view.setOnLongClickListener { cycleChar(); true }
            if (mode == 0) {
                val box = FrameLayout(this).apply { background = Ui.rect(this@OverlayService, T.surface2, 18) }
                box.addView(av.view, FrameLayout.LayoutParams(-1, -1))
                val tag = Ui.tv(this, "", 12f, Color.WHITE, true).apply {
                    background = Ui.rect(this@OverlayService, 0x88000000.toInt(), 12); setPadding(dp(10), dp(4), dp(10), dp(4))
                }
                avLabel = tag
                box.addView(tag, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply { setMargins(dp(8), 0, 0, dp(8)) })
                p.addView(box, LinearLayout.LayoutParams(-1, dp(Prefs.int(this, "avH", 130))).apply { topMargin = dp(8) })
            }
        }
        // pesan
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(4), 0, dp(4)) }
        scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(list) }
        val msgArea = FrameLayout(this)
        if (ch != null && mode == 1) {
            avatar!!.view.alpha = Prefs.int(this, "avAlpha", 70) / 100f
            msgArea.addView(avatar!!.view, FrameLayout.LayoutParams(-1, -1))
        }
        msgArea.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        p.addView(msgArea, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(8) })
        quick = LinearLayout(this)
        p.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(quick) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        shotImg = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; Ui.clip(this, dp(8).toFloat()) }
        shotRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; visibility = View.GONE; background = Ui.rect(this@OverlayService, T.surface2, 14, T.stroke)
            setPadding(dp(8), dp(6), dp(8), dp(6))
            addView(shotImg, LinearLayout.LayoutParams(dp(40), dp(40)))
            addView(Ui.tv(this@OverlayService, "Screenshot terlampir", 13f, T.text2), LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(10) })
            addView(Ui.iconBtn(this@OverlayService, "close", 36) { clearShot() }, lpL(dp(36), dp(36)))
        }
        p.addView(shotRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        input = Ui.input(this, "Tulis pesan…").apply {
            setSingleLine(false); maxLines = 4; textSize = 16f; minHeight = cs
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        micBtn = Ui.iconBtn(this, "mic", cs) { onMic() }
        // Support Walkie-Talkie Hold-to-Speak
        micBtn.setOnTouchListener { v, e ->
            if (!Prefs.bool(this, "walkie", false)) return@setOnTouchListener false
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate().scaleX(.9f).scaleY(.9f).setDuration(80).start()
                    if (!voice.listening) { walkieHeld = true; startVoice() }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                    if (walkieHeld && voice.listening) { walkieHeld = false; voice.stop() }
                    true
                }
                else -> false
            }
        }

        val send = Ui.iconBtn(this, "send", cs, Color.WHITE) { onSend() }.apply { background = Ui.gradOval(this@OverlayService) }
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val camBtn = Ui.iconBtn(this, "camera", cs) { askScreen(crop = false) }.apply {
            setOnLongClickListener { askScreen(crop = true); true }
        }
        row.addView(camBtn)
        row.addView(input, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(8) })
        row.addView(micBtn, lpL(cs, cs, dp(8)))
        row.addView(send, lpL(cs, cs, dp(8)))
        p.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        current = agents.firstOrNull { it.name == Prefs.str(this, "lastAgent") } ?: agents.firstOrNull()
        subTv?.text = current?.let { "Agent: ${it.name}" } ?: "Belum ada agent"
        wm.addView(p, panelLp(chatH(), true)); panel = p; Ui.animIn(p); applyDock()
        buildChips(agents); buildQuick(); render()
        shot?.let { setShot(it) }
        avatar?.load(ch) { onAvatarReady() }
        after?.invoke()
    }

    private fun closeChat(anim: Boolean = true) {
        val p = panel ?: return
        panel = null
        finishTyping()
        timedRun?.let { ui.removeCallbacks(it) }; timedRun = null; timedTalk = false
        convRun?.let { ui.removeCallbacks(it) }; convRun = null
        talkTts = false; talkTyping = false
        avatar?.release(); avatar = null; avLabel = null; subTv = null
        voice.cancel(); voice.stopSpeaking()
        try { (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(p.windowToken, 0) } catch (_: Exception) {}
        val fin = { try { wm.removeView(p) } catch (_: Exception) {}; applyDock(); scheduleIdle() }
        if (anim) p.animate().alpha(0f).translationY(30f).setDuration(140).withEndAction { fin() }.start() else fin()
    }

    private fun buildChips(agents: List<Agent>) {
        chips.removeAllViews()
        agents.forEach { a ->
            val c = Ui.chip(this, a.name, a.name == current?.name, chipSp(), chipVp()) { switchAgent(a) }
            c.tag = a.name; chips.addView(c, lpL(-2, -2, dp(6)))
        }
    }

    private fun switchAgent(a: Agent) {
        current = a; Prefs.put(this, "lastAgent", a.name); subTv?.text = "Agent: ${a.name}"
        for (i in 0 until chips.childCount) Ui.chipStyle(this, chips.getChildAt(i) as TextView, chips.getChildAt(i).tag == a.name)
        render(); refreshNotif()
    }

    private fun buildQuick() {
        if (panel == null) return
        quick.removeAllViews()
        val sp = chipSp(); val vp = chipVp()
        val live = Prefs.bool(this, "live", false)
        quick.addView(Ui.chip(this, if (live) "● Layar live" else "○ Layar live", live, sp, vp) { toggleLive() }, lpL(-2, -2, dp(6)))
        quick.addView(Ui.chip(this, "✂ Crop", false, sp, vp) { askScreen(crop = true) }, lpL(-2, -2, dp(6)))
        quick.addView(Ui.chip(this, "Tempel", false, sp, vp) { pasteClipboard() }, lpL(-2, -2, dp(6)))
        Prefs.quicks(this).forEach { q ->
            quick.addView(Ui.chip(this, q.name, false, sp, vp) { if (!busy) { lastWasVoice = false; sendWith(q.text, q.screen) } }, lpL(-2, -2, dp(6)))
        }
    }

    private fun pasteClipboard() {
        val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val t = cb.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
        if (t.isNullOrBlank()) toast("Clipboard kosong") else { input.append(t); input.setSelection(input.text.length) }
    }

    private fun render() {
        list.removeAllViews()
        val a = current
        if (a == null) { addMsg("Belum ada agent. Buka FloatAI → tab Agent untuk menambahkan.", false); return }
        val h = hist(a)
        if (h.isEmpty()) addMsg(Chars.active(this)?.greeting?.ifBlank { null } ?: "Halo! Ada yang bisa saya bantu? Gunakan kamera untuk menanyakan isi layar, atau mikrofon untuk bicara.", false)
        h.forEach { addMsg(if (it.role == "user") it.text else Md.render(it.text), it.role == "user", rawSource = it.text) }
    }

    private fun bubbleBg(user: Boolean): android.graphics.drawable.Drawable {
        val d = if (user) Ui.grad(this, 16) else Ui.rect(this, T.surface2, 16, T.stroke)
        if (avatar != null && Prefs.int(this, "avMode", 0) == 1) d.setAlpha(205)
        return d
    }

    private fun copyText(label: String, text: CharSequence) {
        (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(label, text))
        toast("$label disalin")
    }

    private fun shareText(text: String) {
        val i = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(Intent.createChooser(i, "Bagikan jawaban").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun addMsg(text: CharSequence, user: Boolean, thumb: Bitmap? = null, rawSource: String? = null): TextView {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = bubbleBg(user)
            setPadding(dp(12), dp(9), dp(12), dp(9))
        }
        if (thumb != null) {
            val iv = ImageView(this).apply { setImageBitmap(thumb); scaleType = ImageView.ScaleType.CENTER_CROP; Ui.clip(this, dp(10).toFloat()) }
            col.addView(iv, LinearLayout.LayoutParams(dp(120), maxOf(dp(40), dp(120) * thumb.height / thumb.width)).apply { bottomMargin = dp(6) })
        }
        val tv = Ui.tv(this, text, Prefs.int(this, "textSize", 14).toFloat(), if (user) Color.WHITE else T.text)
        tv.tag = rawSource ?: text.toString()
        col.addView(tv)

        if (!user) {
            val actions = LinearLayout(this).apply {
                gravity = Gravity.END; setPadding(0, dp(6), 0, 0)
            }
            val copyBtn = Ui.iconBtn(this, "copy", 26, T.text2, 0x22FFFFFF) {
                val raw = tv.tag?.toString() ?: tv.text.toString()
                copyText("Jawaban", Md.plain(raw))
            }
            val codeBtn = Ui.iconBtn(this, "code", 26, T.text2, 0x22FFFFFF) {
                val raw = tv.tag?.toString() ?: tv.text.toString()
                val code = Md.extractCode(raw)
                if (code.isNotEmpty()) copyText("Kode", code) else toast("Tidak ada blok kode")
            }
            val shareBtn = Ui.iconBtn(this, "share", 26, T.text2, 0x22FFFFFF) {
                val raw = tv.tag?.toString() ?: tv.text.toString()
                shareText(Md.plain(raw))
            }
            actions.addView(copyBtn, lpL(dp(26), dp(26)))
            actions.addView(codeBtn, lpL(dp(26), dp(26), dp(6)))
            actions.addView(shareBtn, lpL(dp(26), dp(26), dp(6)))
            col.addView(actions)
        }

        col.setOnLongClickListener {
            val raw = tv.tag?.toString() ?: tv.text.toString()
            copyText("Pesan", if (user) raw else Md.plain(raw))
            true
        }
        list.addView(col, LinearLayout.LayoutParams(-2, -2).apply {
            gravity = if (user) Gravity.END else Gravity.START; topMargin = dp(6)
            if (user) marginStart = dp(36) else marginEnd = dp(36)
        })
        scrollDown()
        return tv
    }

    private fun scrollDown() { scroll.post { scroll.smoothScrollTo(0, list.height) } }

    private fun onSend(fromVoice: Boolean = false) {
        if (busy) return
        val t = input.text.toString().trim()
        if (t.isEmpty() && shot == null) return
        input.setText("")
        lastWasVoice = fromVoice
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
        finishTyping(); voice.stopSpeaking(); talkTts = false; timedTalk = false
        convRun?.let { ui.removeCallbacks(it) }
        val key = hkey(a)
        val t = text.ifBlank { "Jelaskan gambar ini." }
        val h = hist(a)
        h.add(Msg("user", t, s?.b64))
        clearShot()
        addMsg(t, true, s?.thumb, rawSource = t)
        val ph = addMsg("Berpikir…", false, rawSource = "")
        val an = ObjectAnimator.ofFloat(ph, "alpha", .35f, 1f).apply { duration = 700; repeatMode = ValueAnimator.REVERSE; repeatCount = ValueAnimator.INFINITE; start() }
        busy = true; avatarSync()
        val sys = systemPrompt()
        Thread {
            var ok: String? = null; var err: String? = null
            try { ok = AiClient.chat(a, h.toList(), sys) } catch (e: Exception) { err = e.message ?: "Gagal" }
            ui.post {
                an.cancel(); ph.alpha = 1f; busy = false
                if (!alive) return@post
                val o = ok; val e = err
                if (o != null) {
                    val match = emotionRx.find(o)
                    val rawEmo = match?.groupValues?.get(1)?.lowercase()
                    val emo = if (rawEmo == "neutral") null else rawEmo
                    val body = if (match != null) o.substring(match.value.length) else o
                    h[h.lastIndex] = h.last().copy(image = null)
                    h.add(Msg("assistant", body))
                    Prefs.saveHistory(this, key, h)
                    ph.tag = body
                    if (panel != null) deliver(ph, body, emo)
                } else {
                    h.removeAt(h.size - 1)
                    ph.text = "⚠ $e"; ph.setTextColor(T.danger); scrollDown(); avatarSync()
                }
            }
        }.start()
    }

    private fun systemPrompt(): String {
        val ch = Chars.active(this); val sb = StringBuilder()
        if (ch != null) {
            sb.append("Kamu berperan sebagai karakter bernama ${ch.name}. ${ch.persona}\n")
            if (listOf("happy", "sad", "angry", "surprised").any { ch.images[it].orEmpty().isNotEmpty() })
                sb.append("Awali setiap balasan dengan satu tag emosi dalam kurung siku, pilih salah satu: [happy], [sad], [angry], [surprised], [neutral], sesuai suasana. Setelah tag, lanjutkan balasan secara alami tanpa menjelaskan tag itu.\n")
        }
        sb.append(Prefs.str(this, "system", ""))
        return sb.toString().trim()
    }

    // ---- karakter & avatar
    private fun avatarSync() {
        val a = avatar ?: return
        val st = when { talkTyping || talkTts || timedTalk -> "talk"; busy -> "think"; voice.listening -> "listen"; else -> "idle" }
        a.setState(st, if (st == "talk") talkEmotion else null)
        avLabel?.text = (Chars.active(this)?.name ?: "") + " • " + when (st) { "talk" -> "Berbicara"; "think" -> "Berpikir…"; "listen" -> "Mendengarkan…"; else -> "Standby" }
    }

    private fun onAvatarReady() {
        avatarSync()
        val ch = Chars.active(this); val a = current
        if (ch != null && a != null && ch.greeting.isNotBlank() && hist(a).isEmpty()) startTimedTalk((ch.greeting.length * 45L).coerceIn(1500L, 6000L), null)
    }

    private fun startTimedTalk(ms: Long, emo: String?) {
        timedRun?.let { ui.removeCallbacks(it) }
        timedTalk = true; talkEmotion = emo; avatarSync()
        val r = Runnable { timedTalk = false; timedRun = null; avatarSync() }
        timedRun = r; ui.postDelayed(r, ms)
    }

    private fun poke() {
        val av = avatar ?: return
        if (busy) return
        val ch = Chars.active(this)
        val hasHappy = ch?.images?.get("happy").orEmpty().isNotEmpty()
        startTimedTalk(1300L, if (hasHappy) "happy" else null)
        av.view.animate().scaleX(1.07f).scaleY(1.07f).setDuration(140).withEndAction {
            av.view.animate().scaleX(1f).scaleY(1f).setDuration(160).start()
        }.start()
    }

    private fun cycleChar() {
        val l = Chars.all(this)
        if (l.size < 2) { toast("Baru ada satu karakter"); return }
        val i = l.indexOfFirst { it.id == (Chars.active(this)?.id ?: "") }
        val n = l[(i + 1).mod(l.size)]
        Prefs.put(this, "charId", n.id); toast("Karakter: ${n.name}")
        finishTyping(); voice.stopSpeaking(); talkTts = false; timedTalk = false
        avatar?.load(n) { onAvatarReady() }
        render(); refreshNotif()
    }

    private fun finishTyping() {
        typer?.let { ui.removeCallbacks(it); typerTv?.text = Md.render(typerFull) }
        typer = null; talkTyping = false
    }

    private fun startTyper(tv: TextView, full: String) {
        finishTyping()
        val k = max(Prefs.int(this, "typeSpeed", 3), ceil(full.length / 170.0).toInt())
        var n = 0
        talkTyping = true; typerTv = tv; typerFull = full; avatarSync()
        val r = object : Runnable {
            override fun run() {
                n = min(full.length, n + k)
                if (n < full.length && Character.isHighSurrogate(full[n - 1])) n++
                tv.text = Md.render(full.substring(0, n))
                scroll.post { scroll.scrollTo(0, max(0, list.height - scroll.height)) }
                if (n >= full.length) { typer = null; talkTyping = false; avatarSync(); checkConv() } else ui.postDelayed(this, 35)
            }
        }
        typer = r; ui.post(r)
    }

    private fun deliver(tv: TextView, body: String, emo: String?) {
        talkEmotion = emo
        if (Prefs.bool(this, "speak", false) || (Prefs.bool(this, "voiceConv", false) && lastWasVoice)) {
            val ch = Chars.active(this)
            talkTts = voice.speak(body, lang(), (ch?.pitch ?: 100) / 100f, (ch?.rate ?: 100) / 100f)
        }
        if (avatar != null && Prefs.bool(this, "typewriter", true)) startTyper(tv, body)
        else {
            tv.text = Md.render(body); scrollDown()
            if (avatar != null && !talkTts) startTimedTalk((body.length * 35L).coerceIn(1500L, 10000L), emo)
        }
        avatarSync()
        if (!talkTyping && !talkTts && !timedTalk) checkConv()
    }

    private fun checkConv() {
        if (!Prefs.bool(this, "voiceConv", false) || !lastWasVoice || panel == null || busy || talkTyping || talkTts || voice.listening) return
        convRun?.let { ui.removeCallbacks(it) }
        val r = Runnable { convRun = null; if (panel != null && !busy && !talkTyping && !talkTts && !voice.listening) voice.start(lang()) }
        convRun = r; ui.postDelayed(r, 600)
    }

    private fun clearChat() {
        val a = current ?: return
        hist(a).clear(); Prefs.saveHistory(this, hkey(a), emptyList()); clearShot(); render()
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
        closeChat(false); closeQuick(false); closeCrop()
        sbEdit = false
        val p = Panel(this) { closeSound() }.apply {
            orientation = LinearLayout.VERTICAL; background = Ui.glass(this@OverlayService); setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        fillSound(p)
        wm.addView(p, panelLp(soundH(), false)); soundPanel = p; Ui.animIn(p); applyDock()
    }

    private fun padBg(idx: Int): GradientDrawable =
        if (idx <= 0) Ui.rect(this, T.surface2, 16, T.stroke)
        else GradientDrawable(GradientDrawable.Orientation.TL_BR, T.pair(idx - 1)).apply { cornerRadius = dp(16).toFloat() }

    private fun fillSound(p: Panel) {
        val keep = sbScroll?.scrollY ?: 0
        p.removeAllViews()
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val cs = ctrl()
        header.addView(Ui.iconBtn(this, "back", cs) { closeSound() }, lpL(cs, cs))
        header.addView(Ui.tv(this, "Soundboard", 17f, T.text, true), LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(10) })
        header.addView(Ui.iconBtn(this, "gear", cs, if (sbEdit) Color.WHITE else T.text, if (sbEdit) T.a1(this) else T.surface2) { sbEdit = !sbEdit; fillSound(p) }, lpL(cs, cs, dp(8)))
        header.addView(Ui.iconBtn(this, "stop", cs) { Sounds.stopAll() }, lpL(cs, cs, dp(8)))
        header.addView(Ui.iconBtn(this, "chat", cs) { openChat() }, lpL(cs, cs, dp(8)))
        p.addView(header)

        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        if (sbEdit) {
            body.addView(Ui.tv(this, "Mode edit: ketuk ✕ pada tombol untuk menghapus. Ubah nama, warna & urutan di aplikasi.", 12f, T.text2).apply { setPadding(dp(4), dp(8), dp(4), dp(2)) })
            body.addView(Ui.sliderRow(this, "Jumlah kolom", 2, 5, Prefs.int(this, "sbCols", 3), "", {}, { Prefs.put(this, "sbCols", it); fillSound(p) }))
            body.addView(Ui.sliderRow(this, "Tinggi tombol", 44, 120, Prefs.int(this, "sbPadH", 64), " dp", {}, { Prefs.put(this, "sbPadH", it); fillSound(p) }))
            body.addView(Ui.sliderRow(this, "Ukuran teks", 11, 18, Prefs.int(this, "sbFont", 13), " sp", {}, { Prefs.put(this, "sbFont", it); fillSound(p) }))
            body.addView(Ui.sliderRow(this, "Volume", 0, 100, Prefs.int(this, "sbVol", 100), "%", {}, { Prefs.put(this, "sbVol", it) }))
            body.addView(Ui.sliderRow(this, "Tinggi panel", 30, 80, Prefs.int(this, "sbH", 45), "%", {}, {
                Prefs.put(this, "sbH", it)
                val lp = p.layoutParams as WindowManager.LayoutParams; lp.height = soundH(); try { wm.updateViewLayout(p, lp) } catch (_: Exception) {}
            }))
            body.addView(Ui.sliderRow(this, "Transparansi panel", 20, 100, Prefs.int(this, "panelA", 96), "%", { Prefs.put(this, "panelA", it); applyGlass() }, {}))
            body.addView(Ui.choice(this, listOf("Boleh tumpuk", "Satu per satu"), if (Prefs.str(this, "sbMode", "stack") == "single") 1 else 0) {
                Prefs.put(this, "sbMode", if (it == 1) "single" else "stack")
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4); bottomMargin = dp(8) })
        }
        val sounds = Prefs.sounds(this)
        val cols = Prefs.int(this, "sbCols", 3).coerceIn(2, 5); val padH = dp(Prefs.int(this, "sbPadH", 64))
        val font = Prefs.int(this, "sbFont", 13).toFloat()
        if (sounds.isEmpty()) body.addView(Ui.tv(this, "Belum ada suara. Tambahkan di aplikasi → tab Suara.", 13f, T.text2).apply { setPadding(dp(4), dp(12), 0, 0) })
        sounds.chunked(cols).forEach { rowItems ->
            val row = LinearLayout(this)
            for (k in 0 until cols) {
                val lp = LinearLayout.LayoutParams(0, padH, 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) }
                if (k >= rowItems.size) { row.addView(View(this), lp); continue }
                val s = rowItems[k]
                val pad = FrameLayout(this).apply {
                    background = padBg(s.color); setOnClickListener { Sounds.play(this@OverlayService, s) }; Ui.press(this)
                }
                pad.addView(Ui.tv(this, s.name, font, if (s.color > 0) Color.WHITE else T.text, true).apply {
                    gravity = Gravity.CENTER; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(dp(8), dp(6), dp(8), dp(6))
                }, FrameLayout.LayoutParams(-1, -1))
                if (sbEdit) pad.addView(Ui.iconBtn(this, "close", 24, Color.WHITE, T.danger) {
                    Prefs.saveSounds(this, Prefs.sounds(this).filter { it.uri != s.uri }); toast("Dihapus. Pulihkan di aplikasi → tab Suara."); fillSound(p)
                }, FrameLayout.LayoutParams(dp(24), dp(24), Gravity.TOP or Gravity.END).apply { setMargins(0, dp(3), dp(3), 0) })
                row.addView(pad, lp)
            }
            body.addView(row)
        }
        val sc = ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(body) }
        sbScroll = sc
        p.addView(sc, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(8) })
        if (keep > 0) sc.post { sc.scrollTo(0, keep) }
    }

    private fun closeSound(anim: Boolean = true) {
        val p = soundPanel ?: return
        soundPanel = null; sbScroll = null
        val fin = { try { wm.removeView(p) } catch (_: Exception) {}; applyDock(); scheduleIdle() }
        if (anim) p.animate().alpha(0f).translationY(30f).setDuration(140).withEndAction { fin() }.start() else fin()
    }

    // ------------------------------------------------------------------ pengaturan cepat
    private fun openQuick() {
        if (quickPanel != null) return
        closeChat(false); closeSound(false); closeCrop()
        val p = Panel(this) { closeQuick() }.apply {
            orientation = LinearLayout.VERTICAL; background = Ui.glass(this@OverlayService); setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val cs = ctrl()
        header.addView(Ui.iconBtn(this, "back", cs) { closeQuick() }, lpL(cs, cs))
        header.addView(Ui.tv(this, "Pengaturan cepat", 17f, T.text, true), LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(10) })
        header.addView(Ui.iconBtn(this, "home", cs) { closeQuick(); startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }, lpL(cs, cs, dp(8)))
        p.addView(header)
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(Ui.sliderRow(this, "Ukuran tombol", 36, 96, Prefs.int(this, "bubbleSize", 56), " dp", {}, { Prefs.put(this, "bubbleSize", it); rebuildDock() }))
        body.addView(Ui.sliderRow(this, "Transparansi tombol", 20, 100, Prefs.int(this, "alpha", 100), "%", { Prefs.put(this, "alpha", it); if (dockReady) dock.alpha = baseAlpha() }, {}))
        body.addView(Ui.sliderRow(this, "Transparansi panel", 20, 100, Prefs.int(this, "panelA", 96), "%", { Prefs.put(this, "panelA", it); applyGlass() }, {}))
        body.addView(Ui.sliderRow(this, "Tinggi panel chat", 40, 90, Prefs.int(this, "panelH", 70), "%", {}, { Prefs.put(this, "panelH", it) }))
        body.addView(Ui.tv(this, "Tata letak menu tombol", 15f).apply { setPadding(0, dp(8), 0, dp(4)) })
        body.addView(Ui.choice(this, listOf("Vertikal", "Horizontal", "Kipas", "Lingkaran", "Kotak", "Diagonal"), Prefs.int(this, "menuLayout", 0)) {
            Prefs.put(this, "menuLayout", it); refreshNotif()
        })
        body.addView(Ui.sliderRow(this, "Jarak menu garis/kotak/diagonal", 0, 80, Prefs.int(this, "menuDist", 0), " dp", {}, { Prefs.put(this, "menuDist", it) }))
        body.addView(Ui.sliderRow(this, "Radius kipas/lingkaran (0 = otomatis)", 0, 200, Prefs.int(this, "menuRadius", 0), " dp", {}, { Prefs.put(this, "menuRadius", it) }))
        body.addView(Ui.sliderRow(this, "Sudut kipas", 60, 300, Prefs.int(this, "fanSpan", 150), "°", {}, { Prefs.put(this, "fanSpan", it) }))
        body.addView(Ui.sliderRow(this, "Ukuran tombol kontrol", 36, 64, Prefs.int(this, "ctrlSize", 46), " dp", {}, { Prefs.put(this, "ctrlSize", it) }))
        body.addView(Ui.ghost(this, "Pratinjau menu tombol") { closeQuick(); ui.postDelayed({ if (alive && dockReady) unpeek { expand() } }, 300) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        val chars = Chars.all(this)
        if (chars.isNotEmpty()) {
            body.addView(Ui.tv(this, "Karakter di chat", 15f).apply { setPadding(0, dp(10), 0, dp(4)) })
            val on = Prefs.bool(this, "avatarOn", true); val aid = Chars.active(this)?.id
            body.addView(Ui.choice(this, listOf("Mati") + chars.map { it.name }, if (!on) 0 else chars.indexOfFirst { it.id == aid } + 1) {
                if (it == 0) Prefs.put(this, "avatarOn", false) else { Prefs.put(this, "avatarOn", true); Prefs.put(this, "charId", chars[it - 1].id) }
                rebuildDock(); refreshNotif()
            })
            body.addView(Ui.switchRow(this, "Wajah karakter di gelembung melayang", "Ganti logo bulat menjadi foto karakter aktif", Prefs.bool(this, "waifuBubble", false)) {
                Prefs.put(this, "waifuBubble", it); rebuildDock()
            })
        }
        body.addView(Ui.tv(this, "Sembunyi otomatis", 15f).apply { setPadding(0, dp(10), 0, dp(4)) })
        val ahv = listOf(0, 5, 10, 30)
        body.addView(Ui.choice(this, listOf("Mati", "5 dtk", "10 dtk", "30 dtk"), ahv.indexOf(Prefs.int(this, "autoHide", 0)).coerceAtLeast(0)) { Prefs.put(this, "autoHide", ahv[it]) })
        body.addView(Ui.switchRow(this, "Layar live", "Kirim layar di setiap pesan", Prefs.bool(this, "live", false)) {
            Prefs.put(this, "live", it); refreshNotif()
            if (it && !grabber.active) askProjection(null)
        })
        body.addView(Ui.switchRow(this, "Pantau clipboard", "Tawarkan bantuan saat menyalin teks", Prefs.bool(this, "clipWatch", false)) {
            Prefs.put(this, "clipWatch", it)
        })
        body.addView(Ui.switchRow(this, "Mode Walkie-Talkie", "Tahan tombol mic untuk bicara, lepas untuk kirim", Prefs.bool(this, "walkie", false)) {
            Prefs.put(this, "walkie", it)
        })
        body.addView(Ui.switchRow(this, "Bacakan balasan", null, Prefs.bool(this, "speak", false)) { Prefs.put(this, "speak", it) })
        body.addView(Ui.switchRow(this, "Blur latar panel", "Android 12+, tergantung perangkat", Prefs.bool(this, "blur", false)) { Prefs.put(this, "blur", it) })
        body.addView(Ui.ghost(this, "Sembunyikan tombol melayang") { closeQuick(); setHidden(true) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        p.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(8) })
        wm.addView(p, panelLp(quickH(), false)); quickPanel = p; Ui.animIn(p); applyDock()
    }

    private fun closeQuick(anim: Boolean = true) {
        val p = quickPanel ?: return
        quickPanel = null
        val fin = { try { wm.removeView(p) } catch (_: Exception) {}; applyDock(); scheduleIdle() }
        if (anim) p.animate().alpha(0f).translationY(30f).setDuration(140).withEndAction { fin() }.start() else fin()
    }
}
