package com.futo.music.logic.equalizer

import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing
import kotlin.math.roundToInt
import kotlin.math.sqrt

internal object AdvancedEqualizerBands {
    val frequencies = listOf(31_250, 62_500, 125_000, 250_000, 500_000, 1_000_000, 2_000_000, 4_000_000, 8_000_000, 16_000_000)
    val presets = linkedMapOf(
        "Flat" to listOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 0),
        "Bass boost" to listOf(5, 4, 3, 1, 0, 0, 0, 0, 0, 0),
        "Warm" to listOf(2, 3, 2, 1, 0, 0, -1, -1, -2, -2),
        "Vocal" to listOf(-2, -2, -1, 0, 1, 3, 3, 2, 0, -1),
        "Bright" to listOf(0, 0, -1, -1, 0, 1, 2, 3, 3, 2)
    )

    fun cutoffHz(index: Int): Float = if (index == frequencies.lastIndex) 24_000f
        else sqrt(frequencies[index].toDouble() * frequencies[index + 1]).toFloat() / 1000f

    fun headroomDb(levels: List<Int>): Float = -(levels.maxOrNull() ?: 0).coerceAtLeast(0) / 100f
}

internal class AdvancedEqualizerEffect(sessionId: Int) : EqualizerEffect {
    private val effect = DynamicsProcessing(0, sessionId, createConfig())

    override val frequencies = AdvancedEqualizerBands.frequencies
    override val levelRange = -1500..1500
    override val presets = AdvancedEqualizerBands.presets.keys.toList()
    override val hasControl: Boolean get() = effect.hasControl()
    override var onControlChanged: (() -> Unit)? = null
        set(value) {
            field = value
            effect.setControlStatusListener { _, _ -> onControlChanged?.invoke() }
        }

    override fun setEnabled(enabled: Boolean) {
        check(effect.setEnabled(enabled) == AudioEffect.SUCCESS)
    }

    override fun setLevel(band: Int, level: Int) {
        val nextLevels = frequencies.indices.map { if (it == band) level else getLevel(it) }
        // Lower input gain before boosting to avoid transient clipping.
        val oldHeadroom = effect.getInputGainByChannelIndex(0)
        val headroom = AdvancedEqualizerBands.headroomDb(nextLevels)
        effect.setInputGainAllChannelsTo(minOf(oldHeadroom, headroom))
        effect.setPreEqBandAllChannelsTo(band, DynamicsProcessing.EqBand(true, AdvancedEqualizerBands.cutoffHz(band), level / 100f))
        effect.setInputGainAllChannelsTo(headroom)
    }

    override fun getLevel(band: Int): Int = (effect.getPreEqBandByChannelIndex(0, band).gain * 100).roundToInt()

    override fun usePreset(index: Int) {
        AdvancedEqualizerBands.presets.getValue(presets[index]).forEachIndexed { band, db -> setLevel(band, db * 100) }
    }

    override fun release() = effect.release()

    companion object {
        private fun createConfig(): DynamicsProcessing.Config {
            val eq = DynamicsProcessing.Eq(true, true, AdvancedEqualizerBands.frequencies.size)
            AdvancedEqualizerBands.frequencies.indices.forEach { band ->
                eq.setBand(band, DynamicsProcessing.EqBand(true, AdvancedEqualizerBands.cutoffHz(band), 0f))
            }
            // Android expands this identical channel configuration to the session's channel count.
            return DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 1,
                true, AdvancedEqualizerBands.frequencies.size, false, 0, false, 0, false
            ).setPreEqAllChannelsTo(eq)
                .setPreferredFrameDuration(64f)
                .setInputGainAllChannelsTo(0f).build()
        }
    }
}
