package com.mobilerun.portal.skydive

import com.mobilerun.portal.ui.portalText
import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.util.Log
import android.view.WindowManager
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Toast
import androidx.annotation.RequiresApi
import com.mobilerun.portal.BuildConfig
import com.mobilerun.portal.R
import com.mobilerun.portal.modes.AssistantMode
import com.mobilerun.portal.modes.GamePicker
import com.mobilerun.portal.modes.ModeStore
import com.mobilerun.portal.skydive.recording.SessionRecorder
import com.mobilerun.portal.skydive.recording.GamePlaybackCapture
import com.mobilerun.portal.service.MobilerunAccessibilityService
import com.mobilerun.portal.ui.MainActivity
import org.json.JSONObject
import java.util.UUID

/** Runs one Skydive session: sign-in token, WebRTC link, the session engine and the on-screen overlay. */
@RequiresApi(Build.VERSION_CODES.R)
class SkydiveService : Service() {
    companion object {
        private const val TAG = "SkydiveService"
        private const val NOTIFICATION_ID = 7301
        private const val ACTION_START = "com.khayom.missminutes.skydive.START"
        private const val ACTION_STOP = "com.khayom.missminutes.skydive.STOP"
        private const val ACTION_SAY = "com.khayom.missminutes.skydive.SAY"
        private const val EXTRA_PROJECTION = "projection"
        private const val EXTRA_TEXT = "text"
        private const val EXTRA_MODE_ID = "mode_id"
        private const val EXTRA_MODE_REVISION = "mode_revision"
        private const val MAX_SESSION_MS = 30 * 60_000L
        private val HEADSETS = setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_HEARING_AID,
        )

        @Volatile private var current: SkydiveService? = null
        private val localMicGate = Any()
        private var localMicReserved = false

        /** An explicit local recording can borrow the mic only after normal live voice is muted. */
        private fun canReserveLocalMicLocked(): Boolean {
            val service = current
            val phase = SkydiveState.phase
            if (localMicReserved) return false
            return if (service == null) !SkydiveState.running
            else phase is SkydiveState.Phase.Live && phase.muted && service.muted &&
                !service.finished && !service.cancelled && !service.destroyed && !service.speaking
        }

        internal fun canRecordLocalSpeech() = synchronized(localMicGate) { canReserveLocalMicLocked() }

        internal fun reserveLocalSpeechMic(): Boolean = synchronized(localMicGate) {
            if (!canReserveLocalMicLocked()) false else { localMicReserved = true; true }
        }

        internal fun releaseLocalSpeechMic() = synchronized(localMicGate) { localMicReserved = false }

        /** If a pending live assistant reply starts speaking, abort the optional local recording. */
        internal fun localSpeechMicStillSafe() = synchronized(localMicGate) {
            if (!localMicReserved) false else {
                val service = current
                val phase = SkydiveState.phase
                if (service == null) !SkydiveState.running
                else phase is SkydiveState.Phase.Live && phase.muted && service.muted &&
                    !service.finished && !service.cancelled && !service.destroyed && !service.speaking
            }
        }

        /** In-process identity, never an exposed server ID; prevents stale auto-send after a switch. */
        internal fun localDictationSessionMarker(): Any? {
            val service = current ?: return null
            if (service.cancelled || service.finished || service.destroyed || SkydiveState.phase !is SkydiveState.Phase.Live) return null
            return service.session
        }

        fun hasSession() = current != null || SkydiveState.running

        internal fun acceptsNotificationKeyboard(token: String?): Boolean {
            val service = current ?: return false
            return NotificationControlState.accepts(token, service.notificationToken, service.started,
                service.finished || service.cancelled || service.destroyed) && SkydiveState.phase is SkydiveState.Phase.Live
        }

        internal fun start(context: Context, projection: Intent, mode: AssistantMode? = null) {
            context.startForegroundService(Intent(context, SkydiveService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_PROJECTION, projection)
                .putExtra(EXTRA_MODE_ID, mode?.id).putExtra(EXTRA_MODE_REVISION, mode?.revision))
        }

        fun stop(context: Context) {
            ModeStore.clearRuntime()
            if (current == null) return SkydiveState.set(SkydiveState.Phase.Idle)
            context.startService(Intent(context, SkydiveService::class.java).setAction(ACTION_STOP))
        }

        fun say(context: Context, text: String) {
            if (current == null) return
            context.startService(Intent(context, SkydiveService::class.java).setAction(ACTION_SAY).putExtra(EXTRA_TEXT, text))
        }

        /** Portal's accessibility service went away: nothing can be controlled any more. */
        fun accessibilityLost() {
            current?.let { s -> s.worker.post { s.finish(s.portalText(R.string.skydive_error_accessibility), false, userStop = false) } }
        }
    }

    private val thread = HandlerThread("Skydive").apply { start() }
    private val worker = Handler(thread.looper)
    private val main = Handler(Looper.getMainLooper())
    private val pictures = Pictures()
    private val notificationToken = UUID.randomUUID().toString()
    private var notificationStatus: String? = null
    private var peer: SkydivePeer? = null
    @Volatile private var session: SkydiveSession? = null
    private var overlay: SkydiveOverlay? = null
    private var a11y: AccessibilityService? = null
    private var muted = false
    private var voice: SkydiveVoice? = null
    private enum class RecordingPhase { Idle, Starting, Active, Stopping }
    private var recordingPhase = RecordingPhase.Idle // worker thread only
    private var recordingGeneration = 0L
    @Volatile private var recorder: SessionRecorder? = null
    private var gameAudio: GamePlaybackCapture? = null
    private var speaking = false
    private var onSpeaker = false
    @Volatile private var finished = false
    @Volatile private var cancelled = false
    @Volatile private var destroyed = false
    private var started = false
    private var wobble: Runnable? = null
    private var pictureW = 0
    private var pictureH = 0
    private var foregroundPkg: String? = null
    private var lastNudgeNs = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val control = SkydiveNotification.action(intent)
        if (control != null) {
            if (!NotificationControlState.accepts(intent?.getStringExtra(SkydiveNotification.EXTRA_TOKEN),
                    notificationToken, started, finished || cancelled || destroyed)) {
                if (!started) stopSelf(startId)
                return START_NOT_STICKY
            }
            when (control) {
                NotificationControl.MUTE -> setMicMuted(true)
                NotificationControl.UNMUTE -> setMicMuted(false)
                NotificationControl.RECORD_START -> worker.post { changeRecording(start = true) }
                NotificationControl.RECORD_STOP -> worker.post { changeRecording(start = false) }
                NotificationControl.END -> requestStop()
                NotificationControl.KEYBOARD -> Unit // direct activity PendingIntent, never a notification trampoline
            }
            return START_NOT_STICKY
        }
        when (intent?.action) {
            ACTION_STOP -> requestStop()
            ACTION_SAY -> {
                val text = intent.getStringExtra(EXTRA_TEXT).orEmpty()
                worker.post {
                    when (RecordingCommand.parse(text)) {
                        RecordingCommand.START -> changeRecording(start = true)
                        RecordingCommand.STOP -> changeRecording(start = false)
                        null -> if (session?.say(text) != true) main.post { Toast.makeText(this, portalText(R.string.skydive_say_busy), Toast.LENGTH_SHORT).show() }
                    }
                }
            }
            ACTION_START -> begin(intent)
        }
        return START_NOT_STICKY
    }

    private fun requestStop() {
        ModeStore.clearRuntime()
        if (!started) { stopSelf(); return }
        cancelled = true
        if (session == null) abandonSetup()
        worker.post { finish(null, false, userStop = true) }
    }

    private fun begin(intent: Intent) {
        if (started) {
            // The previous session is still shutting down: keep the foreground promise, then ask again once it has gone.
            if (intent.getStringExtra(EXTRA_MODE_ID) != null) return // Mode must never reuse a running or closing service.
            if (finished || cancelled) {
                goForeground()
                main.postDelayed({ startForegroundService(intent) }, 400)
            }
            return
        }
        started = true
        current = this
        goForeground()
        SkydiveState.set(SkydiveState.Phase.Connecting)
        // This is the only control surface now. If permission changed after the activity,
        // do not open an inaccessible screen/mic session.
        if (!SkydiveNotification.available(this)) {
            worker.post { finish(portalText(R.string.skydive_notification_unavailable), false, userStop = false) }
            return
        }
        if (synchronized(localMicGate) { localMicReserved }) {
            worker.post { finish(portalText(R.string.stt_close_recording_first), false, userStop = false) }
            return
        }
        val projection = intent.getParcelableExtra<Intent>(EXTRA_PROJECTION)
        val service = MobilerunAccessibilityService.getInstance()
        val book = runCatching { ModeStore.read(this) }.getOrNull()
        val mode = book?.active
        if (book == null || mode?.id != intent.getStringExtra(EXTRA_MODE_ID) ||
            mode?.revision != intent.getStringExtra(EXTRA_MODE_REVISION) ||
            mode?.game?.let { !GamePicker.available(this, it) } == true) {
            worker.post { finish(portalText(R.string.mode_storage_error), false, userStop = false) }
            return
        }
        if (projection == null || service == null) {
            worker.post { finish(portalText(R.string.skydive_error_accessibility), false, userStop = false) }
            return
        }
        a11y = service
        val view = SkydiveOverlay(service)
        overlay = view
        view.show()
        worker.post { connect(service, view, projection, mode?.prompt()) }
    }

    private fun goForeground() = startForeground(NOTIFICATION_ID, notification(portalText(R.string.skydive_connecting)),
        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)

    /** Stop while connecting: the worker may be waiting on the network, so let go of the screen right away. */
    private fun abandonSetup() {
        Signaling.cancel()
        overlay?.close()
        overlay = null
        SkydiveState.set(SkydiveState.Phase.Idle)
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun connect(service: AccessibilityService, view: SkydiveOverlay, projection: Intent, initialText: String?) {
        try {
            var token = ChatGptAccount.accessToken(this)
            if (SkydiveState.speakReplies(this)) PhononModel.fetch(this)
            voice = SkydiveVoice(this,
                speaking = { on -> worker.post { speaking = on; applyMic() } },
                captionFinished = { id -> main.post { view.dismissCaption(id) } },
                recordingAccepts = { recorder?.accepting == true },
                recordReply = { pcm, rate, timestamp -> recorder?.takeIf { it.accepting }?.offerReply(pcm, rate, timestamp) },

            )
            val link = SkydivePeer(this, true, projection, pictures, peerEvents)
            peer = link
            val offer = link.offer()
            if (cancelled) return
            val effort = SkydiveState.effort(this)
            val ua = "MobilerunPortal/${BuildConfig.VERSION_NAME} (Android ${Build.VERSION.RELEASE})"
            val answer = try {
                Signaling.open(token.access, offer, effort, ua)
            } catch (e: Signaling.Refused) {
                if (!e.unauthorized) throw e
                token = ChatGptAccount.accessToken(this, force = true)
                Signaling.open(token.access, offer, effort, ua)
            }
            if (cancelled) return
            link.answer(answer.sdp)
            val s = SkydiveSession(true, answer.sessionId, pictures, DeviceHands(service, view, worker), sessionLink)
            session = s
            s.start(initialText)
        } catch (e: Exception) {
            when {
                cancelled -> finish(null, false, userStop = true)
                e is Signaling.Refused -> finish(e.message, e.accessDenied, userStop = false)
                e is ChatGptAccount.SignInError -> finish(e.message, false, userStop = false)
                else -> {
                    Log.w(TAG, "Couldn't start", e)
                    finish(e.message ?: portalText(R.string.skydive_error_generic), false, userStop = false)
                }
            }
        }
    }

    private val sessionLink = object : Link {
        override fun send(message: JSONObject): Boolean {
            val ok = peer?.send(message.toString()) == true
            if (!ok && !finished) worker.post { finish(portalText(R.string.skydive_error_connection), false, userStop = false) }
            return ok
        }

        override fun activated() {
            useSpeaker()
            val service = a11y ?: return
            Log.i(TAG, "Session live")
            val size = service.getSystemService(WindowManager::class.java)!!.maximumWindowMetrics.bounds
            val (w, h) = SkydivePeer.pictureSize(size.width(), size.height())
            pictureW = w
            pictureH = h
            if (service.rootInActiveWindow?.packageName == packageName) service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
            peer?.startCapture(w, h)
            applyMic()
            SkydiveState.set(SkydiveState.Phase.Live(muted))
            update(portalText(if (muted) R.string.skydive_muted else R.string.skydive_listening))
            worker.post(watch)
            worker.postDelayed(notificationWatch, 5_000L)
            worker.postDelayed({ finish(portalText(R.string.skydive_error_time_limit), false, userStop = false) }, MAX_SESSION_MS)
        }

        override fun ended(message: String?, accessDenied: Boolean) {
            worker.post { finish(message, accessDenied, userStop = false) }
        }

        override fun nowNs() = System.nanoTime()

        override fun after(ms: Long, block: () -> Unit): () -> Unit {
            val r = Runnable(block)
            worker.postDelayed(r, ms)
            return { worker.removeCallbacks(r) }
        }

        override fun log(line: String) {
            Log.d(TAG, line)
        }

        override fun reply(text: String, replyId: Long) {
            if (SkydiveState.speakReplies(this@SkydiveService) && voice?.say(text, replyId) == true) {
                main.post { overlay?.captionQueued(replyId) }
            }
        }

        override fun answering(typed: Boolean) {
            // With the microphone paused the user can't speak over a reply, so a quiet spell means nothing.
            if (typed || SkydiveState.keepListening(this@SkydiveService)) {
                main.post { overlay?.dismissCaption() }
                voice?.hush()
            }
        }

        override fun wantFrame() {
            lastNudgeNs = System.nanoTime()
            main.post { overlay?.nudge() }
        }
    }

    private val peerEvents = object : SkydivePeer.Events {
        override fun onMessage(text: String) {
            worker.post { session?.onMessage(text) }
        }

        override fun onLinkLost(reason: String) {
            worker.post {
                Log.w(TAG, reason)
                finish(portalText(R.string.skydive_error_connection), false, userStop = false)
            }
        }

        override fun onLinkWobble(down: Boolean) {
            worker.post {
                wobble?.let(worker::removeCallbacks)
                wobble = null
                if (down) {
                    val r = Runnable { finish(portalText(R.string.skydive_error_connection), false, userStop = false) }
                    wobble = r
                    worker.postDelayed(r, 8_000)
                }
            }
        }

        override fun onCaptureStopped() {
            worker.post { finish(portalText(R.string.skydive_error_share_stopped), false, userStop = false) }
        }
    }

    /** If system notification access is revoked mid-session, stop instead of running without controls.
     * Slow independent check; deliberately not in the 150 ms video/watch path. */
    private val notificationWatch = object : Runnable {
        override fun run() {
            if (finished || cancelled) return
            if (!SkydiveNotification.available(this@SkydiveService)) {
                finish(portalText(R.string.skydive_notification_unavailable), false, userStop = false)
                return
            }
            worker.postDelayed(this, 5_000L)
        }
    }

    /** Keeps fresh pictures coming, follows rotation and app switches. */
    private val watch = object : Runnable {
        override fun run() {
            if (finished) return
            val service = a11y ?: return
            val s = session ?: return
            val now = System.nanoTime()
            val p = peer
            if (p != null) {
                val quiet = now - p.lastFrameNs > 450_000_000L
                val owed = !pictures.hasFresh() && now - pictures.freshAfter > 80_000_000L
                if ((quiet || owed) && now - lastNudgeNs > 140_000_000L) {
                    lastNudgeNs = now
                    main.post { overlay?.nudge() }
                }
            }
            val size = service.getSystemService(WindowManager::class.java)!!.maximumWindowMetrics.bounds
            val (w, h) = SkydivePeer.pictureSize(size.width(), size.height())
            if (w != pictureW || h != pictureH) {
                pictureW = w
                pictureH = h
                p?.resize(w, h)
                s.windowChanged()
            }
            val windows = runCatching { service.windows }.getOrDefault(emptyList())
            val pkg = windows.firstOrNull { it.isActive && it.type == AccessibilityWindowInfo.TYPE_APPLICATION }?.root?.packageName?.toString()
            if (pkg != null && pkg != packageName) {
                if (foregroundPkg != null && pkg != foregroundPkg) s.windowChanged()
                foregroundPkg = pkg
            }
            worker.postDelayed(this, 150)
        }
    }

    private fun recordToast(resource: Int) {
        main.post { Toast.makeText(this, portalText(resource), Toast.LENGTH_SHORT).show() }
    }

    private fun renderRecording() {
        // Recording changes update only the notification, never the screen capture surface.
        refreshNotification()
    }

    private fun onRecordingEvent(generation: Long, event: SessionRecorder.ResultEvent) {
        // A terminal notification must survive session teardown/worker shutdown.
        when (event) {
            is SessionRecorder.ResultEvent.Saved -> recordToast(R.string.skydive_record_saved)
            SessionRecorder.ResultEvent.Failed -> recordToast(R.string.skydive_record_error)
            SessionRecorder.ResultEvent.Started -> Unit
        }
        worker.post {
            if (finished || generation != recordingGeneration) return@post
            when (event) {
                SessionRecorder.ResultEvent.Started -> {
                    if (recordingPhase == RecordingPhase.Starting) recordingPhase = RecordingPhase.Active
                }
                is SessionRecorder.ResultEvent.Saved, SessionRecorder.ResultEvent.Failed -> {
                    peer?.setRecorder(null)
                    gameAudio?.close()
                    gameAudio = null
                    recorder = null
                    recordingPhase = RecordingPhase.Idle
                }
            }
            renderRecording()
        }
    }

    private fun changeRecording(start: Boolean) {
        val link = peer
        if (finished || cancelled || session?.active != true || link == null) {
            recordToast(R.string.skydive_record_no_session)
            return
        }
        if (start) {
            if (recordingPhase != RecordingPhase.Idle) return
            try {
                val generation = ++recordingGeneration
                val target = SessionRecorder(this) { event -> onRecordingEvent(generation, event) }.also { recorder = it }
                if (!target.start()) {
                    recorder = null
                    target.close()
                    recordToast(R.string.skydive_record_error)
                    return
                }
                recordingPhase = RecordingPhase.Starting
                link.setRecorder(target)
                link.currentProjection()?.let { projection ->
                    gameAudio = GamePlaybackCapture(projection, target).also { it.start() }
                }
                // Request a keyframe only during explicit recording startup, without touching the normal encoder cadence.
                repeat(3) { index ->
                    worker.postDelayed({
                        if (recordingPhase == RecordingPhase.Starting && recorder === target && target.accepting) link.requestRecordingKeyFrame()
                    }, 1000L * (index + 1))
                }
            } catch (e: Exception) {
                Log.w(TAG, "Local recorder couldn't start", e)
                link.setRecorder(null)
                gameAudio?.close()
                gameAudio = null
                recorder?.close()
                recorder = null
                recordingGeneration++
                recordingPhase = RecordingPhase.Idle
                recordToast(R.string.skydive_record_error)
            }
        } else {
            if (recordingPhase == RecordingPhase.Idle || recordingPhase == RecordingPhase.Stopping) return
            recordingPhase = RecordingPhase.Stopping
            link.setRecorder(null)
            gameAudio?.close()
            gameAudio = null
            recorder?.stop()
        }
        renderRecording()
    }

    private fun setMicMuted(value: Boolean) {
        worker.post {
            synchronized(localMicGate) {
                if (finished || cancelled || session?.active != true || muted == value) return@post
                if (localMicReserved && !value) {
                    main.post { Toast.makeText(this, portalText(R.string.stt_close_recording_first), Toast.LENGTH_SHORT).show() }
                    return@post
                }
                muted = value
                applyMic()
                if (SkydiveState.phase is SkydiveState.Phase.Live) {
                    SkydiveState.set(SkydiveState.Phase.Live(muted))
                    update(portalText(if (muted) R.string.skydive_muted else R.string.skydive_listening))
                }
            }
        }
    }

    /** Voice chat plays through the earpiece by default: use the loudspeaker, unless a headset is there. */
    private fun useSpeaker() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val audio = getSystemService(AudioManager::class.java) ?: return
        val devices = audio.availableCommunicationDevices
        if (audio.communicationDevice?.type != AudioDeviceInfo.TYPE_BUILTIN_EARPIECE || devices.any { it.type in HEADSETS }) return
        val speaker = devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER } ?: return
        onSpeaker = audio.setCommunicationDevice(speaker)
    }

    /** The microphone rests while a reply is read aloud if the user chose to pause it. */
    private fun applyMic() = synchronized(localMicGate) {
        val on = !localMicReserved && session?.active == true && !muted && !(speaking && !SkydiveState.keepListening(this))
        peer?.setMicOn(on)
        Log.d(TAG, "Mic ${if (on) "on" else "off"}${if (speaking) " (speaking)" else ""}")
    }

    private fun update(status: String) {
        notificationStatus = status
        refreshNotification()
    }

    private fun refreshNotification() {
        if (finished || cancelled || !started) return
        getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID,
            notification(notificationStatus ?: portalText(R.string.skydive_connecting)))
    }

    /** Ends the session once; safe from any path. Runs on the worker thread. */
    private fun finish(message: String?, accessDenied: Boolean, userStop: Boolean) {
        if (finished) return
        finished = true
        ModeStore.clearRuntime()
        worker.removeCallbacksAndMessages(null)
        // That may have dropped onDestroy's quit: the thread must still end.
        if (destroyed) thread.quitSafely()
        if (userStop) session?.stop() else session?.end(null, false)
        // End only the local MP4, finalize it asynchronously before releasing the shared stream.
        peer?.setRecorder(null)
        gameAudio?.close()
        gameAudio = null
        recorder?.close()
        recorder = null
        recordingPhase = RecordingPhase.Idle
        voice?.close()
        voice = null
        if (onSpeaker && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) getSystemService(AudioManager::class.java)?.clearCommunicationDevice()
        onSpeaker = false
        peer?.close()
        peer = null
        session = null
        main.post {
            overlay?.close()
            overlay = null
            SkydiveState.set(if (message == null) SkydiveState.Phase.Idle else SkydiveState.Phase.Ended(message, accessDenied))
            if (message != null && !userStop) Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    override fun onDestroy() {
        destroyed = true
        ModeStore.clearRuntime()
        worker.post {
            if (!finished) finish(null, false, userStop = true)
            thread.quitSafely()
        }
        if (current === this) current = null
        super.onDestroy()
    }

    private fun notification(text: String): Notification {
        val live = !finished && !cancelled && session?.active == true && SkydiveState.phase is SkydiveState.Phase.Live
        val recording = when (recordingPhase) {
            RecordingPhase.Idle -> NotificationRecording.IDLE
            RecordingPhase.Starting -> NotificationRecording.STARTING
            RecordingPhase.Active -> NotificationRecording.ACTIVE
            RecordingPhase.Stopping -> NotificationRecording.STOPPING
        }
        return SkydiveNotification.build(this, notificationToken,
            NotificationControlState(live, muted, recording), text)
    }
}
