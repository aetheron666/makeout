package com.makeout.app.feature.onboarding

import com.makeout.app.core.common.AppError
import com.makeout.app.core.common.AppResult
import com.makeout.app.core.common.Validation
import com.makeout.app.core.common.ZodiacSign
import com.makeout.app.domain.model.GenderIdentity
import com.makeout.app.domain.model.Interest
import com.makeout.app.domain.model.MaritalStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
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
import java.time.LocalDate

/**
 * Behavioural tests for the v0.3.2 interest-selector fixes. They exercise the
 * ViewModel directly, which is where selection state and persistence live, so
 * a regression cannot hide behind a passing screenshot.
 *
 * Runs under Robolectric so `android.net.Uri` (used by the photo step) behaves
 * like the device instead of the unit-test stub.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OnboardingViewModelTest {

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

    private class Harness(
        val repository: FakeProfileRepository,
        val media: FakeMediaRepository,
        val viewModel: OnboardingViewModel,
    )

    private fun TestScope.harness(
        catalog: List<Interest> = liveCatalog(),
    ): Harness {
        val repository = FakeProfileRepository { AppResult.Success(catalog) }
        val media = FakeMediaRepository()
        val viewModel = OnboardingViewModel(repository, media)
        runCurrent()
        return Harness(repository, media, viewModel)
    }

    /** Walks the wizard to the interests step using valid input. */
    private fun OnboardingViewModel.reachInterests() {
        onNameChange("Alice")
        next() // BIRTH
        setBirthDate(LocalDate.of(1995, 6, 15))
        next() // GENDER
        setGender(GenderIdentity.WOMAN)
        next() // HEIGHT
        next() // MARITAL
        setMarital(MaritalStatus.SINGLE)
        next() // ZODIAC
        setZodiac(ZodiacSign.GEMINI)
        next() // INTERESTS
    }

    private fun OnboardingViewModel.reachPhotosReadyToSubmit() {
        reachInterests()
        onInterestToggled(liveCatalog()[0].id)
        onInterestToggled(liveCatalog()[1].id)
        onInterestToggled(liveCatalog()[2].id)
        next() // BIO
        onBioChange("Hello there")
        next() // PHOTOS
        addPhotos(listOf("content://test/1"))
    }

    // ------------------------------------------------------------ catalogue

    @Test
    fun `catalogue loads into grouped categories`() = runTest {
        val h = harness()

        val state = h.viewModel.state.value
        assertFalse(state.loadingInterests)
        assertNull(state.interestLoadError)
        assertEquals(4, state.interests.size)
        assertEquals(setOf("food-drinks", "lifestyle"), state.categories.map { it.slug }.toSet())
        // Existing behaviour: the first categories start expanded.
        assertTrue(state.expandedCategories.isNotEmpty())
    }

    @Test
    fun `catalogue failure surfaces an error and can be retried`() = runTest {
        var fail = true
        val repository = FakeProfileRepository {
            if (fail) AppResult.Failure(AppError.network()) else AppResult.Success(liveCatalog())
        }
        val viewModel = OnboardingViewModel(repository, FakeMediaRepository())
        runCurrent()

        assertNotNull(viewModel.state.value.interestLoadError)
        assertFalse(viewModel.state.value.loadingInterests)

        fail = false
        viewModel.retryInterests()
        runCurrent()

        assertNull(viewModel.state.value.interestLoadError)
        assertEquals(4, viewModel.state.value.interests.size)
        assertTrue(repository.forcedRefreshCalls.contains(true))
    }

    @Test
    fun `a failed refresh keeps the catalogue already on screen`() = runTest {
        var fail = false
        val repository = FakeProfileRepository {
            if (fail) AppResult.Failure(AppError.network()) else AppResult.Success(liveCatalog())
        }
        val viewModel = OnboardingViewModel(repository, FakeMediaRepository())
        runCurrent()
        // The user can already interact with a populated grid.
        assertEquals(4, viewModel.state.value.interests.size)
        viewModel.onInterestToggled("11111111-1111-4111-8111-111111111111")

        fail = true
        viewModel.retryInterests()
        runCurrent()

        // A failed background refresh must not blank the selector or surface an
        // error card over a catalogue that is still perfectly usable.
        assertNull(viewModel.state.value.interestLoadError)
        assertFalse(viewModel.state.value.loadingInterests)
        assertEquals(4, viewModel.state.value.interests.size)
        assertEquals(
            setOf("11111111-1111-4111-8111-111111111111"),
            viewModel.state.value.draft.selectedInterestIds,
        )
    }

    // ------------------------------------------------------------ selection

    @Test
    fun `tapping a chip selects it and tapping again deselects it`() = runTest {
        val h = harness()
        val id = liveCatalog()[0].id

        h.viewModel.onInterestToggled(id)
        assertEquals(setOf(id), h.viewModel.state.value.draft.selectedInterestIds)

        h.viewModel.onInterestToggled(id)
        assertTrue(h.viewModel.state.value.draft.selectedInterestIds.isEmpty())
    }

    @Test
    fun `multi select keeps every pick`() = runTest {
        val h = harness()
        val catalog = liveCatalog()

        h.viewModel.onInterestToggled(catalog[0].id)
        h.viewModel.onInterestToggled(catalog[1].id)
        h.viewModel.onInterestToggled(catalog[2].id)

        assertEquals(
            setOf(catalog[0].id, catalog[1].id, catalog[2].id),
            h.viewModel.state.value.draft.selectedInterestIds,
        )
        assertEquals(3, h.viewModel.state.value.selectedInterests.size)
    }

    @Test
    fun `selection is capped at the documented maximum`() = runTest {
        val h = harness()
        repeat(Validation.MAX_INTERESTS) { index ->
            h.viewModel.onInterestToggled("interest-$index")
        }

        h.viewModel.onInterestToggled("one-too-many")

        assertEquals(Validation.MAX_INTERESTS, h.viewModel.state.value.draft.selectedInterestIds.size)
        assertTrue("one-too-many" !in h.viewModel.state.value.draft.selectedInterestIds)
        assertNotNull(h.viewModel.state.value.stepError)
    }

    @Test
    fun `blank ids are ignored`() = runTest {
        val h = harness()

        h.viewModel.onInterestToggled("   ")

        assertTrue(h.viewModel.state.value.draft.selectedInterestIds.isEmpty())
    }

    @Test
    fun `expanding a category does not change the selection`() = runTest {
        val h = harness()
        h.viewModel.onInterestToggled(liveCatalog()[0].id)
        val before = h.viewModel.state.value.expandedCategories

        h.viewModel.toggleCategory("lifestyle")
        h.viewModel.toggleCategory("food-drinks")

        assertEquals(setOf(liveCatalog()[0].id), h.viewModel.state.value.draft.selectedInterestIds)
        assertTrue(before != h.viewModel.state.value.expandedCategories)
    }

    @Test
    fun `searching does not clear the selection`() = runTest {
        val h = harness()
        h.viewModel.onInterestToggled(liveCatalog()[0].id)

        h.viewModel.onInterestSearchChange("cof")

        assertEquals("cof", h.viewModel.state.value.interestSearch)
        assertEquals(setOf(liveCatalog()[0].id), h.viewModel.state.value.draft.selectedInterestIds)
    }

    @Test
    fun `a catalogue refresh rewrites slug selections onto live ids`() = runTest {
        // Starts on the offline catalogue, so the user picks slugs.
        var catalog = offlineCatalog()
        val repository = FakeProfileRepository { AppResult.Success(catalog) }
        val viewModel = OnboardingViewModel(repository, FakeMediaRepository())
        runCurrent()
        viewModel.onInterestToggled("coffee")

        // The live catalogue arrives without the user re-picking anything.
        catalog = liveCatalog()
        viewModel.retryInterests()
        runCurrent()

        assertEquals(
            setOf("11111111-1111-4111-8111-111111111111"),
            viewModel.state.value.draft.selectedInterestIds,
        )
    }

    // ----------------------------------------------------------- validation

    @Test
    fun `continue stays disabled below the minimum and enables at it`() = runTest {
        val h = harness()
        h.viewModel.reachInterests()
        val catalog = liveCatalog()

        assertFalse(h.viewModel.state.value.canContinue)

        h.viewModel.onInterestToggled(catalog[0].id)
        h.viewModel.onInterestToggled(catalog[1].id)
        assertFalse(h.viewModel.state.value.canContinue)

        h.viewModel.onInterestToggled(catalog[2].id)
        assertTrue(h.viewModel.state.value.canContinue)
    }

    @Test
    fun `pressing continue below the minimum shows a specific error and does not advance`() = runTest {
        val h = harness()
        h.viewModel.reachInterests()
        h.viewModel.onInterestToggled(liveCatalog()[0].id)

        h.viewModel.next()

        assertEquals(OnboardingViewModel.Step.INTERESTS, h.viewModel.state.value.step)
        assertEquals("Pick at least 3 interests.", h.viewModel.state.value.stepError)
    }

    // ---------------------------------------------------------- persistence

    @Test
    fun `submit sends canonical uuids even when slugs were selected offline`() = runTest {
        var catalog = offlineCatalog()
        val repository = FakeProfileRepository { AppResult.Success(catalog) }
        val viewModel = OnboardingViewModel(repository, FakeMediaRepository())
        runCurrent()

        viewModel.reachInterests()
        viewModel.onInterestToggled("coffee")
        viewModel.onInterestToggled("tea")
        viewModel.onInterestToggled("beer")
        viewModel.next() // BIO
        viewModel.onBioChange("Hello there")
        viewModel.next() // PHOTOS
        viewModel.addPhotos(listOf("content://test/1"))

        // The catalogue refresh that resolves the slugs happens during submit.
        catalog = liveCatalog()
        viewModel.submit()
        runCurrent()
        advanceUntilIdle()

        assertEquals(1, repository.completeCalls)
        assertEquals(
            setOf(
                "11111111-1111-4111-8111-111111111111",
                "22222222-2222-4222-8222-222222222222",
                "33333333-3333-4333-8333-333333333333",
            ),
            repository.submittedDrafts.single().selectedInterestIds,
        )
        assertTrue(viewModel.state.value.completed)
    }

    @Test
    fun `selection survives the host being recreated with the same ViewModelStore`() = runTest {
        val repository = FakeProfileRepository { AppResult.Success(liveCatalog()) }
        val media = FakeMediaRepository()
        val store = androidx.lifecycle.ViewModelStore()
        val factory = object : androidx.lifecycle.ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T =
                OnboardingViewModel(repository, media) as T
        }

        // The first activity instance creates the ViewModel.
        val first = androidx.lifecycle.ViewModelProvider(store, factory)
            .get(OnboardingViewModel::class.java)
        runCurrent()
        first.onInterestToggled(liveCatalog()[0].id)
        assertEquals(1, first.state.value.draft.selectedInterestIds.size)

        // A configuration change keeps the same ViewModelStore, so Android
        // hands the new activity the same ViewModel instance.
        val recreated = androidx.lifecycle.ViewModelProvider(store, factory)
            .get(OnboardingViewModel::class.java)

        assertTrue(first === recreated)
        assertEquals(
            setOf(liveCatalog()[0].id),
            recreated.state.value.draft.selectedInterestIds,
        )
        store.clear()
    }

    @Test
    fun `submit keeps every selection when persistence fails and retry succeeds`() = runTest {
        val h = harness()
        h.repository.completeResult = AppResult.Failure(AppError.server())
        h.viewModel.reachPhotosReadyToSubmit()

        h.viewModel.submit()
        advanceUntilIdle()

        assertEquals(1, h.repository.completeCalls)
        assertFalse(h.viewModel.state.value.completed)
        assertFalse(h.viewModel.state.value.submitting)
        assertEquals(3, h.viewModel.state.value.draft.selectedInterestIds.size)
        assertNotNull(h.viewModel.state.value.error)
        // The selected ids survive the failure untouched.
        assertEquals(
            setOf(liveCatalog()[0].id, liveCatalog()[1].id, liveCatalog()[2].id),
            h.viewModel.state.value.draft.selectedInterestIds,
        )

        h.repository.completeResult = AppResult.Success(null)
        h.viewModel.submit()
        advanceUntilIdle()

        assertEquals(2, h.repository.completeCalls)
        assertTrue(h.viewModel.state.value.completed)
    }

    @Test
    fun `submit refuses to persist when slugs cannot be resolved`() = runTest {
        // Catalogue never becomes live: the slugs must not reach the RPC.
        val repository = FakeProfileRepository { AppResult.Success(offlineCatalog()) }
        val viewModel = OnboardingViewModel(repository, FakeMediaRepository())
        runCurrent()

        viewModel.reachInterests()
        viewModel.onInterestToggled("coffee")
        viewModel.onInterestToggled("tea")
        viewModel.onInterestToggled("beer")
        viewModel.next()
        viewModel.onBioChange("Hello there")
        viewModel.next()
        viewModel.addPhotos(listOf("content://test/1"))

        viewModel.submit()
        advanceUntilIdle()

        assertEquals(0, repository.completeCalls)
        assertEquals(OnboardingViewModel.Step.INTERESTS, viewModel.state.value.step)
        assertNotNull(viewModel.state.value.stepError)
        assertEquals(3, viewModel.state.value.draft.selectedInterestIds.size)
    }

    @Test
    fun `a second submit while one is in flight is ignored`() = runTest {
        val h = harness()
        h.viewModel.reachPhotosReadyToSubmit()
        h.repository.completeGate = CompletableDeferred()

        h.viewModel.submit()
        runCurrent()
        h.viewModel.submit()

        assertEquals(1, h.repository.completeCalls)
        assertTrue(h.viewModel.state.value.submitting)

        h.repository.completeGate?.complete(Unit)
        advanceUntilIdle()

        assertEquals(1, h.repository.completeCalls)
        assertTrue(h.viewModel.state.value.completed)
    }

    @Test
    fun `photo upload failure keeps interest selections`() = runTest {
        val h = harness()
        h.media.uploadResult = AppResult.Failure(AppError.network())
        h.viewModel.reachPhotosReadyToSubmit()

        h.viewModel.submit()
        advanceUntilIdle()

        assertEquals(0, h.repository.completeCalls)
        assertEquals(OnboardingViewModel.Step.PHOTOS, h.viewModel.state.value.step)
        assertEquals(3, h.viewModel.state.value.draft.selectedInterestIds.size)
        assertNotNull(h.viewModel.state.value.error)
    }

    // ------------------------------------------------- photo idempotency

    @Test
    fun `retrying a failed photo upload reuses the same upload id`() = runTest {
        val h = harness()
        h.media.failuresRemaining = 1
        h.viewModel.reachPhotosReadyToSubmit()
        val uploadId = h.viewModel.state.value.pickedPhotos.single().uploadId

        h.viewModel.submit()
        advanceUntilIdle()

        assertEquals(1, h.media.uploadCalls)
        assertEquals(0, h.repository.completeCalls)
        assertFalse(h.viewModel.state.value.completed)

        h.viewModel.submit()
        advanceUntilIdle()

        // Same id twice: the RPC can recognise the retry instead of inserting a
        // second primary photo.
        assertEquals(listOf(uploadId, uploadId), h.media.uploadIds)
        assertEquals(1, h.repository.completeCalls)
        assertTrue(h.viewModel.state.value.completed)
    }

    @Test
    fun `a retried finish does not re-upload photos that already committed`() = runTest {
        val h = harness()
        h.repository.completeResult = AppResult.Failure(AppError.server())
        h.viewModel.reachPhotosReadyToSubmit()

        h.viewModel.submit()
        advanceUntilIdle()
        assertEquals(1, h.media.uploadCalls)
        assertEquals(1, h.repository.completeCalls)
        assertFalse(h.viewModel.state.value.completed)

        h.repository.completeResult = AppResult.Success(null)
        h.viewModel.submit()
        advanceUntilIdle()

        // The photo row already exists; only the profile write is retried. This
        // is the exact path that previously hit profile_photos_one_primary.
        assertEquals(1, h.media.uploadCalls)
        assertEquals(2, h.repository.completeCalls)
        assertTrue(h.viewModel.state.value.completed)
    }

    @Test
    fun `each picked photo keeps its own stable upload id`() = runTest {
        val h = harness()
        h.viewModel.reachPhotosReadyToSubmit()
        h.viewModel.addPhotos(listOf("content://test/2"))

        val ids = h.viewModel.state.value.pickedPhotos.map { it.uploadId }
        assertEquals(2, ids.size)
        assertEquals(2, ids.distinct().size)

        // Editing a caption must not mint a new identity for the photo.
        val first = h.viewModel.state.value.pickedPhotos.first()
        h.viewModel.setCaption(first.localId, "At the beach")
        assertEquals(
            ids,
            h.viewModel.state.value.pickedPhotos.map { it.uploadId },
        )
    }
}
