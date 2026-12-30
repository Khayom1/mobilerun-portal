package com.mobilerun.portal.skydive

import android.icu.text.Transliterator
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import android.view.textclassifier.TextClassificationManager
import android.view.textclassifier.TextLanguage
import androidx.annotation.RequiresApi
import com.google.mediapipe.tasks.audio.texttospeech.SynthesisOptions
import com.google.mediapipe.tasks.audio.texttospeech.TextToSpeech
import com.google.mediapipe.tasks.audio.texttospeech.TextToSpeechOptions
import com.google.mediapipe.tasks.audio.texttospeech.TtsStream
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.mobilerun.portal.speech.tts.TajikReplyVoice
import com.mobilerun.portal.speech.tts.TajikSpeed
import com.mobilerun.portal.speech.tts.TajikText
import com.mobilerun.portal.speech.tts.TajikVoiceAssets
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import android.speech.tts.TextToSpeech as SystemTts

/**
 * Reads ChatGPT's replies aloud on its own thread: Phonon on the phone once its model is here, the
 * system voice until then. [speaking] turns true before a run of replies and false after it, so the
 * microphone can rest meanwhile and ChatGPT doesn't hear itself.
 */
@RequiresApi(Build.VERSION_CODES.R)
internal class SkydiveVoice(
    context: Context,
    private val speaking: (Boolean) -> Unit,
    private val captionFinished: (Long) -> Unit,
    private val recordingAccepts: () -> Boolean = { false },
    private val recordReply: (FloatArray, Int, Long) -> Unit = { _, _, _ -> },
) {
    private val app = context.applicationContext
    private val replies = SpokenReplies(discarded = captionFinished)
    private val lock = Object()
    private val audio = app.getSystemService(AudioManager::class.java)
    // Played as call audio, like ChatGPT's own voice: same route and volume, set by the volume keys.
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attributes)
        .build()
    @Volatile private var closed = false
    @Volatile private var stream: TtsStream? = null
    @Volatile private var track: AudioTrack? = null
    @Volatile private var system: SystemTts? = null
    private var phonon: TextToSpeech? = null
    private var tajik: TajikReplyVoice? = null
    private var phononFailed = false
    private var systemFailed = false

    init {
        thread(name = "SkydiveVoice", isDaemon = true) { run() }
    }

    fun say(text: String, replyId: Long): Boolean {
        if (closed || !replies.offer(text, System.nanoTime(), replyId)) return false
        synchronized(lock) { lock.notifyAll() }
        return true
    }

    /** ChatGPT moved on to a new request: stop the reply being read and drop the ones waiting. */
    fun hush() {
        if (closed) return
        replies.clear()
        stream?.cancel()
        track?.let { runCatching { it.pause(); it.flush() } }
        system?.let { runCatching { it.stop() } }
    }

    /** Stops talking at once; the voices are let go on the voice thread. */
    fun close() {
        closed = true
        replies.clear()
        stream?.cancel()
        track?.let { runCatching { it.pause(); it.flush() } }
        system?.let { runCatching { it.stop() } }
        synchronized(lock) { lock.notifyAll() }
    }

    private fun run() {
        // Synthesis has to keep ahead of playback even while a game loads the CPU.
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        try {
            loadPhonon()
            while (!closed) {
                var reply = awaitNext() ?: break
                speaking(true)
                audio?.requestAudioFocus(focus)
                while (!closed) {
                    try { speak(reply) } finally { reply.captionId?.let(captionFinished) }
                    // A short pause lets the room go quiet before the microphone listens again.
                    reply = replies.next() ?: run { Thread.sleep(TAIL_MS); replies.next() } ?: break
                }
                audio?.abandonAudioFocusRequest(focus)
                speaking(false)
            }
        } catch (_: InterruptedException) {
        } finally {
            runCatching { phonon?.close() }
            phonon = null
            releaseTajik()
            system?.let { runCatching { it.stop(); it.shutdown() } }
            system = null
            runCatching { audio?.abandonAudioFocusRequest(focus) }
        }
    }

    private fun awaitNext(): SpokenReplies.Reply? {
        synchronized(lock) {
            while (!closed) {
                replies.next()?.let { return it }
                lock.wait()
            }
        }
        return null
    }

    /** Says [reply] unless a hush made it stale, even one that came after it was taken from the queue. */
    private fun speak(reply: SpokenReplies.Reply) {
        val text = reply.text
        val turn = reply.generation
        loadPhonon()
        val p = phonon
        val reading = ReplyLanguage.reading(text, ::toLatin, ::guesses)
        val language = reading.language
        val words = reading.phonon
        // Phonon only speaks English; anything else goes to the system voice.
        if (language?.language in listOf("tg", "tgk")) {
            if (!speakTajik(text, turn) && live(turn)) speakSystem(text, language, turn)
        } else if (p != null && words != null) {
            val ok = runCatching { speakPhonon(p, words, turn) }
                .onFailure { if (live(turn)) Log.w(TAG, "Phonon failed: ${it.message}") }
                .isSuccess
            if (!ok && live(turn)) speakSystem(text, language, turn)
        } else {
            speakSystem(text, language, turn)
        }
        if (!closed && replies.generation != turn) Log.d(TAG, "Stopped: ChatGPT moved on")
    }

    private fun live(turn: Int) = !closed && replies.generation == turn

    private fun loadPhonon() {
        if (phonon != null || phononFailed || closed || !PhononModel.ready(app)) return
        val started = SystemClock.elapsedRealtime()
        phonon = try {
            val base = BaseOptions.builder()
                .setModelAssetPath(PhononModel.file(app).absolutePath)
                .setDelegate(Delegate.CPU)
                .build()
            val cache = File(app.cacheDir, "phonon").apply { mkdirs() }
            TextToSpeech.create(TextToSpeechOptions(base, PhononModel.VOICE, "en-US", 1.0f, 0, cache.absolutePath))
        } catch (e: Throwable) {
            // Also the missing native library on phones that aren't arm64.
            phononFailed = true
            Log.w(TAG, "Phonon unavailable: ${e.message}")
            null
        }
        if (phonon != null) Log.i(TAG, "Phonon loaded in ${SystemClock.elapsedRealtime() - started} ms")
    }

    private fun speakPhonon(p: TextToSpeech, text: String, turn: Int) {
        val started = SystemClock.elapsedRealtime()
        val s = p.openStream(text, SynthesisOptions(), true)
        stream = s
        var out: AudioTrack? = null
        var frames = 0L
        var synthMs = 0L
        try {
            while (live(turn)) {
                val before = SystemClock.elapsedRealtime()
                val chunk = s.readNext() ?: break
                synthMs += SystemClock.elapsedRealtime() - before
                val samples = chunk.samples
                if (samples.isEmpty()) continue
                val t = out ?: newTrack(chunk.sampleRateHz).also {
                    out = it
                    track = it
                    it.play()
                    Log.d(TAG, "First audio after ${SystemClock.elapsedRealtime() - started} ms")
                }
                val firstNs = if (recordingAccepts()) queuedStartNs(t, frames) else 0L
                val written = t.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING)
                if (written > 0) {
                    if (firstNs != 0L && live(turn) && recordingAccepts()) {
                        runCatching { recordReply(if (written == samples.size) samples else samples.copyOf(written), t.sampleRate, firstNs) }
                    }
                    frames += written
                }
            }
            out?.let { t ->
                drain(t, frames, turn)
                if (live(turn)) Log.d(TAG, "Phonon: ${frames * 1000 / t.sampleRate} ms of speech, synthesis $synthMs ms, underruns ${t.underrunCount}")
            }
        } finally {
            stream = null
            runCatching { s.close() }
            out?.let {
                track = null
                // stop() would still play what is buffered.
                if (!live(turn)) runCatching { it.pause(); it.flush() }
                runCatching { it.stop() }
                it.release()
            }
        }
    }

    /** Only an opt-in, speed-verified Tajik model; no model loading for other replies. */
    private fun speakTajik(text: String, turn: Int): Boolean {
        if (!TajikVoiceAssets.enabled(app) || !TajikVoiceAssets.ready(app) || !TajikVoiceAssets.supported()) {
            releaseTajik()
            return false
        }
        val chunks = TajikText.chunks(text) ?: return false
        val started = SystemClock.elapsedRealtime()
        var wasCold = false
        var out: AudioTrack? = null
        var frames = 0L
        try {
            val engine = tajik ?: TajikReplyVoice.open(app).also {
                tajik = it
                wasCold = true
            }
            for (chunk in chunks) {
                if (!live(turn)) break
                val spoken = engine.generate(chunk)
                if (!live(turn)) break
                // The initial phone benchmark is not a permanent guarantee. Fail closed if
                // real conversation, thermal throttling, or competing work makes it too slow.
                if (!spoken.fast || (wasCold && !TajikSpeed.cold(SystemClock.elapsedRealtime() - started))) {
                    disableTajik()
                    break
                }
                wasCold = false
                val samples = spoken.audio.samples
                val t = out ?: newTrack(spoken.audio.sampleRate).also {
                    out = it
                    track = it
                    it.play()
                }
                var offset = 0
                while (live(turn) && offset < samples.size) {
                    val firstNs = if (recordingAccepts()) queuedStartNs(t, frames) else 0L
                    val n = t.write(samples, offset, samples.size - offset, AudioTrack.WRITE_NON_BLOCKING)
                    if (n < 0) throw IllegalStateException("Audio output")
                    if (n == 0) Thread.sleep(10L) else {
                        if (firstNs != 0L && live(turn) && recordingAccepts()) {
                            runCatching { recordReply(samples.copyOfRange(offset, offset + n), t.sampleRate, firstNs) }
                        }
                        frames += n
                        offset += n
                    }
                }
            }
            out?.let { drain(it, frames, turn) }
        } catch (_: Exception) {
            disableTajik()
        } catch (_: LinkageError) {
            disableTajik()
        } finally {
            out?.let {
                track = null
                if (!live(turn)) runCatching { it.pause(); it.flush() }
                runCatching { it.stop() }
                it.release()
            }
        }
        return frames > 0
    }

    private fun disableTajik() {
        TajikVoiceAssets.enable(app, false)
        releaseTajik()
    }

    private fun releaseTajik() {
        runCatching { tajik?.close() }
        tajik = null
    }

    private fun newTrack(rate: Int): AudioTrack {
        val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        // A streaming track only starts once its buffer is full. From Android 12 the start point can be set
        // apart, so the buffer can hold two seconds of speech and absorb stalls in synthesis.
        val roomy = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        val track = AudioTrack.Builder()
            .setAudioAttributes(attributes)
            .setAudioFormat(AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                .setSampleRate(rate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build())
            .setBufferSizeInBytes(maxOf(min * 2, if (roomy) rate * 4 * 2 else rate / 5 * 4))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) track.setStartThresholdInFrames(rate / 10)
        return track
    }

    /** Waits until everything written has been heard, or the reply is cut. */
    /** Approximate onset of the next queued PCM block using the live playout cursor. */
    private fun queuedStartNs(t: AudioTrack, writtenFrames: Long): Long {
        val queued = (writtenFrames - (t.playbackHeadPosition.toLong() and 0xffffffffL)).coerceAtLeast(0L)
        return System.nanoTime() + queued * 1_000_000_000L / t.sampleRate
    }

    private fun drain(t: AudioTrack, frames: Long, turn: Int) {
        val deadline = SystemClock.elapsedRealtime() + frames * 1000 / t.sampleRate + 1_000
        while (live(turn) && t.playbackHeadPosition.toLong() < frames && SystemClock.elapsedRealtime() < deadline) {
            Thread.sleep(20)
        }
    }

    private fun speakSystem(text: String, language: Locale?, turn: Int) {
        if (systemFailed) return
        val tts = system ?: openSystem() ?: return
        if (!useLanguage(tts, language)) return
        val done = CountDownLatch(1)
        var rate = 0
        var format = 0
        var channels = 0
        var nextNs = 0L
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            @Synchronized override fun onBeginSynthesis(utteranceId: String?, sampleRateInHz: Int, audioFormat: Int, channelCount: Int) {
                rate = sampleRateInHz; format = audioFormat; channels = channelCount
                nextNs = 0L
            }
            @Synchronized override fun onAudioAvailable(utteranceId: String?, audio: ByteArray?) {
                if (!live(turn) || !recordingAccepts() || rate !in 8000..96000 || channels !in 1..2 ||
                    format != AudioFormat.ENCODING_PCM_16BIT || audio == null || audio.isEmpty() || audio.size > 262144) {
                    nextNs = 0L
                    return
                }
                runCatching {
                    val pcm = java.nio.ByteBuffer.wrap(audio).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                    val count = audio.size / (2 * channels)
                    if (count <= 0) return@runCatching
                    val floats = FloatArray(count) {
                        var sum = 0
                        repeat(channels) { sum += pcm.short.toInt() }
                        sum / (32768f * channels)
                    }
                    val first = if (nextNs == 0L) System.nanoTime() else nextNs
                    nextNs = first + count.toLong() * 1_000_000_000L / rate
                    recordReply(floats, rate, first)
                }
            }
            override fun onDone(utteranceId: String?) = done.countDown()
            override fun onStop(utteranceId: String?, interrupted: Boolean) = done.countDown()
            override fun onError(utteranceId: String?, errorCode: Int) = done.countDown()

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) = done.countDown()
        })
        if (!live(turn) || tts.speak(text, SystemTts.QUEUE_FLUSH, null, UUID.randomUUID().toString()) != SystemTts.SUCCESS) return
        if (!live(turn)) tts.stop()
        // Speech runs near 15 characters a second; this only guards against a lost callback.
        done.await(5_000L + text.length * 150L, TimeUnit.MILLISECONDS)
    }

    /** Android's on-device guesses at the language of [text]. */
    private fun guesses(text: String): List<Pair<Locale, Float>> = runCatching {
        val classifier = app.getSystemService(TextClassificationManager::class.java)?.textClassifier
        val result = classifier?.detectLanguage(TextLanguage.Request.Builder(text).build())
        (0 until (result?.localeHypothesisCount ?: 0)).map { i ->
            result!!.getLocale(i).let { it.toLocale() to result.getConfidenceScore(it) }
        }
    }.getOrDefault(emptyList())

    /** Other scripts in Latin letters, where Android can write them. */
    private fun toLatin(text: String): String? =
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) null
        else runCatching { Transliterator.getInstance("Any-Latin; Latin-ASCII").transliterate(text) }.getOrNull()

    /** Reads in the reply's language when the engine has it, else in the engine's default voice. */
    private fun useLanguage(tts: SystemTts, language: Locale?): Boolean {
        // Never pass Tajik into a Russian or default voice pretending it is Tajik.
        // Exact, already installed offline Tajik voices are allowed.
        if (language?.language in listOf("tg", "tgk")) {
            val local = tts.voices.orEmpty().filter {
                it.locale.language in listOf("tg", "tgk") && !it.isNetworkConnectionRequired
            }.maxByOrNull { it.quality } ?: return false
            return tts.setVoice(local) == SystemTts.SUCCESS
        }
        if (language != null && tts.isLanguageAvailable(language) >= SystemTts.LANG_AVAILABLE) {
            tts.setLanguage(language)
            Log.d(TAG, "System voice in ${language.toLanguageTag()}")
        } else {
            tts.defaultVoice?.let { tts.voice = it }
        }
        return true
    }

    private fun openSystem(): SystemTts? {
        val ready = CountDownLatch(1)
        var ok = false
        val tts = try {
            SystemTts(app) { status ->
                ok = status == SystemTts.SUCCESS
                ready.countDown()
            }
        } catch (e: RuntimeException) {
            systemFailed = true
            Log.w(TAG, "System voice unavailable: ${e.message}")
            return null
        }
        if (!ready.await(5, TimeUnit.SECONDS) || !ok) {
            systemFailed = true
            tts.shutdown()
            Log.w(TAG, "System voice didn't start")
            return null
        }
        tts.setAudioAttributes(attributes)
        system = tts
        return tts
    }

    private companion object {
        const val TAG = "SkydiveVoice"
        const val TAIL_MS = 300L
    }
}
