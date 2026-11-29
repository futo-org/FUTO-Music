package com.futo.music.logic.equalizer

import android.content.Context
import android.media.audiofx.AudioEffect
import android.media.audiofx.Equalizer
import com.futo.music.RootApplication
import com.futo.music.logging.Logger

object PlaybackEqualizer {
    val profiles by lazy {
        EqualizerProfiles(AndroidEqualizerProfileStore(
            RootApplication.applicationContext.getSharedPreferences("equalizer", Context.MODE_PRIVATE)
        ))
    }

    val controller by lazy {
        EqualizerController(
            profiles,
            { session, advanced -> if (advanced) AdvancedEqualizerEffect(session) else AndroidEqualizerEffect(session) },
            { Logger.w("PlaybackEqualizer", "Equalizer unavailable", it) }
        ).also { controller -> profiles.onProfileChanged = { controller.reloadPreferences() } }
    }
}

private class AndroidEqualizerEffect(sessionId: Int) : EqualizerEffect {
    private val equalizer = Equalizer(0, sessionId)

    override val frequencies: List<Int>
        get() = (0 until equalizer.numberOfBands).map { equalizer.getCenterFreq(it.toShort()) }
    override val levelRange: IntRange
        get() = equalizer.bandLevelRange.let { it[0].toInt()..it[1].toInt() }
    override val presets: List<String>
        get() = (0 until equalizer.numberOfPresets).map { equalizer.getPresetName(it.toShort()) }
    override val hasControl: Boolean get() = equalizer.hasControl()
    override var onControlChanged: (() -> Unit)? = null
        set(value) {
            field = value
            equalizer.setControlStatusListener { _, _ -> onControlChanged?.invoke() }
        }

    override fun setEnabled(enabled: Boolean) {
        check(equalizer.setEnabled(enabled) == AudioEffect.SUCCESS)
    }

    override fun setLevel(band: Int, level: Int) = equalizer.setBandLevel(band.toShort(), level.toShort())
    override fun getLevel(band: Int): Int = equalizer.getBandLevel(band.toShort()).toInt()
    override fun usePreset(index: Int) = equalizer.usePreset(index.toShort())

    override fun release() {
        equalizer.release()
    }
}
