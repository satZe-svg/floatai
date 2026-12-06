package com.example.floatai

import android.content.Context
import android.graphics.*
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import kotlin.math.max
import kotlin.math.min

/**
 * Overlay pemilih area layar (Crop Screenshot) agar pengguna bisa menyorot bagian layar tertentu saja.
 */
class CropOverlay(
    c: Context,
    private val fullBmp: Bitmap,
    private val onDone: (Bitmap) -> Unit,
    private val onCancel: () -> Unit
) : FrameLayout(c) {

    private val sel = RectF()
    private var dragging = false
    private var sx = 0f; private var sy = 0f
    private val dimPaint = Paint().apply { color = 0x99000000.toInt() }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = T.a1(c); style = Paint.Style.STROKE; strokeWidth = Ui.dp(c, 2.5f).toFloat()
    }
    private val cornerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; style = Paint.Style.FILL
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textSize = Ui.dp(c, 14).toFloat(); textAlign = Paint.Align.CENTER
        setShadowLayer(6f, 0f, 2f, Color.BLACK)
    }

    private val canvasView = object : View(c) {
        override fun onDraw(cv: Canvas) {
            cv.drawBitmap(fullBmp, null, Rect(0, 0, width, height), null)
            if (sel.width() > 10f && sel.height() > 10f) {
                // Gelapkan area di luar kotak pilihan
                cv.drawRect(0f, 0f, width.toFloat(), sel.top, dimPaint)
                cv.drawRect(0f, sel.bottom, width.toFloat(), height.toFloat(), dimPaint)
                cv.drawRect(0f, sel.top, sel.left, sel.bottom, dimPaint)
                cv.drawRect(sel.right, sel.top, width.toFloat(), sel.bottom, dimPaint)
                cv.drawRect(sel, borderPaint)
                val r = Ui.dp(c, 5).toFloat()
                cv.drawCircle(sel.left, sel.top, r, cornerPaint)
                cv.drawCircle(sel.right, sel.top, r, cornerPaint)
                cv.drawCircle(sel.left, sel.bottom, r, cornerPaint)
                cv.drawCircle(sel.right, sel.bottom, r, cornerPaint)
            } else {
                cv.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dimPaint)
                cv.drawText("Seret jari untuk memilih area layar", width / 2f, height * 0.45f, hintPaint)
            }
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    sx = e.x.coerceIn(0f, width.toFloat())
                    sy = e.y.coerceIn(0f, height.toFloat())
                    sel.set(sx, sy, sx, sy)
                    dragging = true
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_MOVE -> if (dragging) {
                    val cx = e.x.coerceIn(0f, width.toFloat())
                    val cy = e.y.coerceIn(0f, height.toFloat())
                    sel.set(min(sx, cx), min(sy, cy), max(sx, cx), max(sy, cy))
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragging = false
                    invalidate()
                    return true
                }
            }
            return super.onTouchEvent(e)
        }
    }

    init {
        addView(canvasView, LayoutParams(-1, -1))
        val bar = LinearLayout(c).apply {
            gravity = Gravity.CENTER
            background = Ui.rect(c, T.glass, 24, T.stroke)
            setPadding(Ui.dp(c, 12), Ui.dp(c, 8), Ui.dp(c, 12), Ui.dp(c, 8))
        }
        bar.addView(Ui.ghost(c, "Batal", T.danger) {
            if (!fullBmp.isRecycled) fullBmp.recycle()
            onCancel()
        })
        bar.addView(Ui.ghost(c, "Layar Penuh") {
            onDone(fullBmp)
        }, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = Ui.dp(c, 8) })
        bar.addView(Ui.primary(c, "Potong & Kirim") {
            val vw = canvasView.width.coerceAtLeast(1)
            val vh = canvasView.height.coerceAtLeast(1)
            if (sel.width() < 24f || sel.height() < 24f) {
                onDone(fullBmp)
            } else {
                val scaleX = fullBmp.width.toFloat() / vw
                val scaleY = fullBmp.height.toFloat() / vh
                val x = (sel.left * scaleX).toInt().coerceIn(0, fullBmp.width - 2)
                val y = (sel.top * scaleY).toInt().coerceIn(0, fullBmp.height - 2)
                val w = (sel.width() * scaleX).toInt().coerceIn(2, fullBmp.width - x)
                val h = (sel.height() * scaleY).toInt().coerceIn(2, fullBmp.height - y)
                val cropped = Bitmap.createBitmap(fullBmp, x, y, w, h)
                if (cropped !== fullBmp && !fullBmp.isRecycled) fullBmp.recycle()
                onDone(cropped)
            }
        }, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = Ui.dp(c, 8) })

        addView(bar, LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = Ui.dp(c, 28)
        })
    }
}
