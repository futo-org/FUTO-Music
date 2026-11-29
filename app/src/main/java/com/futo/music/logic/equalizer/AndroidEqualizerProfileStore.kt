package com.futo.music.logic.equalizer

import android.content.SharedPreferences
import androidx.core.content.edit
import com.futo.music.logging.Logger
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal class AndroidEqualizerProfileStore(private val preferences: SharedPreferences) : EqualizerProfileStore {
    private val json = Json { ignoreUnknownKeys = true }

    override fun read(key: String): EqualizerProfile? {
        val saved = preferences.getString("profile_$key", null)
        if (saved != null) {
            return try { json.decodeFromString<EqualizerProfile>(saved) }
            catch (ex: Exception) {
                Logger.w("EqualizerProfiles", "Could not read saved EQ profile", ex)
                null
            }
        }
        if (key != EqualizerProfiles.GENERAL) return null
        return EqualizerProfile(
            preferences.getBoolean("enabled", false),
            preferences.getBoolean("advanced", false),
            legacyLevels("band_"),
            legacyLevels("advanced_band_")
        )
    }

    override fun write(key: String, profile: EqualizerProfile) {
        preferences.edit { putString("profile_$key", json.encodeToString(profile)) }
    }

    override fun remove(key: String) {
        preferences.edit { remove("profile_$key") }
    }

    private fun legacyLevels(prefix: String): Map<Int, Int> = preferences.all.mapNotNull { (key, value) ->
        if (!key.startsWith(prefix)) return@mapNotNull null
        val frequency = key.removePrefix(prefix).toIntOrNull() ?: return@mapNotNull null
        (value as? Int)?.let { frequency to it }
    }.toMap()
}
