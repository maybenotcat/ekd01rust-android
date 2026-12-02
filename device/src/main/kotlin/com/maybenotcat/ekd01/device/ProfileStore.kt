package com.maybenotcat.ekd01.device

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

data class DisplayProfile(
    val id: ProfileId,
    val name: String,
    val address: String,
    val stableIdentity: String? = null,
    val reconnect: Boolean = false,
)

internal fun validateProfileIdentities(profiles: List<DisplayProfile>) {
    require(profiles.map { it.id }.distinct().size == profiles.size) { "Duplicate profile identity" }
    require(profiles.map { it.address.uppercase() }.distinct().size == profiles.size) { "Display address already belongs to another profile" }
    val identities = profiles.mapNotNull { it.stableIdentity }
    require(identities.distinct().size == identities.size) { "Display already belongs to another profile" }
}
private val Context.profileDataStore by preferencesDataStore(name = "display_profiles")

/** Metadata only. BLE keys are owned by Android bonding, not this DataStore. */
class ProfileStore(context: Context) {
    private val store = context.applicationContext.profileDataStore
    val profiles: Flow<List<DisplayProfile>> = store.data.map { decode(it[PROFILES]) }
    val selected: Flow<ProfileId?> = store.data.map { it[SELECTED]?.let(::ProfileId) }

    suspend fun put(profile: DisplayProfile) {
        store.edit { data ->
            val entries = decode(data[PROFILES]).toMutableList()
            val index = entries.indexOfFirst { it.id == profile.id }
            if (index >= 0) entries[index] = profile else entries += profile
            data[PROFILES] = encode(entries)
            if (data[SELECTED] == null) data[SELECTED] = profile.id.value
        }
    }
    suspend fun update(id: ProfileId, transform: (DisplayProfile) -> DisplayProfile) {
        store.edit { data ->
            val entries = decode(data[PROFILES]).map { if (it.id == id) transform(it).also { next -> require(next.id == id) } else it }
            require(entries.any { it.id == id })
            data[PROFILES] = encode(entries)
        }
    }
    suspend fun select(id: ProfileId) {
        store.edit { data ->
            require(decode(data[PROFILES]).any { it.id == id })
            data[SELECTED] = id.value
        }
    }
    suspend fun remove(id: ProfileId) {
        store.edit { data ->
            val entries = decode(data[PROFILES]).filterNot { it.id == id }
            data[PROFILES] = encode(entries)
            if (data[SELECTED] == id.value) {
                entries.firstOrNull()?.let { data[SELECTED] = it.id.value } ?: data.remove(SELECTED)
            }
        }
    }
    private fun encode(profiles: List<DisplayProfile>): String {
        validateProfileIdentities(profiles)
        return JSONArray().apply {
            profiles.forEach { profile ->
                put(JSONObject().apply {
                    put("id", profile.id.value)
                    put("name", profile.name)
                    put("address", profile.address)
                    put("identity", profile.stableIdentity ?: JSONObject.NULL)
                    put("reconnect", profile.reconnect)
                })
            }
        }.toString()
    }
    private fun decode(text: String?): List<DisplayProfile> {
        if (text == null) return emptyList()
        val array = JSONArray(text)
        val profiles = (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            DisplayProfile(ProfileId(item.getString("id")), item.getString("name"), item.getString("address"),
                if (item.isNull("identity")) null else item.getString("identity"), item.optBoolean("reconnect"))
        }
        validateProfileIdentities(profiles)
        return profiles
    }
    private companion object {
        val PROFILES = stringPreferencesKey("profiles_v1")
        val SELECTED = stringPreferencesKey("selected_profile")
    }
}
