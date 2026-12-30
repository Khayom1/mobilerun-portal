package com.mobilerun.portal.skydive

import org.junit.Assert.*
import org.junit.Test

class ReplyCaptionTest {
    @Test fun oneCurrentCaptionAndNoStaleCompletion() {
        val c = ReplyCaption()
        c.show(1)
        c.show(2)
        assertFalse(c.isCurrent(1))
        assertFalse(c.dismiss(1))
        assertTrue(c.isCurrent(2))
        assertTrue(c.dismiss(2))
        assertFalse(c.dismiss(2))
    }

    @Test fun interruptionOrCloseClearsCurrentWithoutAffectingTheNextReply() {
        val c = ReplyCaption()
        c.show(7)
        assertTrue(c.dismiss())
        c.show(8)
        assertFalse(c.dismiss(7))
        assertTrue(c.dismiss(8))
        assertFalse(c.dismiss())
    }

    @Test fun fallbackIsBoundedForSilentAndHungSpeech() {
        assertEquals(6500L, ReplyCaption.readingTimeout(0))
        assertEquals(7300L, ReplyCaption.readingTimeout(20))
        assertEquals(20_000L, ReplyCaption.readingTimeout(8192))
        assertTrue(ReplyCaption.VOICE_TIMEOUT_MS <= 120_000L)
    }

    @Test fun queuedSpeechCompletionAndEvictionOnlyClearMatchingCaption() {
        val c = ReplyCaption()
        val discarded = mutableListOf<Long>()
        val queue = SpokenReplies(backlog = 2, discarded = { discarded += it; c.dismiss(it) })
        c.show(1)
        queue.offer("first", 0, 1)
        val playing = queue.next()!!
        c.show(2)
        queue.offer("second", 1, 2)
        c.show(3)
        queue.offer("third", 2, 3)
        c.show(4)
        queue.offer("fourth", 3, 4)
        assertEquals(listOf(2L), discarded)
        assertTrue(c.isCurrent(4))
        assertFalse(c.dismiss(playing.captionId))
        assertEquals(3L, queue.next()?.captionId)
        assertTrue(c.isCurrent(4))
        queue.clear()
        assertEquals(listOf(2L, 4L), discarded)
        assertFalse(c.isCurrent(4))
    }

    @Test fun duplicateAndSilentRepliesDoNotQueueOrLoseTheirNewCaption() {
        val c = ReplyCaption()
        val queue = SpokenReplies(discarded = { c.dismiss(it) })
        assertTrue(queue.offer("Done", 0, 1))
        val first = queue.next()!!
        c.show(2)
        assertFalse(queue.offer("Done", 0, 2))
        assertFalse(c.dismiss(first.captionId))
        assertTrue(c.isCurrent(2))
        assertNull(queue.next())
        c.show(3)
        assertFalse(queue.offer("...", 0, 3))
        assertTrue(c.isCurrent(3)) // the text-only timer will remove it
    }
}
