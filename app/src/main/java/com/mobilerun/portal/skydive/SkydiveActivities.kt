package com.mobilerun.portal.skydive

import com.mobilerun.portal.ui.AppLanguage
import android.content.Context
import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import androidx.annotation.RequiresApi
import androidx.core.widget.doAfterTextChanged
import com.mobilerun.portal.R
import com.mobilerun.portal.speech.stt.TajikDictationActivity
import java.lang.ref.WeakReference
import com.mobilerun.portal.assistant.AssistantLaunchActivity
import com.mobilerun.portal.modes.AssistantMode
import com.mobilerun.portal.modes.AssistantModesActivity
import com.mobilerun.portal.modes.ModeCommandRoute
import com.mobilerun.portal.modes.ModeLaunchRequest
import com.mobilerun.portal.modes.GamePicker
import com.mobilerun.portal.modes.ModeStore
import com.mobilerun.portal.databinding.ActivitySkydiveSayBinding
import com.mobilerun.portal.service.MobilerunAccessibilityService
import com.mobilerun.portal.ui.MainActivity

/** Asks for the microphone and screen sharing, then starts a session. Also the assistant entry point. */
class SkydiveStartActivity : Activity() {
    private var handedOff = false
    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLanguage.localized(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (SkydiveService.hasSession()) return finish()
        val book = runCatching { ModeStore.read(this) }.getOrElse {
            Toast.makeText(this, R.string.mode_storage_error, Toast.LENGTH_LONG).show()
            return finish()
        }
        if (book.active != null && !intent.getBooleanExtra(MODE_CONFIRMED, false)) {
            startActivity(Intent(this, AssistantLaunchActivity::class.java))
            handedOff = true
            return finish()
        }
        if (!modeMatches(book.active)) {
            Toast.makeText(this, R.string.mode_storage_error, Toast.LENGTH_LONG).show()
            return finish()
        }
        if (savedInstanceState != null) return
        val problem = when {
            Build.VERSION.SDK_INT < Build.VERSION_CODES.R -> R.string.skydive_unsupported
            !ChatGptAccount.signedIn(this) -> R.string.skydive_error_sign_in_first
            MobilerunAccessibilityService.getInstance() == null -> R.string.skydive_error_accessibility
            else -> 0
        }
        if (problem != 0) {
            Toast.makeText(this, problem, Toast.LENGTH_LONG).show()
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return finish()
        }
        if (SkydiveService.hasSession()) return finish()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) askToShare()
        else requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), MIC)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, results: IntArray) {
        if (results.firstOrNull() == PackageManager.PERMISSION_GRANTED) return askToShare()
        Toast.makeText(this, R.string.skydive_error_microphone, Toast.LENGTH_LONG).show()
        finish()
    }

    private fun askToShare() {
        val manager = getSystemService(MediaProjectionManager::class.java)
        val ask = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        } else {
            manager.createScreenCaptureIntent()
        }
        startActivityForResult(ask, SHARE)
    }

    @Deprecated("Activity result API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == SHARE && resultCode == RESULT_OK && data != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
            && !SkydiveService.hasSession()) {
            val book = runCatching { ModeStore.read(this) }.getOrNull()
            if (book != null && modeMatches(book.active)) {
                handedOff = true
                try {
                    SkydiveService.start(this, data, book.active)
                } catch (_: RuntimeException) {
                    handedOff = false
                    Toast.makeText(this, R.string.skydive_error_generic, Toast.LENGTH_LONG).show()
                }
            } else Toast.makeText(this, R.string.mode_storage_error, Toast.LENGTH_LONG).show()
        }
        finish()
    }

    private fun modeMatches(active: AssistantMode?): Boolean {
        val expectedId = intent.getStringExtra(MODE_ID)
        val expectedRevision = intent.getStringExtra(MODE_REVISION)
        return if (active == null) expectedId == null
        else intent.getBooleanExtra(MODE_CONFIRMED, false) && expectedId == active.id && expectedRevision == active.revision &&
            (active.game?.let { GamePicker.available(this, it) } ?: true)
    }

    override fun onDestroy() {
        if (isFinishing && !handedOff && !SkydiveService.hasSession()) ModeStore.clearRuntime()
        super.onDestroy()
    }

    companion object {
        private const val MIC = 1
        private const val SHARE = 2
        private const val MODE_CONFIRMED = "mode_confirmed"
        private const val MODE_ID = "mode_id"
        private const val MODE_REVISION = "mode_revision"

        internal fun confirmedModeIntent(context: Context, mode: AssistantMode?) =
            Intent(context, SkydiveStartActivity::class.java).putExtra(MODE_CONFIRMED, true)
                .putExtra(MODE_ID, mode?.id).putExtra(MODE_REVISION, mode?.revision)
    }
}

/** A small box for typing to ChatGPT during a session. */
class SkydiveSayActivity : Activity() {
    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLanguage.localized(newBase))

    private lateinit var binding: ActivitySkydiveSayBinding
    private var dictationMarker: WeakReference<Any>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySkydiveSayBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setFinishOnTouchOutside(true)
        binding.skydiveSaySend.setOnClickListener { send() }
        findViewById<android.view.View>(R.id.say_open_modes)?.setOnClickListener {
            startActivity(Intent(this, AssistantModesActivity::class.java))
        }
        findViewById<android.view.View>(R.id.skydive_tajik_speech).setOnClickListener {
            val marker = SkydiveService.localDictationSessionMarker()
            if (marker == null) {
                Toast.makeText(this, R.string.stt_session_changed, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            dictationMarker = WeakReference(marker)
            startActivityForResult(TajikDictationActivity.intent(this, fromTextEntry = true,
                allowAuto = binding.skydiveSayText.text.isNullOrBlank()), TAJIK_DICTATION)
        }
        binding.skydiveContinueTask.setOnClickListener {
            // Only an explicit button or exact typed phrase requests a recap.
            send(getString(R.string.context_continue_phrase))
        }
        binding.skydiveSayText.doAfterTextChanged { entered ->
            binding.skydiveContinueTask.isEnabled = entered.isNullOrBlank()
        }
        binding.skydiveContinueTask.isEnabled = binding.skydiveSayText.text.isNullOrBlank()
        binding.skydiveSayText.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEND) send()
            action == EditorInfo.IME_ACTION_SEND
        }
        binding.skydiveSayText.requestFocus()
    }

    @Deprecated("Activity result API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != TAJIK_DICTATION) return
        val old = dictationMarker?.get()
        dictationMarker = null
        if (resultCode != RESULT_OK) return
        val text = data?.getStringExtra(TajikDictationActivity.RESULT_TEXT)?.trim().orEmpty()
        if (text.isBlank()) return
        if (data?.getBooleanExtra(TajikDictationActivity.RESULT_AUTO_SEND, false) == true &&
            old != null && old === SkydiveService.localDictationSessionMarker() &&
            binding.skydiveSayText.text.isNullOrBlank()) {
            send(text) // One existing typed submission; no retry, no audio upload.
            return
        }
        val draft = binding.skydiveSayText.text.toString()
        binding.skydiveSayText.setText(listOf(draft, text).filter { it.isNotBlank() }.joinToString("\n").take(8192))
        binding.skydiveSayText.setSelection(binding.skydiveSayText.length())
    }

    private fun send(text: String = binding.skydiveSayText.text.toString().trim()) {
        if (text.isEmpty()) return
        when (val route = ModeCommandRoute.resolve(text) { ModeStore.read(this) }) {
            ModeCommandRoute.Ordinary -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) SkydiveService.say(this, text)
            is ModeCommandRoute.Confirm -> startActivity(ModeLaunchRequest.intent(this, route.mode))
            ModeCommandRoute.NotFound, ModeCommandRoute.CannotRead -> {
                // Keep the draft and never fall through to the remote session.
                binding.skydiveSayText.setText(text)
                binding.skydiveSayText.setSelection(binding.skydiveSayText.length())
                binding.skydiveSayText.error = getString(if (route == ModeCommandRoute.CannotRead)
                    R.string.mode_storage_error else R.string.mode_command_not_found)
                return
            }
        }
        finish()
    }

    private companion object { const val TAJIK_DICTATION = 421 }
}

/** Where the browser lands after "Sign in with ChatGPT": back to Portal. */
class SkydiveReturnActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startActivity(Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }
}

/** Quick Settings tile: start or stop Skydive. */
class SkydiveTile : TileService() {
    private val listener: (SkydiveState.Phase) -> Unit = { refresh() }

    override fun onStartListening() {
        SkydiveState.observe(listener)
    }

    override fun onStopListening() {
        SkydiveState.forget(listener)
    }

    private fun refresh() {
        val tile = qsTile ?: return
        tile.state = if (SkydiveState.running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }

    override fun onClick() {
        if (SkydiveState.running) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) SkydiveService.stop(this)
            return
        }
        val intent = Intent(this, SkydiveStartActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            startLegacy(intent)
        }
    }

    @Suppress("DEPRECATION")
    @RequiresApi(Build.VERSION_CODES.N)
    private fun startLegacy(intent: Intent) = startActivityAndCollapse(intent)
}
