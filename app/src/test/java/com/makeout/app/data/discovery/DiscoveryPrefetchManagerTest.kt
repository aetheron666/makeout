package com.makeout.app.data.discovery

import com.makeout.app.core.common.AppError
import com.makeout.app.core.common.AppResult
import com.makeout.app.core.media.ThumbnailWarmer
import com.makeout.app.domain.model.ApproximateMap
import com.makeout.app.domain.model.DiscoveryIntent
import com.makeout.app.domain.model.DiscoveryProfile
import com.makeout.app.domain.model.FeedPage
import com.makeout.app.domain.model.GeoFix
import com.makeout.app.domain.model.SearchPage
import com.makeout.app.domain.model.SuperLikeOutcome
import com.makeout.app.domain.model.SuperLikeStatus
import com.makeout.app.domain.model.SwipeAction
import com.makeout.app.domain.model.UsageQuota
import com.makeout.app.domain.repository.DiscoveryRepository
import com.makeout.app.domain.repository.FeedMode
import com.makeout.app.domain.repository.SwipeOutcome
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscoveryPrefetchManagerTest {

    @Test
    fun `prefetch starts on the eighth card and only once`() = runTest {
        val repository = FakeDiscoveryRepository(
            pages = mutableListOf(
                FeedPage(profiles(1..10), nextCursor = "cursor-2"),
                FeedPage(profiles(11..20), nextCursor = "cursor-3"),
            ),
        )
        val manager = manager(repository)

        manager.start(FeedMode.FOR_YOU)
        assertEquals(1, repository.batchCalls)

        repeat(7) { manager.consume(FeedMode.FOR_YOU, "p${it + 1}") }
        assertEquals("seven cards never refetch", 1, repository.batchCalls)

        val appended = manager.consume(FeedMode.FOR_YOU, "p8")

        assertTrue(appended)
        assertEquals(2, repository.batchCalls)
        assertEquals(20, manager.snapshot(FeedMode.FOR_YOU).size)
    }

    @Test
    fun `a second consume during the same batch does not refetch`() = runTest {
        val repository = FakeDiscoveryRepository(
            pages = mutableListOf(
                FeedPage(profiles(1..10), nextCursor = "cursor-2"),
                FeedPage(profiles(11..20), nextCursor = "cursor-3"),
            ),
        )
        val manager = manager(repository)
        manager.start(FeedMode.FOR_YOU)

        repeat(8) { manager.consume(FeedMode.FOR_YOU, "p${it + 1}") }
        manager.consume(FeedMode.FOR_YOU, "p9")
        manager.consume(FeedMode.FOR_YOU, "p10")

        assertEquals(2, repository.batchCalls)
    }

    @Test
    fun `for you and nearby keep independent queues`() = runTest {
        val repository = FakeDiscoveryRepository(
            pages = mutableListOf(
                FeedPage(profiles(1..10), nextCursor = "for-you-2"),
                FeedPage(profiles(100..109), nextCursor = null, radiusMeters = 20_000),
            ),
        )
        val manager = manager(repository)

        manager.start(FeedMode.FOR_YOU)
        manager.start(FeedMode.NEARBY, location = GeoFix(18.5, 73.8))

        assertEquals(10, manager.snapshot(FeedMode.FOR_YOU).size)
        assertEquals(10, manager.snapshot(FeedMode.NEARBY).size)
        assertTrue(manager.snapshot(FeedMode.NEARBY).all { it.id.startsWith("p10") })
        assertEquals("p1", manager.snapshot(FeedMode.FOR_YOU).first().id)
        assertTrue(manager.snapshot(FeedMode.FOR_YOU).none { it.id == "p100" })
    }

    @Test
    fun `a failed prefetch keeps the cards already cached`() = runTest {
        val repository = FakeDiscoveryRepository(
            pages = mutableListOf(
                FeedPage(profiles(1..10), nextCursor = "cursor-2"),
            ),
            failAfterFirst = true,
        )
        val manager = manager(repository)
        manager.start(FeedMode.FOR_YOU)

        repeat(8) { manager.consume(FeedMode.FOR_YOU, "p${it + 1}") }

        assertEquals(10, manager.snapshot(FeedMode.FOR_YOU).size)
        assertFalse(manager.isExhausted(FeedMode.FOR_YOU))
    }

    @Test
    fun `warm up never fetches twice for the same queue`() = runTest {
        val repository = FakeDiscoveryRepository(
            pages = mutableListOf(FeedPage(profiles(1..10), nextCursor = "c2")),
        )
        val manager = manager(repository)

        manager.warmUp()
        manager.warmUp()

        assertEquals(1, repository.batchCalls)
    }

    private fun manager(repository: DiscoveryRepository) =
        DiscoveryPrefetchManager(repository, ThumbnailWarmer { })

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

private class FakeDiscoveryRepository(
    private val pages: MutableList<FeedPage>,
    private val failAfterFirst: Boolean = false,
) : DiscoveryRepository {

    var batchCalls = 0

    override suspend fun feed(
        mode: FeedMode,
        forceRefresh: Boolean,
        location: GeoFix?,
        cursor: String?,
    ): AppResult<FeedPage> = batch(mode, cursor, location)

    override suspend fun batch(
        mode: FeedMode,
        cursor: String?,
        location: GeoFix?,
    ): AppResult<FeedPage> {
        batchCalls++
        if (failAfterFirst && batchCalls > 1) return AppResult.Failure(AppError.network())
        val page = pages.firstOrNull()?.let { pages.removeAt(0) }
            ?: FeedPage(emptyList(), null)
        return AppResult.Success(page)
    }

    override suspend fun cached(mode: FeedMode): AppResult<FeedPage> =
        AppResult.Success(FeedPage(emptyList(), null))

    override suspend fun clearCache() = Unit
    override suspend fun search(query: String, cursor: String?, traceId: String?): AppResult<SearchPage> =
        AppResult.Success(SearchPage(emptyList(), null))
    override suspend fun nearbyMap(userId: String): AppResult<ApproximateMap?> = AppResult.Success(null)
    override suspend fun swipe(targetId: String, action: SwipeAction): AppResult<SwipeOutcome> =
        AppResult.Success(SwipeOutcome(matched = false, matchId = null, conversationId = null, likesRemaining = 0))
    override suspend fun profile(userId: String): AppResult<DiscoveryProfile> =
        AppResult.Failure(AppError.notFound())
    override suspend fun recordView(userId: String) = Unit
    override suspend fun quota(): AppResult<UsageQuota> = AppResult.Failure(AppError.network())
    override suspend fun superLike(targetId: String, idempotencyKey: String): AppResult<SuperLikeOutcome> =
        AppResult.Success(SuperLikeOutcome(ok = true))
    override suspend fun superLikeStatus(): AppResult<SuperLikeStatus> =
        AppResult.Success(SuperLikeStatus(available = true, nextAvailableAt = null, windowDays = 7))
}
