package com.futo.music.logic.equalizer

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable

// Declaration order is the playback priority.
enum class EqualizerScope { SONG, PLAYLIST, ALBUM, ARTIST }

data class EqualizerTarget(val scope: EqualizerScope, val id: Long, val title: String) {
    val key: String get() = "${scope.name.lowercase()}_$id"
}

@Serializable
data class EqualizerProfile(
    val enabled: Boolean = false,
    val advanced: Boolean = false,
    val basicLevels: Map<Int, Int> = emptyMap(),
    val advancedLevels: Map<Int, Int> = emptyMap()
)

data class EqualizerProfileState(
    val targets: List<EqualizerTarget> = emptyList(),
    val savedKeys: Set<String> = emptySet(),
    val active: EqualizerTarget? = null,
    val loading: Boolean = false,
    val globalEnabled: Boolean = false
)

interface EqualizerProfileStore {
    fun read(key: String): EqualizerProfile?
    fun write(key: String, profile: EqualizerProfile)
    fun remove(key: String)
}

class EqualizerProfiles(private val store: EqualizerProfileStore) : EqualizerPreferences {
    private var current = store.read(GENERAL) ?: EqualizerProfile()
    private val mutableState = MutableStateFlow(EqualizerProfileState(globalEnabled = current.enabled))

    val state = mutableState.asStateFlow()

    override var enabled: Boolean
        get() = current.enabled
        set(value) { save(current.copy(enabled = value)) }
    override var advanced: Boolean
        get() = current.advanced
        set(value) { save(current.copy(advanced = value)) }

    var onProfileChanged: (() -> Unit)? = null

    override fun getLevel(frequency: Int): Int =
        (if (advanced) current.advancedLevels else current.basicLevels)[frequency] ?: 0

    override fun saveLevels(bands: List<EqualizerBand>) {
        val levels = bands.associate { it.frequency to it.level }
        save(if (advanced) current.copy(advancedLevels = current.advancedLevels + levels)
            else current.copy(basicLevels = current.basicLevels + levels))
    }

    fun beginContextChange() {
        mutableState.value = state.value.copy(targets = emptyList(), savedKeys = emptySet(), loading = true)
    }

    fun setContext(targets: List<EqualizerTarget>, loading: Boolean = false) {
        require(targets.map { it.scope }.distinct().size == targets.size)
        resolve(targets.filter { it.id > 0 }.sortedBy { it.scope.ordinal }, loading)
    }

    fun setSaved(target: EqualizerTarget, saved: Boolean) {
        if (state.value.loading) return
        if (state.value.targets.none { it.key == target.key }) return
        if (saved == (target.key in state.value.savedKeys)) return
        if (saved) store.write(target.key, current.copy(enabled = true)) else store.remove(target.key)
        resolve(state.value.targets, false, synchronizeEnabled = true)
    }

    fun setGlobalEnabled(enabled: Boolean) {
        if (state.value.loading || state.value.globalEnabled == enabled) return
        val general = store.read(GENERAL) ?: EqualizerProfile()
        store.write(GENERAL, general.copy(enabled = enabled))
        resolve(state.value.targets, false, synchronizeEnabled = true)
    }

    private fun save(profile: EqualizerProfile) {
        current = profile
        store.write(state.value.active?.key ?: GENERAL, profile)
        if (state.value.active == null) mutableState.value = state.value.copy(globalEnabled = profile.enabled)
    }

    private fun resolve(targets: List<EqualizerTarget>, loading: Boolean, synchronizeEnabled: Boolean = false) {
        val profiles = targets.mapNotNull { target -> store.read(target.key)?.let { target to it } }
        val active = profiles.firstOrNull()
        val general = store.read(GENERAL) ?: EqualizerProfile()
        val selected = active?.second ?: general
        val next = if (synchronizeEnabled) selected.copy(enabled = active != null || general.enabled) else selected
        val changed = state.value.active?.key != active?.first?.key || current != next
        current = next
        if (next != selected) store.write(active?.first?.key ?: GENERAL, next)
        mutableState.value = EqualizerProfileState(
            targets = targets,
            savedKeys = profiles.map { it.first.key }.toSet(),
            active = active?.first,
            loading = loading,
            globalEnabled = general.enabled
        )
        if (changed) onProfileChanged?.invoke()
    }

    companion object {
        const val GENERAL = "general"
    }
}
