package com.example.data

import android.content.Context
import android.util.LruCache
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.HandQuality
import com.example.model.SignEntry
import com.example.model.SignSequence
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private val Context.signMadaStore: DataStore<Preferences> by preferencesDataStore(name = "signmada_prefs")

class SignRepository(private val context: Context) {

    private val sequenceCache = LruCache<String, SignSequence>(28)
    @Volatile
    private var cachedEntries: List<SignEntry>? = null

    private object Keys {
        val SAVED_IDS = stringSetPreferencesKey("saved_sign_ids")
        val RECENT_IDS = stringPreferencesKey("recent_sign_ids")
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
    }

    val savedIdsFlow: Flow<Set<String>> = context.signMadaStore.data.map { prefs ->
        prefs[Keys.SAVED_IDS] ?: emptySet()
    }

    val recentIdsFlow: Flow<List<String>> = context.signMadaStore.data.map { prefs ->
        val raw = prefs[Keys.RECENT_IDS].orEmpty()
        if (raw.isBlank()) emptyList() else raw.split(",").filter { it.isNotBlank() }
    }

    val onboardingDoneFlow: Flow<Boolean> = context.signMadaStore.data.map { prefs ->
        prefs[Keys.ONBOARDING_DONE] ?: false
    }

    suspend fun loadCatalog(): List<SignEntry> = withContext(Dispatchers.IO) {
        cachedEntries?.let { return@withContext it }
        val jsonText = context.assets.open("index.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        val arr = JSONArray(jsonText)
        val list = ArrayList<SignEntry>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            list.add(
                SignEntry(
                    id = obj.getString("id"),
                    word = obj.getString("word"),
                    category = obj.getString("category"),
                    sgnFile = obj.getString("sgnFile"),
                    videoFile = obj.optString("videoFile", "").takeIf { it.isNotBlank() && it != "null" },
                    frames = obj.getInt("frames"),
                    bytesNpz = obj.getInt("bytesNpz"),
                    bytesSgn = obj.getInt("bytesSgn"),
                    left = parseQuality(obj.getJSONObject("left")),
                    right = parseQuality(obj.getJSONObject("right"))
                )
            )
        }
        cachedEntries = list
        list
    }

    suspend fun loadSequence(entry: SignEntry): SignSequence = withContext(Dispatchers.IO) {
        sequenceCache.get(entry.id)?.let { return@withContext it }
        val decoded = context.assets.open(entry.sgnFile).use { stream ->
            SgnDecoder.decode(stream)
        }
        sequenceCache.put(entry.id, decoded)
        decoded
    }

    suspend fun toggleSaved(signId: String) {
        context.signMadaStore.edit { prefs ->
            val current = prefs[Keys.SAVED_IDS]?.toMutableSet() ?: mutableSetOf()
            if (!current.add(signId)) {
                current.remove(signId)
            }
            prefs[Keys.SAVED_IDS] = current
        }
    }

    suspend fun recordRecent(signId: String) {
        context.signMadaStore.edit { prefs ->
            val current = prefs[Keys.RECENT_IDS]
                .orEmpty()
                .split(",")
                .filter { it.isNotBlank() && it != signId }
            val updated = (listOf(signId) + current).take(12)
            prefs[Keys.RECENT_IDS] = updated.joinToString(",")
        }
    }

    suspend fun setOnboardingDone() {
        context.signMadaStore.edit { prefs ->
            prefs[Keys.ONBOARDING_DONE] = true
        }
    }

    private fun parseQuality(obj: JSONObject): HandQuality {
        val realPct = if (obj.isNull("realPct")) null else obj.getInt("realPct")
        return HandQuality(
            raised = obj.getInt("raised"),
            detected = obj.getInt("detected"),
            realPct = realPct
        )
    }
}
