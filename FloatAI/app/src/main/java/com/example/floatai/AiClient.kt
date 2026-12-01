package com.example.floatai

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** type "openai" = API kompatibel OpenAI (OpenAI, OpenRouter, Groq, DeepSeek, Gemini, dll). type "anthropic" = Claude. */
object AiClient {
    fun chat(a: Agent, history: List<Pair<String, String>>): String {
        val anth = a.type == "anthropic"
        val url = URL(a.baseUrl.trimEnd('/') + if (anth) "/v1/messages" else "/chat/completions")
        val msgs = JSONArray()
        history.forEach { msgs.put(JSONObject().put("role", it.first).put("content", it.second)) }
        val body = JSONObject().put("model", a.model).put("messages", msgs)
        if (anth) body.put("max_tokens", 2048)

        val c = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; connectTimeout = 15000; readTimeout = 90000; doOutput = true
            setRequestProperty("Content-Type", "application/json")
            if (anth) {
                setRequestProperty("x-api-key", a.apiKey)
                setRequestProperty("anthropic-version", "2023-06-01")
            } else setRequestProperty("Authorization", "Bearer ${a.apiKey}")
        }
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        val code = c.responseCode
        val txt = (if (code in 200..299) c.inputStream else c.errorStream).bufferedReader().use { it.readText() }
        if (code !in 200..299) throw Exception("HTTP $code: ${txt.take(300)}")
        val j = JSONObject(txt)
        return if (anth) j.getJSONArray("content").getJSONObject(0).getString("text")
        else j.getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
    }
}
