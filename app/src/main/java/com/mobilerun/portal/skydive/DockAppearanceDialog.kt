package com.mobilerun.portal.skydive

import android.app.Activity
import android.os.Build
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.SeekBar
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mobilerun.portal.R
import com.mobilerun.portal.databinding.DialogDockAppearanceBinding

/** A local settings sheet. No sign-in, accessibility permission or running session required. */
internal object DockAppearanceDialog {
    fun show(activity: Activity) {
        val ui = DialogDockAppearanceBinding.inflate(activity.layoutInflater)
        val prefs = DockAppearancePrefs(activity)
        val initial = prefs.read()
        ui.dockSize.progress = initial.size.ordinal
        ui.dockSize.keyProgressIncrement = 1
        ui.dockOpacity.progress = initial.opacity
        ui.dockOpacity.keyProgressIncrement = 5
        val preview = ControlBar(activity)
        for (i in 0 until preview.childCount) {
            preview.getChildAt(i).apply { isClickable = false; isFocusable = false }
        }
        ui.dockPreview.addView(preview, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))

        fun current() = DockAppearance(DockSize.entries[ui.dockSize.progress], ui.dockOpacity.progress)
        fun render() {
            val style = current()
            preview.applyAppearance(style)
            val label = when (style.size) {
                DockSize.COMPACT -> R.string.dock_appearance_compact
                DockSize.STANDARD -> R.string.dock_appearance_standard
                DockSize.LARGE -> R.string.dock_appearance_large
            }
            val sizeName = activity.getString(label)
            ui.dockSizeLabel.text = activity.getString(R.string.dock_appearance_size, sizeName)
            ui.dockOpacityLabel.text = activity.getString(R.string.dock_appearance_opacity, style.opacity)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                ui.dockSize.stateDescription = sizeName
                ui.dockOpacity.stateDescription = activity.getString(R.string.dock_appearance_percent, style.opacity)
            }
        }
        val listener = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) = render()
            override fun onStartTrackingTouch(bar: SeekBar) = Unit
            override fun onStopTrackingTouch(bar: SeekBar) = Unit
        }
        ui.dockSize.setOnSeekBarChangeListener(listener)
        ui.dockOpacity.setOnSeekBarChangeListener(listener)
        ui.dockDefaults.setOnClickListener {
            val defaults = DockAppearance()
            ui.dockSize.progress = defaults.size.ordinal
            ui.dockOpacity.progress = defaults.opacity
        }
        render()
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.dock_appearance_title)
            .setView(ui.root)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.trigger_editor_apply) { _, _ -> prefs.save(current()) }
            .show()
    }
}
