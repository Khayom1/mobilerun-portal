package com.mobilerun.portal.ui

import android.animation.ValueAnimator
import android.os.Bundle
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.core.view.ViewCompat
import com.google.android.material.button.MaterialButton
import com.mobilerun.portal.R

/** Screen navigation only. No observers, timers, per-frame callbacks or service dependencies. */
internal object PanelNavigation {
    fun arrive(view: View) {
        if (!ValueAnimator.areAnimatorsEnabled()) return
        view.translationY = 5f * view.resources.displayMetrics.density
        view.alpha = .88f
        view.animate().translationY(0f).alpha(1f).setDuration(145L)
            .setInterpolator(DecelerateInterpolator()).start()
    }

    fun disclosure(button: MaterialButton, panel: View, state: Bundle?) {
        fun show(open: Boolean, animate: Boolean) {
            panel.visibility = if (open) View.VISIBLE else View.GONE
            button.setIconResource(if (open) R.drawable.mm_expand_down else R.drawable.chevron_right)
            ViewCompat.setStateDescription(button, button.context.getString(if (open) R.string.mm_expanded else R.string.mm_collapsed))
            if (open && animate) arrive(panel)
        }
        show(state?.getBoolean("mmPanel:" + panel.id) == true, false)
        button.setOnClickListener { show(panel.visibility != View.VISIBLE, true) }
    }

    fun save(state: Bundle, vararg panels: View) {
        panels.forEach { state.putBoolean("mmPanel:" + it.id, it.visibility == View.VISIBLE) }
    }
}
