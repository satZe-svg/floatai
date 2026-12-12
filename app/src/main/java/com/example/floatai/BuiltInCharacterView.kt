package com.example.floatai

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.sin

enum class BuiltInCharId(val label: String, val tag: String) {
    YUKI("Yuki", "SMP • Tsundere Imut"),
    KYOU("Kyou", "Kuliah • Oneesan Lembut"),
    CHISA("Chisa", "Anak-anak • Ceria & Penasaran")
}

class BuiltInCharacterView(context: Context) : View(context) {

    var charId: BuiltInCharId = BuiltInCharId.YUKI
        set(value) {
            field = value
            invalidate()
        }

    // "idle", "listen", "think", "talk"
    var moodState: String = "idle"
        set(value) {
            field = value
            invalidate()
        }

    private var phase = 0f
    private val animator = ValueAnimator.ofFloat(0f, (Math.PI * 2).toFloat()).apply {
        duration = 2200L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            phase = it.animatedValue as Float
            invalidate()
        }
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!animator.isStarted) animator.start()
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val breath = sin(phase.toDouble()).toFloat()
        val sway = sin((phase * 0.5).toDouble()).toFloat()

        val headRatio = when (charId) {
            BuiltInCharId.YUKI -> 0.24f
            BuiltInCharId.KYOU -> 0.20f
            BuiltInCharId.CHISA -> 0.27f
        }
        val torsoRatio = when (charId) {
            BuiltInCharId.YUKI -> 0.25f
            BuiltInCharId.KYOU -> 0.29f
            BuiltInCharId.CHISA -> 0.22f
        }
        val legRatio = 1f - headRatio - torsoRatio - 0.08f

        val cx = w * 0.5f + sway * (w * 0.02f)
        val topPad = h * 0.05f
        val headR = minOf(w * 0.24f, h * headRatio * 0.52f)
        val headCy = topPad + headR + breath * 1.5f

        val neckTop = headCy + headR * 0.85f
        val torsoTop = neckTop + h * 0.025f
        val torsoH = h * torsoRatio
        val torsoW = headR * when (charId) {
            BuiltInCharId.YUKI -> 1.15f
            BuiltInCharId.KYOU -> 1.28f
            BuiltInCharId.CHISA -> 1.18f
        }
        val hipY = torsoTop + torsoH
        val legH = maxOf(h * 0.16f, h * legRatio)

        val (hairMain, hairDark, outfitMain, outfitAccent, skinColor) = when (charId) {
            BuiltInCharId.YUKI -> Palette(
                hairMain = Color.parseColor("#6C7AE0"),
                hairDark = Color.parseColor("#4752B8"),
                outfitMain = Color.parseColor("#2B304A"),
                outfitAccent = Color.parseColor("#FF6B9D"),
                skinColor = Color.parseColor("#FFE2D1")
            )
            BuiltInCharId.KYOU -> Palette(
                hairMain = Color.parseColor("#5A3E7A"),
                hairDark = Color.parseColor("#3B2554"),
                outfitMain = Color.parseColor("#F4EFEA"),
                outfitAccent = Color.parseColor("#9B6BDF"),
                skinColor = Color.parseColor("#FFE5D6")
            )
            BuiltInCharId.CHISA -> Palette(
                hairMain = Color.parseColor("#FFA94D"),
                hairDark = Color.parseColor("#E07A1F"),
                outfitMain = Color.parseColor("#4ECDC4"),
                outfitAccent = Color.parseColor("#FFE66D"),
                skinColor = Color.parseColor("#FFE4D4")
            )
        }

        // 1. Rambut belakang / twintail / sanggul
        paint.style = Paint.Style.FILL
        paint.color = hairDark
        when (charId) {
            BuiltInCharId.YUKI -> {
                val tailWave = breath * 4f
                canvas.drawRoundRect(cx - headR * 1.65f, headCy - headR * 0.2f + tailWave, cx - headR * 0.7f, headCy + headR * 1.45f, 18f, 18f, paint)
                canvas.drawRoundRect(cx + headR * 0.7f, headCy - headR * 0.2f - tailWave, cx + headR * 1.65f, headCy + headR * 1.45f, 18f, 18f, paint)
            }
            BuiltInCharId.KYOU -> {
                canvas.drawRoundRect(cx - headR * 1.25f, headCy - headR * 0.4f, cx + headR * 1.25f, hipY + torsoH * 0.35f, 28f, 28f, paint)
            }
            BuiltInCharId.CHISA -> {
                val bounce = breath * 3f
                canvas.drawCircle(cx - headR * 1.05f, headCy - headR * 0.85f + bounce, headR * 0.42f, paint)
                canvas.drawCircle(cx + headR * 1.05f, headCy - headR * 0.85f - bounce, headR * 0.42f, paint)
            }
        }

        // 2. Kaki berdiri idle
        strokePaint.color = skinColor
        strokePaint.strokeWidth = maxOf(6f, torsoW * 0.22f)
        val leftFootX = cx - torsoW * 0.26f + breath * 1.5f
        val rightFootX = cx + torsoW * 0.26f - breath * 1.5f
        val footY = hipY + legH
        canvas.drawLine(cx - torsoW * 0.24f, hipY, leftFootX, footY, strokePaint)
        canvas.drawLine(cx + torsoW * 0.24f, hipY, rightFootX, footY, strokePaint)

        // Sepatu
        paint.color = outfitAccent
        canvas.drawRoundRect(leftFootX - torsoW * 0.16f, footY - 4f, leftFootX + torsoW * 0.16f, footY + 8f, 6f, 6f, paint)
        canvas.drawRoundRect(rightFootX - torsoW * 0.16f, footY - 4f, rightFootX + torsoW * 0.16f, footY + 8f, 6f, 6f, paint)

        // 3. Badan & pakaian sesuai sifat
        paint.color = outfitMain
        canvas.drawRoundRect(RectF(cx - torsoW * 0.5f, torsoTop, cx + torsoW * 0.5f, hipY), torsoW * 0.28f, torsoW * 0.28f, paint)

        paint.color = outfitAccent
        when (charId) {
            BuiltInCharId.YUKI -> {
                canvas.drawRect(cx - torsoW * 0.48f, hipY - torsoH * 0.28f, cx + torsoW * 0.48f, hipY, paint)
                canvas.drawCircle(cx, torsoTop + torsoH * 0.18f, torsoW * 0.11f, paint)
            }
            BuiltInCharId.KYOU -> {
                canvas.drawRoundRect(cx - torsoW * 0.55f, torsoTop, cx + torsoW * 0.55f, torsoTop + torsoH * 0.45f, 14f, 14f, paint)
            }
            BuiltInCharId.CHISA -> {
                canvas.drawRoundRect(cx - torsoW * 0.34f, torsoTop + torsoH * 0.2f, cx + torsoW * 0.34f, hipY, 10f, 10f, paint)
            }
        }

        // 4. Lengan
        strokePaint.color = skinColor
        strokePaint.strokeWidth = maxOf(5f, torsoW * 0.18f)
        val armSwing = breath * 3.5f
        val lShoulderX = cx - torsoW * 0.48f
        val lShoulderY = torsoTop + torsoH * 0.16f
        val lHandX = lShoulderX - torsoW * 0.14f + armSwing * 0.5f
        val lHandY = hipY + torsoH * 0.15f + armSwing
        canvas.drawLine(lShoulderX, lShoulderY, lHandX, lHandY, strokePaint)

        val rShoulderX = cx + torsoW * 0.48f
        val rShoulderY = torsoTop + torsoH * 0.16f
        if (moodState == "think") {
            canvas.drawLine(rShoulderX, rShoulderY, cx + headR * 0.55f, headCy + headR * 0.72f, strokePaint)
        } else {
            val rHandX = rShoulderX + torsoW * 0.14f - armSwing * 0.5f
            val rHandY = hipY + torsoH * 0.15f - armSwing
            canvas.drawLine(rShoulderX, rShoulderY, rHandX, rHandY, strokePaint)
        }

        // 5. Kepala & ekspresi ("idle", "listen", "think", "talk")
        paint.color = skinColor
        canvas.drawCircle(cx, headCy, headR, paint)

        paint.color = hairMain
        canvas.drawArc(
            RectF(cx - headR * 1.03f, headCy - headR * 1.05f, cx + headR * 1.03f, headCy - headR * 0.05f),
            175f, 190f, true, paint
        )

        val eyeY = headCy + headR * 0.06f
        val eyeOffsetX = headR * 0.36f
        strokePaint.color = Color.parseColor("#23263A")
        strokePaint.strokeWidth = maxOf(2.5f, headR * 0.07f)
        paint.color = Color.parseColor("#23263A")

        when (moodState) {
            "listen" -> {
                canvas.drawCircle(cx - eyeOffsetX, eyeY, headR * 0.11f, paint)
                canvas.drawCircle(cx + eyeOffsetX, eyeY, headR * 0.11f, paint)
            }
            "think" -> {
                canvas.drawCircle(cx - eyeOffsetX, eyeY - headR * 0.06f, headR * 0.10f, paint)
                canvas.drawCircle(cx + eyeOffsetX, eyeY - headR * 0.06f, headR * 0.10f, paint)
            }
            "talk" -> {
                val eyeScale = if (sin(phase * 3.0) > 0.0) 1.15f else 0.95f
                canvas.drawCircle(cx - eyeOffsetX, eyeY, headR * 0.11f * eyeScale, paint)
                canvas.drawCircle(cx + eyeOffsetX, eyeY, headR * 0.11f * eyeScale, paint)
            }
            else -> {
                when (charId) {
                    BuiltInCharId.KYOU -> {
                        canvas.drawArc(RectF(cx - eyeOffsetX - headR * 0.12f, eyeY - headR * 0.08f, cx - eyeOffsetX + headR * 0.12f, eyeY + headR * 0.08f), 10f, 160f, false, strokePaint)
                        canvas.drawArc(RectF(cx + eyeOffsetX - headR * 0.12f, eyeY - headR * 0.08f, cx + eyeOffsetX + headR * 0.12f, eyeY + headR * 0.08f), 10f, 160f, false, strokePaint)
                    }
                    BuiltInCharId.CHISA -> {
                        canvas.drawCircle(cx - eyeOffsetX, eyeY, headR * 0.12f, paint)
                        canvas.drawCircle(cx + eyeOffsetX, eyeY, headR * 0.12f, paint)
                    }
                    BuiltInCharId.YUKI -> {
                        canvas.drawCircle(cx - eyeOffsetX, eyeY, headR * 0.10f, paint)
                        canvas.drawCircle(cx + eyeOffsetX, eyeY, headR * 0.10f, paint)
                    }
                }
            }
        }

        val mouthY = headCy + headR * 0.44f
        strokePaint.color = Color.parseColor("#C95B6B")
        strokePaint.strokeWidth = maxOf(2.2f, headR * 0.06f)
        if (moodState == "talk") {
            val openH = (headR * 0.16f * (0.5f + 0.5f * sin(phase * 7.0).toFloat())).coerceAtLeast(2f)
            paint.color = Color.parseColor("#E06D7E")
            canvas.drawOval(RectF(cx - headR * 0.12f, mouthY - openH * 0.5f, cx + headR * 0.12f, mouthY + openH * 0.5f), paint)
        } else {
            when (charId) {
                BuiltInCharId.YUKI -> {
                    canvas.drawArc(RectF(cx - headR * 0.12f, mouthY - headR * 0.04f, cx + headR * 0.12f, mouthY + headR * 0.08f), 195f, 150f, false, strokePaint)
                }
                BuiltInCharId.KYOU -> {
                    canvas.drawArc(RectF(cx - headR * 0.14f, mouthY - headR * 0.08f, cx + headR * 0.14f, mouthY + headR * 0.06f), 15f, 150f, false, strokePaint)
                }
                BuiltInCharId.CHISA -> {
                    canvas.drawArc(RectF(cx - headR * 0.16f, mouthY - headR * 0.10f, cx + headR * 0.16f, mouthY + headR * 0.08f), 10f, 160f, false, strokePaint)
                }
            }
        }
    }

    private data class Palette(
        val hairMain: Int,
        val hairDark: Int,
        val outfitMain: Int,
        val outfitAccent: Int,
        val skinColor: Int
    )
}
