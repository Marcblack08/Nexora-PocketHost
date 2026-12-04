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
                val id = o.getString("id")
                val name = o.getString("name")
                val port = o.getInt("port")
                val createdAt = o.getLong("createdAt")
                val slug = o.optString("slug").ifBlank { ProjectAddress.slugify(name) }
                val workerName = o.optString("workerName").ifBlank { ProjectAddress.workerName(slug) }
                val publicUrl = o.optString("publicUrl").ifBlank { ProjectAddress.publicUrl(workerName) }
                val published = o.optBoolean("published", false)
                add(SiteProject(id, name, port, createdAt, slug, workerName, publicUrl, published))
            }
        }
    }

    fun save(items: List<SiteProject>) {
        val array = JSONArray()
        items.forEach { p ->
            array.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("port", p.port)
                put("createdAt", p.createdAt)
                put("slug", p.slug)
                put("workerName", p.workerName)
                put("publicUrl", p.publicUrl)
                put("published", p.published)
            })
        }
        prefs.edit().putString("items", array.toString()).apply()
    }
}