package com.futo.music.logic.equalizer

import com.futo.music.constructs.Event1
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class EqualizerBand(val frequency: Int, val level: Int)

enum class EqualizerStatus { WAITING, READY, NO_CONTROL, UNAVAILABLE }

data class EqualizerState(
    val enabled: Boolean = false,
    val advanced: Boolean = false,
    val advancedUnavailable: Boolean = false,
    val status: EqualizerStatus = EqualizerStatus.WAITING,
    val bands: List<EqualizerBand> = emptyList(),
    val minimum: Int = 0,
    val maximum: Int = 0,
    val presets: List<String> = emptyList()
)

interface EqualizerEffect {
    val frequencies: List<Int>
    val levelRange: IntRange
    val presets: List<String>
    val hasControl: Boolean
    var onControlChanged: (() -> Unit)?

    fun setEnabled(enabled: Boolean)
    fun setLevel(band: Int, level: Int)
    fun getLevel(band: Int): Int
    fun usePreset(index: Int)
    fun release()
}

interface EqualizerPreferences {
    var enabled: Boolean
    var advanced: Boolean
    fun getLevel(frequency: Int): Int
    fun saveLevels(bands: List<EqualizerBand>)
}

// Owned by the playback service; all calls and effect callbacks run on the main thread.
class EqualizerController(
    private val preferences: EqualizerPreferences,
    private val createEffect: (Int, Boolean) -> EqualizerEffect,
    private val onError: (Exception) -> Unit
) {
    private var effect: EqualizerEffect? = null
    private var sessionId = 0
    private val mutableState = MutableStateFlow(EqualizerState(enabled = preferences.enabled, advanced = preferences.advanced))

    val state = mutableState.asStateFlow()

    val onStateChanged = Event1<EqualizerState>()

    fun attach(audioSessionId: Int) {
        if (audioSessionId == sessionId && effect != null) return
        releaseEffect()
        sessionId = audioSessionId
        updateState(EqualizerState(enabled = preferences.enabled, advanced = preferences.advanced))
        // Session zero is the global mix, never attach an app effect to it.
        if (audioSessionId <= 0) return
        safely {
            try {
                createAndRestore()
            } catch (ex: Exception) {
                if (!preferences.advanced) throw ex
                onError(ex)
                releaseEffect()
                preferences.advanced = false
                updateState(state.value.copy(advanced = false, advancedUnavailable = true))
                createAndRestore()
            }
        }
    }

    fun reloadPreferences() {
        val current = effect
        if (current == null || state.value.advanced != preferences.advanced) {
            releaseEffect()
            attach(sessionId)
        } else {
            updateState(state.value.copy(enabled = preferences.enabled, advancedUnavailable = false))
            safely { restore(current) }
        }
    }

    fun setAdvanced(advanced: Boolean) {
        if (preferences.advanced == advanced) return
        preferences.advanced = advanced
        releaseEffect()
        attach(sessionId)
    }

    private fun createAndRestore() {
        val current = createEffect(sessionId, preferences.advanced)
        effect = current
        require(current.frequencies.isNotEmpty() && !current.levelRange.isEmpty())
        current.onControlChanged = {
            if (effect === current) safely { restore(current) }
        }
        restore(current)
    }

    fun setEnabled(enabled: Boolean) {
        preferences.enabled = enabled
        updateState(state.value.copy(enabled = enabled))
        val current = effect
        if (current == null) {
            attach(sessionId)
        } else if (state.value.status == EqualizerStatus.READY) {
            safely { current.setEnabled(enabled) }
        }
    }

    fun setBandLevel(index: Int, level: Int) {
        val current = effect ?: return
        if (state.value.status != EqualizerStatus.READY || index !in state.value.bands.indices) return
        safely {
            current.setLevel(index, level.coerceIn(current.levelRange))
            saveAndPublish(current)
        }
    }

    fun usePreset(index: Int) {
        val current = effect ?: return
        if (state.value.status != EqualizerStatus.READY || index !in state.value.presets.indices) return
        safely {
            current.usePreset(index)
            saveAndPublish(current)
        }
    }

    fun reset() {
        val current = effect ?: return
        if (state.value.status != EqualizerStatus.READY) return
        safely {
            current.frequencies.indices.forEach { current.setLevel(it, 0.coerceIn(current.levelRange)) }
            saveAndPublish(current)
        }
    }

    fun release() {
        releaseEffect()
        sessionId = 0
        updateState(EqualizerState(enabled = preferences.enabled, advanced = preferences.advanced))
    }

    private fun restore(current: EqualizerEffect) {
        if (!current.hasControl) {
            updateState(state.value.copy(status = EqualizerStatus.NO_CONTROL))
            return
        }
        current.frequencies.forEachIndexed { index, frequency ->
            current.setLevel(index, preferences.getLevel(frequency).coerceIn(current.levelRange))
        }
        current.setEnabled(preferences.enabled)
        publish(current)
    }

    private fun saveAndPublish(current: EqualizerEffect) {
        publish(current)
        preferences.saveLevels(state.value.bands)
    }

    private fun publish(current: EqualizerEffect) {
        updateState(EqualizerState(
            enabled = preferences.enabled,
            advanced = preferences.advanced,
            advancedUnavailable = state.value.advancedUnavailable,
            status = EqualizerStatus.READY,
            bands = current.frequencies.mapIndexed { index, frequency ->
                EqualizerBand(frequency, current.getLevel(index))
            },
            minimum = current.levelRange.first,
            maximum = current.levelRange.last,
            presets = current.presets
        ))
    }

    private fun updateState(next: EqualizerState) {
        if (mutableState.value == next) return
        mutableState.value = next
        onStateChanged.emit(next)
    }

    private fun safely(action: () -> Unit) {
        try {
            action()
        } catch (ex: Exception) {
            onError(ex)
            releaseEffect()
            updateState(state.value.copy(status = EqualizerStatus.UNAVAILABLE))
        }
    }

    private fun releaseEffect() {
        val previous = effect
        effect = null
        try {
            previous?.release()
        } catch (ex: Exception) {
            onError(ex)
        }
    }
}
