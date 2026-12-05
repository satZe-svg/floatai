package com.example.floatai

import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan

/** Markdown ringan: **tebal**, `kode`, ```blok kode```, # judul, daftar "- ". */
object Md {
    private val rx = Regex("\\*\\*(.+?)\\*\\*|`([^`]+)`")
    private const val F = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE

    fun render(src: String): CharSequence {
        val sb = SpannableStringBuilder()
        src.split("```").forEachIndexed { i, part ->
            if (i % 2 == 1) {
                val code = part.substringAfter('\n', part).trimEnd()
                val s = sb.length; sb.append(code)
                sb.setSpan(TypefaceSpan("monospace"), s, sb.length, F)
                sb.setSpan(BackgroundColorSpan(0x33000000), s, sb.length, F)
                sb.setSpan(RelativeSizeSpan(0.9f), s, sb.length, F)
            } else inline(sb, part)
        }
        return sb
    }

    private fun inline(sb: SpannableStringBuilder, text: String) {
        val lines = text.split("\n")
        lines.forEachIndexed { idx, raw ->
            var line = raw; var head = false
            Regex("^#{1,6}\\s+").find(line)?.let { head = true; line = line.substring(it.value.length) }
            if (line.startsWith("- ") || line.startsWith("* ")) line = "• " + line.substring(2)
            val start = sb.length; var last = 0
            rx.findAll(line).forEach { r ->
                sb.append(line.substring(last, r.range.first))
                val s = sb.length
                if (r.groupValues[1].isNotEmpty()) { sb.append(r.groupValues[1]); sb.setSpan(StyleSpan(Typeface.BOLD), s, sb.length, F) }
                else { sb.append(r.groupValues[2]); sb.setSpan(TypefaceSpan("monospace"), s, sb.length, F); sb.setSpan(BackgroundColorSpan(0x33FFFFFF), s, sb.length, F) }
                last = r.range.last + 1
            }
            sb.append(line.substring(last))
            if (head) { sb.setSpan(StyleSpan(Typeface.BOLD), start, sb.length, F); sb.setSpan(RelativeSizeSpan(1.1f), start, sb.length, F) }
            if (idx < lines.lastIndex) sb.append("\n")
        }
    }
}
