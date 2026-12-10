package com.makeout.app.data.discovery

import com.makeout.app.core.common.AppResult
import com.makeout.app.core.media.ThumbnailWarmer
import com.makeout.app.domain.discovery.DiscoveryBatchQueue
import com.makeout.app.domain.model.DiscoveryProfile
import com.makeout.app.domain.model.FeedPage
import com.makeout.app.domain.model.GeoFix
import com.makeout.app.domain.repository.DiscoveryRepository
import com.makeout.app.domain.repository.FeedMode
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Owns the prefetched discovery queues, one per feed mode.
 *
 * Rules enforced here, not in composables:
 *  * a batch is ten profiles and is fetched once;
 *  * the next batch starts only after eight cards of the current one are used;
 *  * requests are deduplicated, so a burst of swipes or a recomposition can
 *    never start two identical fetches;
 *  * For You and Nearby never share a queue, so a Nearby card can never come
 *    from a cached For You batch (the 20 km rule stays server-enforced);
 *  * a failed prefetch keeps the profiles already cached instead of wiping the
 *    deck.
 */
@Singleton
class DiscoveryPrefetchManager @Inject constructor(
    private val repository: DiscoveryRepository,
    private val thumbnails: ThumbnailWarmer,
) {

    private val mutex = Mutex()
    private val queues = mutableMapOf<FeedMode, DiscoveryBatchQueue>()
    private val inFlight = mutableSetOf<FeedMode>()

    fun snapshot(mode: FeedMode): List<DiscoveryProfile> = queue(mode).profiles

    fun index(mode: FeedMode): Int = queue(mode).index

    fun isExhausted(mode: FeedMode): Boolean = queue(mode).isExhausted

    /**
     * First load for a mode. [reset] discards the queue (filters changed or a
     * deliberate refresh); otherwise a warm Room cache is used before any
     * network call.
     */
    suspend fun start(
        mode: FeedMode,
        location: GeoFix? = null,
        reset: Boolean = false,
    ): AppResult<FeedPage> {
        val queue = queue(mode)
        if (reset) queue.reset()

        if (!reset && queue.size == 0) {
            when (val cached = repository.cached(mode)) {
                is AppResult.Success -> {
                    if (cached.data.profiles.isNotEmpty()) {
                        queue.replace(cached.data.profiles, cached.data.nextCursor)
                        thumbnails.warm(queue.profiles.take(PREFETCH_IMAGES))
                    }
                }
                is AppResult.Failure -> Unit
            }
        }

        if (!reset && queue.size > 0) return AppResult.Success(page(mode))
        return fetch(mode, queue.nextCursor, location)
    }

    /** Fetches the next cursor page on demand (only when the deck runs dry). */
    suspend fun more(mode: FeedMode, location: GeoFix? = null): AppResult<FeedPage> {
        val queue = queue(mode)
        if (queue.isExhausted) return AppResult.Success(page(mode))
        return fetch(mode, queue.nextCursor, location)
    }

    /**
     * Records one served card and, at the eight-card threshold, starts the next
     * batch in the same coroutine. Returns true when new profiles were appended.
     */
    suspend fun consume(
        mode: FeedMode,
        profileId: String?,
        location: GeoFix? = null,
    ): Boolean {
        val queue = queue(mode)
        queue.consume(profileId)
        if (queue.isExhausted || !queue.shouldPrefetch) return false
        val before = queue.size
        when (fetch(mode, queue.nextCursor, location)) {
            is AppResult.Success -> return queue.size > before
            is AppResult.Failure -> return false
        }
    }

    /** Splash warm-up: resolves the first batch so Discover opens populated. */
    suspend fun warmUp(mode: FeedMode = FeedMode.FOR_YOU) {
        if (queue(mode).size > 0) return
        start(mode, reset = false)
    }

    fun reset(mode: FeedMode) {
        queues[mode]?.reset()
    }

    /** Sign-out: no discovery state survives into the next account. */
    suspend fun clearAll() {
        mutex.withLock {
            queues.values.forEach { it.reset() }
            queues.clear()
            repository.clearCache()
        }
    }

    private fun queue(mode: FeedMode): DiscoveryBatchQueue =
        queues.getOrPut(mode) { DiscoveryBatchQueue() }

    private suspend fun fetch(
        mode: FeedMode,
        cursor: String?,
        location: GeoFix?,
    ): AppResult<FeedPage> = mutex.withLock {
        // Deduplication: a second caller sees the flag and gets the queue it
        // already has instead of issuing an identical request.
        if (mode in inFlight) return AppResult.Success(page(mode))
        inFlight += mode
        try {
            when (val result = repository.batch(mode, cursor, location)) {
                is AppResult.Success -> {
                    val queue = queue(mode)
                    queue.append(result.data.profiles, result.data.nextCursor)
                    if (result.data.profiles.isEmpty()) queue.markExhausted()
                    thumbnails.warm(queue.profiles.drop(queue.index).take(PREFETCH_IMAGES))
                    AppResult.Success(page(mode, result.data))
                }
                is AppResult.Failure ->
                    if (queue(mode).size > 0) AppResult.Success(page(mode)) else result
            }
        } finally {
            inFlight -= mode
        }
    }

    private fun page(mode: FeedMode, source: FeedPage? = null): FeedPage {
        val queue = queue(mode)
        return FeedPage(
            profiles = queue.profiles,
            nextCursor = queue.nextCursor,
            radiusMeters = source?.radiusMeters ?: NEARBY_RADIUS_METERS,
            needsLocation = source?.needsLocation ?: false,
        )
    }

    private companion object {
        /** Only upcoming thumbnails are warmed; never full-resolution photos. */
        const val PREFETCH_IMAGES = 10
        const val NEARBY_RADIUS_METERS = 20_000
    }
}
