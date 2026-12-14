package com.aumakua.app.data

import android.content.Context
import com.aumakua.app.engine.LinkParser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/** Local favorites are independent of login/logout and survive process recreation. */
class FavoritesRepository(context: Context) {
    data class Profile(val username: String, val name: String, val avatar: String?)
    private val preferences = context.getSharedPreferences("favorite_profiles", Context.MODE_PRIVATE)
    private val mutable = MutableStateFlow(read())
    val profiles: StateFlow<List<Profile>> = mutable
    private fun read(): List<Profile> = runCatching {
        val array = JSONArray(preferences.getString("profiles", "[]"))
        (0 until array.length()).mapNotNull { index ->
            val value = array.getJSONObject(index)
            val username = value.getString("username")
            if (LinkParser.looksLikeUsername(username) != username) null
            else Profile(username, value.optString("name").ifBlank { username },
                value.optString("avatar").takeIf { it.startsWith("https://") })
        }.distinctBy { it.username.lowercase(java.util.Locale.ROOT) }
    }.getOrDefault(emptyList())

    @Synchronized fun toggle(profile: Profile) {
        require(LinkParser.looksLikeUsername(profile.username) == profile.username)
        val values = mutable.value
        val next = if (values.any { it.username.equals(profile.username, true) })
            values.filterNot { it.username.equals(profile.username, true) } else values + profile
        val array = JSONArray(next.map {
            JSONObject().put("username", it.username).put("name", it.name).putOpt("avatar", it.avatar)
        })
        check(preferences.edit().putString("profiles", array.toString()).commit())
        mutable.value = next
    }
}
