package com.noize.sonora

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

object SonoraBackup {
    fun export(context: Context): String {
        val playlistObject = JSONObject().apply {
            LibraryRepository.playlists(context).forEach { (name, tracks) -> put(name, JSONArray(tracks)) }
        }
        return JSONObject().put("format", "sonora-backup-v1")
            .put("settings", JSONObject(SettingsStore.exportJson(context)))
            .put("playlists", playlistObject)
            .toString(2)
    }

    fun import(context: Context, raw: String) {
        val backup = JSONObject(raw)
        require(backup.optString("format") == "sonora-backup-v1") { "This is not a Sonora settings backup" }
        SettingsStore.importJson(context, backup.getJSONObject("settings").toString())
        val playlistObject = backup.optJSONObject("playlists") ?: JSONObject()
        val keys = playlistObject.keys()
        val playlists = buildMap {
            while (keys.hasNext()) {
                val key = keys.next()
                val values = playlistObject.optJSONArray(key) ?: JSONArray()
                put(key, List(values.length()) { values.optString(it) })
            }
        }
        LibraryRepository.savePlaylists(context, playlists)
    }
}
