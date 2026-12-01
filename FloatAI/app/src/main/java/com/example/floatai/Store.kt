package com.example.floatai

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class Agent(val name: String, val type: String, val baseUrl: String, val model: String, val apiKey: String)

object Store {
    fun load(c: Context): MutableList<Agent> {
        val a = JSONArray(c.getSharedPreferences("agents", 0).getString("list", "[]")!!)
        return MutableList(a.length()) {
            val o = a.getJSONObject(it)
            Agent(o.getString("name"), o.getString("type"), o.getString("baseUrl"), o.getString("model"), o.getString("apiKey"))
        }
    }

    fun save(c: Context, list: List<Agent>) {
        val a = JSONArray()
        list.forEach {
            a.put(JSONObject().put("name", it.name).put("type", it.type).put("baseUrl", it.baseUrl)
                .put("model", it.model).put("apiKey", it.apiKey))
        }
        c.getSharedPreferences("agents", 0).edit().putString("list", a.toString()).apply()
    }
}
