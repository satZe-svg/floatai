package com.example.floatai

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.*
import android.view.animation.DecelerateInterpolator
import android.widget.*
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

object T {
    private fun h(v: Long) = v.toInt()
    val bg = h(0xFF0E0F14); val surface = h(0xFF171923); val surface2 = h(0xFF21242F)
    val stroke = h(0x26FFFFFF); val text = h(0xFFECEEF5); val text2 = h(0xFF9AA0B4)
    val danger = h(0xFFFF6B6B); val ok = h(0xFF4ADE80); val glass = h(0xF5141620)
    private val accents = listOf(
        0xFF7C5CFFL to 0xFF4D8DFFL, 0xFF3B82F6L to 0xFF22D3EEL, 0xFF10B981L to 0xFF84CC16L,
        0xFFF97316L to 0xFFF43F5EL, 0xFFEC4899L to 0xFF8B5CF6L)
    val accentNames = listOf("Ungu", "Biru", "Hijau", "Oranye", "Pink")
    private fun idx(c: Context) = Prefs.int(c, "accent", 0).coerceIn(0, accents.size - 1)
    fun a1(c: Context) = accents[idx(c)].first.toInt()
    fun a2(c: Context) = accents[idx(c)].second.toInt()
    fun pair(i: Int): IntArray { val p = accents[i.coerceIn(0, accents.size - 1)]; return intArrayOf(p.first.toInt(), p.second.toInt()) }
    fun surfaceA(c: Context) = (surface and 0xFFFFFF) or ((Prefs.int(c, "cardA", 100).coerceIn(30, 100) * 255 / 100) shl 24)
    fun mix(a: Int, b: Int, t: Float) = Color.rgb(
        (Color.red(a) * t + Color.red(b) * (1 - t)).toInt(), (Color.green(a) * t + Color.green(b) * (1 - t)).toInt(), (Color.blue(a) * t + Color.blue(b) * (1 - t)).toInt())
}

fun LinearLayout.put(v: View, w: Int = -1, h: Int = -2, mt: Int = 0, mb: Int = 0, ml: Int = 0, weight: Float = 0f): View {
    addView(v, LinearLayout.LayoutParams(w, h, weight).apply { topMargin = mt; bottomMargin = mb; leftMargin = ml })
    return v
}

object Ui {
    fun dp(c: Context, v: Number): Int = (v.toFloat() * c.resources.displayMetrics.density + 0.5f).toInt()

    fun rect(c: Context, color: Int, r: Number, stroke: Int = 0): GradientDrawable = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(c, r).toFloat()
        if (stroke != 0) setStroke(maxOf(1, dp(c, 1)), stroke)
    }

    fun grad(c: Context, r: Number = 16): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(T.a1(c), T.a2(c))).apply { cornerRadius = dp(c, r).toFloat() }

    fun gradOval(c: Context): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(T.a1(c), T.a2(c))).apply { shape = GradientDrawable.OVAL }

    fun oval(color: Int, stroke: Int = 0, sw: Int = 2): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL; setColor(color); if (stroke != 0) setStroke(sw, stroke)
    }

    fun press(v: View): View {
        v.setOnTouchListener { x, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> x.animate().scaleX(.93f).scaleY(.93f).setDuration(90).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> x.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
            }
            false
        }
        return v
    }

    fun tv(c: Context, s: CharSequence, sp: Float = 14f, color: Int = T.text, bold: Boolean = false): TextView = TextView(c).apply {
        text = s; textSize = sp; setTextColor(color); if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    fun icon(c: Context, name: String, size: Number, color: Int = T.text): ImageView = ImageView(c).apply {
        setImageDrawable(Ico(name, color)); layoutParams = ViewGroup.LayoutParams(dp(c, size), dp(c, size))
    }

    fun iconBtn(c: Context, name: String, size: Number = 40, tint: Int = T.text, bg: Int = T.surface2, onClick: () -> Unit): FrameLayout {
        val inner = size.toFloat() * 0.46f
        return FrameLayout(c).apply {
            background = oval(bg)
            addView(icon(c, name, inner, tint), FrameLayout.LayoutParams(dp(c, inner), dp(c, inner), Gravity.CENTER))
            layoutParams = LinearLayout.LayoutParams(dp(c, size), dp(c, size))
            setOnClickListener { onClick() }; press(this)
        }
    }

    fun style(btn: View, name: String? = null, tint: Int? = null, bg: Int? = null) {
        val ic = ((btn as ViewGroup).getChildAt(0) as ImageView).drawable as Ico
        if (name != null) ic.name = name
        if (tint != null) ic.color = tint
        if (bg != null) btn.background = oval(bg)
    }

    fun primary(c: Context, label: String, onClick: () -> Unit): TextView = tv(c, label, 15f, Color.WHITE, true).apply {
        gravity = Gravity.CENTER; background = grad(c, 16)
        setPadding(dp(c, 18), dp(c, 14), dp(c, 18), dp(c, 14)); setOnClickListener { onClick() }; press(this)
    }

    fun ghost(c: Context, label: String, color: Int = T.text, onClick: () -> Unit): TextView = tv(c, label, 14f, color, true).apply {
        gravity = Gravity.CENTER; background = rect(c, T.surface2, 16, T.stroke)
        setPadding(dp(c, 16), dp(c, 12), dp(c, 16), dp(c, 12)); setOnClickListener { onClick() }; press(this)
    }

    fun chipStyle(c: Context, t: TextView, sel: Boolean) {
        t.setTextColor(if (sel) Color.WHITE else T.text2)
        t.typeface = if (sel) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        t.background = if (sel) grad(c, 20) else rect(c, T.surface2, 20, T.stroke)
    }

    fun chip(c: Context, label: String, sel: Boolean, size: Float = 13f, vp: Int = 8, onClick: () -> Unit): TextView = tv(c, label, size).apply {
        chipStyle(c, this, sel); setPadding(dp(c, 14), dp(c, vp), dp(c, 14), dp(c, vp))
        setOnClickListener { onClick() }; press(this)
    }

    fun card(c: Context): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL; background = rect(c, T.surfaceA(c), 20, T.stroke)
        setPadding(dp(c, 16), dp(c, 16), dp(c, 16), dp(c, 16))
    }

    fun input(c: Context, hint: String, pw: Boolean = false, multi: Boolean = false): EditText = EditText(c).apply {
        this.hint = hint; setHintTextColor(T.text2); setTextColor(T.text); textSize = 15f
        background = rect(c, T.surface2, 14, T.stroke); setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 12))
        if (multi) { minLines = 3; gravity = Gravity.TOP; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE }
        else { setSingleLine(); if (pw) inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
    }

    fun switchRow(c: Context, title: String, sub: String?, on: Boolean, change: (Boolean) -> Unit): LinearLayout = LinearLayout(c).apply {
        gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(c, 8), 0, dp(c, 8))
        val col = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            addView(tv(c, title, 15f)); if (sub != null) addView(tv(c, sub, 12f, T.text2))
        }
        addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        val checked = intArrayOf(android.R.attr.state_checked)
        addView(Switch(c).apply {
            isChecked = on
            thumbTintList = ColorStateList(arrayOf(checked, intArrayOf()), intArrayOf(T.a1(c), 0xFFB8BCCB.toInt()))
            trackTintList = ColorStateList(arrayOf(checked, intArrayOf()), intArrayOf((T.a1(c) and 0xFFFFFF) or 0x66000000, 0x33FFFFFF))
            setOnCheckedChangeListener { _, b -> change(b) }
        })
    }

    fun sliderRow(c: Context, title: String, min: Int, max: Int, value: Int, unit: String, live: (Int) -> Unit, done: (Int) -> Unit): LinearLayout =
        LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL; setPadding(0, dp(c, 8), 0, dp(c, 8))
            val vt = tv(c, "$value$unit", 14f, T.text2)
            addView(LinearLayout(c).apply { addView(tv(c, title, 15f), LinearLayout.LayoutParams(0, -2, 1f)); addView(vt) })
            addView(SeekBar(c).apply {
                this.max = max; this.min = min; progress = value
                progressTintList = ColorStateList.valueOf(T.a1(c)); thumbTintList = ColorStateList.valueOf(T.a1(c))
                progressBackgroundTintList = ColorStateList.valueOf(T.stroke)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar, p: Int, u: Boolean) { vt.text = "$p$unit"; live(p) }
                    override fun onStartTrackingTouch(s: SeekBar) {}
                    override fun onStopTrackingTouch(s: SeekBar) { done(s.progress) }
                })
            })
        }

    fun clip(v: View, rPx: Float) {
        v.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, o: Outline) { o.setRoundRect(0, 0, view.width, view.height, rPx) }
        }
        v.clipToOutline = true
    }

    fun glass(c: Context): GradientDrawable =
        rect(c, (T.glass and 0xFFFFFF) or ((Prefs.int(c, "panelA", 96).coerceIn(20, 100) * 255 / 100) shl 24), 26, T.stroke)

    fun clipOval(v: View) {
        v.outlineProvider = object : ViewOutlineProvider() { override fun getOutline(view: View, o: Outline) { o.setOval(0, 0, view.width, view.height) } }
        v.clipToOutline = true
    }

    fun choice(c: Context, labels: List<String>, current: Int, size: Float = 13f, vp: Int = 8, onPick: (Int) -> Unit): HorizontalScrollView {
        val row = LinearLayout(c); val views = ArrayList<TextView>()
        labels.forEachIndexed { i, t ->
            val ch = chip(c, t, i == current, size, vp) { views.forEachIndexed { j, v -> chipStyle(c, v, j == i) }; onPick(i) }
            views.add(ch); row.addView(ch, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = if (i == 0) 0 else dp(c, 6) })
        }
        return HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; addView(row) }
    }

    fun animIn(v: View) {
        v.alpha = 0f; v.scaleX = .94f; v.scaleY = .94f; v.translationY = 40f
        v.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).setDuration(200).setInterpolator(DecelerateInterpolator()).start()
    }
}

class Ico(n: String, col: Int) : Drawable() {
    var name = n
        set(v) { field = v; invalidateSelf() }
    var color = col
        set(v) { field = v; invalidateSelf() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; strokeWidth = 2f }
    override fun getIntrinsicWidth() = 96
    override fun getIntrinsicHeight() = 96

    override fun draw(c: Canvas) {
        val b = bounds; val s = b.width() / 24f
        c.save(); c.translate(b.left.toFloat(), b.top.toFloat()); c.scale(s, s)
        p.color = color; p.style = Paint.Style.STROKE
        fun l(x1: Float, y1: Float, x2: Float, y2: Float) = c.drawLine(x1, y1, x2, y2, p)
        fun pl(vararg q: Float) { var i = 0; while (i + 3 < q.size) { l(q[i], q[i + 1], q[i + 2], q[i + 3]); i += 2 } }
        fun fill(block: () -> Unit) { p.style = Paint.Style.FILL; block(); p.style = Paint.Style.STROKE }
        fun spk() {
            val pa = Path().apply { moveTo(4f, 9f); lineTo(8f, 9f); lineTo(12f, 5f); lineTo(12f, 19f); lineTo(8f, 15f); lineTo(4f, 15f); close() }
            c.drawPath(pa, p)
        }
        when (name) {
            "close" -> { l(6f, 6f, 18f, 18f); l(18f, 6f, 6f, 18f) }
            "send" -> { l(12f, 19f, 12f, 5f); pl(6f, 11f, 12f, 5f, 18f, 11f) }
            "mic" -> { c.drawRoundRect(9f, 3f, 15f, 13f, 3f, 3f, p); c.drawArc(RectF(6f, 5f, 18f, 17f), 0f, 180f, false, p); l(12f, 17f, 12f, 21f); l(9f, 21f, 15f, 21f) }
            "camera" -> { c.drawRoundRect(3f, 7f, 21f, 19f, 3f, 3f, p); c.drawCircle(12f, 13f, 3.2f, p); l(9f, 5f, 15f, 5f) }
            "crop" -> { pl(6f, 3f, 6f, 18f, 21f, 18f); pl(3f, 6f, 18f, 6f, 18f, 21f) }
            "copy" -> { c.drawRoundRect(9f, 9f, 20f, 20f, 2f, 2f, p); pl(5f, 15f, 4f, 15f, 4f, 4f, 15f, 4f, 15f, 5f) }
            "share" -> { c.drawCircle(18f, 5f, 2.5f, p); c.drawCircle(6f, 12f, 2.5f, p); c.drawCircle(18f, 19f, 2.5f, p); l(8.2f, 10.7f, 15.8f, 6.3f); l(8.2f, 13.3f, 15.8f, 17.7f) }
            "code" -> { pl(8f, 8f, 4f, 12f, 8f, 16f); pl(16f, 8f, 20f, 12f, 16f, 16f); l(14f, 6f, 10f, 18f) }
            "refresh" -> { c.drawArc(RectF(5f, 5f, 19f, 19f), -60f, 290f, false, p); pl(15f, 3f, 19f, 5f, 17f, 9f) }
            "pin" -> { l(12f, 17f, 12f, 21f); pl(7f, 14f, 17f, 14f, 15f, 9f, 16f, 5f, 8f, 5f, 9f, 9f, 7f, 14f) }
            "trash" -> { l(5f, 7f, 19f, 7f); c.drawRoundRect(7f, 7f, 17f, 20f, 2f, 2f, p); l(10f, 11f, 10f, 16f); l(14f, 11f, 14f, 16f); l(10f, 4f, 14f, 4f) }
            "speaker" -> { spk(); c.drawArc(RectF(7f, 7f, 17f, 17f), -50f, 100f, false, p); c.drawArc(RectF(3f, 3f, 21f, 21f), -50f, 100f, false, p) }
            "speaker_off" -> { spk(); l(16f, 9f, 21f, 15f); l(21f, 9f, 16f, 15f) }
            "gear" -> {
                c.drawCircle(12f, 12f, 3f, p); c.drawCircle(12f, 12f, 6.5f, p)
                for (i in 0 until 8) { val a = i * PI / 4; l(12f + 8.5f * cos(a).toFloat(), 12f + 8.5f * sin(a).toFloat(), 12f + 10.5f * cos(a).toFloat(), 12f + 10.5f * sin(a).toFloat()) }
            }
            "hide" -> { c.drawOval(RectF(3f, 7.5f, 21f, 16.5f), p); c.drawCircle(12f, 12f, 2.5f, p); l(5f, 19f, 19f, 5f) }
            "stop" -> fill { c.drawRoundRect(7f, 7f, 17f, 17f, 2f, 2f, p) }
            "chat" -> { c.drawRoundRect(4f, 5f, 20f, 16f, 4f, 4f, p); pl(8f, 16f, 8f, 20f, 12f, 16f) }
            "plus" -> { l(12f, 5f, 12f, 19f); l(5f, 12f, 19f, 12f) }
            "music" -> { l(10f, 17f, 10f, 6f); l(10f, 6f, 18f, 4f); l(18f, 4f, 18f, 15f); fill { c.drawCircle(7.5f, 17.5f, 2.5f, p); c.drawCircle(15.5f, 15.5f, 2.5f, p) } }
            "home" -> { pl(4f, 11f, 12f, 4f, 20f, 11f); pl(6f, 10f, 6f, 20f, 18f, 20f, 18f, 10f) }
            "bot" -> { c.drawRoundRect(5f, 8f, 19f, 19f, 4f, 4f, p); fill { c.drawCircle(9.5f, 13.5f, 1.3f, p); c.drawCircle(14.5f, 13.5f, 1.3f, p) }; l(12f, 8f, 12f, 4f); l(2.5f, 12f, 5f, 12f); l(19f, 12f, 21.5f, 12f) }
            "play" -> fill { c.drawPath(Path().apply { moveTo(8f, 5f); lineTo(19f, 12f); lineTo(8f, 19f); close() }, p) }
            "back" -> { pl(15f, 5f, 8f, 12f, 15f, 19f); l(8f, 12f, 20f, 12f) }
            "user" -> { c.drawCircle(12f, 8f, 4f, p); c.drawArc(RectF(5f, 14f, 19f, 28f), 180f, 180f, false, p) }
            "bolt" -> pl(13f, 2f, 5f, 13f, 11f, 13f, 10f, 22f, 19f, 10f, 13f, 10f, 13f, 2f)
            "star" -> pl(12f, 3f, 14.35f, 9.26f, 21.03f, 9.56f, 15.8f, 13.74f, 17.58f, 20.19f, 12f, 16.5f, 6.42f, 20.19f, 8.2f, 13.74f, 2.97f, 9.56f, 9.65f, 9.26f, 12f, 3f)
            "heart" -> c.drawPath(Path().apply { moveTo(12f, 20f); cubicTo(3f, 13.5f, 4f, 6f, 8.5f, 6f); cubicTo(10.5f, 6f, 11.5f, 7f, 12f, 8.5f); cubicTo(12.5f, 7f, 13.5f, 6f, 15.5f, 6f); cubicTo(20f, 6f, 21f, 13.5f, 12f, 20f); close() }, p)
            "sparkle" -> pl(12f, 3f, 14f, 10f, 21f, 12f, 14f, 14f, 12f, 21f, 10f, 14f, 3f, 12f, 10f, 10f, 12f, 3f)
            "up" -> pl(6f, 15f, 12f, 9f, 18f, 15f)
            "down" -> pl(6f, 9f, 12f, 15f, 18f, 9f)
            "image" -> { c.drawRoundRect(3f, 5f, 21f, 19f, 3f, 3f, p); c.drawCircle(8.5f, 10f, 1.6f, p); pl(3.5f, 17f, 9f, 12f, 13f, 16f, 16f, 13f, 20.5f, 17.5f) }
            "grid" -> { c.drawRoundRect(4f, 4f, 10f, 10f, 1.5f, 1.5f, p); c.drawRoundRect(14f, 4f, 20f, 10f, 1.5f, 1.5f, p); c.drawRoundRect(4f, 14f, 10f, 20f, 1.5f, 1.5f, p); c.drawRoundRect(14f, 14f, 20f, 20f, 1.5f, 1.5f, p) }
            "edit" -> { pl(5f, 19f, 5f, 15f, 15f, 5f, 19f, 9f, 9f, 19f, 5f, 19f) }
        }
        c.restore()
    }

    override fun setAlpha(a: Int) {}
    override fun setColorFilter(f: ColorFilter?) {}
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
