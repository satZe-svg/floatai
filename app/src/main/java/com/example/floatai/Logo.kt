package com.example.floatai

import android.content.Context
import android.graphics.*
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import java.io.File

/** Logo tombol melayang: simbol bawaan, teks/emoji, atau gambar pilihan pengguna. */
object Logo {
    val symbols = listOf("chat", "bot", "bolt", "star", "heart", "sparkle", "mic", "music")
    val symbolNames = listOf("Chat", "Bot", "Petir", "Bintang", "Hati", "Kilau", "Mik", "Musik")
    fun file(c: Context) = File(c.filesDir, "logo.png")

    private fun custom(c: Context): Bitmap? =
        if (Prefs.str(c, "logoKind", "icon") == "image" && file(c).exists()) BitmapFactory.decodeFile(file(c).path) else null

    fun view(c: Context, sizeDp: Number): FrameLayout {
        val fl = FrameLayout(c); val bm = custom(c); val s = sizeDp.toFloat()
        if (bm != null) {
            fl.background = Ui.oval(0, 0x55FFFFFF, Ui.dp(c, 2))
            fl.addView(ImageView(c).apply { setImageBitmap(bm); scaleType = ImageView.ScaleType.CENTER_CROP; Ui.clipOval(this) }, FrameLayout.LayoutParams(-1, -1))
        } else {
            fl.background = Ui.gradOval(c).apply { setStroke(Ui.dp(c, 2), 0x55FFFFFF) }
            if (Prefs.str(c, "logoKind", "icon") == "text") {
                fl.addView(TextView(c).apply {
                    text = Prefs.str(c, "logoText", "AI").ifBlank { "AI" }; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
                    textSize = s * 0.3f; gravity = Gravity.CENTER; maxLines = 1; includeFontPadding = false
                }, FrameLayout.LayoutParams(-1, -1))
            } else {
                val n = Prefs.str(c, "logoIcon", "chat"); val px = Ui.dp(c, s * 0.46f)
                fl.addView(Ui.icon(c, n, s * 0.46f, Color.WHITE), FrameLayout.LayoutParams(px, px, Gravity.CENTER))
            }
        }
        return fl
    }

    /** Versi bitmap (untuk ikon besar notifikasi). */
    fun bitmap(c: Context, px: Int): Bitmap {
        val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888); val cv = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG); val bm = custom(c)
        if (bm != null) {
            p.shader = BitmapShader(Bitmap.createScaledBitmap(bm, px, px, true), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            cv.drawCircle(px / 2f, px / 2f, px / 2f, p); return b
        }
        p.shader = LinearGradient(0f, 0f, px.toFloat(), px.toFloat(), T.a1(c), T.a2(c), Shader.TileMode.CLAMP)
        cv.drawCircle(px / 2f, px / 2f, px / 2f, p); p.shader = null
        if (Prefs.str(c, "logoKind", "icon") == "text") {
            val txt = Prefs.str(c, "logoText", "AI").ifBlank { "AI" }
            p.color = Color.WHITE; p.typeface = Typeface.DEFAULT_BOLD; p.textSize = px * 0.38f; p.textAlign = Paint.Align.CENTER
            val w = p.measureText(txt); if (w > px * 0.8f) p.textSize = p.textSize * px * 0.8f / w
            cv.drawText(txt, px / 2f, px / 2f - (p.descent() + p.ascent()) / 2f, p)
        } else {
            val m = (px * 0.27f).toInt()
            Ico(Prefs.str(c, "logoIcon", "chat"), Color.WHITE).apply { setBounds(m, m, px - m, px - m); draw(cv) }
        }
        return b
    }
}
