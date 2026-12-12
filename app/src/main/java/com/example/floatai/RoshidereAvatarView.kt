package com.example.floatai

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.sin

enum class RoshidereChar(
    val charName: String,
    val roleDesc: String,
    val localTapLines: List<String>
) {
    YUKI(
        charName = "Yuki",
        roleDesc = "Manja & Jail",
        localTapLines = listOf(
            "Hehe~ kena deh! Jangan lengah ya~",
            "Eeeh? Manja dikit boleh dong, Kakak~",
            "Aku jail cuma ke kamu aja kok, hehe!"
        )
    ),
    MASHA(
        charName = "Masha",
        roleDesc = "Keibuan & Hangat",
        localTapLines = listOf(
            "Pelan-pelan ya, jangan sampai kecapekan~",
            "Fufu... sini, aku temani sambil santai.",
            "Sudah minum air putih belum hari ini?"
        )
    ),
    ALYA(
        charName = "Alya",
        roleDesc = "Tsundere",
        localTapLines = listOf(
            "J-jangan sentuh sembarangan! Bukan berarti aku senang!",
            "Baka... aku bantu karena kebetulan aja kok!",
            "Hmph! Fokus ke layar, jangan melamun!"
        )
    )
}

class RoshidereAvatarView(context: Context) : View(context) {

    var character: RoshidereChar = RoshidereChar.ALYA
        set(value) {
            field = value
            invalidate()
        }

    var moodState: String = "idle"
        set(value) {
            field = value
            invalidate()
        }

    var onCharacterTap: ((String) -> Unit)? = null

    private var phase = 0f
    private val animator = ValueAnimator.ofFloat(0f, (Math.PI * 2).toFloat()).apply {
        duration = 2400L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            phase = it.animatedValue as Float
            invalidate()
        }
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    init {
        isClickable = true
        setOnClickListener {
            val line = character.localTapLines.random()
            moodState = "talk"
            postDelayed({
                if (moodState == "talk") moodState = "idle"
            }, 2200L)
            onCharacterTap?.invoke(line)
        }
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

        val (hairBack, hairFront, blazerColor, ribbonOrAccent, stockingColor, eyeColor) = when (character) {
            RoshidereChar.YUKI -> CharPalette(
                hairBack = Color.parseColor("#47424D"),
                hairFront = Color.parseColor("#5C5663"),
                blazerColor = Color.parseColor("#CFC8C2"),
                ribbonOrAccent = Color.parseColor("#B8334A"),
                stockingColor = Color.parseColor("#3B3942"),
                eyeColor = Color.parseColor("#6E5849")
            )
            RoshidereChar.MASHA -> CharPalette(
                hairBack = Color.parseColor("#9C775C"),
                hairFront = Color.parseColor("#B88F72"),
                blazerColor = Color.parseColor("#D4CDC7"),
                ribbonOrAccent = Color.parseColor("#1D8A78"),
                stockingColor = Color.parseColor("#2E2C33"),
                eyeColor = Color.parseColor("#8C583A")
            )
            RoshidereChar.ALYA -> CharPalette(
                hairBack = Color.parseColor("#C8CEDB"),
                hairFront = Color.parseColor("#DCE2EE"),
                blazerColor = Color.parseColor("#D6D0CA"),
                ribbonOrAccent = Color.parseColor("#C22B46"),
                stockingColor = Color.parseColor("#F5F6FA"),
                eyeColor = Color.parseColor("#3A8DDE")
            )
        }

        val skin = Color.parseColor("#FFE4D6")
        val outline = Color.parseColor("#2C2733")
        val cx = w * 0.5f + sway * (w * 0.015f)
        val topMargin = h * 0.05f

        val headR = minOf(w * 0.25f, h * 0.12f)
        val headCy = topMargin + headR + breath * 1.4f
        val torsoTop = headCy + headR * 1.05f
        val torsoH = h * 0.23f
        val torsoW = headR * 1.15f
        val hipY = torsoTop + torsoH
        val legH = maxOf(h * 0.28f, h - hipY - h * 0.06f)

        fillPaint.color = hairBack
        linePaint.color = outline
        linePaint.strokeWidth = maxOf(2.2f, headR * 0.065f)
        val hairRect = RectF(
            cx - headR * 1.25f + breath * 1.5f,
            headCy - headR * 0.5f,
            cx + headR * 1.25f - breath * 1.5f,
            hipY + torsoH * 0.55f
        )
        canvas.drawRoundRect(hairRect, headR * 0.65f, headR * 0.65f, fillPaint)
        canvas.drawRoundRect(hairRect, headR * 0.65f, headR * 0.65f, linePaint)

        val leftX = cx - torsoW * 0.24f + breath * 1.2f
        val rightX = cx + torsoW * 0.24f - breath * 1.2f
        val footY = hipY + legH

        linePaint.color = skin
        linePaint.strokeWidth = maxOf(7f, torsoW * 0.21f)
        canvas.drawLine(cx - torsoW * 0.22f, hipY, leftX, footY, linePaint)
        canvas.drawLine(cx + torsoW * 0.22f, hipY, rightX, footY, linePaint)

        linePaint.color = stockingColor
        linePaint.strokeWidth = maxOf(7.2f, torsoW * 0.22f)
        val sockTopY = hipY + legH * 0.22f
        val sockBotY = footY - legH * 0.14f
        canvas.drawLine(leftX, sockTopY, leftX, sockBotY, linePaint)
        canvas.drawLine(rightX, sockTopY, rightX, sockBotY, linePaint)

        fillPaint.color = Color.parseColor("#3B2828")
        canvas.drawRoundRect(leftX - torsoW * 0.14f, footY - 4f, leftX + torsoW * 0.16f, footY + 7f, 6f, 6f, fillPaint)
        canvas.drawRoundRect(rightX - torsoW * 0.14f, footY - 4f, rightX + torsoW * 0.16f, footY + 7f, 6f, 6f, fillPaint)

        fillPaint.color = Color.parseColor("#2F3242")
        linePaint.color = outline
        linePaint.strokeWidth = maxOf(2.2f, headR * 0.06f)
        val skirtRect = RectF(cx - torsoW * 0.54f, hipY - torsoH * 0.25f, cx + torsoW * 0.54f, hipY + torsoH * 0.16f)
        canvas.drawRoundRect(skirtRect, 12f, 12f, fillPaint)
        canvas.drawRoundRect(skirtRect, 12f, 12f, linePaint)

        fillPaint.color = blazerColor
        val bodyRect = RectF(cx - torsoW * 0.52f, torsoTop, cx + torsoW * 0.52f, hipY - torsoH * 0.12f)
        canvas.drawRoundRect(bodyRect, 14f, 14f, fillPaint)
        canvas.drawRoundRect(bodyRect, 14f, 14f, linePaint)

        fillPaint.color = ribbonOrAccent
        canvas.drawCircle(cx, torsoTop + torsoH * 0.26f, headR * 0.22f, fillPaint)

        val armWave = breath * 3.5f
        linePaint.color = skin
        linePaint.strokeWidth = maxOf(5.5f, torsoW * 0.17f)
        canvas.drawLine(cx - torsoW * 0.52f, torsoTop + torsoH * 0.18f, cx - torsoW * 0.66f, hipY + armWave, linePaint)
        if (moodState == "think") {
            canvas.drawLine(cx + torsoW * 0.52f, torsoTop + torsoH * 0.18f, cx + headR * 0.55f, headCy + headR * 0.72f, linePaint)
        } else {
            canvas.drawLine(cx + torsoW * 0.52f, torsoTop + torsoH * 0.18f, cx + torsoW * 0.66f, hipY - armWave, linePaint)
        }

        fillPaint.color = skin
        linePaint.color = outline
        linePaint.strokeWidth = maxOf(2.4f, headR * 0.065f)
        canvas.drawCircle(cx, headCy, headR, fillPaint)
        canvas.drawCircle(cx, headCy, headR, linePaint)

        linePaint.color = hairFront
        linePaint.strokeWidth = maxOf(2.6f, headR * 0.07f)
        canvas.drawArc(
            RectF(cx - headR * 0.22f, headCy - headR * 1.42f, cx + headR * 0.28f, headCy - headR * 0.85f),
            160f, 230f, false, linePaint
        )

        fillPaint.color = hairFront
        canvas.drawArc(
            RectF(cx - headR * 1.05f, headCy - headR * 1.05f, cx + headR * 1.05f, headCy - headR * 0.02f),
            175f, 190f, true, fillPaint
        )

        val eyeY = headCy + headR * 0.08f
        val ex = headR * 0.36f
        fillPaint.color = eyeColor
        if (character == RoshidereChar.MASHA && moodState == "idle") {
            linePaint.color = eyeColor
            linePaint.strokeWidth = maxOf(2.5f, headR * 0.07f)
            canvas.drawArc(RectF(cx - ex - headR * 0.12f, eyeY - headR * 0.08f, cx - ex + headR * 0.12f, eyeY + headR * 0.08f), 10f, 160f, false, linePaint)
            canvas.drawArc(RectF(cx + ex - headR * 0.12f, eyeY - headR * 0.08f, cx + ex + headR * 0.12f, eyeY + headR * 0.08f), 10f, 160f, false, linePaint)
        } else {
            canvas.drawCircle(cx - ex, eyeY, headR * 0.12f, fillPaint)
            canvas.drawCircle(cx + ex, eyeY, headR * 0.12f, fillPaint)
        }

        fillPaint.color = Color.parseColor("#55FF8AA1")
        canvas.drawOval(RectF(cx - ex * 1.45f, eyeY + headR * 0.14f, cx - ex * 0.65f, eyeY + headR * 0.30f), fillPaint)
        canvas.drawOval(RectF(cx + ex * 0.65f, eyeY + headR * 0.14f, cx + ex * 1.45f, eyeY + headR * 0.30f), fillPaint)

        val mouthY = headCy + headR * 0.45f
        if (moodState == "talk") {
            val open = (headR * 0.18f * (0.45f + 0.55f * sin(phase * 7.5).toFloat())).coerceAtLeast(2f)
            fillPaint.color = Color.parseColor("#D65A6E")
            canvas.drawOval(RectF(cx - headR * 0.13f, mouthY - open * 0.5f, cx + headR * 0.13f, mouthY + open * 0.5f), fillPaint)
        } else {
            linePaint.color = Color.parseColor("#B84A5C")
            linePaint.strokeWidth = maxOf(2.2f, headR * 0.06f)
            if (character == RoshidereChar.ALYA) {
                canvas.drawArc(RectF(cx - headR * 0.11f, mouthY - headR * 0.03f, cx + headR * 0.11f, mouthY + headR * 0.07f), 200f, 140f, false, linePaint)
            } else {
                canvas.drawArc(RectF(cx - headR * 0.14f, mouthY - headR * 0.08f, cx + headR * 0.14f, mouthY + headR * 0.06f), 15f, 150f, false, linePaint)
            }
        }
    }

    private data class CharPalette(
        val hairBack: Int,
        val hairFront: Int,
        val blazerColor: Int,
        val ribbonOrAccent: Int,
        val stockingColor: Int,
        val eyeColor: Int
    )
}
