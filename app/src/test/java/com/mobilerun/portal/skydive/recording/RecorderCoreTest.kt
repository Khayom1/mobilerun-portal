package com.mobilerun.portal.skydive.recording

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

class RecorderCoreTest {
    private val start=2_000_000_000L
    private fun bytes(vararg x: Int)=x.map { it.toByte() }.toByteArray()
    private fun nal(type: Int, vararg payload: Int) = bytes(0,0,0,1,type,*payload)
    private fun pcm(vararg sample: Int): ByteArray =
        ByteBuffer.allocate(sample.size*2).order(ByteOrder.LITTLE_ENDIAN).apply { sample.forEach { putShort(it.toShort()) } }.array()
    private fun pull(m: RecorderMix, n: Int): List<Int> {
        val buf=ByteBuffer.allocate(n*2).order(ByteOrder.LITTLE_ENDIAN)
        m.take(buf,n); buf.flip()
        return (0 until n).map { buf.short.toInt() }
    }
    @Test fun readsSpsPpsIdrFromMixedPrefixAnnexB() {
        val src=nal(0x67,0x64,0,31)+bytes(0,0,1,0x68,0xee)+bytes(0,0,1,0x65,0x88)
        val p=RecorderAvc.parse(src)!!
        assertArrayEquals(nal(0x67,0x64,0,31),p.sps)
        assertArrayEquals(nal(0x68,0xee),p.pps)
        assertArrayEquals(nal(0x65,0x88),p.picture)
        assertTrue(p.idr)
    }
    @Test fun ordinarySingleAnnexBPictureIsNotCopied() {
        val slice=nal(0x41,0x7a,0x5e)
        val p=RecorderAvc.parse(slice)!!
        assertSame(slice,p.picture); assertFalse(p.idr)
    }
    @Test fun multipleSlicesRemainOneAccessUnitAndNonPictureNalsAreExcluded() {
        val slice1=nal(0x65,2,3,4)
        val slice2=bytes(0,0,1,0x65,9)
        val p=RecorderAvc.parse(nal(9,0xf0)+nal(6,5,4)+slice1+slice2)!!
        assertArrayEquals(slice1+nal(0x65,9),p.picture)
        assertTrue(p.idr)
    }
    @Test fun splitConfigurationFramesContainNoPictureAndMalformedDataRejected() {
        val p=RecorderAvc.parse(nal(0x67,2,3))!!
        assertNull(p.picture); assertNotNull(p.sps); assertNull(p.pps)
        assertNull(RecorderAvc.parse(byteArrayOf()))
        assertNull(RecorderAvc.parse(bytes(0,0,0,3,0x65,0x88,0x80)))
        assertNull(RecorderAvc.parse(bytes(0,0,1,0xf8)))
        assertNull(RecorderAvc.parse(bytes(0,0,1,0,0,1)))
    }
    @Test fun encodedTimestampsAreMonotoneEvenWithDuplicateOrBackwardTimestamp() {
        val t=RecorderPts(start)
        assertEquals(0L,t.next(start)); assertEquals(1L,t.next(start))
        assertEquals(2L,t.next(start-50_000_000)); assertEquals(33_000L,t.next(start+33_000_000))
    }
    @Test fun monoStereoDownmixAndFloatReplyMixWithoutWraparound() {
        val m=RecorderMix(start)
        m.pcm(pcm(12_000,8_000,-12_000,-8_000),48_000,2,start)
        m.reply(floatArrayOf(1f,-1f),48_000,start)
        m.pcm(pcm(1000,1000),48_000,1,start,true)
        assertEquals(listOf(32767,-32768,0),pull(m,3))
    }
    @Test fun resamplesDifferentRatesAndDoesNotDuplicateOverlapFromOneSource() {
        val m=RecorderMix(start)
        m.pcm(pcm(500,-300),24_000,1,start)
        m.pcm(pcm(600,-200),24_000,1,start)
        m.reply(floatArrayOf(Float.NaN),24_000,start)
        assertEquals(listOf(600,600,-200,-200,0),pull(m,5))
    }
    @Test fun futureSamplesAndLateSamplesCannotOverwriteCommittedAudio() {
        val m=RecorderMix(start)
        m.pcm(pcm(1000),48_000,1,start+5_000_000_000L)
        assertEquals(listOf(0,0),pull(m,2))
        m.pcm(pcm(1000),48_000,1,start)
        assertEquals(listOf(0,0),pull(m,2))
    }
    @Test fun quietAndMutedIntervalsRemainSilenceAndDoNotRetainOldRingData() {
        val m=RecorderMix(start)
        m.pcm(pcm(789),48_000,1,start); assertEquals(listOf(789),pull(m,1))
        val n=RecorderMix.RATE*3-1
        val b=ByteBuffer.allocate(n*2)
        m.take(b,n)
        assertEquals(listOf(0),pull(m,1))
    }

    @Test fun fullByteBudgetEndsRecordingWithoutDroppingEarlierFrames() {
        val q=RecorderInbox<Int>(10,8) { it }
        q.put(3); q.put(5); q.put(1)
        assertFalse(q.accepting)
        q.put(2)
        assertEquals(3,q.poll()); assertEquals(5,q.poll()); assertNull(q.poll())
    }
    @Test fun fullPacketQueueEndsInputButReleasedBudgetCanBeReused() {
        val q=RecorderInbox<Int>(2,4) { it }
        q.put(2); assertEquals(2,q.poll()); q.put(2); q.put(1)
        assertTrue(q.accepting)
        q.put(1); assertFalse(q.accepting); assertFalse(q.empty)
        q.clear(); assertTrue(q.empty)
    }
    @Test fun manualStopPreservesAcceptedSamplesAndExcludesSubsequentPackets() {
        val q=RecorderInbox<Int>(4,16) { it }
        q.put(1); q.end(); val cutoff=q.endNs
        q.end(); q.put(4)
        assertEquals(cutoff,q.endNs); assertEquals(1,q.poll()); assertNull(q.poll())
    }
}
