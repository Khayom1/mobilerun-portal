package com.mobilerun.portal.assistant

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.mobilerun.portal.R
import com.mobilerun.portal.modes.AssistantMode
import com.mobilerun.portal.modes.GamePicker
import com.mobilerun.portal.modes.GameProfile
import com.mobilerun.portal.modes.ModeLaunchRequest
import com.mobilerun.portal.modes.ModeStore
import com.mobilerun.portal.skydive.SkydiveService
import com.mobilerun.portal.skydive.SkydiveStartActivity

/** A system gesture or a locally matched phrase opens a prompt, not a capture service. */
class AssistantLaunchActivity : AppCompatActivity() {
    private var target: AssistantMode? = null
    private var targetId: String? = null
    private var storageOk = false
    private var continuing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setTitle(R.string.assistant_name)
        setFinishOnTouchOutside(true)
        setContentView(R.layout.activity_assistant_launch)
        // Never consume external calling-app assist context or mode IDs supplied by the caller.
        val requested = savedInstanceState?.getString("mode_id") ?: ModeLaunchRequest.consume(intent)
        val book = runCatching { ModeStore.read(this) }.getOrNull()
        target = if (requested != null) book?.get(requested) else book?.active
        targetId = target?.id
        val gameAvailable = target?.game?.let { GamePicker.available(this, it) } ?: true
        storageOk = book != null && (requested == null || target != null) && gameAvailable
        val details = findViewById<TextView>(R.id.mode_launch_details)
        target?.let { mode ->
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            details.visibility = View.VISIBLE
            details.text = getString(R.string.mode_launch_details, mode.name, mode.instructions) +
                (mode.game?.let { "\n\n" + getString(R.string.mode_game_disclosure, it.appTitle, it.packageName, it.desiredCursors, GameProfile.ACTUAL_CURSORS) } ?: "")
        }
        if (!storageOk) {
            details.visibility = View.VISIBLE
            details.setText(if (!gameAvailable) R.string.mode_game_error else R.string.mode_storage_error)
        }
        findViewById<Button>(R.id.assistant_cancel).setOnClickListener { finish() }
        findViewById<Button>(R.id.assistant_continue).setOnClickListener { proceed() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("mode_id", targetId)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        renderButton()
    }

    private fun renderButton() {
        val running = SkydiveService.hasSession()
        findViewById<Button>(R.id.assistant_continue).apply {
            isEnabled = running || storageOk
            setText(if (running) R.string.mode_stop else R.string.assistant_continue)
        }
        findViewById<TextView>(R.id.mode_launch_status).apply {
            visibility = if (running) View.VISIBLE else View.GONE
            setText(R.string.mode_stop_hint)
        }
    }

    private fun proceed() {
        if (SkydiveService.hasSession()) {
            // Explicit button: stop only. Do not auto-launch or reuse an old media/session token.
            SkydiveService.stop(this)
            ModeStore.clearRuntime()
            findViewById<TextView>(R.id.mode_launch_status).setText(R.string.mode_stopping)
            finish()
            return
        }
        if (!storageOk) return
        val mode = target
        if (mode?.game?.let { !GamePicker.available(this, it) } == true) {
            findViewById<TextView>(R.id.mode_launch_status).apply {
                visibility = View.VISIBLE
                setText(R.string.mode_game_error)
            }
            return
        }
        val valid = runCatching {
            ModeStore.update(this) { book ->
                if (mode != null && book.get(mode.id) != mode) error("Mode changed")
                book.select(mode?.id)
            }
        }.isSuccess
        if (!valid) {
            findViewById<TextView>(R.id.mode_launch_status).apply {
                visibility = View.VISIBLE
                setText(R.string.mode_storage_error)
            }
            return
        }
        continuing = true
        startActivity(SkydiveStartActivity.confirmedModeIntent(this, mode))
        finish()
    }

    override fun onDestroy() {
        if (isFinishing && !continuing && !SkydiveService.hasSession()) ModeStore.clearRuntime()
        super.onDestroy()
    }
}
