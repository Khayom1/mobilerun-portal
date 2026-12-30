package com.mobilerun.portal.speech.stt

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.Switch
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import com.mobilerun.portal.R
import com.mobilerun.portal.skydive.SkydiveService
import com.mobilerun.portal.skydive.SkydiveState
import java.util.concurrent.Executors

/** Explicit, foreground-only, non-streaming Tajik dictation. Never captures or uploads in the background. */
class TajikDictationActivity : AppCompatActivity() {
    private val worker = Executors.newSingleThreadExecutor()
    @Volatile private var visible = false
    private var active: Work? = null // UI thread
    private var engine: TajikSttEngine? = null // worker thread only
    private var verifyMs = 0L
    private var lastStatus = R.string.stt_ready
    private var fromTextEntry = false
    private var allowAuto = false
    private val sessionObserver: (SkydiveState.Phase) -> Unit = { phase ->
        if (fromTextEntry && phase !is SkydiveState.Phase.Live && visible) {
            active?.cancel()
            preview.text.clear()
            status.setText(R.string.stt_session_changed)
            record.isEnabled = false
        }
    }

    private lateinit var status: TextView
    private lateinit var measures: TextView
    private lateinit var install: Button
    private lateinit var remove: Button
    private lateinit var record: Button
    private lateinit var stop: Button
    private lateinit var cancel: Button
    private lateinit var use: Button
    private lateinit var autoSend: Switch
    private lateinit var preview: EditText

    private class Work {
        val network = SttCancellation()
        @Volatile var aborted = false
        @Volatile var mic: ShortMicRecording? = null
        fun cancel() { aborted = true; network.cancel(); mic?.cancel() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The ordinary Skydive screen stream must not reveal the unsent local preview.
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContentView(R.layout.activity_tajik_dictation)
        status = findViewById(R.id.stt_status)
        measures = findViewById(R.id.stt_measures)
        install = findViewById(R.id.stt_install)
        remove = findViewById(R.id.stt_remove)
        record = findViewById(R.id.stt_record)
        stop = findViewById(R.id.stt_stop)
        cancel = findViewById(R.id.stt_cancel)
        use = findViewById(R.id.stt_use)
        autoSend = findViewById(R.id.stt_auto_send)
        preview = findViewById(R.id.stt_preview)
        fromTextEntry = intent.getBooleanExtra(FROM_TEXT_ENTRY, false)
        allowAuto = fromTextEntry && intent.getBooleanExtra(ALLOW_AUTO, false)
        autoSend.visibility = if (allowAuto) View.VISIBLE else View.GONE
        autoSend.isChecked = allowAuto && getPreferences(MODE_PRIVATE).getBoolean("auto_send", false)
        autoSend.setOnCheckedChangeListener { _, checked ->
            if (allowAuto) getPreferences(MODE_PRIVATE).edit().putBoolean("auto_send", checked).apply()
        }
        use.visibility = if (fromTextEntry) View.VISIBLE else View.GONE
        preview.doAfterTextChanged { refreshActions() }
        findViewById<View>(R.id.stt_back).setOnClickListener { finish() }
        install.setOnClickListener { download() }
        remove.setOnClickListener { removeModel() }
        record.setOnClickListener { startRecord() }
        stop.setOnClickListener { active?.mic?.stop(); stop.isEnabled = false }
        cancel.setOnClickListener { active?.cancel(); status.setText(R.string.stt_cancelling); cancel.isEnabled = false }
        use.setOnClickListener { returnText(preview.text.toString(), automatic = false) }
        refreshStatus()
    }

    override fun onStart() {
        super.onStart()
        visible = true
        if (fromTextEntry) SkydiveState.observe(sessionObserver)
        refreshStatus()
    }

    override fun onStop() {
        visible = false
        if (fromTextEntry) SkydiveState.forget(sessionObserver)
        active?.cancel()
        preview.text.clear()
        // Queue behind any bounded decode/cancelled read; never release a live JNI recognizer concurrently.
        worker.execute { closeEngine() }
        super.onStop()
    }

    override fun onDestroy() {
        active?.cancel()
        worker.execute { closeEngine() }
        worker.shutdown()
        super.onDestroy()
    }

    private fun refreshStatus() {
        if (active != null) return
        status.setText(when {
            !TajikSttEngine.supported() -> R.string.stt_unsupported
            !TajikModelStore.ready(this) && SkydiveService.hasSession() -> R.string.stt_install_outside_session
            !TajikModelStore.ready(this) -> R.string.stt_no_model
            !fromTextEntry && SkydiveService.hasSession() -> R.string.stt_use_text_entry
            !SkydiveService.canRecordLocalSpeech() -> R.string.stt_mute_first
            else -> lastStatus
        })
        refreshActions()
    }

    private fun refreshActions() {
        val idle = active == null
        val supported = TajikSttEngine.supported()
        val available = supported && TajikModelStore.ready(this)
        install.isEnabled = idle && supported && !available && !SkydiveService.hasSession()
        remove.isEnabled = idle && supported && available && !SkydiveService.hasSession()
        record.isEnabled = idle && available && (!fromTextEntry || SkydiveService.localDictationSessionMarker() != null)
        stop.isEnabled = active?.mic != null
        cancel.isEnabled = !idle
        use.isEnabled = idle && preview.text.isNotBlank()
        autoSend.isEnabled = idle && allowAuto
    }

    private fun begin(message: Int): Work? {
        if (!visible || active != null) return null
        val work = Work()
        active = work
        status.setText(message)
        refreshActions()
        return work
    }

    private fun finishWork(work: Work, message: Int, action: (() -> Unit)? = null) = runOnUiThread {
        if (active !== work || isDestroyed) return@runOnUiThread
        active = null
        if (visible && !work.aborted) {
            lastStatus = message
            status.setText(message)
            action?.invoke()
        } else {
            lastStatus = when {
                fromTextEntry && SkydiveService.localDictationSessionMarker() == null -> R.string.stt_session_changed
                TajikModelStore.ready(this) -> R.string.stt_ready
                else -> R.string.stt_no_model
            }
            if (visible) status.setText(lastStatus)
        }
        if (visible && !isFinishing) refreshActions()
    }

    private fun download() {
        if (SkydiveService.hasSession() || !TajikSttEngine.supported()) { refreshStatus(); return }
        val work = begin(R.string.stt_downloading) ?: return
        worker.execute {
            try {
                TajikModelStore.install(applicationContext, work.network) { percent ->
                    if (SkydiveService.hasSession() || !visible) work.cancel()
                    runOnUiThread {
                        if (visible && active === work && !work.aborted) status.text = getString(R.string.stt_download_progress, percent)
                    }
                }
                finishWork(work, R.string.stt_ready)
            } catch (_: Exception) { finishWork(work, R.string.stt_download_failed) }
        }
    }

    private fun removeModel() {
        if (SkydiveService.hasSession()) return
        val work = begin(R.string.stt_removing) ?: return
        worker.execute {
            closeEngine()
            val removed = runCatching { TajikModelStore.remove(applicationContext) }.getOrDefault(false)
            finishWork(work, if (removed) R.string.stt_no_model else R.string.stt_download_failed) {
                preview.text.clear()
                measures.text = ""
            }
        }
    }

    private fun startRecord() {
        if (!TajikSttEngine.supported() || !TajikModelStore.ready(this)) { refreshStatus(); return }
        if (!fromTextEntry && SkydiveService.hasSession()) { status.setText(R.string.stt_use_text_entry); return }
        if (!SkydiveService.canRecordLocalSpeech()) { status.setText(R.string.stt_mute_first); return }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), MIC_PERMISSION)
            return
        }
        val marker = if (fromTextEntry) SkydiveService.localDictationSessionMarker() else null
        if (fromTextEntry && marker == null) { status.setText(R.string.stt_session_changed); return }
        val automatic = allowAuto && autoSend.isChecked && marker != null
        val work = begin(R.string.stt_preparing) ?: return
        worker.execute {
            var reserved = false
            var audio: FloatArray? = null
            try {
                val loaded = engine ?: run {
                    val began = SystemClock.elapsedRealtimeNanos()
                    val verified = TajikModelStore.verifiedDirectory(applicationContext)
                    verifyMs = (SystemClock.elapsedRealtimeNanos() - began) / 1_000_000L
                    if (work.aborted || !visible) { finishWork(work, R.string.stt_ready); return@execute }
                    TajikSttEngine(verified).also { engine = it }
                }
                fun stillAllowed() = visible && !work.aborted &&
                    (if (fromTextEntry) marker === SkydiveService.localDictationSessionMarker() else !SkydiveService.hasSession())
                if (!stillAllowed()) { finishWork(work, R.string.stt_session_changed); return@execute }
                if (!SkydiveService.reserveLocalSpeechMic()) { finishWork(work, R.string.stt_mute_first); return@execute }
                reserved = true
                val mic = ShortMicRecording()
                work.mic = mic
                audio = mic.capture({ stillAllowed() && SkydiveService.localSpeechMicStillSafe() }) {
                    runOnUiThread {
                        if (active === work && visible && !work.aborted) {
                            status.setText(R.string.stt_recording)
                            refreshActions()
                        }
                    }
                }
                work.mic = null
                // AudioRecord has already stopped and released; the normal mic remains voluntarily muted.
                SkydiveService.releaseLocalSpeechMic()
                reserved = false
                if (!stillAllowed() || audio == null) {
                    finishWork(work, if (stillAllowed()) R.string.stt_no_speech else R.string.stt_session_changed)
                    return@execute
                }
                runOnUiThread {
                    if (active === work && visible && !work.aborted) {
                        status.setText(R.string.stt_decoding)
                        refreshActions()
                    }
                }
                val samples = checkNotNull(audio)
                val result = loaded.recognize(samples)
                if (!stillAllowed()) { finishWork(work, R.string.stt_session_changed); return@execute }
                val fast = DictationPolicy.mayAutoSend(automatic, result.text, result.rtf, stillAllowed())
                val finalStatus = when {
                    result.text.isBlank() -> R.string.stt_no_speech
                    automatic && !fast -> R.string.stt_slow_preview
                    else -> R.string.stt_preview_ready
                }
                finishWork(work, finalStatus) {
                    measures.text = getString(R.string.stt_metrics, verifyMs, loaded.initMs, result.decodeMs, result.audioMs, result.rtf)
                    preview.setText(result.text.take(8192))
                    if (automatic && fast && result.text.isNotBlank()) returnText(result.text, automatic = true)
                }
            } catch (_: Exception) {
                closeEngine()
                finishWork(work, R.string.stt_error)
            } catch (_: LinkageError) {
                closeEngine()
                finishWork(work, R.string.stt_unsupported)
            } finally {
                audio?.fill(0f)
                work.mic = null
                if (reserved) SkydiveService.releaseLocalSpeechMic()
            }
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == MIC_PERMISSION) status.setText(
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) R.string.stt_permission_ready else R.string.stt_permission_denied
        )
        // A grant is not consent to record. The user taps Record again.
    }

    private fun returnText(text: String, automatic: Boolean) {
        val clean = text.trim().take(8192)
        if (!fromTextEntry || clean.isEmpty()) return
        setResult(RESULT_OK, Intent().putExtra(RESULT_TEXT, clean).putExtra(RESULT_AUTO_SEND, automatic && allowAuto))
        finish()
    }

    private fun closeEngine() {
        engine?.let { runCatching { it.close() } }
        engine = null
        verifyMs = 0L
    }

    companion object {
        private const val MIC_PERMISSION = 719
        private const val FROM_TEXT_ENTRY = "from_text_entry"
        private const val ALLOW_AUTO = "allow_auto"
        internal const val RESULT_TEXT = "tajik_dictated_text"
        internal const val RESULT_AUTO_SEND = "tajik_auto_send"
        internal fun intent(context: Context, fromTextEntry: Boolean = false, allowAuto: Boolean = false) =
            Intent(context, TajikDictationActivity::class.java).putExtra(FROM_TEXT_ENTRY, fromTextEntry).putExtra(ALLOW_AUTO, allowAuto)
    }
}
