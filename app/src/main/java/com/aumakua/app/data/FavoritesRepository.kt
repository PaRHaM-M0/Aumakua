package com.aumakua.app.data

import android.content.Context
import com.aumakua.app.engine.LinkParser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

/** One local document. No network, thumbnail fetch or disk fsync in a selection action. */
class FavoritesRepository(context: Context) {
    data class Profile(val username: String, val name: String, val avatar: String?,
                       val addedAt: Long = System.currentTimeMillis(), val categories: Set<String> = emptySet(),
                       val categoryAddedAt: Map<String, Long> = emptyMap(), val followers: Long? = null)
    data class Category(val id: String, val name: String)
    data class Snapshot(val profiles: List<Profile>, val categories: List<Category>)
    enum class Sort { NEWEST, OLDEST, AZ, ZA, FOLLOWERS }
    private val preferences = context.getSharedPreferences("favorite_profiles", Context.MODE_PRIVATE)
    private val mutable = MutableStateFlow(runCatching {
        if (preferences.getInt("schema", 0) == 2) {
            val categories = JSONArray(preferences.getString("categories", "[]"))
            val profiles = JSONArray()
            preferences.getStringSet("usernames", emptySet()).orEmpty().forEach { name ->
                profiles.put(JSONObject(preferences.getString("profile:$name", null) ?: error("Missing profile")))
            }
            decode(JSONObject().put("profiles", profiles).put("categories", categories))
        } else {
            val saved = preferences.getString("document", null)
            if (saved != null) decode(JSONObject(saved)) else decode(JSONObject().put("profiles", JSONArray(preferences.getString("profiles", "[]"))).put("categories", JSONArray()))
        }
    }.getOrDefault(Snapshot(emptyList(), emptyList())))
    val state: StateFlow<Snapshot> = mutable
    private val profileFlow = MutableStateFlow(mutable.value.profiles)
    val profiles: StateFlow<List<Profile>> = profileFlow

    @Synchronized private fun publish(next: Snapshot) {
        // Persist only changed rows. Category assignment never serializes all profiles.
        // apply updates preference memory immediately and queues disk work off the UI thread.
        val old = mutable.value
        val migrating = preferences.getInt("schema", 0) != 2
        val oldByName = old.profiles.associateBy { it.username.lowercase(Locale.ROOT) }
        val nextByName = next.profiles.associateBy { it.username.lowercase(Locale.ROOT) }
        val editor = preferences.edit().putInt("schema", 2).remove("document").remove("profiles")
        if (migrating || old.categories != next.categories)
            editor.putString("categories", encode(Snapshot(emptyList(), next.categories)).getJSONArray("categories").toString())
        if (migrating || oldByName.keys != nextByName.keys) editor.putStringSet("usernames", nextByName.keys.toSet())
        for ((name, profile) in nextByName) if (migrating || oldByName[name] != profile)
            editor.putString("profile:$name", encode(Snapshot(listOf(profile), emptyList())).getJSONArray("profiles").getJSONObject(0).toString())
        for (name in oldByName.keys - nextByName.keys) editor.remove("profile:$name")
        editor.apply()
        mutable.value = next
        profileFlow.value = next.profiles
    }
    @Synchronized fun toggle(profile: Profile) {
        require(LinkParser.looksLikeUsername(profile.username) == profile.username)
        val old = mutable.value
        publish(old.copy(profiles = if (old.profiles.any { it.username.equals(profile.username, true) })
            old.profiles.filterNot { it.username.equals(profile.username, true) } else old.profiles + profile))
    }
    @Synchronized fun updateMetadata(username: String, followers: Long?) {
        if (followers == null || followers < 0) return
        val old = mutable.value
        if (old.profiles.none { it.username.equals(username, true) && it.followers != followers }) return
        publish(old.copy(profiles = old.profiles.map { if (it.username.equals(username, true)) it.copy(followers = followers) else it }))
    }
    @Synchronized fun createCategory(name: String): String {
        val clean = name.trim()
        require(clean.length in 1..60 && mutable.value.categories.size < 200)
        mutable.value.categories.firstOrNull { it.name.equals(clean, true) }?.let { return it.id }
        val id = UUID.randomUUID().toString()
        publish(mutable.value.copy(categories = mutable.value.categories + Category(id, clean)))
        return id
    }
    @Synchronized fun setCategory(profile: Profile, id: String, selected: Boolean) {
        val old = mutable.value
        require(old.categories.any { it.id == id })
        require(LinkParser.looksLikeUsername(profile.username) == profile.username)
        val existing = old.profiles.firstOrNull { it.username.equals(profile.username, true) }
        val updated = (existing ?: profile).let { it.copy(categories = if (selected) it.categories + id else it.categories - id,
            categoryAddedAt = if (selected) it.categoryAddedAt + (id to (it.categoryAddedAt[id] ?: System.currentTimeMillis())) else it.categoryAddedAt - id) }
        publish(old.copy(profiles = if (existing == null) old.profiles + updated else old.profiles.map {
            if (it.username.equals(profile.username, true)) updated else it
        }))
    }
    @Synchronized fun deleteCategory(id: String) = publish(mutable.value.let { old ->
        old.copy(categories = old.categories.filterNot { it.id == id }, profiles = old.profiles.map { it.copy(categories = it.categories - id, categoryAddedAt = it.categoryAddedAt - id) })
    })
    @Synchronized fun restore(snapshot: Snapshot) = publish(decode(encode(snapshot)))
    @Synchronized fun merge(snapshot: Snapshot) {
        val old = mutable.value
        val groups = old.categories.toMutableList()
        val mapping = snapshot.categories.associate { incoming ->
            val existing = groups.firstOrNull { it.name.equals(incoming.name, true) }
            val id = existing?.id ?: incoming.id.takeUnless { id -> groups.any { it.id == id } } ?: UUID.randomUUID().toString()
            if (existing == null) groups += incoming.copy(id = id)
            incoming.id to id
        }
        val people = old.profiles.associateBy { it.username.lowercase(Locale.ROOT) }.toMutableMap()
        snapshot.profiles.forEach { incoming ->
            val item = incoming.copy(categories = incoming.categories.map { mapping.getValue(it) }.toSet(),
                categoryAddedAt = incoming.categoryAddedAt.mapKeys { mapping.getValue(it.key) })
            val key = item.username.lowercase(Locale.ROOT)
            val previous = people[key]
            people[key] = if (previous == null) item else previous.copy(categories = previous.categories + item.categories,
                categoryAddedAt = (previous.categories + item.categories).associateWith { id ->
                    minOf(previous.categoryAddedAt[id] ?: Long.MAX_VALUE, item.categoryAddedAt[id] ?: Long.MAX_VALUE)
                }, followers = previous.followers ?: item.followers)
        }
        restore(Snapshot(people.values.toList(), groups))
    }
    fun export(): JSONObject = encode(mutable.value)

    companion object {
        fun sorted(profiles: List<Profile>, sort: Sort, category: String? = null): List<Profile> = when (sort) {
            Sort.NEWEST -> profiles.sortedByDescending { category?.let { id -> it.categoryAddedAt[id] } ?: it.addedAt }
            Sort.OLDEST -> profiles.sortedBy { category?.let { id -> it.categoryAddedAt[id] } ?: it.addedAt }
            Sort.AZ -> profiles.sortedBy { it.username.lowercase(Locale.ROOT) }
            Sort.FOLLOWERS -> profiles.sortedWith(compareByDescending<Profile> { it.followers ?: -1L }.thenBy { it.username })
            Sort.ZA -> profiles.sortedByDescending { it.username.lowercase(Locale.ROOT) }
        }
        fun encode(value: Snapshot) = JSONObject().put("categories", JSONArray(value.categories.map {
            JSONObject().put("id", it.id).put("name", it.name)
        })).put("profiles", JSONArray(value.profiles.map {
            JSONObject().put("username", it.username).put("name", it.name).putOpt("avatar", it.avatar)
                .putOpt("followers", it.followers).put("addedAt", it.addedAt).put("categories", JSONArray(it.categories.toList())).put("categoryAddedAt", JSONObject(it.categoryAddedAt))
        }))
        fun decode(root: JSONObject): Snapshot {
            val groups = root.optJSONArray("categories") ?: JSONArray()
            val people = root.getJSONArray("profiles")
            require(groups.length() <= 200 && people.length() <= 10000)
            val categories = (0 until groups.length()).map { i -> groups.getJSONObject(i).let {
                val id = it.getString("id"); val name = it.getString("name").trim()
                require(id.matches(Regex("[A-Za-z0-9_-]{1,80}")) && name.length in 1..60)
                Category(id, name)
            } }
            require(categories.map { it.id }.distinct().size == categories.size)
            val ids = categories.map { it.id }.toSet()
            val profiles = (0 until people.length()).map { i -> people.getJSONObject(i).let {
                val username = it.getString("username"); require(LinkParser.looksLikeUsername(username) == username)
                val memberships = it.optJSONArray("categories") ?: JSONArray()
                val selected = (0 until memberships.length()).map { n -> memberships.getString(n) }.toSet()
                require(ids.containsAll(selected))
                val avatar = it.optString("avatar").takeIf { url -> url.startsWith("https://") && url.length <= 20000 }
                Profile(username, it.optString("name").take(200).ifBlank { username }, avatar,
                    it.optLong("addedAt", i.toLong()).coerceAtLeast(0), selected, selected.associateWith { id ->
                        it.optJSONObject("categoryAddedAt")?.optLong(id, it.optLong("addedAt", i.toLong()))?.coerceAtLeast(0) ?: i.toLong()
                    }, (it.opt("followers") as? Number)?.toLong()?.also { count -> require(count >= 0) })
            } }
            require(profiles.map { it.username.lowercase(Locale.ROOT) }.distinct().size == profiles.size)
            return Snapshot(profiles, categories)
        }
    }
}
