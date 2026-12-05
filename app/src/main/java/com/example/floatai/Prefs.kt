package com.example.floatai

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class Agent(val name: String, val type: String, val baseUrl: String, val model: String, val apiKey: String)
data class Sound(val name: String, val uri: String, val color: Int = 0)
data class Quick(val name: String, val text: String, val screen: Boolean)
data class Msg(val role: String, val text: String, val image: String? = null)

/** Semua pengaturan & data tersimpan. Kunci pengaturan: bubbleSize, alpha, autoHide, snap, haptic, accent,
 *  panelH, textSize, lang, voiceSend, speak, live, system, lastAgent, bubbleX, bubbleY. */
object Prefs {
    const val DEFAULT_MENU = "chat,screen,mic,sound,quick,hide,app"
    const val DEFAULT_PROMPTS = "Jelaskan layar = Jelaskan apa yang ada di layar ini.\nTerjemahkan = Terjemahkan teks yang terlihat di layar ke bahasa Indonesia.\nRingkas = Ringkas isi layar ini.\nBalas pesan = Buatkan balasan yang sesuai untuk pesan di layar ini."
    private fun sp(c: Context) = c.getSharedPreferences("floatai", 0)
    fun int(c: Context, k: String, d: Int) = sp(c).getInt(k, d)
    fun bool(c: Context, k: String, d: Boolean) = sp(c).getBoolean(k, d)
    fun str(c: Context, k: String, d: String = "") = sp(c).getString(k, d) ?: d
    fun put(c: Context, k: String, v: Any) {
        val e = sp(c).edit()
        when (v) {
            is Int -> e.putInt(k, v)
            is Boolean -> e.putBoolean(k, v)
            is String -> e.putString(k, v)
        }
        e.apply()
    }

    // ---- agent (file lama "agents" dipertahankan agar agent lama tetap ada) ----
    fun agents(c: Context): MutableList<Agent> {
        val a = JSONArray(c.getSharedPreferences("agents", 0).getString("list", "[]")!!)
        return MutableList(a.length()) {
            val o = a.getJSONObject(it)
            Agent(o.getString("name"), o.getString("type"), o.getString("baseUrl"), o.getString("model"), o.getString("apiKey"))
        }
    }

    fun saveAgents(c: Context, l: List<Agent>) {
        val a = JSONArray()
        l.forEach {
            a.put(JSONObject().put("name", it.name).put("type", it.type).put("baseUrl", it.baseUrl).put("model", it.model).put("apiKey", it.apiKey))
        }
        c.getSharedPreferences("agents", 0).edit().putString("list", a.toString()).apply()
    }

    /** Mengambil kode saja jika yang ditempel berupa perintah curl / header lengkap. */
    fun cleanKey(s: String): String {
        var k = s.trim()
        Regex("(?i)(?:api-key|authorization)\\s*:\\s*(?:bearer\\s+)?([^\\s'\"\\\\]+)").find(k)?.let { k = it.groupValues[1] }
        return k.replace(Regex("\\s"), "").trim('\'', '"')
    }

    // ---- soundboard (suara bawaan ikut disimpan di daftar sehingga bisa dihapus/diubah) ----
    fun sounds(c: Context): MutableList<Sound> {
        val a = JSONArray(sp(c).getString("sounds", "[]")!!)
        val l = MutableList(a.length()) { val o = a.getJSONObject(it); Sound(o.getString("n"), o.getString("u"), o.optInt("c", 0)) }
        if (!sp(c).getBoolean("seeded", false)) {
            val all = (Sounds.builtin + l).toMutableList()
            saveSounds(c, all); sp(c).edit().putBoolean("seeded", true).apply()
            return all
        }
        return l
    }

    fun saveSounds(c: Context, l: List<Sound>) {
        val a = JSONArray(); l.forEach { a.put(JSONObject().put("n", it.name).put("u", it.uri).put("c", it.color)) }
        sp(c).edit().putString("sounds", a.toString()).apply()
    }

    /** Mengembalikan suara bawaan yang pernah dihapus. Mengembalikan jumlah yang dipulihkan. */
    fun restoreBuiltin(c: Context): Int {
        val l = sounds(c); val have = l.map { it.uri }.toSet(); var n = 0
        Sounds.builtin.forEachIndexed { i, b -> if (b.uri !in have) { l.add(minOf(i, l.size), b); n++ } }
        saveSounds(c, l); return n
    }

    /** Prompt cepat. Format per baris: "Nama = isi" (dengan layar) atau "Nama => isi" (tanpa layar). */
    fun quicks(c: Context): List<Quick> = str(c, "prompts", "").ifBlank { DEFAULT_PROMPTS }.lines().mapNotNull { ln ->
        val ns = ln.indexOf("=>")
        if (ns > 0) Quick(ln.substring(0, ns).trim(), ln.substring(ns + 2).trim(), false)
        else { val eq = ln.indexOf('='); if (eq > 0) Quick(ln.substring(0, eq).trim(), ln.substring(eq + 1).trim(), true) else null }
    }.filter { it.name.isNotEmpty() && it.text.isNotEmpty() }

    // ---- riwayat chat (hanya teks, 40 pesan terakhir per agent) ----
    fun history(c: Context, name: String): MutableList<Msg> {
        val a = JSONArray(sp(c).getString("hist_$name", "[]")!!)
        return MutableList(a.length()) { val o = a.getJSONObject(it); Msg(o.getString("r"), o.getString("t")) }
    }

    fun saveHistory(c: Context, name: String, l: List<Msg>) {
        val a = JSONArray()
        l.takeLast(40).forEach { a.put(JSONObject().put("r", it.role).put("t", it.text)) }
        sp(c).edit().putString("hist_$name", a.toString()).apply()
    }

    fun clearHistory(c: Context) {
        val e = sp(c).edit()
        sp(c).all.keys.filter { it.startsWith("hist_") }.forEach { e.remove(it) }
        e.apply()
    }
}
