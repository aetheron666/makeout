package com.makeout.app.feature.search

import com.makeout.app.core.common.AppError
import com.makeout.app.core.common.AppResult
import com.makeout.app.domain.model.ApproximateMap
import com.makeout.app.domain.model.DiscoveryProfile
import com.makeout.app.domain.model.DiscoveryIntent
import com.makeout.app.domain.model.FeedPage
import com.makeout.app.domain.model.GeoFix
import com.makeout.app.domain.model.RequestState
import com.makeout.app.domain.model.SearchPage
import com.makeout.app.domain.model.SearchResult
import com.makeout.app.domain.model.SuperLikeOutcome
import com.makeout.app.domain.model.SuperLikeStatus
import com.makeout.app.domain.model.SwipeAction
import com.makeout.app.domain.repository.DiscoveryRepository
import com.makeout.app.domain.repository.FeedMode
import com.makeout.app.domain.repository.SwipeOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Search must not hammer the server while someone is typing, must not query for
 * one character, and must reuse the canonical like path for Send Request.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `one character never reaches the server`() = runTest {
        val repository = FakeDiscoveryRepository()
        val viewModel = SearchViewModel(repository)

        viewModel.onQueryChange("a")
        advanceUntilIdle()

        assertEquals(0, repository.searchCalls)
        assertTrue(viewModel.state.value.results.isEmpty())
        assertTrue(viewModel.state.value.tooShort)
    }

    @Test
    fun `fast typing collapses into a single request for the final text`() = runTest {
        val repository = FakeDiscoveryRepository()
        val viewModel = SearchViewModel(repository)

        viewModel.onQueryChange("an")
        advanceTimeBy(100)
        viewModel.onQueryChange("anan")
        advanceTimeBy(100)
        viewModel.onQueryChange("ananya")
        advanceUntilIdle()

        assertEquals(1, repository.searchCalls)
        assertEquals(listOf("ananya"), repository.queries)
        assertTrue(viewModel.state.value.searched)
    }

    @Test
    fun `send request uses the like path and marks the row as sent`() = runTest {
        val repository = FakeDiscoveryRepository()
        repository.page = SearchPage(
            results = listOf(SearchResult(sampleProfile(), RequestState.NONE)),
            nextCursor = null,
        )
        val viewModel = SearchViewModel(repository)

        viewModel.onQueryChange("ananya")
        advanceUntilIdle()
        viewModel.sendRequest("user-1")
        advanceUntilIdle()

        assertEquals(RequestState.LIKED, viewModel.state.value.results.single().requestState)
        assertEquals(listOf(SwipeAction.LIKE), repository.swipes)
        assertTrue(viewModel.state.value.sending.isEmpty())
        assertEquals("Request sent to Ananya.", viewModel.state.value.sentMessage)
    }

    @Test
    fun `mixed case and padding are normalised before the request`() = runTest {
        val repository = FakeDiscoveryRepository()
        val viewModel = SearchViewModel(repository)

        viewModel.onQueryChange("  aLeX  ")
        advanceUntilIdle()

        // Case is preserved (the server matches case-insensitively); only the
        // padding and repeated spaces are removed.
        assertEquals(listOf("aLeX"), repository.queries)
        assertEquals("aLeX", SearchViewModel.normalize("  aLeX  "))
        assertEquals("alex smith", SearchViewModel.normalize(" alex   smith "))
    }

    @Test
    fun `a slow earlier query cannot overwrite the newest results`() = runTest {
        val repository = FakeDiscoveryRepository()
        repository.delayMs = 400
        repository.page = SearchPage(
            results = listOf(SearchResult(sampleProfile(), RequestState.NONE)),
            nextCursor = null,
        )
        val viewModel = SearchViewModel(repository)

        viewModel.onQueryChange("al")
        advanceTimeBy(330) // debounce finished, the first request is in flight
        viewModel.onQueryChange("alex")
        advanceUntilIdle()

        assertEquals("alex", repository.queries.last())
        assertEquals(1, viewModel.state.value.results.size)
        assertTrue(!viewModel.state.value.loading)
    }

    @Test
    fun `a reciprocal like is reported as matched`() = runTest {
        val repository = FakeDiscoveryRepository()
        repository.page = SearchPage(
            results = listOf(SearchResult(sampleProfile(), RequestState.INCOMING)),
            nextCursor = null,
        )
        repository.matched = true
        val viewModel = SearchViewModel(repository)

        viewModel.onQueryChange("ananya")
        advanceUntilIdle()
        viewModel.sendRequest("user-1")
        advanceUntilIdle()

        assertEquals(RequestState.MATCHED, viewModel.state.value.results.single().requestState)
    }

    @Test
    fun `clearing resets the screen completely`() = runTest {
        val repository = FakeDiscoveryRepository()
        repository.page = SearchPage(listOf(SearchResult(sampleProfile(), RequestState.NONE)), null)
        val viewModel = SearchViewModel(repository)

        viewModel.onQueryChange("ananya")
        advanceUntilIdle()
        viewModel.clear()

        val state = viewModel.state.value
        assertEquals("", state.query)
        assertTrue(state.results.isEmpty())
        assertTrue(!state.searched)
    }

    @Test
    fun `a failed search is an error and never an empty state`() = runTest {
        val repository = FakeDiscoveryRepository()
        // The exact backend failure this release repaired.
        repository.searchFailure = AppError.server("relation \"paged\" does not exist")
        val viewModel = SearchViewModel(repository)

        viewModel.onQueryChange("ananya")
        advanceUntilIdle()

        val state = viewModel.state.value
        assertEquals("relation \"paged\" does not exist", state.error)
        assertTrue(!state.showEmpty)
    }

    @Test
    fun `load more appends the next page and drops duplicates`() = runTest {
        val repository = FakeDiscoveryRepository()
       repository.page = SearchPage(
            results = listOf(
                SearchResult(sampleProfile().copy(id = "user-1"), RequestState.NONE),
                SearchResult(sampleProfile().copy(id = "user-2"), RequestState.NONE),
            ),
            nextCursor = "rank:2",
        )
        val viewModel = SearchViewModel(repository)

        viewModel.onQueryChange("ananya")
        advanceUntilIdle()

        repository.followUp.addLast(
            SearchPage(
                // user-2 repeats: a page boundary must never show the row twice.
                results = listOf(
                    SearchResult(sampleProfile().copy(id = "user-2"), RequestState.NONE),
                    SearchResult(sampleProfile().copy(id = "user-3"), RequestState.NONE),
                ),
                nextCursor = null,
            ),
        )
        viewModel.loadMore()
        advanceUntilIdle()

        val ids = viewModel.state.value.results.map { it.profile.id }
        assertEquals(listOf("user-1", "user-2", "user-3"), ids)
        assertEquals(null, viewModel.state.value.nextCursor)
    }

    private fun sampleProfile() = DiscoveryProfile(
        id = "user-1",
        displayName = "Ananya",
        age = 27,
        distanceKm = 4.0,
        city = "Pune",
        bio = "",
        photos = emptyList(),
        interests = emptyList(),
        heightCm = null,
        maritalStatus = null,
        zodiac = null,
        intent = DiscoveryIntent.DATING,
    )
}

private class FakeDiscoveryRepository : DiscoveryRepository {
    var page = SearchPage(emptyList(), null)
    var searchFailure: AppError? = null
    val followUp = ArrayDeque<SearchPage>()
    var matched = false
    var searchCalls = 0
    var delayMs = 0L
    val queries = mutableListOf<String>()
    val swipes = mutableListOf<SwipeAction>()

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

    override suspend fun search(query: String, cursor: String?, traceId: String?): AppResult<SearchPage> {
        searchCalls++
        queries += query
        if (delayMs > 0) kotlinx.coroutines.delay(delayMs)
        searchFailure?.let { failure -> return AppResult.Failure(failure) }
        if (followUp.isNotEmpty()) return AppResult.Success(followUp.removeFirst())
        return AppResult.Success(page)
    }

    override suspend fun swipe(targetId: String, action: SwipeAction): AppResult<SwipeOutcome> {
        swipes += action
        return AppResult.Success(
            SwipeOutcome(matched = matched, matchId = null, conversationId = null, likesRemaining = 9),
        )
    }

    override suspend fun nearbyMap(userId: String): AppResult<ApproximateMap?> = AppResult.Success(null)

    override suspend fun profile(userId: String): AppResult<DiscoveryProfile> =
        AppResult.Success(
            DiscoveryProfile(
                id = userId,
                displayName = "Ananya",
                age = 27,
                distanceKm = null,
                city = null,
                bio = "",
                photos = emptyList(),
                interests = emptyList(),
                heightCm = null,
                maritalStatus = null,
                zodiac = null,
                intent = DiscoveryIntent.DATING,
            ),
        )

    override suspend fun recordView(userId: String) = Unit
    override suspend fun quota(): AppResult<com.makeout.app.domain.model.UsageQuota> =
        AppResult.Failure(com.makeout.app.core.common.AppError.network())

    override suspend fun superLike(targetId: String, idempotencyKey: String): AppResult<SuperLikeOutcome> =
        AppResult.Success(SuperLikeOutcome(ok = true))

    override suspend fun superLikeStatus(): AppResult<SuperLikeStatus> =
        AppResult.Success(SuperLikeStatus(available = true, nextAvailableAt = null, windowDays = 7))
}
