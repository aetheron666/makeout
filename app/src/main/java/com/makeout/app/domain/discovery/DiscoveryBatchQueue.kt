package com.makeout.app.domain.discovery

import com.makeout.app.domain.model.DiscoveryProfile

/**
 * One feed mode's prefetched profiles.
 *
 * Discover no longer makes one network request per swipe. A batch of
 * [BATCH_SIZE] profiles is fetched once, served from this queue, and the next
 * batch is requested only after [PREFETCH_AT] cards from the current batch have
 * been consumed. The queue is deliberately free of Android and coroutine
 * dependencies so the batching rules are unit-testable on their own.
 *
 * Every profile is keyed by id, so two batches that overlap can never show the
 * same person twice.
 */
class DiscoveryBatchQueue(
    val batchSize: Int = BATCH_SIZE,
    private val prefetchAt: Int = PREFETCH_AT,
) {

    private val items = LinkedHashMap<String, DiscoveryProfile>()

    /** Position of the next unserved profile within [profiles]. */
    var index: Int = 0
        private set

    /** Cards consumed from the batch currently being served. */
    var consumedInBatch: Int = 0
        private set

    private var cursor: String? = null
    private var exhausted: Boolean = false

    val profiles: List<DiscoveryProfile> get() = items.values.toList()
    val size: Int get() = items.size
    val nextCursor: String? get() = cursor
    val isExhausted: Boolean get() = exhausted

    /** True once the current batch is nearly spent and the next one is needed. */
    val shouldPrefetch: Boolean
        get() = !exhausted && size > 0 && consumedInBatch >= prefetchAt

    fun current(): DiscoveryProfile? = items.values.elementAtOrNull(index)

    fun next(): DiscoveryProfile? = items.values.elementAtOrNull(index + 1)

    fun reset() {
        items.clear()
        index = 0
        consumedInBatch = 0
        cursor = null
        exhausted = false
    }

    /** Replaces the queue with an already-known batch (Room warm start). */
    fun replace(profiles: List<DiscoveryProfile>, nextCursor: String?) {
        reset()
        append(profiles, nextCursor)
    }

    /**
     * Appends a batch, skipping profiles already in the queue.
     *
     * @return only the genuinely new profiles, in server order.
     */
    fun append(profiles: List<DiscoveryProfile>, nextCursor: String?): List<DiscoveryProfile> {
        val fresh = profiles.filter { it.id.isNotBlank() && !items.containsKey(it.id) }
        fresh.forEach { items[it.id] = it }
        cursor = nextCursor
        if (nextCursor.isNullOrBlank()) exhausted = true
        // A new batch starts its own eight-card count; the initial append is a
        // no-op because nothing has been consumed yet.
        if (fresh.isNotEmpty()) consumedInBatch = 0
        return fresh
    }

    fun markExhausted() {
        exhausted = true
        cursor = null
    }

    /**
     * Records that [profileId] was served. The id is used rather than a plain
     * increment because the card list can be filtered client-side; a filtered
     * profile still occupies a queue slot.
     */
    fun consume(profileId: String?) {
        consumedInBatch += 1
        if (index >= items.size) return
        if (profileId == null) {
            index += 1
            return
        }
        val position = items.keys.indexOf(profileId)
        index = if (position >= index) position + 1 else index + 1
        if (index > items.size) index = items.size
    }

    companion object {
        const val BATCH_SIZE = 10
        const val PREFETCH_AT = 8
    }
}
