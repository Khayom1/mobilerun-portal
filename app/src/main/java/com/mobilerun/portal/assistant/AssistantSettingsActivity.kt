package com.mobilerun.portal.assistant

import android.Manifest
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.View
import android.widget.Button
import android.widget.RadioButton
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.mobilerun.portal.R
import com.mobilerun.portal.speech.stt.TajikDictationActivity
import com.mobilerun.portal.modes.AssistantMode
import com.mobilerun.portal.modes.AssistantModesActivity
import com.mobilerun.portal.modes.ModeBook
import com.mobilerun.portal.modes.ModeLaunchRequest
import com.mobilerun.portal.modes.ModeStore
import com.mobilerun.portal.skydive.SkydiveService

/** No service, boot receiver, silent permission grant, or cloud recognizer. */
class AssistantSettingsActivity : AppCompatActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var roleStatus: TextView
    private lateinit var roleButton: Button
    private lateinit var auto: RadioButton
    private lateinit var en: RadioButton
    private lateinit var ru: RadioButton
    private lateinit var wakeButton: Button
    private lateinit var wakeStatus: TextView
    private var recognizer: SpeechRecognizer? = null
    private var armed = false
    private var resumed = false
    private var generation = 0
    private var attempts = 0
    private var autoSupportChecked = false
    private var wakeModes = ModeBook()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_assistant_settings)
        roleStatus = findViewById(R.id.assistant_role_status)
        roleButton = findViewById(R.id.assistant_role_button)
        auto = findViewById(R.id.assistant_wake_auto)
        en = findViewById(R.id.assistant_wake_en)
        ru = findViewById(R.id.assistant_wake_ru)
        wakeButton = findViewById(R.id.assistant_wake_button)
        wakeStatus = findViewById(R.id.assistant_wake_status)
        auto.visibility = if (Build.VERSION.SDK_INT >= 34) View.VISIBLE else View.GONE
        val selected = getPreferences(MODE_PRIVATE).getString("wake_language", "auto")
        when {
            selected == "auto" && Build.VERSION.SDK_INT >= 34 -> auto.isChecked = true
            selected == "en" -> en.isChecked = true
            selected == "ru" -> ru.isChecked = true
            else -> defaultSingleLanguage().isChecked = true
        }
        auto.setOnClickListener { saveSpeech("auto") }
        en.setOnClickListener { saveSpeech("en") }
        ru.setOnClickListener { saveSpeech("ru") }
        findViewById<View>(R.id.assistant_modes).setOnClickListener {
            startActivity(Intent(this, AssistantModesActivity::class.java))
        }
        findViewById<View>(R.id.assistant_tajik_stt).setOnClickListener {
            startActivity(TajikDictationActivity.intent(this))
        }
        findViewById<View>(R.id.assistant_back).setOnClickListener { finish() }
        roleButton.setOnClickListener { chooseRole() }
        findViewById<View>(R.id.assistant_system_settings).setOnClickListener { openRoleSettings() }
        findViewById<View>(R.id.assistant_manual).setOnClickListener { openAssistant() }
        wakeButton.setOnClickListener {
            if (armed) stopWake(R.string.assistant_idle)
            else if (SkydiveService.hasSession()) wakeStatus.setText(R.string.mode_stop_hint)
            else if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), MIC_REQUEST)
            } else armWake()
        }
        wakeStatus.setText(R.string.assistant_idle)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        val held = roleHeld()
        roleStatus.setText(if (held) R.string.assistant_role_held else R.string.assistant_role_hint)
        roleButton.setText(if (held) R.string.assistant_role_manage else R.string.assistant_role_choose)
        wakeButton.isEnabled = localRecognizerAvailable()
        if (!wakeButton.isEnabled) wakeStatus.setText(R.string.assistant_no_engine)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus && armed) stopWake(R.string.assistant_idle)
    }

    override fun onPause() {
        resumed = false
        if (armed) stopWake(R.string.assistant_idle)
        super.onPause()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == MIC_REQUEST) {
            // Do not turn the mic on just because permissions changed while we were paused.
            wakeStatus.setText(if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED)
                R.string.assistant_tap_listen else R.string.assistant_mic_denied)
        }
    }

    private fun defaultSingleLanguage() =
        if (resources.configuration.locales[0].language == "en") en else ru

    private fun saveSpeech(tag: String) = getPreferences(MODE_PRIVATE).edit().putString("wake_language", tag).apply()

    private fun roleHeld() = Build.VERSION.SDK_INT >= 29 && runCatching {
        getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_ASSISTANT) == true
    }.getOrDefault(false)

    @Suppress("DEPRECATION")
    private fun chooseRole() {
        if (Build.VERSION.SDK_INT >= 29 && !roleHeld()) {
            val roles = getSystemService(RoleManager::class.java)
            if (roles != null && runCatching { roles.isRoleAvailable(RoleManager.ROLE_ASSISTANT) }.getOrDefault(false)) {
                try {
                    startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT), ROLE_REQUEST)
                    return
                } catch (_: ActivityNotFoundException) { /* vendor settings fallback */ }
                catch (_: SecurityException) { /* vendor settings fallback */ }
            }
        }
        openRoleSettings()
    }

    private fun openRoleSettings() {
        for (action in listOf(Settings.ACTION_VOICE_INPUT_SETTINGS, Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) {
            try {
                startActivity(Intent(action))
                return
            } catch (_: ActivityNotFoundException) { /* try the next settings destination */ }
            catch (_: SecurityException) { /* same fallback */ }
        }
        roleStatus.setText(R.string.assistant_role_hint)
    }

    private fun localRecognizerAvailable() = Build.VERSION.SDK_INT >= 31 && runCatching {
        SpeechRecognizer.isOnDeviceRecognitionAvailable(this)
    }.getOrDefault(false)

    private fun armWake() {
        if (!resumed || !hasWindowFocus() || armed) return
        if (!localRecognizerAvailable()) {
            wakeStatus.setText(R.string.assistant_no_engine)
            return
        }
        if (SkydiveService.hasSession()) {
            wakeStatus.setText(R.string.mode_stop_hint)
            return
        }
        wakeModes = runCatching { ModeStore.read(this) }.getOrElse {
            wakeStatus.setText(R.string.mode_storage_error)
            return
        }
        armed = true
        attempts = 0
        autoSupportChecked = false
        auto.isEnabled = false
        en.isEnabled = false
        ru.isEnabled = false
        wakeButton.setText(R.string.assistant_stop)
        wakeStatus.setText(R.string.assistant_waiting)
        handler.postDelayed({ if (armed) stopWake(R.string.assistant_expired) }, WINDOW_MS)
        listen()
    }

    private fun listen() {
        if (!resumed || !armed || Build.VERSION.SDK_INT < 31) return
        val serial = ++generation
        if (++attempts > MAX_ATTEMPTS) return stopWake(R.string.assistant_expired)
        val engine = try {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
        } catch (_: RuntimeException) { return stopWake(R.string.assistant_no_engine) }
        recognizer = engine
        val automatic = auto.isChecked && Build.VERSION.SDK_INT >= 34
        val language = if (en.isChecked || automatic && defaultSingleLanguage() == en) "en-US" else "ru-RU"
        val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        if (Build.VERSION.SDK_INT >= 33) {
            val hints = if (automatic) WakePhrase.aliases else WakePhrase.aliases.filter {
                if (en.isChecked) it.first() == 'm' else it.first() != 'm'
            }
            request.putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, ArrayList(hints + wakeModes.hints()))
        }
        if (automatic && Build.VERSION.SDK_INT >= 34) {
            request.putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_DETECTION, true)
                .putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_SWITCH, RecognizerIntent.LANGUAGE_SWITCH_QUICK_RESPONSE)
                .putStringArrayListExtra(RecognizerIntent.EXTRA_LANGUAGE_DETECTION_ALLOWED_LANGUAGES, ArrayList(WakeLanguages.tags))
                .putStringArrayListExtra(RecognizerIntent.EXTRA_LANGUAGE_SWITCH_ALLOWED_LANGUAGES, ArrayList(WakeLanguages.tags))
        }
        fun current() = resumed && armed && serial == generation && recognizer === engine
        var beganSpeaking = false
        var detectionReported = false
        var switchFailed = false
        fun unverifiableSwitch() = automatic && (!detectionReported || switchFailed)
        fun retry() {
            releaseRecognizer()
            wakeStatus.setText(R.string.assistant_waiting)
            handler.postDelayed({ if (armed && resumed) listen() }, 650L)
        }
        val listener = object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                if (current()) wakeStatus.setText(R.string.assistant_listening)
            }
            override fun onResults(results: Bundle?) {
                if (!current()) return
                val phrase = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                val mode = wakeModes.match(phrase)
                when {
                    mode != null -> openAssistant(mode)
                    WakePhrase.matches(phrase) -> openAssistant()
                    unverifiableSwitch() -> fallbackFromAuto()
                    else -> retry()
                }
            }
            override fun onError(error: Int) {
                if (!current()) return
                when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH -> if (beganSpeaking && unverifiableSwitch()) fallbackFromAuto() else retry()
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> retry()
                    SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE, SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ->
                        if (automatic) fallbackFromAuto() else stopWake(R.string.assistant_no_language)
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> stopWake(R.string.assistant_mic_denied)
                    else -> stopWake(R.string.assistant_recognizer_error)
                }
            }
            override fun onBeginningOfSpeech() { if (current()) beganSpeaking = true }
            override fun onLanguageDetection(results: Bundle) {
                if (!current() || !automatic || Build.VERSION.SDK_INT < 34) return
                if (!results.getString(SpeechRecognizer.DETECTED_LANGUAGE).isNullOrBlank()) detectionReported = true
                when (results.getInt(SpeechRecognizer.LANGUAGE_SWITCH_RESULT)) {
                    SpeechRecognizer.LANGUAGE_SWITCH_RESULT_FAILED,
                    SpeechRecognizer.LANGUAGE_SWITCH_RESULT_SKIPPED_NO_MODEL -> switchFailed = true
                }
            }
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(data: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        }
        fun startLocalListening() {
            if (!current()) return
            try {
                engine.setRecognitionListener(listener)
                engine.startListening(request)
            } catch (_: RuntimeException) { stopWake(R.string.assistant_recognizer_error) }
        }

        if (automatic && Build.VERSION.SDK_INT >= 34 && !autoSupportChecked) {
            // Both offline models must already be installed. This check does not download anything,
            // and a recognizer that cannot answer the support query cannot opt into auto mode.
            wakeStatus.setText(R.string.assistant_auto_checking)
            try {
                engine.checkRecognitionSupport(request, mainExecutor, object : RecognitionSupportCallback {
                    override fun onSupportResult(support: RecognitionSupport) {
                        if (!current() || autoSupportChecked) return
                        if (!WakeLanguages.hasBothOfflineModels(support.installedOnDeviceLanguages)) {
                            fallbackFromAuto()
                            return
                        }
                        autoSupportChecked = true
                        startLocalListening()
                    }
                    override fun onError(error: Int) {
                        if (current() && !autoSupportChecked) fallbackFromAuto()
                    }
                })
                handler.postDelayed({
                    if (current() && !autoSupportChecked) fallbackFromAuto()
                }, AUTO_CHECK_MS)
            } catch (_: RuntimeException) { fallbackFromAuto() }
        } else startLocalListening()
    }

    private fun fallbackFromAuto() {
        // Never choose a cloud recognizer or silently keep listening in one language.
        stopWake(R.string.assistant_auto_unavailable)
        defaultSingleLanguage().isChecked = true
        saveSpeech(if (en.isChecked) "en" else "ru")
    }

    private fun openAssistant(mode: AssistantMode? = null) {
        if (!resumed) return
        stopWake(R.string.assistant_idle)
        startActivity(if (mode == null) Intent(this, AssistantLaunchActivity::class.java) else ModeLaunchRequest.intent(this, mode))
    }

    private fun releaseRecognizer() {
        val old = recognizer
        recognizer = null
        generation++
        if (old != null) {
            runCatching { old.cancel() }
            runCatching { old.destroy() }
        }
    }

    private fun stopWake(message: Int) {
        armed = false
        wakeModes = ModeBook()
        handler.removeCallbacksAndMessages(null)
        releaseRecognizer()
        auto.isEnabled = true
        en.isEnabled = true
        ru.isEnabled = true
        wakeButton.setText(R.string.assistant_listen)
        wakeStatus.setText(message)
    }

    private companion object {
        const val MIC_REQUEST = 306
        const val ROLE_REQUEST = 307
        const val WINDOW_MS = 45_000L
        const val MAX_ATTEMPTS = 15
        const val AUTO_CHECK_MS = 5_000L
    }
}
