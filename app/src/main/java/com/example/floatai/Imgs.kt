package com.example.floatai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import java.io.File

object Imgs {
    /** Membaca gambar pilihan pengguna, memperbaiki rotasi, memperkecil, lalu menyimpannya ke [out]. */
    fun import(c: Context, uri: Uri, out: File, maxPx: Int, square: Boolean, png: Boolean = square): Boolean {
        try {
            out.parentFile?.mkdirs()
            val cr = c.contentResolver
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
            var ss = 1
            while (o.outWidth / ss > maxPx * 2 || o.outHeight / ss > maxPx * 2) ss *= 2
            var bmp = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = ss }) } ?: return false
            val rot = try {
                cr.openInputStream(uri)?.use { android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1) } ?: 1
            } catch (_: Exception) { 1 }
            val deg = when (rot) { 6 -> 90f; 3 -> 180f; 8 -> 270f; else -> 0f }
            if (deg != 0f) bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(deg) }, true)
            if (square) {
                val s = minOf(bmp.width, bmp.height)
                bmp = Bitmap.createBitmap(bmp, (bmp.width - s) / 2, (bmp.height - s) / 2, s, s)
                val t = minOf(maxPx, s); bmp = Bitmap.createScaledBitmap(bmp, t, t, true)
            } else {
                val sc = minOf(1f, maxPx.toFloat() / maxOf(bmp.width, bmp.height))
                if (sc < 1f) bmp = Bitmap.createScaledBitmap(bmp, (bmp.width * sc).toInt(), (bmp.height * sc).toInt(), true)
            }
            out.outputStream().use { bmp.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 90, it) }
            return true
        } catch (_: Exception) { return false }
    }
}
