package com.like666.openlistmobile.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

data class ServerConfig(
    val id: String,
    val name: String,
    val url: String,
    val username: String,
    val password: String,
    val token: String = "",
    val insecureTls: Boolean = false
)

/** Persists servers in app-private SharedPreferences. */
object SessionStore {
    private const val PREFS = "openlist_servers_v1"
    private const val KEY_SERVERS = "servers"
    private const val KEY_ACTIVE = "active_id"
    private lateinit var prefs: SharedPreferences

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    @Synchronized
    fun load(): MutableList<ServerConfig> {
        val out = mutableListOf<ServerConfig>()
        val raw = prefs.getString(KEY_SERVERS, "[]") ?: "[]"
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(
                    ServerConfig(
                        id = o.getString("id"),
                        name = o.optString("name"),
                        url = o.optString("url"),
                        username = o.optString("username"),
                        password = o.optString("password"),
                        token = o.optString("token"),
                        insecureTls = o.optBoolean("insecureTls", false)
                    )
                )
            }
        } catch (_: Exception) {
        }
        return out
    }

    @Synchronized
    fun save(list: List<ServerConfig>) {
        val arr = JSONArray()
        for (s in list) {
            arr.put(
                JSONObject()
                    .put("id", s.id)
                    .put("name", s.name)
                    .put("url", s.url)
                    .put("username", s.username)
                    .put("password", s.password)
                    .put("token", s.token)
                    .put("insecureTls", s.insecureTls)
            )
        }
        prefs.edit().putString(KEY_SERVERS, arr.toString()).apply()
    }

    fun get(id: String): ServerConfig? = load().firstOrNull { it.id == id }

    fun upsert(server: ServerConfig) {
        val list = load()
        val idx = list.indexOfFirst { it.id == server.id }
        if (idx >= 0) list[idx] = server else list.add(server)
        save(list)
    }

    fun delete(id: String) {
        val list = load().filterNot { it.id == id }
        save(list)
        if (getActiveId() == id) setActiveId(list.firstOrNull()?.id ?: "")
    }

    fun getActiveId(): String = prefs.getString(KEY_ACTIVE, "") ?: ""

    fun setActiveId(id: String) {
        prefs.edit().putString(KEY_ACTIVE, id).apply()
    }

    fun active(): ServerConfig? {
        val list = load()
        return list.firstOrNull { it.id == getActiveId() } ?: list.firstOrNull()
    }

    fun updateToken(id: String, token: String) {
        val list = load()
        val idx = list.indexOfFirst { it.id == id }
        if (idx >= 0) {
            list[idx] = list[idx].copy(token = token)
            save(list)
        }
    }
}