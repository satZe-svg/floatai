package com.example.floatai

import android.content.Context
import android.media.*
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/** Pemutar soundboard: suara bawaan (disintesis, tanpa file) + file audio pilihan pengguna. */
object Sounds {
    val builtin = listOf("Ding", "Buzzer", "Laser", "Pop", "Ta-da", "Sedih").map { Sound(it, "synth:$it") }
    private const val SR = 22050
    private val cache = HashMap<String, ShortArray>()
    private val players = ArrayList<MediaPlayer>()
    private val tracks = ArrayList<AudioTrack>()
    private val ui = Handler(Looper.getMainLooper())
    private val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()

    fun play(c: Context, s: Sound) {
        try {
            val vol = Prefs.int(c, "sbVol", 100).coerceIn(0, 100) / 100f
            if (Prefs.str(c, "sbMode", "stack") == "single") stopAll()
            if (s.uri.startsWith("synth:")) synth(s.uri.removePrefix("synth:"), vol) else file(c, s.uri, vol)
        } catch (e: Exception) { Toast.makeText(c, "Gagal memutar: ${e.message}", Toast.LENGTH_SHORT).show() }
    }

    fun stopAll() {
        players.toList().forEach { try { it.stop() } catch (_: Exception) {}; try { it.release() } catch (_: Exception) {} }
        players.clear()
        tracks.toList().forEach { try { it.stop() } catch (_: Exception) {}; try { it.release() } catch (_: Exception) {} }
        tracks.clear()
    }

    private fun file(c: Context, uri: String, vol: Float) {
        val mp = MediaPlayer()
        players.add(mp)
        mp.setAudioAttributes(attrs); mp.setVolume(vol, vol)
        mp.setDataSource(c.applicationContext, Uri.parse(uri))
        mp.setOnPreparedListener { it.start() }
        mp.setOnCompletionListener { players.remove(it); it.release() }
        mp.setOnErrorListener { m, _, _ -> players.remove(m); m.release(); true }
        mp.prepareAsync()
    }

    private fun synth(n: String, vol: Float) {
        val pcm = cache.getOrPut(n) { build(n) }
        val t = AudioTrack.Builder().setAudioAttributes(attrs)
            .setAudioFormat(AudioFormat.Builder().setSampleRate(SR).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(maxOf(pcm.size * 2, 2048)).setTransferMode(AudioTrack.MODE_STATIC).build()
        t.write(pcm, 0, pcm.size); t.setVolume(vol); t.play(); tracks.add(t)
        ui.postDelayed({ if (tracks.remove(t)) try { t.release() } catch (_: Exception) {} }, pcm.size * 1000L / SR + 250)
    }

    private fun gen(dur: Double, f: (Double) -> Double, decay: Double = 4.0, square: Boolean = false, harm: Double = 0.0): ShortArray {
        val n = (dur * SR).toInt(); val out = ShortArray(n); var ph = 0.0
        for (i in 0 until n) {
            val t = i / SR.toDouble(); ph += 2 * PI * f(t) / SR
            var v = sin(ph) + harm * sin(2 * ph)
            if (square) v = if (sin(ph) >= 0) 0.6 else -0.6
            val env = exp(-decay * t / dur) * min(1.0, t * 200) * min(1.0, (dur - t) * 150)
            out[i] = (v * env * 0.5 * Short.MAX_VALUE).toInt().toShort()
        }
        return out
    }

    private fun build(n: String): ShortArray = when (n) {
        "Ding" -> gen(0.9, { 880.0 }, 5.0, harm = 0.35)
        "Buzzer" -> gen(0.55, { 140.0 }, 1.5, square = true)
        "Laser" -> gen(0.35, { 1800.0 - 1500.0 * it / 0.35 }, 3.0)
        "Pop" -> gen(0.14, { 650.0 - 480.0 * it / 0.14 }, 5.0)
        "Ta-da" -> gen(0.12, { 523.25 }, 3.0) + gen(0.12, { 659.25 }, 3.0) + gen(0.12, { 783.99 }, 3.0) + gen(0.7, { 1046.5 }, 4.0, harm = 0.3)
        else -> gen(0.35, { 392.0 }, 3.0) + gen(0.35, { 370.0 }, 3.0) + gen(0.35, { 349.2 }, 3.0) + gen(0.9, { 311.1 - 20.0 * it }, 3.0, harm = 0.2)
    }
}
