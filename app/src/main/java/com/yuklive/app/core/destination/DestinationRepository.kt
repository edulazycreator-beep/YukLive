package com.yuklive.app.core.destination

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.yuklive.app.core.security.CryptoManager
import com.yuklive.app.core.settings.enumOr
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.yuklive.app.core.license.LicenseManager
import com.yuklive.app.core.license.ProFeature
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

private val Context.destinationStore: DataStore<Preferences> by preferencesDataStore(name = "destinations")

data class DestinationState(
    val destinations: List<Destination> = emptyList(),
    val selectedId: String? = null,
    /** Live ke beberapa platform sekaligus dinyalakan (dan lisensinya ada). */
    val multi: Boolean = false,
    /** Yang ikut disiari selain [selected]. */
    val alsoIds: Set<String> = emptySet(),
) {
    val selected: Destination? get() = destinations.firstOrNull { it.id == selectedId } ?: destinations.firstOrNull()

    /**
     * Semua yang dituju saat GO LIVE; yang pertama menjadi siaran utama. Platform tambahan hanya lewat RTMP, jadi satu
     * tujuan SRT atau RTSP selalu menjadi yang utama.
     */
    val targets: List<Destination> get() {
        val first = selected ?: return emptyList()
        if (!multi) return listOf(first)
        val all = (listOf(first) + destinations.filter { it.id in alsoIds && it.id != first.id }).sortedBy { it.isRtmp }
        return (all.take(1) + all.drop(1).filter { it.isRtmp }).take(MAX_TARGETS)
    }

    fun isOn(d: Destination): Boolean = targets.any { it.id == d.id }

    /** Boleh ditekan: sudah dipilih, atau masih ada tempat. */
    fun canPick(d: Destination): Boolean =
        !multi || isOn(d) || (targets.size < MAX_TARGETS && (d.isRtmp || targets.all { it.isRtmp }))

    /** Keadaan setelah [id] ditekan. Paling sedikit selalu ada satu tujuan. */
    fun pick(id: String): DestinationState {
        val d = destinations.firstOrNull { it.id == id } ?: return this
        if (!multi) return copy(selectedId = id, alsoIds = alsoIds - id)
        val now = targets.map { it.id }
        val next = if (id in now) (now - id).ifEmpty { return this } else if (canPick(d)) now + id else return this
        return copy(selectedId = next.first(), alsoIds = next.drop(1).toSet())
    }

    companion object {
        const val MAX_TARGETS = 3
    }
}

/**
 * Menyimpan tujuan stream. Stream key disimpan terenkripsi (AES-GCM, kunci di Android Keystore).
 */
@Singleton
class DestinationRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val crypto: CryptoManager,
    private val license: LicenseManager,
) {
    private val listKey = stringPreferencesKey("list_json")
    private val selectedKey = stringPreferencesKey("selected_id")
    private val multiKey = booleanPreferencesKey("multi")
    private val alsoKey = stringSetPreferencesKey("also_ids")

    val state: Flow<DestinationState> = context.destinationStore.data.combine(license.state) { prefs, _ -> read(prefs) }
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)

    private fun read(prefs: Preferences) = DestinationState(
        destinations = decode(prefs[listKey]), selectedId = prefs[selectedKey],
        multi = prefs[multiKey] == true && license.allows(ProFeature.Multi), alsoIds = prefs[alsoKey].orEmpty(),
    )

    suspend fun current(): DestinationState = state.first()

    suspend fun setMulti(on: Boolean) {
        context.destinationStore.edit { it[multiKey] = on }
    }

    /** Tujuan ditekan di daftar: menggantikan yang lama, atau ikut / dilepas saat live ke beberapa platform. */
    suspend fun pick(id: String) {
        context.destinationStore.edit { prefs ->
            val next = read(prefs).pick(id)
            next.selectedId?.let { prefs[selectedKey] = it }
            prefs[alsoKey] = next.alsoIds
        }
    }

    suspend fun save(destination: Destination) {
        context.destinationStore.edit { prefs ->
            val list = decode(prefs[listKey]).toMutableList()
            val index = list.indexOfFirst { it.id == destination.id }
            if (index >= 0) list[index] = destination else list += destination
            prefs[listKey] = encode(list)
            if (prefs[selectedKey] == null) prefs[selectedKey] = destination.id
        }
    }

    suspend fun delete(id: String) {
        context.destinationStore.edit { prefs ->
            val list = decode(prefs[listKey]).filterNot { it.id == id }
            prefs[listKey] = encode(list)
            prefs[alsoKey] = prefs[alsoKey].orEmpty() - id
            if (prefs[selectedKey] == id) {
                list.firstOrNull()?.let { prefs[selectedKey] = it.id } ?: prefs.remove(selectedKey)
            }
        }
    }

    suspend fun select(id: String) {
        context.destinationStore.edit { it[selectedKey] = id }
    }

    private fun encode(list: List<Destination>): String = JSONArray().apply {
        list.forEach { d ->
            put(
                JSONObject()
                    .put("id", d.id)
                    .put("platform", d.platform.name)
                    .put("name", d.name)
                    .put("server", d.server)
                    .put("key", crypto.encrypt(d.streamKey))
                    .put("srtLatency", d.srtLatencyMs)
                    .put("srtPass", if (d.srtPassphrase.isEmpty()) "" else crypto.encrypt(d.srtPassphrase)),
            )
        }
    }.toString()

    private fun decode(json: String?): List<Destination> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Destination(
                    id = o.getString("id"),
                    platform = enumOr(o.optString("platform"), Platform.CustomRtmp),
                    name = o.optString("name"),
                    server = o.optString("server"),
                    streamKey = crypto.decrypt(o.optString("key")),
                    srtLatencyMs = o.optInt("srtLatency", 0),
                    srtPassphrase = o.optString("srtPass").let { if (it.isEmpty()) "" else crypto.decrypt(it) },
                )
            }
        }.getOrDefault(emptyList())
    }
}
