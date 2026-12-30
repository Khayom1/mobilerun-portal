package com.mobilerun.portal.skydive.recording

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

/** HardwareVideoEncoder delivers one Annex B access unit per callback. Feed MediaMuxer
 * canonical four-byte prefixes, not avcC lengths (the Android writer performs that conversion). */
internal object RecorderAvc {
    data class Packet(val sps: ByteArray?, val pps: ByteArray?, val picture: ByteArray?, val idr: Boolean)
    private data class Nal(val s: Int, val e: Int, val type: Int)
    private fun prefix(b: ByteArray, i: Int): Int {
        if (i + 2 >= b.size || b[i] != 0.toByte() || b[i+1] != 0.toByte()) return 0
        if (b[i+2] == 1.toByte()) return 3
        return if (i + 3 < b.size && b[i+2] == 0.toByte() && b[i+3] == 1.toByte()) 4 else 0
    }
    fun parse(b: ByteArray): Packet? {
        if (b.size !in 4..2_097_152) return null
        val units = ArrayList<Nal>(5)
        var pos = 0
        while (pos < b.size && b[pos] == 0.toByte() && prefix(b,pos) == 0) pos++
        if (prefix(b,pos) == 0) return null
        while (pos < b.size) {
            val count = prefix(b,pos)
            if (count == 0 || units.size >= 256) return null
            val s = pos + count
            var e = s
            while (e < b.size && prefix(b,e) == 0) e++
            if (e <= s || (b[s].toInt() and 128) != 0) return null
            units.add(Nal(s,e,b[s].toInt() and 31))
            pos = e
        }
        fun one(type: Int): ByteArray? {
            val n = units.firstOrNull { it.type == type } ?: return null
            if (n.e - n.s > 64_000) return null
            return ByteArray(4 + n.e - n.s).apply {
                this[3] = 1; System.arraycopy(b,n.s,this,4,n.e-n.s)
            }
        }
        val slices = units.filter { it.type in 1..5 }
        val size = slices.sumOf { 4 + it.e - it.s }
        val frame = if (size == 0) null else if (units.size == 1 && prefix(b,0) == 4) b else ByteArray(size).apply {
            var k=0
            for (n in slices) {
                this[k+3]=1
                System.arraycopy(b,n.s,this,k+4,n.e-n.s)
                k += 4+n.e-n.s
            }
        }
        return Packet(one(7),one(8),frame,slices.any { it.type == 5 })
    }
}

/** Bounded timeline. Different sources mix; jitter-overlapping packets from the same
 * source overwrite instead of doubling. All use the same monotonic clock. Worker-only. */
internal class RecorderMix(val originNs: Long) {
    companion object { const val RATE = 48_000; private const val WINDOW = RATE * 3 }
    private val mic = ShortArray(WINDOW)
    private val voice = ShortArray(WINDOW)
    private val media = ShortArray(WINDOW)
    var cursor = 0L
        private set
    fun frameAt(ns: Long) = (ns-originNs) / 1_000L * RATE / 1_000_000L
    private inline fun place(lane: ShortArray, length: Int, rate: Int, ns: Long, value: (Int)->Int) {
        if (length <= 0 || rate !in 8_000..192_000) return
        val begin = frameAt(ns)
        val end = begin + length.toLong()*RATE/rate
        val lo = maxOf(begin, cursor)
        val hi = minOf(end, cursor+WINDOW)
        for (ix in lo until hi) {
            val src = ((ix-begin)*rate/RATE).toInt().coerceIn(0,length-1)
            lane[(ix%WINDOW).toInt()] = value(src).coerceIn(-32768,32767).toShort()
        }
    }
    fun pcm(data: ByteArray, rate: Int, channels: Int, ns: Long, isMedia: Boolean = false) {
        if (channels !in 1..2) return
        place(if (isMedia) media else mic, data.size / (2*channels), rate, ns) { i ->
            fun at(k: Int) = ((data[k].toInt() and 255) or (data[k+1].toInt() shl 8))
            val k = i*2*channels
            if (channels == 1) at(k) else (at(k) + at(k+2))/2
        }
    }
    fun reply(samples: FloatArray, rate: Int, ns: Long) {
        place(voice,samples.size,rate,ns) { i ->
            val x = samples[i]
            if (x.isFinite()) (x.coerceIn(-1f,1f)*32767f).roundToInt() else 0
        }
    }
    fun take(dest: ByteBuffer, frames: Int) {
        require(frames >= 0 && frames <= WINDOW && dest.remaining() >= frames*2)
        dest.order(ByteOrder.LITTLE_ENDIAN)
        repeat(frames) {
            val i=(cursor%WINDOW).toInt()
            dest.putShort((mic[i].toInt()+voice[i].toInt()+media[i].toInt()).coerceIn(-32768,32767).toShort())
            mic[i]=0; voice[i]=0; media[i]=0; cursor++
        }
    }
}

internal class RecorderPts(private val originNs: Long) {
    private var last = -1L
    fun next(ns: Long): Long {
        val value = maxOf(0L, (ns-originNs)/1000L, last+1)
        last=value
        return value
    }
}

/** Limits count AND memory. On overload close the input, never omit a reference video
 * frame then publish the following undecodable delta frames. No codec/IO calls under lock. */
internal class RecorderInbox<T: Any>(maxItems: Int, private val maxBytes: Long, private val weight: (T)->Int) {
    val created=System.nanoTime()
    private val q=ArrayBlockingQueue<T>(maxItems)
    private val queued=AtomicLong()
    @Volatile var endNs=Long.MAX_VALUE
        private set
    val accepting get()=endNs==Long.MAX_VALUE
    val empty get()=q.isEmpty()
    @Synchronized fun end() { if (accepting) endNs=System.nanoTime() }
    @Synchronized fun put(p:T) {
        if (!accepting) return
        val n=weight(p).toLong()
        if (queued.addAndGet(n)>maxBytes || !q.offer(p)) {
            queued.addAndGet(-n)
            end()
        }
    }
    fun poll():T? {
        val p=if (accepting) q.poll(12,TimeUnit.MILLISECONDS) else q.poll()
        if (p!=null) queued.addAndGet(-weight(p).toLong())
        return p
    }
    fun clear() { end(); q.clear() }
}
