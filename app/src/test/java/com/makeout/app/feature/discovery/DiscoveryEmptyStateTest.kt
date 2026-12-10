package com.makeout.app.feature.discovery

import androidx.test.core.app.ApplicationProvider
import com.makeout.app.core.common.AppError
import com.makeout.app.core.common.AppResult
import com.makeout.app.core.datastore.AuthSession
import com.makeout.app.core.datastore.PreferencesStore
import com.makeout.app.core.location.LocationProvider
import com.makeout.app.core.media.ThumbnailWarmer
import com.makeout.app.data.discovery.DiscoveryPrefetchManager
import com.makeout.app.domain.model.ApproximateMap
import com.makeout.app.domain.model.DailyRewardClaim
import com.makeout.app.domain.model.DailyRewardStatus
import com.makeout.app.domain.model.DiscoveryProfile
import com.makeout.app.domain.model.FeedPage
import com.makeout.app.domain.model.GeoFix
import com.makeout.app.domain.model.HeartAdSession
import com.makeout.app.domain.model.HeartAdStatus
import com.makeout.app.domain.model.HeartHistoryPage
import com.makeout.app.domain.model.HeartPurchaseReceipt
import com.makeout.app.domain.model.HeartSpendResult
import com.makeout.app.domain.model.HeartStoreProduct
import com.makeout.app.domain.model.HeartWallet
import com.makeout.app.domain.model.SearchPage
import com.makeout.app.domain.model.SuperLikeOutcome
import com.makeout.app.domain.model.SuperLikeStatus
import com.makeout.app.domain.model.SwipeAction
import com.makeout.app.domain.model.UsageQuota
import com.makeout.app.domain.repository.AuthRepository
import com.makeout.app.domain.repository.BadgeCounts
import com.makeout.app.domain.repository.BadgeRepository
import com.makeout.app.domain.repository.BadgeSection
import com.makeout.app.domain.repository.DiscoveryRepository
import com.makeout.app.domain.repository.FeedMode
import com.makeout.app.domain.repository.HeartsRepository
import com.makeout.app.domain.repository.SwipeOutcome
import com.makeout.app.feature.onboarding.FakeProfileRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The v0.4.0 discovery bug surfaced as "Couldn't load profiles" for a feed that
 * had loaded perfectly and simply contained nobody. These tests separate the
 * two outcomes at the ViewModel, where the UI's branch is decided.
 *
 * Runs under Robolectric because [PreferencesStore] is a real DataStore on the
 * application context, exactly as it is in the app.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DiscoveryEmptyStateTest {

    private lateinit var dispatcher: TestDispatcher

    @Before
    fun setUp() {
        dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class Harness(val repository: FakeDiscoveryRepository, val viewModel: DiscoveryViewModel)

    private fun TestScope.harness(repository: FakeDiscoveryRepository): Harness {
        val viewModel = DiscoveryViewModel(
            discoveryRepository = repository,
            prefetch = DiscoveryPrefetchManager(repository, ThumbnailWarmer { }),
            heartsRepository = FakeHeartsRepository(),
            profileRepository = FakeProfileRepository(),
            preferencesStore = preferencesStore,
            badgeRepository = FakeBadgeRepository(),
            locationProvider = LocationProvider(ApplicationProvider.getApplicationContext()),
        )
        runCurrent()
        return Harness(repository, viewModel)
    }

    @Test
    fun `a successful empty page is an empty state and never an error`() = runTest {
        val h = harness(FakeDiscoveryRepository())

        val state = h.viewModel.state.value
        assertFalse(state.loading)
        assertNull("an empty page is not a failure", state.error)
        assertTrue(state.deck.isEmpty())
        // The UI keys the honest empty state off this flag, not off the error.
        assertTrue(state.exhausted)
        assertNull(state.current)
        assertEquals(1, h.repository.feedCalls)
    }

    @Test
    fun `only a failed page fills the error branch`() = runTest {
        val h = harness(
            FakeDiscoveryRepository(
                feedResult = AppResult.Failure(AppError.network()),
            ),
        )

        assertNotNull(h.viewModel.state.value.error)
        assertFalse(h.viewModel.state.value.loading)
    }

    @Test
    fun `widening the radius doubles the filter instead of clearing it`() = runTest {
        val h = harness(FakeDiscoveryRepository())
        assertEquals(50, h.viewModel.state.value.filters.maxDistanceKm)

        h.viewModel.increaseDistance()

        // Applied immediately so the empty state's own copy stays accurate.
        assertEquals(100, h.viewModel.state.value.filters.maxDistanceKm)
    }

    @Test
    fun `the radius stops growing at the documented maximum`() = runTest {
        val h = harness(FakeDiscoveryRepository())

        repeat(6) { h.viewModel.increaseDistance() }

        assertEquals(500, h.viewModel.state.value.filters.maxDistanceKm)
    }

    @Test
    fun `explore nearby switches the feed mode and refetches`() = runTest {
        val h = harness(FakeDiscoveryRepository())
        assertEquals(FeedMode.FOR_YOU, h.viewModel.state.value.mode)

        h.viewModel.setMode(FeedMode.NEARBY)
        runCurrent()

        assertEquals(FeedMode.NEARBY, h.viewModel.state.value.mode)
        assertEquals(FeedMode.NEARBY, h.repository.modes.last())
    }
}

/**
 * A DataStore allows exactly one active instance per file, and Robolectric
 * hands each test a fresh application context. One shared store keeps these
 * tests on a single instance instead of fighting that rule.
 */
private val preferencesStore: PreferencesStore by lazy {
    PreferencesStore(ApplicationProvider.getApplicationContext())
}

private class FakeDiscoveryRepository(
    var feedResult: AppResult<FeedPage> = AppResult.Success(FeedPage(emptyList(), null)),
) : DiscoveryRepository {

    var feedCalls = 0
    val modes = mutableListOf<FeedMode>()

    override suspend fun feed(
        mode: FeedMode,
        forceRefresh: Boolean,
        location: GeoFix?,
        cursor: String?,
    ): AppResult<FeedPage> {
        feedCalls++
        modes += mode
        return feedResult
    }

    override suspend fun batch(
        mode: FeedMode,
        cursor: String?,
        location: GeoFix?,
    ): AppResult<FeedPage> {
        feedCalls++
        modes += mode
        return feedResult
    }

    override suspend fun cached(mode: FeedMode): AppResult<FeedPage> =
        AppResult.Success(FeedPage(emptyList(), null))

    override suspend fun clearCache() = Unit

    override suspend fun search(query: String, cursor: String?, traceId: String?): AppResult<SearchPage> =
        AppResult.Success(SearchPage(emptyList(), null))

    override suspend fun nearbyMap(userId: String): AppResult<ApproximateMap?> =
        AppResult.Success(null)

    override suspend fun swipe(targetId: String, action: SwipeAction): AppResult<SwipeOutcome> =
        AppResult.Success(SwipeOutcome(matched = false, matchId = null, conversationId = null, likesRemaining = 10))

    override suspend fun profile(userId: String): AppResult<DiscoveryProfile> =
        AppResult.Failure(AppError.notFound())

    override suspend fun recordView(userId: String) = Unit

    /** Quota failures are ignored by the ViewModel; keeps the harness quiet. */
    override suspend fun quota(): AppResult<UsageQuota> = AppResult.Failure(AppError.network())

    override suspend fun superLike(targetId: String, idempotencyKey: String): AppResult<SuperLikeOutcome> =
        AppResult.Success(SuperLikeOutcome(ok = true, nextAvailableAt = null))

    override suspend fun superLikeStatus(): AppResult<SuperLikeStatus> =
        AppResult.Success(SuperLikeStatus(available = true, nextAvailableAt = null, windowDays = 7))
}

private class FakeHeartsRepository : HeartsRepository {
    override suspend fun wallet(): AppResult<HeartWallet> =
        AppResult.Failure(AppError.network())

    override suspend fun beginAdSession(adUnitId: String?): AppResult<HeartAdSession> =
        AppResult.Failure(AppError.network())

    override suspend fun adStatus(nonce: String): AppResult<HeartAdStatus> =
        AppResult.Failure(AppError.network())

    override suspend fun unlockLiker(userId: String): AppResult<HeartSpendResult> =
        AppResult.Failure(AppError.network())

    override suspend fun dailyRewardStatus(): AppResult<DailyRewardStatus> =
        AppResult.Failure(AppError.network())

    override suspend fun claimDailyReward(): AppResult<DailyRewardClaim> =
        AppResult.Failure(AppError.network())

    override suspend fun storeProducts(): AppResult<List<HeartStoreProduct>> =
        AppResult.Failure(AppError.network())

    override suspend fun verifyPurchase(
        productId: String,
        purchaseToken: String,
    ): AppResult<HeartPurchaseReceipt> = AppResult.Failure(AppError.network())

    override suspend fun transactionHistory(
        limit: Int,
        before: java.time.Instant?,
    ): AppResult<HeartHistoryPage> = AppResult.Failure(AppError.network())
}

private class FakeBadgeRepository : BadgeRepository {
    override val counts = MutableStateFlow(BadgeCounts())
    override suspend fun refresh(): AppResult<BadgeCounts> = AppResult.Success(counts.value)
    override suspend fun markSeen(section: BadgeSection) = Unit
    override fun signals(): Flow<Unit> = emptyFlow()
}

private class FakeAuthRepository : AuthRepository {
    override val session = MutableStateFlow<AuthSession?>(null)
    override fun isBackendConfigured(): Boolean = true
    override suspend fun signInWithGoogle(idToken: String, nonce: String?): AppResult<Unit> =
        AppResult.Success(Unit)
    override suspend fun requestEmailOtp(email: String): AppResult<Unit> = AppResult.Success(Unit)
    override suspend fun verifyEmailOtp(email: String, code: String): AppResult<Unit> = AppResult.Success(Unit)
    override suspend fun signOut(localOnly: Boolean): AppResult<Unit> = AppResult.Success(Unit)
    override suspend fun deleteAccount(): AppResult<Unit> = AppResult.Success(Unit)
    override suspend fun currentUserId(): String? = null
}
