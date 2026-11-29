package com.futo.music.ui.dialogs

import android.app.Dialog
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageButton
import android.widget.FrameLayout
import android.view.Window
import androidx.core.graphics.drawable.toDrawable
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.ToggleButton
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.SwitchCompat
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.lifecycleScope
import com.futo.music.R
import com.futo.music.logic.equalizer.EqualizerProfileState
import com.futo.music.logic.equalizer.EqualizerScope
import com.futo.music.logic.equalizer.EqualizerTarget
import com.futo.music.logic.equalizer.EqualizerState
import com.futo.music.logic.equalizer.EqualizerStatus
import com.futo.music.logic.equalizer.PlaybackEqualizer
import com.futo.music.ui.views.equalizer.EqualizerBandView
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class EqualizerDialog : DialogFragment() {
    private val scopeSwitches = mutableMapOf<EqualizerScope, ToggleButton>()
    private var displayedTargets = emptyMap<EqualizerScope, EqualizerTarget>()
    private var displayedActiveKey: String? = null
    private var profileCollection: Job? = null
    private lateinit var globalToggle: ToggleButton
    private lateinit var enableSwitch: SwitchCompat
    private lateinit var advancedSwitch: SwitchCompat
    private lateinit var status: TextView
    private lateinit var range: TextView
    private lateinit var graph: View
    private lateinit var bands: LinearLayout
    private lateinit var handle: View
    private lateinit var presets: Button
    private lateinit var reset: ImageButton
    private val columns = mutableListOf<EqualizerBandView>()
    private var bandFrequencies = emptyList<Int>()
    private var columnsPerRow = 0
    private var collection: Job? = null
    private var presetDialog: AlertDialog? = null
    private var rendering = false
    private var selectedPreset: String? = null
    private var presetLevels = emptyList<Int>()

    private val controller get() = PlaybackEqualizer.controller
    private val profiles get() = PlaybackEqualizer.profiles

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val content = layoutInflater.inflate(R.layout.dialog_equalizer, FrameLayout(requireContext()), false).apply { clipToOutline = true }
        enableSwitch = content.findViewById(R.id.equalizer_enabled)
        advancedSwitch = content.findViewById(R.id.equalizer_advanced)
        status = content.findViewById(R.id.equalizer_status)
        range = content.findViewById(R.id.equalizer_range)
        graph = content.findViewById(R.id.equalizer_graph)
        bands = content.findViewById(R.id.equalizer_bands)
        handle = content.findViewById(R.id.equalizer_handle)
        presets = content.findViewById(R.id.equalizer_presets)
        reset = content.findViewById(R.id.equalizer_reset)
        globalToggle = content.findViewById(R.id.equalizer_scope_global)
        setScopeIcon(globalToggle, R.drawable.ic_equalizer_global)
        globalToggle.setOnCheckedChangeListener { _, checked ->
            if (!rendering) profiles.setGlobalEnabled(checked)
        }
        val scopeIds = listOf(R.id.equalizer_scope_song, R.id.equalizer_scope_playlist,
            R.id.equalizer_scope_album, R.id.equalizer_scope_artist)
        val icons = listOf(R.drawable.ic_music_note, R.drawable.ic_playlist,
            R.drawable.ic_album, R.drawable.ic_artist)
        EqualizerScope.entries.forEachIndexed { index, scope ->
            val toggle = content.findViewById<ToggleButton>(scopeIds[index])
            setScopeIcon(toggle, icons[index])
            toggle.setOnCheckedChangeListener { _, checked ->
                if (!rendering) displayedTargets[scope]?.let { profiles.setSaved(it, checked) }
            }
            scopeSwitches[scope] = toggle
        }
        selectedPreset = savedInstanceState?.getString("preset")
        presetLevels = savedInstanceState?.getIntArray("levels")?.toList() ?: emptyList()
        enableSwitch.setOnCheckedChangeListener { _, enabled ->
            if (!rendering) controller.setEnabled(enabled)
        }
        advancedSwitch.setOnCheckedChangeListener { _, advanced ->
            if (!rendering) {
                selectedPreset = null
                controller.setAdvanced(advanced)
            }
        }
        bands.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> bands.post { resizeColumns() } }
        presets.setOnClickListener {
            val state = controller.state.value
            val profileKey = profiles.state.value.active?.key
            val targets = profiles.state.value.targets
            presetDialog = AlertDialog.Builder(requireContext())
                .setTitle(R.string.equalizer_presets)
                .setItems(state.presets.toTypedArray()) { _, index ->
                    if (profiles.state.value.active?.key == profileKey && profiles.state.value.targets == targets &&
                        controller.state.value.advanced == state.advanced && controller.state.value.presets == state.presets) {
                        controller.usePreset(index)
                        selectedPreset = state.presets[index]
                        presetLevels = controller.state.value.bands.map { it.level }
                        render(controller.state.value)
                    }
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show().also { popup ->
                    popup.window?.setBackgroundDrawableResource(R.drawable.background_equalizer_panel)
                    popup.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(requireContext().getColor(R.color.equalizer_accent))
                }
        }
        reset.setOnClickListener {
            selectedPreset = null
            controller.reset()
        }
        content.findViewById<View>(R.id.equalizer_done).setOnClickListener { dismiss() }
        return Dialog(requireContext()).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setContentView(content)
            setCanceledOnTouchOutside(true)
            window?.setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
            window?.setDimAmount(0.7f)
        }
    }

    override fun onStart() {
        super.onStart()
        sizeWindow()
        collection = lifecycleScope.launch { controller.state.collect { render(it) } }
        profileCollection = lifecycleScope.launch {
            profiles.state.collect {
                renderProfiles(it)
                render(controller.state.value)
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        sizeWindow()
        resizeColumns()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("preset", selectedPreset)
        outState.putIntArray("levels", presetLevels.toIntArray())
    }

    override fun onStop() {
        presetDialog?.dismiss()
        presetDialog = null
        profileCollection?.cancel()
        profileCollection = null
        collection?.cancel()
        collection = null
        super.onStop()
    }

    override fun onDestroyView() {
        columns.clear()
        bandFrequencies = emptyList()
        super.onDestroyView()
    }

    private fun sizeWindow() {
        val window = dialog?.window ?: return
        val density = resources.displayMetrics.density
        val width = minOf((resources.configuration.screenWidthDp * density).roundToInt() - (24 * density).roundToInt(), (600 * density).roundToInt())
        window.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
        window.setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        window.attributes = window.attributes.apply { y = (12 * density).roundToInt() }
    }

    private fun resizeColumns() {
        if (columns.isEmpty() || bands.width == 0) return
        val density = resources.displayMetrics.density
        val fontScale = resources.configuration.fontScale.coerceAtLeast(1f)
        val capacity = (bands.width / (48 * density * fontScale)).toInt().coerceAtLeast(1)
        val rows = (columns.size + capacity - 1) / capacity
        val count = (columns.size + rows - 1) / rows
        val width = bands.width / count
        val height = ((if (rows > 1) 120 else 208) * density * fontScale).roundToInt()
        val layoutChanged = columnsPerRow != count || bands.childCount != rows || columns.any {
            it.layoutParams.width != width || it.layoutParams.height != height
        }
        if (!layoutChanged) return
        columns.forEach { (it.parent as? ViewGroup)?.removeView(it) }
        bands.removeAllViews()
        columnsPerRow = count
        handle.visibility = if (rows > 1) View.GONE else View.VISIBLE
        columns.chunked(count).forEach { group ->
            val row = LinearLayout(requireContext()).apply { orientation = LinearLayout.HORIZONTAL }
            group.forEach { column ->
                column.isCompact = rows > 1
                row.addView(column, LinearLayout.LayoutParams(width, height))
            }
            bands.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height))
        }
    }

    private fun setScopeIcon(toggle: ToggleButton, resource: Int) {
        val icon = AppCompatResources.getDrawable(requireContext(), resource)!!.mutate()
        val size = (20 * resources.displayMetrics.density).roundToInt()
        icon.setBounds(0, 0, size, size)
        toggle.setCompoundDrawablesRelative(null, icon, null, null)
    }

    private fun renderProfiles(state: EqualizerProfileState) {
        rendering = true
        if (displayedActiveKey != state.active?.key || displayedTargets.values.toSet() != state.targets.toSet()) {
            selectedPreset = null
            presetDialog?.dismiss()
            presetDialog = null
        }
        globalToggle.isChecked = state.globalEnabled
        globalToggle.isEnabled = !state.loading
        globalToggle.alpha = if (globalToggle.isEnabled) 1f else 0.4f
        globalToggle.compoundDrawablesRelative[1]?.setTint(requireContext().getColor(
            if (state.globalEnabled) R.color.white else R.color.gray_ac))
        globalToggle.contentDescription = getString(
            if (state.globalEnabled) R.string.equalizer_global_disable else R.string.equalizer_global_enable)
        globalToggle.tooltipText = globalToggle.contentDescription
        displayedActiveKey = state.active?.key
        displayedTargets = state.targets.associateBy { it.scope }
        scopeSwitches.forEach { (scope, toggle) ->
            val target = displayedTargets[scope]
            toggle.isChecked = target?.key in state.savedKeys
            toggle.isEnabled = target != null && !state.loading
            toggle.alpha = if (toggle.isEnabled) 1f else 0.4f
            toggle.compoundDrawablesRelative[1]?.setTint(requireContext().getColor(
                if (toggle.isChecked) R.color.white else R.color.gray_ac))
            val description = if (target == null) getString(R.string.equalizer_scope_unavailable, toggle.text)
                else getString(if (toggle.isChecked) R.string.equalizer_scope_remove else R.string.equalizer_scope_save,
                    toggle.text, target.title)
            toggle.contentDescription = description
            toggle.tooltipText = description
        }
        rendering = false
    }

    private fun render(state: EqualizerState) {
        rendering = true
        enableSwitch.isChecked = state.enabled
        advancedSwitch.isChecked = state.advanced
        status.text = when {
            state.status == EqualizerStatus.WAITING -> getString(R.string.equalizer_waiting)
            state.status == EqualizerStatus.NO_CONTROL -> getString(R.string.equalizer_no_control)
            state.status == EqualizerStatus.UNAVAILABLE -> getString(R.string.equalizer_unavailable)
            state.advancedUnavailable -> getString(R.string.equalizer_advanced_unavailable)
            !state.enabled -> getString(R.string.equalizer_off)
            else -> ""
        }
        status.visibility = if (status.text.isBlank()) View.GONE else View.VISIBLE
        enableSwitch.isEnabled = !profiles.state.value.loading
        advancedSwitch.isEnabled = !profiles.state.value.loading
        val ready = state.status == EqualizerStatus.READY && !profiles.state.value.loading
        presets.isEnabled = ready && state.presets.isNotEmpty()
        reset.isEnabled = ready
        presets.alpha = if (presets.isEnabled) 1f else 0.45f
        reset.alpha = if (ready) 1f else 0.45f
        val levels = state.bands.map { it.level }
        if (presetLevels != levels) selectedPreset = null
        presets.text = selectedPreset ?: getString(if (levels.all { it == 0 }) R.string.equalizer_flat else R.string.equalizer_custom)
        presets.contentDescription = getString(R.string.equalizer_preset_description, presets.text)
        val frequencies = state.bands.map { it.frequency }
        if (frequencies != bandFrequencies) {
            presetDialog?.dismiss()
            bands.removeAllViews()
            columns.clear()
            bandFrequencies = frequencies
            state.bands.forEachIndexed { index, _ ->
                val column = EqualizerBandView(requireContext()).apply {
                    id = View.generateViewId()
                    onLevelChanged = {
                        selectedPreset = null
                        controller.setBandLevel(index, it)
                    }
                }
                column.layoutParams = LinearLayout.LayoutParams(0, 0)
                columns.add(column)
            }
            resizeColumns()
        }
        state.bands.forEachIndexed { index, band ->
            columns[index].bind(band.frequency, band.level, state.minimum, state.maximum, ready && state.enabled)
        }
        range.text = getString(R.string.equalizer_range_value, state.minimum / 100f, state.maximum / 100f)
        graph.visibility = if (state.bands.isEmpty()) View.GONE else View.VISIBLE
        rendering = false
    }

    companion object {
        fun show(manager: FragmentManager) {
            if (!manager.isStateSaved && manager.findFragmentByTag("equalizer") == null)
                EqualizerDialog().show(manager, "equalizer")
        }
    }
}
