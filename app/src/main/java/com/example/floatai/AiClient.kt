package com.example.floatai

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** type "openai" = API kompatibel OpenAI (OpenAI, Gemini, Groq, OpenRouter, dll). type "anthropic" = Claude. */
object AiClient {
    class ApiError(val code: Int, msg: String) : Exception(msg)

    fun chat(a: Agent, h: List<Msg>, system: String): String {
        var tries = 0
        while (true) {
            try {
                return once(a, h, system)
            } catch (e: ApiError) {
                if (e.code in listOf(429, 500, 502, 503, 504) && tries < 2) { tries++; Thread.sleep(2500L * tries) } else throw e
            } catch (e: IOException) {
                if (tries < 1) { tries++; Thread.sleep(1500) } else throw ApiError(0, "Koneksi gagal. Periksa internet Anda.")
            }
        }
    }

    private fun once(a: Agent, h: List<Msg>, system: String): String {
        val key = a.apiKey.trim()
        if (key.isEmpty() || key.any { it.isWhitespace() })
            throw ApiError(0, "API key kosong atau berisi spasi/baris baru. Ubah agent dan tempel hanya kodenya.")
        val anth = a.type == "anthropic"
        val url = URL(a.baseUrl.trim().trimEnd('/') + if (anth) "/v1/messages" else "/chat/completions")
        val hasImg = h.lastOrNull()?.image != null
        val msgs = JSONArray()
        if (!anth && system.isNotBlank()) msgs.put(JSONObject().put("role", "system").put("content", system))
        h.forEachIndexed { i, m ->
            val img = if (i == h.lastIndex) m.image else null   // gambar hanya untuk pesan terakhir
            val content: Any = if (img == null) m.text else JSONArray().apply {
                if (anth) {
                    put(JSONObject().put("type", "image").put("source", JSONObject().put("type", "base64").put("media_type", "image/jpeg").put("data", img)))
                    put(JSONObject().put("type", "text").put("text", m.text))
                } else {
                    put(JSONObject().put("type", "text").put("text", m.text))
                    put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$img")))
                }
            }
            msgs.put(JSONObject().put("role", m.role).put("content", content))
        }
        val body = JSONObject().put("model", a.model.trim()).put("messages", msgs)
        if (anth) { body.put("max_tokens", 2048); if (system.isNotBlank()) body.put("system", system) }

        val c = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; connectTimeout = 15000; readTimeout = 90000; doOutput = true
            setRequestProperty("Content-Type", "application/json")
            if (anth) { setRequestProperty("x-api-key", key); setRequestProperty("anthropic-version", "2023-06-01") }
            else setRequestProperty("Authorization", "Bearer $key")
        }
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        val code = c.responseCode
        val txt = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        if (code !in 200..299) throw ApiError(code, friendly(code, txt, hasImg))
        val j = JSONObject(txt)
        return if (anth) {
            val arr = j.getJSONArray("content"); val sb = StringBuilder()
            for (i in 0 until arr.length()) arr.getJSONObject(i).optString("text").let { sb.append(it) }
            sb.toString()
        } else j.getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content")
    }

    private fun friendly(code: Int, txt: String, img: Boolean): String {
        val d = detail(txt)
        return when (code) {
            400 -> (if (img) "Permintaan ditolak (400). Model ini mungkin tidak mendukung gambar. " else "Permintaan ditolak (400). ") + d
            401, 403 -> "API key ditolak ($code). Periksa key dan izin akun. $d"
            404 -> "Model atau URL tidak ditemukan (404). Periksa nama model."
            429 -> "Batas pemakaian/kuota tercapai (429). Tunggu sebentar atau ganti model."
            503 -> "Server AI sedang penuh (503). Coba lagi sebentar lagi."
            else -> "Error $code. $d"
        }
    }

    private fun detail(t: String): String = try {
        val o = if (t.trimStart().startsWith("[")) JSONArray(t).getJSONObject(0) else JSONObject(t)
        val e = o.opt("error")
        (if (e is JSONObject) e.optString("message") else e?.toString() ?: "").take(160)
    } catch (_: Exception) { t.take(120) }
}
