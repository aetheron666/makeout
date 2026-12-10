package com.makeout.app.domain.discovery

import com.makeout.app.domain.model.DiscoveryIntent
import com.makeout.app.domain.model.DiscoveryProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The batching contract is the performance fix: ten profiles per request, the
 * next batch only after eight cards are used, and no profile shown twice.
 */
class DiscoveryBatchQueueTest {

    @Test
    fun `a ten profile batch is served without asking for more`() {
        val queue = DiscoveryBatchQueue()
        queue.append(profiles(1..10), nextCursor = "cursor-1")

        repeat(7) { queue.consume("p${it + 1}") }

        assertEquals(10, queue.size)
        assertFalse("seven cards must not start another batch", queue.shouldPrefetch)
        assertEquals("p8", queue.current()?.id)
    }

    @Test
    fun `the eighth consumed card asks for exactly one next batch`() {
        val queue = DiscoveryBatchQueue()
        queue.append(profiles(1..10), nextCursor = "cursor-1")

        repeat(8) { queue.consume("p${it + 1}") }

        assertTrue(queue.shouldPrefetch)
        queue.append(profiles(11..20), nextCursor = "cursor-2")

        assertEquals(20, queue.size)
        assertFalse("a fresh batch restarts the eight-card count", queue.shouldPrefetch)
        assertEquals(0, queue.consumedInBatch)
    }

    @Test
    fun `overlapping batches never duplicate a profile`() {
        val queue = DiscoveryBatchQueue()
        queue.append(profiles(1..10), nextCursor = "cursor-1")

        val added = queue.append(profiles(8..14), nextCursor = "cursor-2")

        assertEquals(listOf("p11", "p12", "p13", "p14"), added.map { it.id })
        assertEquals(14, queue.size)
        assertEquals(1, queue.profiles.count { it.id == "p10" })
    }

    @Test
    fun `a null cursor marks the feed exhausted`() {
        val queue = DiscoveryBatchQueue()
        queue.append(profiles(1..3), nextCursor = null)

        assertTrue(queue.isExhausted)
        assertNull(queue.nextCursor)
        assertFalse(queue.shouldPrefetch)
    }

    @Test
    fun `consuming a filtered profile advances past its queue slot`() {
        val queue = DiscoveryBatchQueue()
        queue.append(profiles(1..10), nextCursor = "c")

        // p1 and p2 were hidden by a client filter, so the third visible card
        // is p4; the queue must still advance past the hidden slots.
        queue.consume("p4")

        assertEquals("p5", queue.current()?.id)
    }

    @Test
    fun `reset drops the batch and its cursor`() {
        val queue = DiscoveryBatchQueue()
        queue.append(profiles(1..5), nextCursor = "c")
        queue.consume("p1")

        queue.reset()

        assertEquals(0, queue.size)
        assertEquals(0, queue.index)
        assertNull(queue.nextCursor)
        assertFalse(queue.isExhausted)
    }

    private fun profiles(range: IntRange): List<DiscoveryProfile> = range.map { index ->
        DiscoveryProfile(
            id = "p$index",
            displayName = "Person $index",
            age = 28,
            distanceKm = null,
            city = null,
            bio = "",
            photos = emptyList(),
            interests = emptyList(),
            heightCm = null,
            maritalStatus = null,
            zodiac = null,
            intent = DiscoveryIntent.DATING,
        )
    }
}
