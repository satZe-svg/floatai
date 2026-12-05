package com.example.floatai

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import java.util.Locale

/** Mikrofon (speech-to-text) dan pembacaan balasan (text-to-speech). Panggil dari main thread. */
class Voice(
    private val ctx: Context,
    private val onPartial: (String) -> Unit,
    private val onFinal: (String) -> Unit,
    private val onState: (Boolean) -> Unit,
    private val onFail: (String) -> Unit
) {
    private var sr: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pending: String? = null
    var listening = false
        private set

    fun start(lang: String) {
        if (!SpeechRecognizer.isRecognitionAvailable(ctx)) { onFail("Pengenalan suara tidak tersedia di perangkat ini"); return }
        stopSpeaking()
        sr?.destroy()
        sr = SpeechRecognizer.createSpeechRecognizer(ctx).also { r ->
            r.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(p: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(v: Float) {}
                override fun onBufferReceived(b: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onEvent(t: Int, b: Bundle?) {}
                override fun onPartialResults(b: Bundle?) {
                    b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { onPartial(it) }
                }
                override fun onResults(b: Bundle?) {
                    listening = false; onState(false)
                    val t = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    if (!t.isNullOrBlank()) onFinal(t)
                }
                override fun onError(code: Int) {
                    listening = false; onState(false)
                    when (code) {
                        SpeechRecognizer.ERROR_CLIENT -> {}
                        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> onFail("Tidak terdengar, coba lagi")
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> onFail("Izin mikrofon belum diberikan")
                        else -> onFail("Mikrofon gagal (kode $code)")
                    }
                }
            })
        }
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        sr?.startListening(i); listening = true; onState(true)
    }

    fun stop() { sr?.stopListening() }

    fun cancel() { if (listening) { sr?.cancel(); listening = false; onState(false) } }

    fun speak(text: String, lang: String) {
        val clean = text.replace(Regex("```[\\s\\S]*?```"), " blok kode. ").replace(Regex("[*#`_>]"), "").trim()
        if (clean.isEmpty()) return
        if (tts == null) {
            pending = clean
            tts = TextToSpeech(ctx) { st ->
                if (st == TextToSpeech.SUCCESS) {
                    ttsReady = true
                    tts?.language = Locale.forLanguageTag(lang)
                    pending?.let { tts?.speak(it, TextToSpeech.QUEUE_FLUSH, null, "r") }
                    pending = null
                }
            }
        } else if (ttsReady) {
            tts?.language = Locale.forLanguageTag(lang)
            tts?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "r")
        }
    }

    fun stopSpeaking() { try { tts?.stop() } catch (_: Exception) {} }

    fun shutdown() {
        sr?.destroy(); sr = null
        tts?.stop(); tts?.shutdown(); tts = null; ttsReady = false
    }
}
