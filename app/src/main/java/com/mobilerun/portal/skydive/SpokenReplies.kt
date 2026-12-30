package com.mobilerun.portal.skydive

/**
 * Which replies are read aloud, in order. The same words are said once even when ChatGPT shows them
 * twice, and when replies pile up faster than they can be said, the oldest unsaid ones are dropped.
 */
internal class SpokenReplies(
    private val repeatNs: Long = 10_000_000_000,
    private val backlog: Int = 2,
    private val discarded: (Long) -> Unit = {},
) {
    /** A reply taken from the queue, with the generation it was taken in. */
    data class Reply(val text: String, val generation: Int, val captionId: Long? = null)

    private val said = ArrayDeque<Pair<String, Long>>()
    private val pending = ArrayDeque<Reply>()

    /** Bumped by [clear]: a reply taken in an older generation is no longer wanted. */
    @Volatile var generation = 0
        private set

    /** Queues [text] unless it has nothing to say or was just said. */
    @Synchronized
    fun offer(text: String, nowNs: Long, captionId: Long? = null): Boolean {
        val words = text.replace(SPACES, " ").trim().take(MAX_CHARS)
        if (words.none { it.isLetterOrDigit() }) return false
        val key = words.lowercase()
        said.removeAll { nowNs - it.second > repeatNs }
        if (said.any { it.first == key }) return false
        said.addLast(key to nowNs)
        pending.addLast(Reply(words, generation, captionId))
        while (pending.size > backlog) pending.removeFirst().captionId?.let(discarded)
        return true
    }

    @Synchronized
    fun next(): Reply? = pending.removeFirstOrNull()

    /** Drops the replies waiting, and makes those already taken stale. */
    @Synchronized
    fun clear() {
        pending.forEach { it.captionId?.let(discarded) }
        pending.clear()
        generation++
    }

    companion object {
        const val MAX_CHARS = 600
        private val SPACES = Regex("\\s+")
    }
}
