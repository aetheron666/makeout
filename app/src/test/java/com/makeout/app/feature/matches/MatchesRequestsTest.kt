package com.makeout.app.feature.matches

import com.makeout.app.core.common.AppError
import com.makeout.app.core.common.AppResult
import com.makeout.app.domain.model.ApproximateMap
import com.makeout.app.domain.model.DiscoveryProfile
import com.makeout.app.domain.model.DiscoveryIntent
import com.makeout.app.domain.model.FeedPage
import com.makeout.app.domain.model.GeoFix
import com.makeout.app.domain.model.LikerEntry
import com.makeout.app.domain.model.MatchSummary
import com.makeout.app.domain.model.SearchPage
import com.makeout.app.domain.model.SuperLikeOutcome
import com.makeout.app.domain.model.SuperLikeStatus
import com.makeout.app.domain.model.SwipeAction
import com.makeout.app.domain.model.UsageQuota
import com.makeout.app.domain.model.ViewerEntry
import com.makeout.app.domain.repository.BadgeCounts
import com.makeout.app.domain.repository.BadgeRepository
import com.makeout.app.domain.repository.BadgeSection
import com.makeout.app.domain.repository.DiscoveryRepository
import com.makeout.app.domain.repository.FeedMode
import com.makeout.app.domain.repository.LikesRepository
import com.makeout.app.domain.repository.LikesSnapshot
import com.makeout.app.domain.repository.MatchSort
import com.makeout.app.domain.repository.MatchesRepository
import com.makeout.app.domain.repository.SwipeOutcome
import com.makeout.app.domain.repository.ViewsSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * A request sent from Search must reach the recipient's Matches screen, and the
 * answer must go through the same `submit_swipe` path as a discovery swipe.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MatchesRequestsTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `an incoming request is listed with the sender identity`() = runTest {
        val likes = FakeLikesRepository()
        likes.snapshot = LikesSnapshot(
            likes = listOf(liker("user-1", "Alex", revealed = true)),
            total = 1,
            revealLimit = 6,
        )
        val viewModel = MatchesViewModel(
            matchesRepository = FakeMatchesRepository(),
            likesRepository = likes,
            discoveryRepository = FakeDiscoveryRepository(),
            badgeRepository = FakeBadgeRepository(),
        )
        advanceUntilIdle()

        val state = viewModel.state.value
        assertEquals(1, state.requestsTotal)
        assertEquals("Alex", state.revealedRequests.single().displayName)
        assertEquals(0, state.hiddenRequestCount)
    }

    @Test
    fun `locked likes are counted but never identified`() = runTest {
        val likes = FakeLikesRepository()
        likes.snapshot = LikesSnapshot(
            likes = listOf(liker("user-1", "Hidden", revealed = false)),
            total = 3,
            revealLimit = 6,
        )
        val viewModel = MatchesViewModel(
            matchesRepository = FakeMatchesRepository(),
            likesRepository = likes,
            discoveryRepository = FakeDiscoveryRepository(),
            badgeRepository = FakeBadgeRepository(),
        )
        advanceUntilIdle()

        val state = viewModel.state.value
        assertTrue(state.revealedRequests.isEmpty())
        assertEquals(3, state.requestsTotal)
        assertEquals(3, state.hiddenRequestCount)
    }

    @Test
    fun `liking a request uses the canonical swipe and reports the match`() = runTest {
        val likes = FakeLikesRepository()
        likes.snapshot = LikesSnapshot(
            likes = listOf(liker("user-1", "Alex", revealed = true)),
            total = 1,
            revealLimit = 6,
        )
        val discovery = FakeDiscoveryRepository().apply { matched = true }
        val viewModel = MatchesViewModel(
            matchesRepository = FakeMatchesRepository(),
            likesRepository = likes,
            discoveryRepository = discovery,
            badgeRepository = FakeBadgeRepository(),
        )
        advanceUntilIdle()

        viewModel.likeBack("user-1")
        advanceUntilIdle()

        assertEquals(listOf("user-1" to SwipeAction.LIKE), discovery.swipes)
        assertEquals("It's a match — say hello from Messages.", viewModel.state.value.message)
        assertTrue(viewModel.state.value.responding.isEmpty())
    }

    @Test
    fun `passing a request sends PASS and removes the row`() = runTest {
        val likes = FakeLikesRepository()
        likes.snapshot = LikesSnapshot(
            likes = listOf(liker("user-1", "Alex", revealed = true)),
            total = 1,
            revealLimit = 6,
        )
        val discovery = FakeDiscoveryRepository()
        val viewModel = MatchesViewModel(
            matchesRepository = FakeMatchesRepository(),
            likesRepository = likes,
            discoveryRepository = discovery,
            badgeRepository = FakeBadgeRepository(),
        )
        advanceUntilIdle()

        viewModel.passRequest("user-1")
        advanceUntilIdle()

        assertEquals(listOf("user-1" to SwipeAction.PASS), discovery.swipes)
        assertTrue(viewModel.state.value.requests.isEmpty())
        assertNull(viewModel.state.value.message)
    }

    @Test
    fun `a repeated tap while the request is in flight is ignored`() = runTest {
        val likes = FakeLikesRepository()
        likes.snapshot = LikesSnapshot(
            likes = listOf(liker("user-1", "Alex", revealed = true)),
            total = 1,
            revealLimit = 6,
        )
        val discovery = FakeDiscoveryRepository()
        val viewModel = MatchesViewModel(
            matchesRepository = FakeMatchesRepository(),
            likesRepository = likes,
            discoveryRepository = discovery,
            badgeRepository = FakeBadgeRepository(),
        )
        advanceUntilIdle()

        viewModel.likeBack("user-1")
        viewModel.likeBack("user-1")
        viewModel.passRequest("user-1")
        advanceUntilIdle()

        assertEquals(1, discovery.swipes.size)
        assertEquals(SwipeAction.LIKE, discovery.swipes.single().second)
    }

    private fun liker(userId: String, name: String, revealed: Boolean) = LikerEntry(
        userId = userId,
        displayName = name,
        age = 22,
        photo = null,
        likedAt = null,
        isMutual = false,
        isRevealed = revealed,
        isSuper = false,
    )
}

private class FakeLikesRepository : LikesRepository {
    var snapshot = LikesSnapshot(emptyList(), 0, 6)

    override suspend fun likes(): AppResult<LikesSnapshot> = AppResult.Success(snapshot)
    override suspend fun views(): AppResult<ViewsSnapshot> =
        AppResult.Success(ViewsSnapshot(emptyList(), 0))
}

private class FakeMatchesRepository : MatchesRepository {
    override val matches: Flow<List<MatchSummary>> = MutableStateFlow(emptyList())
    override suspend fun refresh(sort: MatchSort): AppResult<List<MatchSummary>> =
        AppResult.Success(emptyList())
    override suspend fun conversationForMatch(matchId: String): AppResult<String> =
        AppResult.Failure(AppError.notFound())
}

private class FakeBadgeRepository : BadgeRepository {
    override val counts = MutableStateFlow(BadgeCounts())
    override suspend fun refresh(): AppResult<BadgeCounts> = AppResult.Success(counts.value)
    override suspend fun markSeen(section: BadgeSection) = Unit
    override fun signals(): Flow<Unit> = emptyFlow()
}

private class FakeDiscoveryRepository : DiscoveryRepository {
    var matched = false
    val swipes = mutableListOf<Pair<String, SwipeAction>>()

    override suspend fun feed(
        mode: FeedMode,
        forceRefresh: Boolean,
        location: GeoFix?,
        cursor: String?,
    ): AppResult<FeedPage> = AppResult.Success(FeedPage(emptyList(), null))

    override suspend fun batch(
        mode: FeedMode,
        cursor: String?,
        location: GeoFix?,
    ): AppResult<FeedPage> = AppResult.Success(FeedPage(emptyList(), null))

    override suspend fun cached(mode: FeedMode): AppResult<FeedPage> =
        AppResult.Success(FeedPage(emptyList(), null))

    override suspend fun clearCache() = Unit

    override suspend fun search(query: String, cursor: String?, traceId: String?): AppResult<SearchPage> =
        AppResult.Success(SearchPage(emptyList(), null))

    override suspend fun swipe(targetId: String, action: SwipeAction): AppResult<SwipeOutcome> {
        swipes += targetId to action
        return AppResult.Success(
            SwipeOutcome(matched = matched, matchId = null, conversationId = null, likesRemaining = 9),
        )
    }

    override suspend fun nearbyMap(userId: String): AppResult<ApproximateMap?> = AppResult.Success(null)

    override suspend fun profile(userId: String): AppResult<DiscoveryProfile> =
        AppResult.Failure(AppError.notFound())

    override suspend fun recordView(userId: String) = Unit

    override suspend fun quota(): AppResult<UsageQuota> = AppResult.Failure(AppError.network())

    override suspend fun superLike(targetId: String, idempotencyKey: String): AppResult<SuperLikeOutcome> =
        AppResult.Success(SuperLikeOutcome(ok = true))

    override suspend fun superLikeStatus(): AppResult<SuperLikeStatus> =
        AppResult.Success(SuperLikeStatus(available = true, nextAvailableAt = null, windowDays = 7))
}
