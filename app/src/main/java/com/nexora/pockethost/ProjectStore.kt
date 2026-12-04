package com.nexora.pockethost

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class ProjectStore(context: Context) {
    private val prefs = context.getSharedPreferences("pockethost_projects", Context.MODE_PRIVATE)
    fun load(): List<SiteProject> {
        val array = JSONArray(prefs.getString("items", "[]") ?: "[]")
        return buildList {
            for (i in 0 until array.length()) {
                val o = array.getJSONObject(i)
                add(SiteProject(o.getString("id"), o.getString("name"), o.getInt("port"), o.getLong("createdAt")))
            }
        }
    }
    fun save(items: List<SiteProject>) {
        val array = JSONArray()
        items.forEach { p -> array.put(JSONObject().apply {
            put("id", p.id); put("name", p.name); put("port", p.port); put("createdAt", p.createdAt)
        }) }
        prefs.edit().putString("items", array.toString()).apply()
    }
}
