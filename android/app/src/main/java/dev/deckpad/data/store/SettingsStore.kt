package dev.deckpad.data.store

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.deckpad.data.model.DeckJson
import dev.deckpad.data.model.PairedPc
import dev.deckpad.data.net.sha256Hex
import java.security.MessageDigest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "deckpad")

/** Local phone settings that override the deck's defaults. null = follow the PC's config. */
data class LocalPrefs(
    val haptics: Boolean? = null,
    val keepScreenOn: Boolean? = null,
    val immersive: Boolean = true,
)

class SettingsStore(private val context: Context) {
    private object Keys {
        val deviceId = stringPreferencesKey("device_id")
        val pairedPc = stringPreferencesKey("paired_pc")
        val haptics = stringPreferencesKey("haptics")          // "on" | "off" | absent
        val keepScreenOn = stringPreferencesKey("keep_screen_on")
        val immersive = booleanPreferencesKey("immersive")
        val setup = booleanPreferencesKey("setup_open")
        val editPin = stringPreferencesKey("edit_pin_hash")
    }

    /** null while loading is represented by the caller; this emits the stored value. */
    val pairedPc: Flow<PairedPc?> = context.dataStore.data.map { prefs ->
        prefs[Keys.pairedPc]?.let { runCatching { DeckJson.decodeFromString(PairedPc.serializer(), it) }.getOrNull() }
    }

    val localPrefs: Flow<LocalPrefs> = context.dataStore.data.map { prefs ->
        LocalPrefs(
            haptics = prefs[Keys.haptics]?.let { it == "on" },
            keepScreenOn = prefs[Keys.keepScreenOn]?.let { it == "on" },
            immersive = prefs[Keys.immersive] ?: true,
        )
    }

    suspend fun deviceId(): String {
        val existing = context.dataStore.data.first()[Keys.deviceId]
        if (existing != null) return existing
        val id = "android-" + UUID.randomUUID().toString().replace("-", "").take(20)
        context.dataStore.edit { it[Keys.deviceId] = id }
        return id
    }

    suspend fun savePairedPc(pc: PairedPc?) {
        context.dataStore.edit { prefs ->
            if (pc == null) prefs.remove(Keys.pairedPc)
            else prefs[Keys.pairedPc] = DeckJson.encodeToString(PairedPc.serializer(), pc)
        }
    }

    suspend fun setHaptics(on: Boolean) {
        context.dataStore.edit { it[Keys.haptics] = if (on) "on" else "off" }
    }

    suspend fun setKeepScreenOn(on: Boolean) {
        context.dataStore.edit { it[Keys.keepScreenOn] = if (on) "on" else "off" }
    }

    suspend fun setImmersive(on: Boolean) {
        context.dataStore.edit { it[Keys.immersive] = on }
    }

    /** True from pairing until the first-run steps (look, starter deck) are done or skipped. */
    val setupOpen: Flow<Boolean> = context.dataStore.data.map { it[Keys.setup] ?: false }

    suspend fun setSetupOpen(open: Boolean) {
        context.dataStore.edit { it[Keys.setup] = open }
    }

    // ---- editing PIN (stored on this phone only, as a salted hash) ----------------------------
    val hasEditPin: Flow<Boolean> = context.dataStore.data.map { it[Keys.editPin] != null }

    suspend fun setEditPin(pin: String?) {
        context.dataStore.edit { prefs ->
            if (pin.isNullOrEmpty()) prefs.remove(Keys.editPin) else prefs[Keys.editPin] = hashPin(pin)
        }
    }

    suspend fun checkEditPin(pin: String): Boolean {
        val stored = context.dataStore.data.first()[Keys.editPin] ?: return true
        return MessageDigest.isEqual(stored.toByteArray(), hashPin(pin).toByteArray())
    }

    private suspend fun hashPin(pin: String): String = sha256Hex(("deckpad-pin:" + deviceId() + ":" + pin).toByteArray())
}
