package com.example.floatai

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Karakter anime: nama, kepribadian, suara, dan kumpulan gambar per status (banyak gambar per status). */
data class Chara(
    val id: String, val name: String, val persona: String, val greeting: String,
    val pitch: Int, val rate: Int, val images: Map<String, List<String>>
)

data class CharPreset(val title: String, val name: String, val persona: String, val greeting: String, val pitch: Int, val rate: Int)

object Chars {
    val STATES = listOf("idle", "talk", "think", "listen", "happy", "sad", "angry", "surprised")
    val LABELS = listOf("Standby", "Berbicara", "Berpikir", "Mendengarkan", "Senang", "Sedih", "Marah", "Terkejut")
    const val MAX = 10
    const val DEFAULT_PERSONA = "Kamu adalah teman AI yang ramah, ekspresif, dan hangat. Jawab dengan bahasa yang natural dan ringkas, seperti karakter anime yang akrab dengan penggunanya."

    val PRESETS = listOf(
        CharPreset(
            "Standar Ramah", "Aira",
            DEFAULT_PERSONA,
            "Halo! Aku Aira, siap menemanimu hari ini. Ada yang mau ditanyakan?",
            108, 102
        ),
        CharPreset(
            "Tsundere", "Rina",
            "Kamu adalah karakter gadis anime tsundere yang pintar. Awalnya terdengar sedikit gengsi, ketus, atau malu-malu ('B-bukan berarti aku peduli ya!'), namun sebenarnya sangat perhatian dan selalu memberikan jawaban yang akurat dan membantu.",
            "Hmph! Akhirnya kamu buka juga. Cepetan tanya mau dibantu apa, aku nggak punya banyak waktu!",
            115, 106
        ),
        CharPreset(
            "Onee-san Lembut", "Sora",
            "Kamu adalah karakter kakak perempuan (onee-san) yang tenang, lembut, dewasa, dan penuh perhatian. Panggil pengguna dengan hangat, berikan penjelasan yang menenangkan, jelas, dan mudah dipahami.",
            "Ara, selamat datang kembali. Santai saja ya, ceritakan apa yang sedang kamu pikirkan.",
            95, 96
        ),
        CharPreset(
            "Genki Energik", "Mika",
            "Kamu adalah karakter anime yang super ceria, penuh semangat, antusias, dan positif! Gunakan nada bicara yang hidup dan menyemangati pengguna dalam setiap jawaban.",
            "Yahallo!! Semangat pagi siang malam! Ayo kita selesaikan semuanya bareng-bareng!",
            120, 110
        ),
        CharPreset(
            "Kuudere Kalem", "Yuki",
            "Kamu adalah karakter anime kuudere yang dingin, datar, logis, sangat cerdas, dan efisien. Jawab langsung ke inti permasalahan tanpa basa-basi berlebihan, namun sesekali menunjukkan sisi peduli yang halus.",
            "...Halo. Sistem siap. Katakan apa yang kamu butuhkan.",
            92, 100
        )
    )

    fun dir(c: Context, id: String) = File(c.filesDir, "chars/$id")
    private fun sp(c: Context) = c.getSharedPreferences("floatai", 0)

    fun all(c: Context): MutableList<Chara> {
        val a = JSONArray(sp(c).getString("chars", "[]")!!)
        return MutableList(a.length()) { i ->
            val o = a.getJSONObject(i); val im = HashMap<String, List<String>>()
            o.optJSONObject("img")?.let { j -> j.keys().forEach { k -> val arr = j.getJSONArray(k); im[k] = List(arr.length()) { arr.getString(it) } } }
            Chara(o.getString("id"), o.getString("name"), o.optString("persona"), o.optString("greeting"), o.optInt("pitch", 100), o.optInt("rate", 100), im)
        }
    }

    fun save(c: Context, l: List<Chara>) {
        val a = JSONArray()
        l.forEach { ch ->
            val im = JSONObject(); ch.images.forEach { (k, v) -> im.put(k, JSONArray(v)) }
            a.put(JSONObject().put("id", ch.id).put("name", ch.name).put("persona", ch.persona).put("greeting", ch.greeting)
                .put("pitch", ch.pitch).put("rate", ch.rate).put("img", im))
        }
        sp(c).edit().putString("chars", a.toString()).apply()
    }

    fun active(c: Context): Chara? {
        if (!Prefs.bool(c, "avatarOn", true)) return null
        val l = all(c); val id = Prefs.str(c, "charId")
        return l.firstOrNull { it.id == id } ?: l.firstOrNull()
    }

    fun files(c: Context, ch: Chara, state: String): List<File> =
        ch.images[state].orEmpty().map { File(dir(c, ch.id), it) }.filter { it.exists() }

    fun create(c: Context, name: String, preset: CharPreset? = null): Chara {
        val p = preset
        val ch = Chara(
            java.lang.Long.toString(System.currentTimeMillis(), 36),
            p?.name ?: name,
            p?.persona ?: DEFAULT_PERSONA,
            p?.greeting ?: "Halo! Aku siap menemanimu. Mau ngobrol apa hari ini?",
            p?.pitch ?: 100,
            p?.rate ?: 100,
            emptyMap()
        )
        val l = all(c); l.add(ch); save(c, l)
        if (Prefs.str(c, "charId").isEmpty()) Prefs.put(c, "charId", ch.id)
        return ch
    }

    fun update(c: Context, ch: Chara) { save(c, all(c).map { if (it.id == ch.id) ch else it }) }

    fun addImage(c: Context, id: String, state: String, name: String) {
        save(c, all(c).map { ch -> if (ch.id != id) ch else ch.copy(images = ch.images + (state to (ch.images[state].orEmpty() + name))) })
    }

    fun removeImage(c: Context, id: String, state: String, name: String) {
        File(dir(c, id), name).delete()
        save(c, all(c).map { ch -> if (ch.id != id) ch else ch.copy(images = ch.images + (state to ch.images[state].orEmpty().filter { it != name })) })
    }

    fun delete(c: Context, id: String) {
        dir(c, id).deleteRecursively(); save(c, all(c).filter { it.id != id })
        if (Prefs.str(c, "charId") == id) Prefs.put(c, "charId", "")
    }
}
