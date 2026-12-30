package com.mobilerun.portal.skydive.recording

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import java.nio.ByteBuffer
import java.util.ArrayDeque
import java.util.UUID

/** Local, user-initiated Gallery recording. A writer thread exists only while recording.
 * No microphone/projection is opened here. Remote WebRTC operation never waits for MediaStore
 * or codecs. The existing encoder's immutable access unit is shared, not encoded a second time.
 * Listener is invoked on the writer thread. One terminal result per accepted start. */
internal class SessionRecorder(context: Context, private val listener: (ResultEvent) -> Unit) {
    sealed class ResultEvent {
        object Started : ResultEvent()
        data class Saved(val uri: Uri) : ResultEvent()
        object Failed : ResultEvent()
    }
    private val app = context.applicationContext
    @Volatile private var run: RecorderInbox<Packet>? = null
    @Volatile private var closed = false
    val accepting: Boolean get() = run?.accepting == true

    @Synchronized fun start(): Boolean {
        if (closed || run != null || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val r=RecorderInbox<Packet>(192,8_388_608L) { it.bytes }
        run=r
        try { Thread({ work(r) }, "MissMinutes-LocalMP4").start() }
        catch (_: RuntimeException) { run=null; return false }
        return true
    }
    fun stop() { run?.end() }
    @Synchronized fun close() { closed=true; run?.end() }

    /** data is the immutable, original H264 access unit already allocated by stamp(). */
    fun offerVideo(data: ByteArray, width: Int, height: Int, captureNs: Long, key: Boolean, rotation: Int) {
        val r=run ?: return
        if (!r.accepting || data.isEmpty() || width !in 1..8192 || height !in 1..8192 || captureNs <= 0L) return
        if (data.size > 2_097_152) { r.end(); return }
        r.put(Video(data,width,height,captureNs,key,rotation))
    }
    fun offerMic(data: ByteArray, sampleRate: Int, channels: Int, timestampNs: Long) =
        offerPcm(data,sampleRate,channels,timestampNs,false)
    fun offerGame(data: ByteArray, sampleRate: Int, channels: Int, timestampNs: Long) =
        offerPcm(data,sampleRate,channels,timestampNs,true)
    private fun offerPcm(data: ByteArray, rate: Int, channels: Int, ns: Long, game: Boolean) {
        val r=run ?: return
        if (!r.accepting || channels !in 1..2 || rate !in 8000..192000 ||
            ns <= 0 || data.isEmpty() || data.size > 256*1024 || data.size % (2*channels) != 0) return
        // Caller may reuse the audio buffer immediately. Copy only while explicitly armed.
        r.put(Pcm(data.copyOf(),rate,channels,ns,game))
    }
    fun offerReply(samples: FloatArray, sampleRate: Int, timestampNs: Long) {
        val r=run ?: return
        if (!r.accepting || sampleRate !in 8000..192000 || timestampNs<=0 || samples.isEmpty() ||
            samples.size > minOf(sampleRate*2,192_000)) return
        r.put(Reply(samples.copyOf(),sampleRate,timestampNs))
    }

    private sealed class Packet(val bytes: Int)
    private class Video(val data: ByteArray, val w: Int,val h: Int,val ns: Long,val key: Boolean,val rotation: Int): Packet(data.size)
    private class Pcm(val data: ByteArray,val rate: Int,val channels: Int,val ns: Long,val game: Boolean): Packet(data.size)
    private class Reply(val data: FloatArray,val rate: Int,val ns: Long): Packet(data.size*4)
    private fun work(r: RecorderInbox<Packet>) {
        var out: Clip?=null
        var event: ResultEvent=ResultEvent.Failed
        var sps: ByteArray?=null
        var pps: ByteArray?=null
        var publishedStart=false
        try {
            while (true) {
                val p=r.poll()
                if (p is Video) {
                    val au=RecorderAvc.parse(p.data) ?: error("Malformed AVC frame")
                    val c=out
                    if (c!=null && (p.w!=c.width || p.h!=c.height || (p.rotation+360)%360!=c.rotation ||
                            au.sps?.let { !it.contentEquals(sps) }==true || au.pps?.let { !it.contentEquals(pps) }==true)) {
                        r.end(); break // finish old geometry; never put mismatched frames in its track
                    }
                    if (au.sps!=null) sps=au.sps
                    if (au.pps!=null) pps=au.pps
                    if (out==null && au.idr && au.picture!=null && sps!=null && pps!=null) {
                        val c0=Clip(app,p.w,p.h,((p.rotation%360)+360)%360,p.ns)
                        out=c0
                        c0.open(sps,pps)
                    }
                    if (au.picture!=null) out?.video(au.picture,p.ns,au.idr)
                } else if (p is Pcm) {
                    out?.mix?.pcm(p.data,p.rate,p.channels,p.ns,p.game)
                } else if (p is Reply) {
                    out?.mix?.reply(p.data,p.rate,p.ns)
                }
                val now=System.nanoTime()
                val c=out
                c?.pump(minOf(now,r.endNs))
                if (c?.hasVideo==true && !publishedStart) {
                    publishedStart=true
                    runCatching { listener(ResultEvent.Started) }
                }
                if (now-r.created >= 12_000_000_000L && c==null) r.end()
                if (now-r.created >= 30L*60*1_000_000_000L || (c?.bytes ?: 0L)>=512L*1024*1024) r.end()
                if (!r.accepting && r.empty) break
            }
            r.end()
            out?.let { event=ResultEvent.Saved(it.finish(r.endNs)) }
        } catch (_: Exception) {
            // Disk full, provider failure, missing encoder, invalid input: discard this pending clip only.
        } finally {
            r.end()
            out?.dispose()
            r.clear()
            synchronized(this) { if (run===r) run=null }
            runCatching { listener(event) }
        }
    }

    private class Clip(val app: Context,val width: Int,val height: Int,val rotation: Int,val captureOrigin: Long) {
        private val openedNs=System.nanoTime()
        // WebRTC normally uses CLOCK_MONOTONIC. If a device reports another video clock, anchor the
        // first frame to arrival time; keep all subsequent video PTS in the original capture domain.
        private val wallOrigin=if (captureOrigin in (openedNs-1_000_000_000L)..openedNs+100_000_000L) captureOrigin else openedNs
        val mix=RecorderMix(wallOrigin)
        private val pts=RecorderPts(captureOrigin)
        private var uri: Uri?=null
        private var fd: ParcelFileDescriptor?=null
        private var mux: MediaMuxer?=null
        private var codec: MediaCodec?=null
        private var vt=-1
        private var at=-1
        private var started=false
        private var committed=false
        var hasVideo=false
            private set
        private var hasAudio=false
        private var audioEos=false
        private var lastAudioUs=-1L
        private var lastVideoUs=-1L
        private var pendingBytes=0
        private val pending=ArrayDeque<Sample>()
        var bytes=0L
            private set
        private data class Sample(val b: ByteArray,val pts: Long,val idr: Boolean)

        fun open(sps: ByteArray,pps: ByteArray) {
            val v=ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME,"Miss-Minutes-"+UUID.randomUUID().toString().take(12)+".mp4")
                put(MediaStore.Video.Media.MIME_TYPE,"video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH,Environment.DIRECTORY_MOVIES+"/Miss Minutes")
                put(MediaStore.Video.Media.IS_PENDING,1)
            }
            val u=app.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI,v) ?: error("No media row")
            uri=u
            val d=app.contentResolver.openFileDescriptor(u,"rw") ?: error("No media fd")
            fd=d
            val m=MediaMuxer(d.fileDescriptor,MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            mux=m
            m.setOrientationHint(rotation)
            val vf=MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC,width,height)
            vf.setByteBuffer("csd-0",ByteBuffer.wrap(sps)); vf.setByteBuffer("csd-1",ByteBuffer.wrap(pps))
            vt=m.addTrack(vf)
            val af=MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC,RecorderMix.RATE,1)
            af.setInteger(MediaFormat.KEY_AAC_PROFILE,MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            af.setInteger(MediaFormat.KEY_BIT_RATE,96_000)
            val enc=MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            codec=enc
            enc.configure(af,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE)
            enc.start()
        }
        fun video(b: ByteArray,ns: Long,idr: Boolean) {
            val t=pts.next(ns)
            if (t>30L*60*1_000_000+5_000_000) error("Invalid capture clock")
            val s=Sample(b,t,idr)
            if (started) writeVideo(s) else {
                require(pending.size < 96 && pendingBytes+b.size <= 6*1024*1024)
                pending.addLast(s); pendingBytes+=b.size
            }
        }
        private fun writeVideo(s: Sample) {
            val info=MediaCodec.BufferInfo().apply { set(0,s.b.size,s.pts,if (s.idr) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0) }
            mux!!.writeSampleData(vt,ByteBuffer.wrap(s.b),info)
            bytes+=s.b.size; hasVideo=true; lastVideoUs=s.pts
        }
        private fun drain(waitUs: Long=0L) {
            val enc=codec!!
            val info=MediaCodec.BufferInfo()
            var wait=waitUs
            repeat(48) {
                val i=enc.dequeueOutputBuffer(info,wait)
                wait=0L
                when {
                    i==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        check(!started)
                        at=mux!!.addTrack(enc.outputFormat)
                        mux!!.start(); started=true
                        while (pending.isNotEmpty()) writeVideo(pending.removeFirst())
                        pendingBytes=0
                    }
                    i>=0 -> {
                        try {
                            if (info.size>0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG==0) {
                                check(started)
                                val b=enc.getOutputBuffer(i) ?: error("AAC output buffer")
                                info.presentationTimeUs=maxOf(lastAudioUs+1,0,info.presentationTimeUs)
                                mux!!.writeSampleData(at,b,info)
                                lastAudioUs=info.presentationTimeUs; bytes+=info.size; hasAudio=true
                            }
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM!=0) audioEos=true
                        } finally { enc.releaseOutputBuffer(i,false) }
                    }
                    i==MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED -> Unit
                    else -> return
                }
            }
        }
        private fun sendUntil(target: Long, wait: Long=0L) {
            val enc=codec!!
            repeat(12) {
                if (mix.cursor>=target) return
                val i=enc.dequeueInputBuffer(wait)
                if (i<0) return
                val b=enc.getInputBuffer(i) ?: error("AAC input buffer")
                b.clear()
                val n=minOf(1024L,target-mix.cursor,(b.remaining()/2).toLong()).toInt()
                check(n>0)
                val t=mix.cursor*1_000_000/RecorderMix.RATE
                mix.take(b,n)
                enc.queueInputBuffer(i,0,n*2,t,0)
            }
        }
        private var nextPump=0L
        fun pump(now: Long) {
            if (now < nextPump) return
            nextPump=now+8_000_000L
            drain()
            // Give callbacks 180 ms to deliver mic/game/reply samples before filling silence.
            val ready=(mix.frameAt(now-180_000_000L).coerceAtLeast(0)/1024)*1024
            sendUntil(ready); drain()
            if (!started && now-openedNs>4_000_000_000L) error("No AAC format")
        }
        fun finish(endNs: Long): Uri {
            val enc=codec!!
            val endUs=((endNs-wallOrigin)/1000).coerceIn(1,30L*60*1_000_000)
            val target=maxOf(1024L,endUs*RecorderMix.RATE/1_000_000,mix.cursor)
            val deadline=System.nanoTime()+4_000_000_000L
            var signalled=false
            while (!audioEos && System.nanoTime()<deadline) {
                if (!signalled) {
                    sendUntil(target,2000)
                    if (mix.cursor>=target) {
                        val i=enc.dequeueInputBuffer(2000)
                        if (i>=0) {
                            enc.queueInputBuffer(i,0,0,mix.cursor*1_000_000/RecorderMix.RATE,MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            signalled=true
                        }
                    }
                }
                drain(3000)
            }
            check(audioEos && started && hasVideo && hasAudio)
            // MP4 can use an empty EOS sample to give a still final screen its real duration.
            val info=MediaCodec.BufferInfo().apply { set(0,0,maxOf(endUs,lastVideoUs+1),MediaCodec.BUFFER_FLAG_END_OF_STREAM) }
            mux!!.writeSampleData(vt,ByteBuffer.allocate(0),info)
            started=false
            mux!!.stop()
            mux!!.release(); mux=null
            fd!!.close(); fd=null
            val u=uri!!
            check(app.contentResolver.update(u,ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING,0) },null,null)==1)
            committed=true
            return u
        }
        fun dispose() {
            codec?.let { runCatching { it.stop() }; runCatching { it.release() } }; codec=null
            mux?.let { if (started) runCatching { it.stop() }; runCatching { it.release() } }; mux=null
            runCatching { fd?.close() }; fd=null
            if (!committed) uri?.let { runCatching { app.contentResolver.delete(it,null,null) } }
            pending.clear()
        }
    }
}
