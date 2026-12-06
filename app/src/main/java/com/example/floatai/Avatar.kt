package com.example.floatai

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.ImageView
import java.io.File
import kotlin.math.max

/**
 * Tampilan avatar karakter. Status: "idle" (standby), "talk" (berbicara), "think", "listen".
 * Untuk "talk" boleh disertai emosi (happy/sad/angry/surprised): gambar emosi dipakai bila ada + animasi ekspresi mikro.
 */
class Avatar(private val ctx: Context) {
    val view = ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
    private val h = Handler(Looper.getMainLooper())
    private var bm: Map<String, List<Bitmap>> = emptyMap()
    private var gen = 0
    private var ready = false
    private var want = "idle"; private var wantEmo: String? = null
    private var applied = ""
    private var cur: List<Bitmap> = emptyList()
    private var idx = 0; private var flip = false
    private var breathe: ObjectAnimator? = null
    private val tick = Runnable { step() }

    fun load(ch: Chara?, done: (() -> Unit)? = null) {
        val g = ++gen
        h.removeCallbacks(tick); ready = false; applied = ""
        if (ch == null) { bm = emptyMap(); ready = true; applyState(); done?.invoke(); return }
        Thread {
            val map = HashMap<String, List<Bitmap>>(); var total = 0
            for (s in Chars.STATES) {
                val l = ArrayList<Bitmap>()
                for (f in Chars.files(ctx, ch, s).take(Chars.MAX)) { if (total >= 48) break; decode(f)?.let { l.add(it); total++ } }
                if (l.isNotEmpty()) map[s] = l
            }
            h.post { if (g == gen) { bm = map; ready = true; applyState(); startBreathing(); done?.invoke() } }
        }.start()
    }

    private fun decode(f: File): Bitmap? = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        var ss = 1
        while (max(o.outWidth, o.outHeight) / (ss * 2) >= 420) ss *= 2
        var b = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = ss })
        if (b != null && max(b.width, b.height) > 480) {
            val sc = 480f / max(b.width, b.height)
            b = Bitmap.createScaledBitmap(b, (b.width * sc).toInt().coerceAtLeast(1), (b.height * sc).toInt().coerceAtLeast(1), true)
        }
        b
    } catch (_: Throwable) { null }

    fun setState(s: String, emotion: String? = null) {
        want = s; wantEmo = emotion
        if (ready) applyState()
    }

    private fun frames(): List<Bitmap> {
        fun g(k: String) = bm[k].orEmpty()
        val l = when (want) {
            "talk" -> g(wantEmo ?: "").ifEmpty { g("talk") }
            "think" -> g("think")
            "listen" -> g("listen")
            else -> g("idle")
        }
        return l.ifEmpty { g("idle") }.ifEmpty { g("talk") }.ifEmpty { bm.values.firstOrNull().orEmpty() }
    }

    private fun applyState() {
        val key = want + "/" + (wantEmo ?: "")
        if (ready && key == applied) return
        applied = key; cur = frames(); idx = 0
        show(cur.firstOrNull())
        view.animate().cancel()
        view.scaleX = 1f; view.scaleY = 1f; view.rotation = 0f; flip = false
        if (want == "talk" && wantEmo != null) playEmotionGesture(wantEmo!!)
        schedule()
    }

    private fun playEmotionGesture(emo: String) {
        when (emo) {
            "happy" -> {
                view.animate().scaleX(1.06f).scaleY(1.06f).setDuration(180).withEndAction {
                    view.animate().scaleX(1f).scaleY(1f).setDuration(220).start()
                }.start()
            }
            "surprised" -> {
                view.animate().scaleX(1.1f).scaleY(1.1f).setDuration(140).withEndAction {
                    view.animate().scaleX(1f).scaleY(1f).setDuration(260).start()
                }.start()
            }
            "angry" -> {
                view.animate().rotation(-3.5f).setDuration(70).withEndAction {
                    view.animate().rotation(3.5f).setDuration(70).withEndAction {
                        view.animate().rotation(0f).setDuration(90).start()
                    }.start()
                }.start()
            }
            "sad" -> {
                view.animate().rotation(2.5f).scaleY(0.97f).setDuration(320).withEndAction {
                    view.animate().rotation(0f).scaleY(1f).setDuration(320).start()
                }.start()
            }
        }
    }

    private fun show(b: Bitmap?) {
        if (b == null) view.setImageDrawable(Ico("bot", T.text2)) else view.setImageBitmap(b)
    }

    private fun delayMs(): Long = when (want) {
        "talk" -> Prefs.int(ctx, "avFrameMs", 200).toLong()
        "idle" -> Prefs.int(ctx, "avIdleSec", 5) * 1000L
        else -> 700L
    }

    private fun schedule() {
        h.removeCallbacks(tick)
        if (ready && (want == "talk" || cur.size > 1)) h.postDelayed(tick, delayMs())
    }

    private fun step() {
        if (!ready) return
        val l = cur
        if (l.size > 1) {
            if (want == "idle") { var n = idx; while (n == idx) n = (Math.random() * l.size).toInt().coerceAtMost(l.size - 1); idx = n }
            else idx = (idx + 1) % l.size
            show(l[idx])
        }
        if (want == "talk" && Prefs.bool(ctx, "avBounce", true)) {
            flip = !flip; view.pivotX = view.width / 2f; view.pivotY = view.height.toFloat()
            view.animate().scaleY(if (flip) 1.028f else 1f).setDuration(delayMs() / 2).start()
        }
        schedule()
    }

    private fun startBreathing() {
        if (!Prefs.bool(ctx, "avBreathe", true) || breathe != null) return
        breathe = ObjectAnimator.ofFloat(view, "translationY", 0f, -Ui.dp(ctx, 3).toFloat()).apply {
            duration = 2600; repeatMode = ValueAnimator.REVERSE; repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator(); start()
        }
    }

    fun release() {
        gen++; ready = false; h.removeCallbacks(tick)
        breathe?.cancel(); breathe = null
        view.animate().cancel(); view.translationY = 0f; view.scaleX = 1f; view.scaleY = 1f; view.rotation = 0f
        view.setImageDrawable(null); bm = emptyMap(); cur = emptyList()
    }
}
