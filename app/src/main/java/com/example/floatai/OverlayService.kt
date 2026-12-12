package com.example.floatai

import android.Manifest
import android.animation.*
import android.annotation.SuppressLint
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

    // Main AI Dock (Local Window Around Bubble + Menu - Pass-Through Elsewhere)
    private lateinit var dock: FrameLayout
    private lateinit var main: View
    private var waifuBubble: FrameLayout? = null
    private var waifuAv: Avatar? = null
    private val menuBtns = ArrayList<View>()
    private var activeMenuDefs = ArrayList<ItemDef>()
    private var hoveredIdx = -1
    private var menuTargetScreenCenters = emptyList<PointF>()
    private var swipeExpanded = false
    private lateinit var dockLp: WindowManager.LayoutParams
    private var dockReady = false
    private var expanded = false; private var peeked = false
    private var bubblePosX = 0; private var bubblePosY = 0; private var homeX = 0; private var dockHidden = false
    private var miniPx = 0; private var gapPx = 0
    private val idle = Runnable { peek() }
    private val autoCollapse = Runnable { collapse() }

    // Dedicated Soundboard Floating Dock
    private var sbDock: FrameLayout? = null
    private var sbMainBtn: View? = null
    private lateinit var sbDockLp: WindowManager.LayoutParams
    private var sbDockReady = false
    private var sbExpanded = false
    private var isSwipingSound = false
    private val sbRadialBtns = ArrayList<View>()
    private var sbRadialSounds = emptyList<Sound>()
    private var sbHoveredIdx = -1
    private var sbTargetScreenCenters = emptyList<PointF>()
    private var sbPosX = 0; private var sbPosY = 0

    // Panel & Crop Overlay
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
    private var builtInAv: BuiltInCharacterView? = null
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

    // Ambient Screen Comment Bubble
    private var ambientBubble: TextView? = null
    private var ambientRun: Runnable? = null

    // Clipboard watcher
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
    private fun ctrl() = dp(Prefs.int(this, "ctrlSize", 44))
    private fun chipSp() = 11f + Prefs.int(this, "ctrlSize", 44) / 16f
    private fun chipVp() = Prefs.int(this, "ctrlSize", 44) / 5
    private fun nm() = getSystemService(NotificationManager::class.java)
    private fun refreshNotif() { try { nm().notify(1, notif()) } catch (_: Exception) {} }
    private fun upd() { try { if (dockReady && dock.isAttachedToWindow) wm.updateViewLayout(dock, dockLp) } catch (_: Exception) {} }
    private fun updSb() { try { if (sbDockReady && sbDock?.isAttachedToWindow == true) wm.updateViewLayout(sbDock, sbDockLp) } catch (_: Exception) {} }

    private fun isLandscape() = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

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

    private fun findBestTargetIndex(centers: List<PointF>, rawX: Float, rawY: Float, hitRadiusPx: Float): Int {
        var bestIdx = -1
        var bestDist = Float.MAX_VALUE
        centers.forEachIndexed { idx, pt ->
            val dist = hypot(rawX - pt.x, rawY - pt.y)
            if (dist <= hitRadiusPx && dist < bestDist) {
                bestDist = dist
                bestIdx = idx
            }
        }
        return bestIdx
    }

    private fun panelLp(customSizePx: Int, focusable: Boolean): WindowManager.LayoutParams {
        val sz = screen()
        val land = isLandscape()
        var flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_SPLIT_TOUCH
        if (!focusable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE

        val w = if (land) customSizePx.coerceIn(dp(260), sz.x - dp(32)) else minOf(sz.x - dp(16), dp(560))
        val h = if (land) sz.y - dp(16) else customSizePx.coerceIn(dp(240), sz.y - sbH() - dp(16))

        return WindowManager.LayoutParams(w, h, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags, PixelFormat.TRANSLUCENT).apply {
            if (land) {
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                x = dp(8)
                y = 0
            } else {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                x = 0
                y = dp(10)
            }
            if (focusable) softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            if (Build.VERSION.SDK_INT >= 31 && Prefs.bool(this@OverlayService, "blur", false) && wm.isCrossWindowBlurEnabled) {
                this.flags = this.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND; blurBehindRadius = 40
            }
        }
    }

    private fun defaultPanelSize(): Int {
        val sz = screen()
        return if (isLandscape()) (sz.x * Prefs.int(this, "panelWLand", 48) / 100f).toInt()
        else (sz.y * Prefs.int(this, "panelH", 68) / 100f).toInt()
    }

    private fun soundPanelSize(): Int {
        val sz = screen()
        return if (isLandscape()) (sz.x * Prefs.int(this, "panelWLand", 48) / 100f).toInt()
        else (sz.y * Prefs.int(this, "sbH", 45) / 100f).toInt()
    }

    private fun quickPanelSize(): Int {
        val sz = screen()
        return if (isLandscape()) (sz.x * 0.48f).toInt() else (sz.y * 0.58f).toInt()
    }

    private fun applyGlass() { listOfNotNull(panel, soundPanel, quickPanel).forEach { it.background = Ui.glass(this) } }

    @SuppressLint("ClickableViewAccessibility")
    private fun createResizeHandle(targetPanel: Panel, prefKeyPortrait: String, prefKeyLand: String): View {
        val land = isLandscape()
        val handle = FrameLayout(this).apply { setPadding(dp(4), dp(4), dp(4), dp(4)) }
        val pill = View(this).apply {
            background = GradientDrawable().apply { setColor(0x66FFFFFF); cornerRadius = dp(4).toFloat() }
        }
        val pillLp = if (land) FrameLayout.LayoutParams(dp(5), dp(44), Gravity.CENTER)
                     else FrameLayout.LayoutParams(dp(48), dp(5), Gravity.CENTER)
        handle.addView(pill, pillLp)

        var startRaw = 0f; var startDim = 0
        handle.setOnTouchListener { _, e ->
            val lp = targetPanel.layoutParams as? WindowManager.LayoutParams ?: return@setOnTouchListener false
            val sz = screen()
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    startRaw = if (land) e.rawX else e.rawY
                    startDim = if (land) lp.width else lp.height
                    pill.background = GradientDrawable().apply { setColor(T.a1(this@OverlayService)); cornerRadius = dp(4).toFloat() }
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (land) {
                        val delta = (startRaw - e.rawX).toInt()
                        lp.width = (startDim + delta).coerceIn(dp(250), sz.x - dp(24))
                    } else {
                        val delta = (startRaw - e.rawY).toInt()
                        lp.height = (startDim + delta).coerceIn(dp(240), sz.y - sbH() - dp(16))
                    }
                    try { wm.updateViewLayout(targetPanel, lp) } catch (_: Exception) {}
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    pill.background = GradientDrawable().apply { setColor(0x66FFFFFF); cornerRadius = dp(4).toFloat() }
                    if (land) Prefs.put(this, prefKeyLand, ((lp.width.toFloat() / sz.x) * 100).roundToInt().coerceIn(30, 85))
                    else Prefs.put(this, prefKeyPortrait, ((lp.height.toFloat() / sz.y) * 100).roundToInt().coerceIn(30, 90))
                    true
                }
                else -> false
            }
        }
        return handle
    }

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
        if (Prefs.bool(this, "sbFloat", false)) buildSbDock()
        if (Prefs.bool(this, "ambientOn", false)) scheduleAmbientComment()
    }

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (i != null) when (i.action) {
            A_TOGGLE -> setHidden(!dockHidden)
            A_STOP -> stopSelf()
            A_CHAT -> { if (dockHidden) setHidden(false); openChat() }
            A_PREVIEW -> {
                if (dockHidden) setHidden(false)
                closeChat(false); closeSound(false); closeQuick(false); closeCrop()
                ui.postDelayed({ if (alive && dockReady) unpeek { expand(instant = false, fromSwipe = false) } }, 250)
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
        if (dockReady) {
            collapse()
            val sz = screen()
            val S = bubblePx()
            setBubbleWindowPos(
                bubblePosX.coerceIn(dp(4), maxOf(dp(4), sz.x - S - dp(4))),
                bubblePosY.coerceIn(sbH(), maxOf(sbH(), sz.y - S - dp(24)))
            )
        }
        if (sbDockReady) {
            collapseSbDock()
            val sz = screen()
            val S = dp(Prefs.int(this, "sbBubbleSize", 50))
            setSbWindowPos(
                sbPosX.coerceIn(dp(4), maxOf(dp(4), sz.x - S - dp(4))),
                sbPosY.coerceIn(sbH(), maxOf(sbH(), sz.y - S - dp(24)))
            )
        }
        if (panel != null) { closeChat(false); openChat() }
        if (soundPanel != null) { closeSound(false); openSound() }
        if (quickPanel != null) { closeQuick(false); openQuick() }
    }

    override fun onDestroy() {
        alive = false; running = false
        stopAmbientComment()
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
        removeSbDock()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ notifikasi
    private fun notif(): Notification {
        fun pi(a: String) = PendingIntent.getService(this, a.hashCode(), Intent(this, OverlayService::class.java).setAction(a), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        fun act(t: String, a: String) = Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_stat), t, pi(a)).build()
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val agent = current?.name ?: Prefs.str(this, "lastAgent").ifBlank { "belum dipilih" }
        val live = if (Prefs.bool(this, "live", false)) "aktif" else "mati"
        val big = "Agent: $agent\nLayar live: $live\nGeser tombol melayang untuk pilih cepat, tahan untuk pindah posisi."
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

    // ------------------------------------------------------------------ dock utama (Pass-Through Screen Touch)
    private fun itemDefs() = listOf(
        ItemDef("chat", "chat", "Chat") { openChat() },
        ItemDef("screen", "camera", "Tanya layar penuh") { openChat { askScreen(crop = false) } },
        ItemDef("crop", "crop", "Terjemah / Crop layar") { askScreen(crop = true) },
        ItemDef("mic", "mic", "Bicara") { startVoice() },
        ItemDef("sound", "music", "Soundboard") { openSound() },
        ItemDef("quick", "gear", "Pengaturan cepat") { openQuick() },
        ItemDef("hide", "hide", "Sembunyikan") { setHidden(true) },
        ItemDef("app", "home", "Buka aplikasi") { startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) })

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

    private fun setBubbleWindowPos(x: Int, y: Int) {
        bubblePosX = x
        bubblePosY = y
        if (!dockReady) return
        val S = bubblePx()
        val pad = if (expanded) dp(210) else dp(18)
        dockLp.width = S + pad * 2
        dockLp.height = S + pad * 2
        dockLp.x = x - pad
        dockLp.y = y - pad
        val cx = pad.toFloat()
        val cy = pad.toFloat()
        main.translationX = cx
        main.translationY = cy
        if (expanded && menuTargetScreenCenters.isNotEmpty()) {
            menuBtns.forEachIndexed { idx, btn ->
                if (idx < menuTargetScreenCenters.size && btn.visibility == View.VISIBLE) {
                    val targetScreen = menuTargetScreenCenters[idx]
                    btn.translationX = (targetScreen.x - dockLp.x) - miniPx / 2f
                    btn.translationY = (targetScreen.y - dockLp.y) - miniPx / 2f
                }
            }
        }
        upd()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildDock() {
        val s = Prefs.int(this, "bubbleSize", 56); val S = dp(s)
        val miniDp = Prefs.int(this, "miniSize", 44); miniPx = dp(miniDp); gapPx = dp(Prefs.int(this, "menuGap", 8))

        dock = FrameLayout(this).apply {
            alpha = baseAlpha()
            clipChildren = false
            clipToPadding = false
        }

        main = buildMainBubble(s)
        main.isClickable = false
        if (main is ViewGroup) {
            for (i in 0 until (main as ViewGroup).childCount) {
                (main as ViewGroup).getChildAt(i).isClickable = false
            }
        }

        val enabled = Prefs.str(this, "menuItems", Prefs.DEFAULT_MENU).split(",")
        val defs = itemDefs()
        val active = defs.filter { it.key in enabled }.ifEmpty { defs.take(1) }
        activeMenuDefs = ArrayList(active)
        menuBtns.clear()
        active.forEach { it0 ->
            val b = FrameLayout(this).apply {
                visibility = View.GONE
                background = Ui.oval(T.surface, T.a1(this@OverlayService), dp(2))
                addView(Ui.icon(this@OverlayService, it0.icon, miniDp * 0.46f, T.text), FrameLayout.LayoutParams(dp(miniDp * 0.46f), dp(miniDp * 0.46f), Gravity.CENTER))
                setOnClickListener { collapse(); it0.act() }
                setOnLongClickListener { toast(it0.label); true }
            }
            menuBtns.add(b)
            dock.addView(b, FrameLayout.LayoutParams(miniPx, miniPx, Gravity.TOP or Gravity.START))
        }
        dock.addView(main, FrameLayout.LayoutParams(S, S, Gravity.TOP or Gravity.START))

        val sz = screen()
        homeX = Prefs.int(this, "bubbleX", sz.x - S - dp(4)).coerceIn(0, maxOf(0, sz.x - S))
        val y0 = Prefs.int(this, "bubbleY", (sz.y * 0.4f).toInt()).coerceIn(sbH(), maxOf(sbH(), sz.y - S - dp(24)))

        val pad = dp(18)
        dockLp = WindowManager.LayoutParams(
            S + pad * 2, S + pad * 2,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = homeX - pad
            y = y0 - pad
        }

        var sx = 0f; var sy = 0f; var ox = 0; var oy = 0
        var isDraggingPos = false
        val holdToMoveRun = Runnable {
            if (!swipeExpanded && !expanded) {
                isDraggingPos = true
                main.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                main.animate().scaleX(1.16f).scaleY(1.16f).setDuration(110).start()
                toast("Geser untuk memindahkan posisi")
            }
        }

        main.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    sx = e.rawX; sy = e.rawY; ox = bubblePosX; oy = bubblePosY
                    isDraggingPos = false; swipeExpanded = false; hoveredIdx = -1
                    ui.removeCallbacks(idle)
                    v.animate().scaleX(.92f).scaleY(.92f).setDuration(80).start()
                    if (!expanded) ui.postDelayed(holdToMoveRun, 380)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - sx; val dy = e.rawY - sy
                    val dist = hypot(dx, dy)

                    if (isDraggingPos) {
                        if (peeked) { peeked = false; dock.alpha = baseAlpha() }
                        setBubbleWindowPos(ox + dx.toInt(), oy + dy.toInt())
                    } else {
                        if (!swipeExpanded && !expanded && dist > dp(12)) {
                            ui.removeCallbacks(holdToMoveRun)
                            swipeExpanded = true
                            if (peeked) {
                                peeked = false
                                dock.alpha = baseAlpha()
                                setBubbleWindowPos(homeX, bubblePosY)
                            }
                            expand(instant = true, fromSwipe = true)
                        }
                        if (swipeExpanded && menuTargetScreenCenters.isNotEmpty()) {
                            val hitRadius = miniPx * 0.95f
                            val bestIdx = findBestTargetIndex(menuTargetScreenCenters, e.rawX, e.rawY, hitRadius)
                            if (bestIdx != hoveredIdx) {
                                hoveredIdx = bestIdx
                                if (bestIdx >= 0 && Prefs.bool(this, "haptic", true)) {
                                    main.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                }
                                menuBtns.forEachIndexed { idx, btn ->
                                    val sc = if (idx == bestIdx) 1.35f else 1.0f
                                    btn.animate().scaleX(sc).scaleY(sc).setDuration(70).start()
                                }
                            }
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    ui.removeCallbacks(holdToMoveRun)
                    v.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                    if (isDraggingPos) {
                        isDraggingPos = false
                        endDrag()
                    } else if (swipeExpanded) {
                        val hitRadius = miniPx * 1.05f
                        val finalIdx = if (hoveredIdx >= 0) hoveredIdx else findBestTargetIndex(menuTargetScreenCenters, e.rawX, e.rawY, hitRadius)
                        swipeExpanded = false
                        resetHoverVisuals()
                        collapse()
                        if (e.actionMasked == MotionEvent.ACTION_UP && finalIdx in activeMenuDefs.indices) {
                            if (Prefs.bool(this, "haptic", true)) main.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                            activeMenuDefs[finalIdx].act()
                        }
                    } else if (e.actionMasked == MotionEvent.ACTION_UP) {
                        onTap()
                    }
                    scheduleIdle(); true
                }
                else -> false
            }
        }
        wm.addView(dock, dockLp); dockReady = true
        setBubbleWindowPos(homeX, y0)
        applyDock(); scheduleIdle()
    }

    private fun resetHoverVisuals() {
        hoveredIdx = -1
        menuBtns.forEach { it.scaleX = 1f; it.scaleY = 1f }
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
        removeSbDock()
        if (Prefs.bool(this, "sbFloat", false)) buildSbDock()
    }

    private fun applyDock() {
        val hideAll = dockHidden || panel != null || soundPanel != null || quickPanel != null || cropView != null
        if (dockReady) dock.visibility = if (hideAll) View.GONE else View.VISIBLE
        if (sbDockReady) sbDock?.visibility = if (hideAll) View.GONE else View.VISIBLE
    }

    private fun setHidden(h: Boolean) {
        dockHidden = h
        if (h) { collapse(); collapseSbDock(); toast("Tombol disembunyikan. Tampilkan lewat notifikasi.") }
        applyDock(); refreshNotif()
    }

    private fun scheduleIdle() {
        ui.removeCallbacks(idle)
        val sec = Prefs.int(this, "autoHide", 0)
        if (sec > 0 && !expanded) ui.postDelayed(idle, sec * 1000L)
    }

    private fun onTap() {
        if (Prefs.bool(this, "haptic", true)) main.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        ui.post { if (peeked) unpeek { expand(instant = false, fromSwipe = false) } else if (expanded) collapse() else expand(instant = false, fromSwipe = false) }
    }

    private fun animateTo(tx: Int, ty: Int, end: (() -> Unit)? = null) {
        val fx = bubblePosX; val fy = bubblePosY
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 220; interpolator = DecelerateInterpolator()
            addUpdateListener {
                val f = it.animatedValue as Float
                setBubbleWindowPos(fx + ((tx - fx) * f).toInt(), fy + ((ty - fy) * f).toInt())
            }
            addListener(object : AnimatorListenerAdapter() { override fun onAnimationEnd(a: Animator) { end?.invoke() } })
            start()
        }
    }

    private fun endDrag() {
        val sz = screen(); val S = bubblePx()
        val tx = if (Prefs.bool(this, "snap", true)) { if (bubblePosX + S / 2 < sz.x / 2) dp(4) else sz.x - S - dp(4) } else bubblePosX.coerceIn(0, maxOf(0, sz.x - S))
        val ty = bubblePosY.coerceIn(sbH(), maxOf(sbH(), sz.y - S - dp(24)))
        homeX = tx; Prefs.put(this, "bubbleX", tx); Prefs.put(this, "bubbleY", ty)
        animateTo(tx, ty)
    }

    private fun peek() {
        if (Prefs.int(this, "autoHide", 0) <= 0 || expanded || peeked || dockHidden || panel != null || soundPanel != null || quickPanel != null || cropView != null || !dockReady) return
        peeked = true
        val sz = screen(); val S = bubblePx()
        val left = bubblePosX + S / 2 < sz.x / 2
        homeX = bubblePosX
        animateTo(if (left) -(S * 0.55f).toInt() else sz.x - (S * 0.45f).toInt(), bubblePosY)
        dock.animate().alpha(minOf(baseAlpha(), 0.4f)).setDuration(250).start()
    }

    private fun unpeek(then: (() -> Unit)? = null) {
        if (!peeked) { then?.invoke(); return }
        peeked = false
        dock.animate().alpha(baseAlpha()).setDuration(200).start()
        animateTo(homeX, bubblePosY, then)
    }

    private fun calcOffsetsFor(cx: Float, cy: Float, btnSize: Float, itemSize: Float, n: Int, layoutMode: Int): List<PointF> {
        if (n <= 0) return emptyList()
        val sz = screen()
        val g = gapPx.toFloat()
        val top = sbH().toFloat(); val bottom = sz.y - dp(6).toFloat(); val left = dp(4).toFloat(); val right = sz.x - dp(4).toFloat()
        val start = btnSize / 2f + g + itemSize / 2f + dp(Prefs.int(this, "menuDist", 0)); val step = itemSize + g
        val sx = if (cx > sz.x / 2f) -1f else 1f; val sy = if (cy > sz.y / 2f) -1f else 1f
        fun over(l: List<PointF>): Float {
            var o = 0f
            l.forEach {
                val x = cx + it.x; val y = cy + it.y
                o += max(0f, left - (x - itemSize / 2)) + max(0f, (x + itemSize / 2) - right) + max(0f, top - (y - itemSize / 2)) + max(0f, (y + itemSize / 2) - bottom)
            }
            return o
        }
        fun arc(span: Double, base: Double): List<PointF> {
            val b = Math.toRadians(base); val sp = Math.toRadians(span); val full = span >= 359
            val da = if (n <= 1) 0.0 else if (full) sp / n else sp / (n - 1)
            val minR = (btnSize / 2f + itemSize / 2f + dp(2)).toDouble(); val uR = dp(Prefs.int(this, "menuRadius", 0)).toDouble()
            var r = (btnSize / 2f + g + itemSize / 2f).toDouble()
            if (n > 1) r = max(r, (itemSize + g) / (2 * sin(da / 2)))
            if (uR > 0) r = max(minR, uR)
            return List(n) { i -> val a = if (full) b + i * da else b - sp / 2 + i * da; PointF((r * cos(a)).toFloat(), (r * sin(a)).toFloat()) }
        }
        val ctr = Math.toDegrees(atan2((sz.y / 2f - cy).toDouble(), (sz.x / 2f - cx).toDouble()))
        val turns = listOf(0.0, 15.0, -15.0, 30.0, -30.0, 45.0, -45.0, 60.0, -60.0, 90.0, -90.0, 135.0, -135.0, 180.0)
        val signs = listOf(sx to sy, -sx to sy, sx to -sy, -sx to -sy)
        val cands = ArrayList<List<PointF>>()
        when (layoutMode) {
            0 -> listOf(sy, -sy).forEach { d -> cands.add(List(n) { PointF(0f, d * (start + it * step)) }) }
            1 -> listOf(sx, -sx).forEach { d -> cands.add(List(n) { PointF(d * (start + it * step), 0f) }) }
            2 -> turns.forEach { cands.add(arc(Prefs.int(this, "fanSpan", 150).toDouble(), ctr + it)) }
            3 -> { cands.add(arc(360.0, 0.0)); turns.forEach { cands.add(arc(200.0, ctr + it)) }; turns.forEach { cands.add(arc(Prefs.int(this, "fanSpan", 150).toDouble(), ctr + it)) } }
            4 -> {
                val cols = if (n <= 4) 2 else 3
                signs.forEach { (a, b) -> cands.add(List(n) { PointF(a * (start + (it % cols) * step), b * (start + (it / cols) * step)) }) }
            }
            else -> {
                val d0 = 0.7071f * btnSize + itemSize / 2f + g
                signs.forEach { (a, b) -> cands.add(List(n) { val d = d0 + it * step; PointF(a * d * 0.7071f, b * d * 0.7071f) }) }
            }
        }
        return cands.firstOrNull { over(it) == 0f } ?: cands.minByOrNull { over(it) } ?: emptyList()
    }

    private fun expand(instant: Boolean = false, fromSwipe: Boolean = false) {
        if (expanded || !dockReady) return
        val S = bubblePx(); val m = miniPx; val n = menuBtns.size
        val screenCenterX = bubblePosX + S / 2f
        val screenCenterY = bubblePosY + S / 2f
        val offs = calcOffsetsFor(screenCenterX, screenCenterY, S.toFloat(), m.toFloat(), n, Prefs.int(this, "menuLayout", 2))
        if (offs.size < n) return

        menuTargetScreenCenters = offs.map { PointF(screenCenterX + it.x, screenCenterY + it.y) }
        expanded = true
        setBubbleWindowPos(bubblePosX, bubblePosY)

        val localCenterX = (screenCenterX - dockLp.x)
        val localCenterY = (screenCenterY - dockLp.y)

        menuBtns.forEachIndexed { i, b ->
            b.animate().cancel()
            b.isClickable = !fromSwipe
            b.isEnabled = !fromSwipe
            val targetLocalX = localCenterX + offs[i].x - m / 2f
            val targetLocalY = localCenterY + offs[i].y - m / 2f
            b.visibility = View.VISIBLE
            if (instant) {
                b.alpha = 1f; b.scaleX = 1f; b.scaleY = 1f
                b.translationX = targetLocalX
                b.translationY = targetLocalY
            } else {
                b.alpha = 0f; b.scaleX = .4f; b.scaleY = .4f
                b.translationX = localCenterX - m / 2f
                b.translationY = localCenterY - m / 2f
                b.animate().alpha(1f).scaleX(1f).scaleY(1f)
                    .translationX(targetLocalX).translationY(targetLocalY)
                    .setStartDelay(i * 20L).setDuration(180).setInterpolator(OvershootInterpolator(1.1f)).start()
            }
        }
        ui.removeCallbacks(idle); ui.removeCallbacks(autoCollapse); ui.postDelayed(autoCollapse, 8000)
    }

    private fun collapse() {
        if (!expanded || !dockReady) return
        expanded = false; ui.removeCallbacks(autoCollapse)
        menuTargetScreenCenters = emptyList()
        menuBtns.forEach {
            it.animate().cancel()
            it.visibility = View.GONE
            it.alpha = 1f; it.scaleX = 1f; it.scaleY = 1f
            it.isClickable = true; it.isEnabled = true
        }
        setBubbleWindowPos(bubblePosX, bubblePosY)
        scheduleIdle()
    }

    // ------------------------------------------------------------------ Tombol Melayang Soundboard (Pass-Through)
    private fun setSbWindowPos(x: Int, y: Int) {
        sbPosX = x
        sbPosY = y
        if (!sbDockReady || sbDock == null) return
        val S = dp(Prefs.int(this, "sbBubbleSize", 50))
        val pad = if (sbExpanded) dp(210) else dp(18)
        sbDockLp.width = S + pad * 2
        sbDockLp.height = S + pad * 2
        sbDockLp.x = x - pad
        sbDockLp.y = y - pad
        sbMainBtn?.translationX = pad.toFloat()
        sbMainBtn?.translationY = pad.toFloat()
        if (sbExpanded && sbTargetScreenCenters.isNotEmpty()) {
            val pillW = dp(88); val pillH = dp(36)
            sbRadialBtns.forEachIndexed { idx, chip ->
                if (idx < sbTargetScreenCenters.size && chip.visibility == View.VISIBLE) {
                    val targetScreen = sbTargetScreenCenters[idx]
                    chip.translationX = (targetScreen.x - sbDockLp.x) - pillW / 2f
                    chip.translationY = (targetScreen.y - sbDockLp.y) - pillH / 2f
                }
            }
        }
        updSb()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildSbDock() {
        if (sbDockReady || !Settings.canDrawOverlays(this)) return
        val S = dp(Prefs.int(this, "sbBubbleSize", 50))
        val pillW = dp(88); val pillH = dp(36)
        val container = FrameLayout(this).apply {
            alpha = baseAlpha()
            clipChildren = false
            clipToPadding = false
        }

        val sounds = Prefs.sounds(this).take(6)
        sbRadialSounds = sounds
        sbRadialBtns.clear()
        sounds.forEach { s ->
            val chip = FrameLayout(this).apply {
                visibility = View.GONE
                background = if (s.color > 0) GradientDrawable(GradientDrawable.Orientation.TL_BR, T.pair(s.color - 1)).apply { cornerRadius = dp(18).toFloat() }
                             else Ui.rect(this@OverlayService, T.surface, 18, T.a1(this@OverlayService))
                addView(Ui.tv(this@OverlayService, s.name, 11f, Color.WHITE, true).apply {
                    gravity = Gravity.CENTER; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(dp(8), 0, dp(8), 0)
                }, FrameLayout.LayoutParams(-1, -1))
                setOnClickListener { collapseSbDock(); Sounds.play(this@OverlayService, s) }
            }
            sbRadialBtns.add(chip)
            container.addView(chip, FrameLayout.LayoutParams(pillW, pillH, Gravity.TOP or Gravity.START))
        }

        val btn = FrameLayout(this).apply {
            background = Ui.oval(T.surface, T.a1(this@OverlayService), dp(2))
            addView(Ui.icon(this@OverlayService, "music", 24f, T.a1(this@OverlayService)), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
        }
        container.addView(btn, FrameLayout.LayoutParams(S, S, Gravity.TOP or Gravity.START))

        val sz = screen()
        val initX = Prefs.int(this, "sbBubbleX", dp(8)).coerceIn(0, maxOf(0, sz.x - S))
        val initY = Prefs.int(this, "sbBubbleY", (sz.y * 0.55f).toInt()).coerceIn(sbH(), maxOf(sbH(), sz.y - S - dp(24)))
        sbMainBtn = btn

        val pad = dp(18)
        sbDockLp = WindowManager.LayoutParams(
            S + pad * 2, S + pad * 2,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = initX - pad
            y = initY - pad
        }

        var sx = 0f; var sy = 0f; var ox = 0; var oy = 0
        var isMoving = false
        val moveRun = Runnable {
            if (!isSwipingSound && !sbExpanded) {
                isMoving = true
                btn.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                btn.animate().scaleX(1.16f).scaleY(1.16f).setDuration(110).start()
                toast("Geser tombol Soundboard")
            }
        }

        btn.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    sx = e.rawX; sy = e.rawY; ox = sbPosX; oy = sbPosY
                    isMoving = false; isSwipingSound = false; sbHoveredIdx = -1
                    v.animate().scaleX(.92f).scaleY(.92f).setDuration(80).start()
                    if (!sbExpanded) ui.postDelayed(moveRun, 380)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - sx; val dy = e.rawY - sy
                    if (isMoving) {
                        setSbWindowPos(ox + dx.toInt(), oy + dy.toInt())
                    } else {
                        if (!isSwipingSound && !sbExpanded && hypot(dx, dy) > dp(12)) {
                            ui.removeCallbacks(moveRun)
                            isSwipingSound = true
                            expandSbDock(fromSwipe = true)
                        }
                        if (isSwipingSound && sbTargetScreenCenters.isNotEmpty()) {
                            val best = findBestTargetIndex(sbTargetScreenCenters, e.rawX, e.rawY, dp(54).toFloat())
                            if (best != sbHoveredIdx) {
                                sbHoveredIdx = best
                                if (best >= 0 && Prefs.bool(this, "haptic", true)) {
                                    btn.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                }
                                sbRadialBtns.forEachIndexed { idx, chip ->
                                    val sc = if (idx == best) 1.25f else 1.0f
                                    chip.animate().scaleX(sc).scaleY(sc).setDuration(70).start()
                                }
                            }
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    ui.removeCallbacks(moveRun)
                    v.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                    if (isMoving) {
                        isMoving = false
                        val scr = screen()
                        val tx = sbPosX.coerceIn(dp(4), maxOf(dp(4), scr.x - S - dp(4)))
                        val ty = sbPosY.coerceIn(sbH(), maxOf(sbH(), scr.y - S - dp(24)))
                        setSbWindowPos(tx, ty)
                        Prefs.put(this, "sbBubbleX", tx); Prefs.put(this, "sbBubbleY", ty)
                    } else if (isSwipingSound) {
                        val finalChoice = if (sbHoveredIdx >= 0) sbHoveredIdx else findBestTargetIndex(sbTargetScreenCenters, e.rawX, e.rawY, dp(58).toFloat())
                        isSwipingSound = false
                        collapseSbDock()
                        if (e.actionMasked == MotionEvent.ACTION_UP && finalChoice in sbRadialSounds.indices) {
                            Sounds.play(this, sbRadialSounds[finalChoice])
                        }
                    } else if (e.actionMasked == MotionEvent.ACTION_UP) {
                        if (sbExpanded) collapseSbDock() else openSound()
                    }
                    true
                }
                else -> false
            }
        }

        wm.addView(container, sbDockLp)
        sbDock = container; sbDockReady = true
        setSbWindowPos(initX, initY)
        applyDock()
    }

    private fun expandSbDock(fromSwipe: Boolean = false) {
        if (sbExpanded || !sbDockReady) return
        if (sbRadialSounds.isEmpty()) { toast("Belum ada suara di Soundboard"); return }

        val S = dp(Prefs.int(this, "sbBubbleSize", 50))
        val pillW = dp(88); val pillH = dp(36)
        val screenCenterX = sbPosX + S / 2f
        val screenCenterY = sbPosY + S / 2f

        val offs = calcOffsetsFor(screenCenterX, screenCenterY, S.toFloat(), pillW.toFloat(), sbRadialSounds.size, 2)
        if (offs.size < sbRadialSounds.size) return

        sbTargetScreenCenters = offs.map { PointF(screenCenterX + it.x, screenCenterY + it.y) }
        sbExpanded = true
        setSbWindowPos(sbPosX, sbPosY)

        val localCenterX = screenCenterX - sbDockLp.x
        val localCenterY = screenCenterY - sbDockLp.y

        sbRadialBtns.forEachIndexed { i, chip ->
            chip.animate().cancel()
            chip.isClickable = !fromSwipe
            chip.isEnabled = !fromSwipe
            chip.visibility = View.VISIBLE
            chip.scaleX = 1f; chip.scaleY = 1f
            chip.translationX = localCenterX + offs[i].x - pillW / 2f
            chip.translationY = localCenterY + offs[i].y - pillH / 2f
        }
    }

    private fun collapseSbDock() {
        if (!sbExpanded || !sbDockReady) return
        sbExpanded = false; sbHoveredIdx = -1; sbTargetScreenCenters = emptyList()
        sbRadialBtns.forEach {
            it.animate().cancel()
            it.visibility = View.GONE
            it.scaleX = 1f; it.scaleY = 1f
            it.isClickable = true; it.isEnabled = true
        }
        setSbWindowPos(sbPosX, sbPosY)
    }

    private fun removeSbDock() {
        if (sbDockReady) {
            try { wm.removeView(sbDock) } catch (_: Exception) {}
            sbDockReady = false; sbDock = null; sbMainBtn = null; sbExpanded = false
        }
    }

    // ------------------------------------------------------------------ Komentar Layar Otomatis (Ambient)
    private fun stopAmbientComment() {
        ambientRun?.let { ui.removeCallbacks(it) }
        ambientRun = null
        ambientBubble?.let { v ->
            try { wm.removeView(v) } catch (_: Exception) {}
        }
        ambientBubble = null
    }

    private fun scheduleAmbientComment() {
        ambientRun?.let { ui.removeCallbacks(it) }
        if (!alive || !Prefs.bool(this, "ambientOn", false)) return
        val intervalMs = Prefs.int(this, "ambientSec", 45).coerceIn(15, 300) * 1000L
        val r = object : Runnable {
            override fun run() {
                if (!alive || !Prefs.bool(this@OverlayService, "ambientOn", false)) return
                if (!dockHidden && panel == null && grabber.active && !busy) {
                    triggerSilentScreenComment()
                }
                ui.postDelayed(this, intervalMs)
            }
        }
        ambientRun = r
        ui.postDelayed(r, intervalMs)
    }

    private fun triggerSilentScreenComment() {
        val a = current ?: Prefs.agents(this).firstOrNull() ?: return
        capture { shotData ->
            if (shotData == null || !alive) return@capture
            val charName = selectedBuiltInChar().label
            val prompt = "Lihat layar ini secara diam-diam. Berikan 1 komentar singkat (maksimal 14 kata) sesuai sifat $charName."
            Thread {
                val reply = try {
                    AiClient.chat(a, listOf(Msg("user", prompt, shotData.b64)), systemPrompt())
                } catch (_: Exception) { null }
                ui.post {
                    if (!reply.isNullOrBlank() && alive && panel == null) {
                        showAmbientSpeech(reply.replace(emotionRx, "").trim())
                    }
                }
            }.start()
        }
    }

    private fun showAmbientSpeech(text: String) {
        ambientBubble?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        val tv = Ui.tv(this, "${selectedBuiltInChar().label}: $text", 12f, T.text, true).apply {
            background = Ui.rect(this@OverlayService, T.surface2, 16, T.a1(this@OverlayService))
            setPadding(dp(12), dp(8), dp(12), dp(8))
            maxWidth = dp(240)
            maxLines = 3
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (bubblePosX - dp(150)).coerceAtLeast(dp(8))
            y = (bubblePosY - dp(54)).coerceAtLeast(sbH() + dp(8))
        }
        try {
            wm.addView(tv, lp)
            ambientBubble = tv
            ui.postDelayed({
                if (ambientBubble === tv) {
                    try { wm.removeView(tv) } catch (_: Exception) {}
                    ambientBubble = null
                }
            }, 5500L)
        } catch (_: Exception) {}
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
        if (sbDockReady && sbDock?.visibility == View.VISIBLE) hide.add(sbDock!!)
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
                        openChat {
                            setShot(s)
                            if (Prefs.bool(this, "autoTranslateCrop", true) && !busy) {
                                lastWasVoice = false
                                sendWith("Terjemahkan seluruh teks pada gambar komik atau game ini ke bahasa Indonesia yang alami dan jelas.", false)
                            }
                        }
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

    // ------------------------------------------------------------------ chat & karakter berdiri
    private fun selectedBuiltInChar(): BuiltInCharId {
        val saved = Prefs.str(this, "builtInChar", BuiltInCharId.YUKI.name)
        return BuiltInCharId.entries.firstOrNull { it.name == saved } ?: BuiltInCharId.YUKI
    }

    private fun syncBuiltInAvatar() {
        val av = builtInAv ?: return
        av.charId = selectedBuiltInChar()
        av.moodState = when {
            talkTyping || talkTts || timedTalk -> "talk"
            busy -> "think"
            voice.listening -> "listen"
            else -> "idle"
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun openChat(after: (() -> Unit)? = null) {
        if (panel != null) { after?.invoke(); return }
        closeSound(false); closeQuick(false); closeCrop()
        stopAmbientComment()
        val agents = Prefs.agents(this)
        val land = isLandscape()
        val cs = if (land) dp(38) else ctrl()
        val ch = Chars.active(this)
        val useBuiltIn = Prefs.bool(this, "builtInCharOn", true)
        val avatarRight = Prefs.bool(this, "avatarRight", false)

        val p = Panel(this) { closeChat() }.apply {
            orientation = if (land) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            background = Ui.glass(this@OverlayService)
            setPadding(dp(8), dp(8), dp(10), dp(8))
        }

        val handle = createResizeHandle(p, "panelH", "panelWLand")
        if (land) p.addView(handle, LinearLayout.LayoutParams(dp(14), -1))
        else p.addView(handle, LinearLayout.LayoutParams(-1, dp(14)))

        val contentCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        p.addView(contentCol, LinearLayout.LayoutParams(if (land) 0 else -1, if (land) -1 else 0, 1f))

        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(Ui.iconBtn(this, "back", cs) { closeChat() }, lpL(cs, cs))
        val ttl = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val titleText = if (useBuiltIn) selectedBuiltInChar().label else (ch?.name ?: "FloatAI Chat")
        ttl.addView(Ui.tv(this, titleText, if (land) 14f else 16f, T.text, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        subTv = Ui.tv(this, "", 10f, T.text2).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        ttl.addView(subTv)
        header.addView(ttl, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(8) })

        val avToggleBtn = Ui.iconBtn(this, "face", cs, if (useBuiltIn) Color.WHITE else T.text2, if (useBuiltIn) T.a1(this) else T.surface2) {
            val next = !Prefs.bool(this, "builtInCharOn", true)
            Prefs.put(this, "builtInCharOn", next)
            toast(if (next) "Karakter berdiri aktif" else "Karakter berdiri mati")
            closeChat(false); openChat()
        }
        header.addView(avToggleBtn, lpL(cs, cs, dp(4)))

        ttsBtn = Ui.iconBtn(this, if (Prefs.bool(this, "speak", false)) "speaker" else "speaker_off", cs) { toggleSpeak() }
        header.addView(ttsBtn, lpL(cs, cs, dp(4)))
        header.addView(Ui.iconBtn(this, "music", cs) { openSound() }, lpL(cs, cs, dp(4)))
        header.addView(Ui.iconBtn(this, "trash", cs) { clearChat() }, lpL(cs, cs, dp(4)))
        contentCol.addView(header)

        chips = LinearLayout(this)
        contentCol.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })

        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(4), 0, dp(4)) }
        scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = true
            isFillViewport = true
            addView(list)
        }

        builtInAv = null
        avatar = null
        val msgArea = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            minimumHeight = dp(140)
        }

        val avCol = if (useBuiltIn) {
            val cId = selectedBuiltInChar()
            val avView = BuiltInCharacterView(this).apply {
                charId = cId
                moodState = "idle"
            }
            builtInAv = avView
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                background = Ui.rect(this@OverlayService, T.surface2, 14, T.stroke)
                setPadding(dp(4), dp(4), dp(4), dp(4))
                addView(avView, LinearLayout.LayoutParams(dp(92), 0, 1f))
                addView(Ui.tv(this@OverlayService, cId.label, 11f, T.text, true).apply {
                    gravity = Gravity.CENTER
                })
                setOnClickListener {
                    val all = BuiltInCharId.entries
                    val next = all[(all.indexOf(selectedBuiltInChar()) + 1) % all.size]
                    Prefs.put(this@OverlayService, "builtInChar", next.name)
                    syncBuiltInAvatar()
                    toast("Karakter: ${next.label} (${next.tag})")
                }
            }
        } else null

        val chatBox = FrameLayout(this).apply { addView(scroll, FrameLayout.LayoutParams(-1, -1)) }
        if (avCol != null) {
            if (avatarRight) {
                msgArea.addView(chatBox, LinearLayout.LayoutParams(0, -1, 1f))
                msgArea.addView(avCol, LinearLayout.LayoutParams(dp(104), -1).apply { leftMargin = dp(6) })
            } else {
                msgArea.addView(avCol, LinearLayout.LayoutParams(dp(104), -1).apply { rightMargin = dp(6) })
                msgArea.addView(chatBox, LinearLayout.LayoutParams(0, -1, 1f))
            }
        } else {
            msgArea.addView(chatBox, LinearLayout.LayoutParams(-1, -1))
        }
        contentCol.addView(msgArea, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(4) })

        quick = LinearLayout(this)
        contentCol.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(quick) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })

        shotImg = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; Ui.clip(this, dp(8).toFloat()) }
        shotRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; visibility = View.GONE; background = Ui.rect(this@OverlayService, T.surface2, 12, T.stroke)
            setPadding(dp(6), dp(4), dp(6), dp(4))
            addView(shotImg, LinearLayout.LayoutParams(dp(34), dp(34)))
            addView(Ui.tv(this@OverlayService, "Screenshot terlampir", 12f, T.text2), LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(8) })
            addView(Ui.iconBtn(this@OverlayService, "close", 30) { clearShot() }, lpL(dp(30), dp(30)))
        }
        contentCol.addView(shotRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })

        input = Ui.input(this, "Tulis pesan…").apply {
            setSingleLine(false); maxLines = if (land) 2 else 4; textSize = if (land) 14f else 16f; minHeight = cs
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        micBtn = Ui.iconBtn(this, "mic", cs) { onMic() }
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
        row.addView(input, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(6) })
        row.addView(micBtn, lpL(cs, cs, dp(6)))
        row.addView(send, lpL(cs, cs, dp(6)))
        contentCol.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })

        current = agents.firstOrNull { it.name == Prefs.str(this, "lastAgent") } ?: agents.firstOrNull()
        subTv?.text = current?.let { "Agent: ${it.name}" } ?: "Belum ada agent"
        wm.addView(p, panelLp(defaultPanelSize(), true)); panel = p; Ui.animIn(p); applyDock()
        buildChips(agents); buildQuick(); render()
        shot?.let { setShot(it) }
        syncBuiltInAvatar()
        after?.invoke()
    }

    private fun closeChat(anim: Boolean = true) {
        val p = panel ?: return
        panel = null
        finishTyping()
        timedRun?.let { ui.removeCallbacks(it) }; timedRun = null; timedTalk = false
        convRun?.let { ui.removeCallbacks(it) }; convRun = null
        talkTts = false; talkTyping = false
        avatar?.release(); avatar = null; builtInAv = null; avLabel = null; subTv = null
        voice.cancel(); voice.stopSpeaking()
        try { (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(p.windowToken, 0) } catch (_: Exception) {}
        val fin = {
            try { wm.removeView(p) } catch (_: Exception) {}
            applyDock(); scheduleIdle()
            if (Prefs.bool(this, "ambientOn", false)) scheduleAmbientComment()
        }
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
        quick.addView(Ui.chip(this, "✂ Terjemah/Crop", false, sp, vp) { askScreen(crop = true) }, lpL(-2, -2, dp(6)))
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
            setPadding(dp(12), dp(8), dp(12), dp(8))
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
                gravity = Gravity.END; setPadding(0, dp(4), 0, 0)
            }
            val copyBtn = Ui.iconBtn(this, "copy", 24, T.text2, 0x22FFFFFF) {
                val raw = tv.tag?.toString() ?: tv.text.toString()
                copyText("Jawaban", Md.plain(raw))
            }
            val codeBtn = Ui.iconBtn(this, "code", 24, T.text2, 0x22FFFFFF) {
                val raw = tv.tag?.toString() ?: tv.text.toString()
                val code = Md.extractCode(raw)
                if (code.isNotEmpty()) copyText("Kode", code) else toast("Tidak ada blok kode")
            }
            val shareBtn = Ui.iconBtn(this, "share", 24, T.text2, 0x22FFFFFF) {
                val raw = tv.tag?.toString() ?: tv.text.toString()
                shareText(Md.plain(raw))
            }
            actions.addView(copyBtn, lpL(dp(24), dp(24)))
            actions.addView(codeBtn, lpL(dp(24), dp(24), dp(6)))
            actions.addView(shareBtn, lpL(dp(24), dp(24), dp(6)))
            col.addView(actions)
        }

        col.setOnLongClickListener {
            val raw = tv.tag?.toString() ?: tv.text.toString()
            copyText("Pesan", if (user) raw else Md.plain(raw))
            true
        }
        list.addView(col, LinearLayout.LayoutParams(-2, -2).apply {
            gravity = if (user) Gravity.END else Gravity.START; topMargin = dp(6)
            if (user) marginStart = dp(24) else marginEnd = dp(24)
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
        if (Prefs.bool(this, "builtInCharOn", true)) {
            val bChar = selectedBuiltInChar()
            sb.append("Kamu berperan sebagai karakter bernama ${bChar.label} (${bChar.tag}). Jawablah dengan gaya bahasa yang sesuai sifatnya.\n")
        } else if (ch != null) {
            sb.append("Kamu berperan sebagai karakter bernama ${ch.name}. ${ch.persona}\n")
        }
        sb.append(Prefs.str(this, "system", ""))
        return sb.toString().trim()
    }

    private fun avatarSync() {
        syncBuiltInAvatar()
        val a = avatar ?: return
        val st = when { talkTyping || talkTts || timedTalk -> "talk"; busy -> "think"; voice.listening -> "listen"; else -> "idle" }
        a.setState(st, if (st == "talk") talkEmotion else null)
        avLabel?.text = (Chars.active(this)?.name ?: "") + " • " + when (st) { "talk" -> "Berbicara"; "think" -> "Berpikir…"; "listen" -> "Mendengarkan…"; else -> "Standby" }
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
        if ((avatar != null || builtInAv != null) && Prefs.bool(this, "typewriter", true)) startTyper(tv, body)
        else {
            tv.text = Md.render(body); scrollDown()
            if ((avatar != null || builtInAv != null) && !talkTts) startTimedTalk((body.length * 35L).coerceIn(1500L, 10000L), emo)
        }
        avatarSync()
        if (!talkTyping && !talkTts && !timedTalk) checkConv()
    }

    private fun startTimedTalk(ms: Long, emo: String?) {
        timedRun?.let { ui.removeCallbacks(it) }
        timedTalk = true; talkEmotion = emo; avatarSync()
        val r = Runnable { timedTalk = false; timedRun = null; avatarSync() }
        timedRun = r; ui.postDelayed(r, ms)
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
        val land = isLandscape()
        val p = Panel(this) { closeSound() }.apply {
            orientation = if (land) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            background = Ui.glass(this@OverlayService)
            setPadding(dp(8), dp(8), dp(10), dp(10))
        }
        val handle = createResizeHandle(p, "sbH", "panelWLand")
        if (land) p.addView(handle, LinearLayout.LayoutParams(dp(14), -1))
        else p.addView(handle, LinearLayout.LayoutParams(-1, dp(14)))

        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        p.addView(container, LinearLayout.LayoutParams(if (land) 0 else -1, if (land) -1 else 0, 1f))
        fillSound(p, container)
        wm.addView(p, panelLp(soundPanelSize(), false)); soundPanel = p; Ui.animIn(p); applyDock()
    }

    private fun padBg(idx: Int): GradientDrawable =
        if (idx <= 0) Ui.rect(this, T.surface2, 16, T.stroke)
        else GradientDrawable(GradientDrawable.Orientation.TL_BR, T.pair(idx - 1)).apply { cornerRadius = dp(16).toFloat() }

    private fun fillSound(rootPanel: Panel, container: LinearLayout) {
        val keep = sbScroll?.scrollY ?: 0
        container.removeAllViews()
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val cs = if (isLandscape()) dp(38) else ctrl()
        header.addView(Ui.iconBtn(this, "back", cs) { closeSound() }, lpL(cs, cs))
        header.addView(Ui.tv(this, "Soundboard", 16f, T.text, true), LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(8) })
        header.addView(Ui.iconBtn(this, "gear", cs, if (sbEdit) Color.WHITE else T.text, if (sbEdit) T.a1(this) else T.surface2) { sbEdit = !sbEdit; fillSound(rootPanel, container) }, lpL(cs, cs, dp(6)))
        header.addView(Ui.iconBtn(this, "stop", cs) { Sounds.stopAll() }, lpL(cs, cs, dp(6)))
        header.addView(Ui.iconBtn(this, "chat", cs) { openChat() }, lpL(cs, cs, dp(6)))
        container.addView(header)

        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        if (sbEdit) {
            body.addView(Ui.tv(this, "Mode edit: ketuk ✕ pada tombol untuk menghapus.", 12f, T.text2).apply { setPadding(dp(4), dp(6), dp(4), dp(2)) })
            body.addView(Ui.sliderRow(this, "Jumlah kolom", 2, 5, Prefs.int(this, "sbCols", 3), "", {}, { Prefs.put(this, "sbCols", it); fillSound(rootPanel, container) }))
            body.addView(Ui.sliderRow(this, "Tinggi tombol", 44, 120, Prefs.int(this, "sbPadH", 64), " dp", {}, { Prefs.put(this, "sbPadH", it); fillSound(rootPanel, container) }))
            body.addView(Ui.sliderRow(this, "Ukuran teks", 11, 18, Prefs.int(this, "sbFont", 13), " sp", {}, { Prefs.put(this, "sbFont", it); fillSound(rootPanel, container) }))
            body.addView(Ui.sliderRow(this, "Volume", 0, 100, Prefs.int(this, "sbVol", 100), "%", {}, { Prefs.put(this, "sbVol", it) }))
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
                    Prefs.saveSounds(this, Prefs.sounds(this).filter { it.uri != s.uri }); toast("Dihapus."); fillSound(rootPanel, container)
                }, FrameLayout.LayoutParams(dp(24), dp(24), Gravity.TOP or Gravity.END).apply { setMargins(0, dp(3), dp(3), 0) })
                row.addView(pad, lp)
            }
            body.addView(row)
        }
        val sc = ScrollView(this).apply { isVerticalScrollBarEnabled = true; addView(body) }
        sbScroll = sc
        container.addView(sc, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(6) })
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
        val land = isLandscape()
        val p = Panel(this) { closeQuick() }.apply {
            orientation = if (land) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            background = Ui.glass(this@OverlayService)
            setPadding(dp(8), dp(8), dp(10), dp(10))
        }
        val handle = createResizeHandle(p, "panelH", "panelWLand")
        if (land) p.addView(handle, LinearLayout.LayoutParams(dp(14), -1))
        else p.addView(handle, LinearLayout.LayoutParams(-1, dp(14)))

        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        p.addView(container, LinearLayout.LayoutParams(if (land) 0 else -1, if (land) -1 else 0, 1f))

        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val cs = if (land) dp(38) else ctrl()
        header.addView(Ui.iconBtn(this, "back", cs) { closeQuick() }, lpL(cs, cs))
        header.addView(Ui.tv(this, "Pengaturan cepat", 16f, T.text, true), LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(8) })
        header.addView(Ui.iconBtn(this, "home", cs) { closeQuick(); startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }, lpL(cs, cs, dp(6)))
        container.addView(header)

        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        body.addView(Ui.tv(this, "Karakter Berdiri & Posisi Chat", 15f).apply { setPadding(0, dp(4), 0, dp(4)) })
        body.addView(Ui.switchRow(this, "Aktifkan Karakter Berdiri (Yuki/Kyou/Chisa)", "Tampilkan karakter animasi berdiri di samping chat", Prefs.bool(this, "builtInCharOn", true)) {
            Prefs.put(this, "builtInCharOn", it)
            toast(if (it) "Karakter berdiri dinyalakan" else "Karakter berdiri dimatikan")
        })
        val bChars = BuiltInCharId.entries
        body.addView(Ui.choice(this, bChars.map { it.label }, bChars.indexOf(selectedBuiltInChar()).coerceAtLeast(0)) { idx ->
            val picked = bChars[idx]
            Prefs.put(this, "builtInChar", picked.name)
            syncBuiltInAvatar()
            toast("${picked.label} (${picked.tag})")
        })
        body.addView(Ui.switchRow(this, "Posisi Karakter di Kanan Chat", "Mati = di Kiri Chat, Aktif = di Kanan Chat", Prefs.bool(this, "avatarRight", false)) {
            Prefs.put(this, "avatarRight", it)
        })

        body.addView(Ui.tv(this, "Komentar Layar & Terjemah Crop", 15f).apply { setPadding(0, dp(10), 0, dp(4)) })
        body.addView(Ui.switchRow(this, "Balon Komentar Otomatis", "Tangkap layar diam-diam tiap interval & beri komentar", Prefs.bool(this, "ambientOn", false)) {
            Prefs.put(this, "ambientOn", it)
            if (it) scheduleAmbientComment() else stopAmbientComment()
        })
        body.addView(Ui.sliderRow(this, "Interval komentar", 15, 120, Prefs.int(this, "ambientSec", 45), " dtk", {}, {
            Prefs.put(this, "ambientSec", it)
            if (Prefs.bool(this, "ambientOn", false)) scheduleAmbientComment()
        }))
        body.addView(Ui.switchRow(this, "Otomatis Terjemahkan Saat Crop", "Langsung terjemahkan teks komik atau game setelah di-crop", Prefs.bool(this, "autoTranslateCrop", true)) {
            Prefs.put(this, "autoTranslateCrop", it)
        })

        body.addView(Ui.tv(this, "Tampilan Tombol & Panel", 15f).apply { setPadding(0, dp(10), 0, dp(4)) })
        body.addView(Ui.switchRow(this, "Tombol Melayang Soundboard Terpisah", "Geser tombol musik untuk putar suara langsung", Prefs.bool(this, "sbFloat", false)) {
            Prefs.put(this, "sbFloat", it)
            if (it) buildSbDock() else removeSbDock()
        })
        body.addView(Ui.sliderRow(this, "Ukuran tombol utama", 36, 96, Prefs.int(this, "bubbleSize", 56), " dp", {}, { Prefs.put(this, "bubbleSize", it); rebuildDock() }))
        body.addView(Ui.sliderRow(this, "Transparansi tombol", 20, 100, Prefs.int(this, "alpha", 100), "%", { Prefs.put(this, "alpha", it); if (dockReady) dock.alpha = baseAlpha(); if (sbDockReady) sbDock?.alpha = baseAlpha() }, {}))
        body.addView(Ui.sliderRow(this, "Transparansi panel", 20, 100, Prefs.int(this, "panelA", 96), "%", { Prefs.put(this, "panelA", it); applyGlass() }, {}))
        body.addView(Ui.sliderRow(this, "Lebar panel saat Landscape", 30, 80, Prefs.int(this, "panelWLand", 48), "%", {}, { Prefs.put(this, "panelWLand", it) }))
        body.addView(Ui.sliderRow(this, "Tinggi panel saat Portrait", 40, 90, Prefs.int(this, "panelH", 68), "%", {}, { Prefs.put(this, "panelH", it) }))

        body.addView(Ui.tv(this, "Tata letak menu tombol", 15f).apply { setPadding(0, dp(8), 0, dp(4)) })
        body.addView(Ui.choice(this, listOf("Vertikal", "Horizontal", "Kipas", "Lingkaran", "Kotak", "Diagonal"), Prefs.int(this, "menuLayout", 2)) {
            Prefs.put(this, "menuLayout", it); refreshNotif()
        })
        body.addView(Ui.sliderRow(this, "Sudut kipas", 60, 300, Prefs.int(this, "fanSpan", 150), "°", {}, { Prefs.put(this, "fanSpan", it) }))
        body.addView(Ui.ghost(this, "Pratinjau menu tombol") { closeQuick(); ui.postDelayed({ if (alive && dockReady) unpeek { expand(instant = false, fromSwipe = false) } }, 300) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })

        body.addView(Ui.tv(this, "Sembunyi otomatis & Lainnya", 15f).apply { setPadding(0, dp(10), 0, dp(4)) })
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
        container.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = true; addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(6) })
        wm.addView(p, panelLp(quickPanelSize(), false)); quickPanel = p; Ui.animIn(p); applyDock()
    }

    private fun closeQuick(anim: Boolean = true) {
        val p = quickPanel ?: return
        quickPanel = null
        val fin = { try { wm.removeView(p) } catch (_: Exception) {}; applyDock(); scheduleIdle() }
        if (anim) p.animate().alpha(0f).translationY(30f).setDuration(140).withEndAction { fin() }.start() else fin()
    }
}
