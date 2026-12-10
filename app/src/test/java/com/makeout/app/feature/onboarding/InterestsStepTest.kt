package com.makeout.app.feature.onboarding

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.makeout.app.core.common.AppError
import com.makeout.app.core.common.AppResult
import com.makeout.app.core.common.ZodiacSign
import com.makeout.app.core.designsystem.MakeOutTheme
import com.makeout.app.core.designsystem.component.MakeOutBackground
import com.makeout.app.domain.model.GenderIdentity
import com.makeout.app.domain.model.MaritalStatus
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * Renders the real interest step against a real ViewModel.
 *
 * Covers the defects reported for v0.3.2: chips that did not visibly toggle,
 * a selection summary that reflowed the grid mid-tap, selections lost when a
 * category was collapsed or a search typed, and the minimum-pick rule.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp")
class InterestsStepTest {

    @get:Rule
    val compose = createComposeRule()

    private val coffeeId = "11111111-1111-4111-8111-111111111111"
    private val teaId = "22222222-2222-4222-8222-222222222222"
    private val beerId = "33333333-3333-4333-8333-333333333333"
    private val booksId = "44444444-4444-4444-8444-444444444444"

    private fun start(
        repository: FakeProfileRepository = FakeProfileRepository { AppResult.Success(liveCatalog()) },
    ): OnboardingViewModel {
        val viewModel = OnboardingViewModel(repository, FakeMediaRepository())
        viewModel.reachInterestsForTest()
        compose.setContent {
            val state by viewModel.state.collectAsState()
            MakeOutTheme(darkTheme = true) {
                MakeOutBackground {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        InterestsStep(state = state, viewModel = viewModel)
                    }
                }
            }
        }
        compose.waitForIdle()
        return viewModel
    }

    private fun OnboardingViewModel.reachInterestsForTest() {
        onNameChange("Alice")
        next()
        setBirthDate(LocalDate.of(1995, 6, 15))
        next()
        setGender(GenderIdentity.WOMAN)
        next()
        next()
        setMarital(MaritalStatus.SINGLE)
        next()
        setZodiac(ZodiacSign.GEMINI)
        next()
    }

    private fun grid(id: String) = compose.onNodeWithTag("interest-grid-$id")

    @Test
    fun `tapping a chip selects it immediately and updates the counter`() {
        val viewModel = start()

        grid(coffeeId).assertIsNotSelected().performClick()
        compose.waitForIdle()

        assertTrue(coffeeId in viewModel.state.value.draft.selectedInterestIds)
        grid(coffeeId).assertIsSelected()
        compose.onNodeWithText("1 of 3 interests selected").assertIsDisplayed()
        compose.onNodeWithText("Pick 2 more to continue.").assertIsDisplayed()
        // The selected rail mirrors the choice without duplicating the grid state.
        compose.onNodeWithTag("interest-selected-$coffeeId").assertIsDisplayed()
    }

    @Test
    fun `selecting three chips reaches the minimum`() {
        val viewModel = start()

        grid(coffeeId).performClick()
        grid(teaId).performClick()
        grid(beerId).performClick()
        compose.waitForIdle()

        assertTrue(viewModel.state.value.canContinue)
        compose.onNodeWithText("3 of 3 interests selected").assertIsDisplayed()
        compose.onNodeWithText("You're ready to continue.").assertIsDisplayed()
    }

    @Test
    fun `collapsing a category keeps the selection and expanding restores the chip`() {
        val viewModel = start()

        grid(coffeeId).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Food & Drinks").performClick()
        compose.waitForIdle()

        assertTrue(coffeeId in viewModel.state.value.draft.selectedInterestIds)
        grid(coffeeId).assertDoesNotExist()
        // Still visible in the fixed selected rail.
        compose.onNodeWithTag("interest-selected-$coffeeId").assertIsDisplayed()

        compose.onNodeWithText("Food & Drinks").performClick()
        compose.waitForIdle()

        grid(coffeeId).assertIsSelected()
        compose.onNodeWithText("1 of 3 interests selected").assertIsDisplayed()
    }

    @Test
    fun `search filters the grid without clearing the selection`() {
        val viewModel = start()

        grid(coffeeId).performClick()
        compose.waitForIdle()

        compose.onNode(hasSetTextAction()).performTextInput("tea")
        compose.waitForIdle()

        grid(coffeeId).assertDoesNotExist()
        grid(teaId).assertIsDisplayed()
        assertTrue(coffeeId in viewModel.state.value.draft.selectedInterestIds)
    }

    @Test
    fun `chips below the fold can be scrolled to and selected`() {
        val viewModel = start()

        grid(booksId).performScrollTo().performClick()
        compose.waitForIdle()

        assertTrue(booksId in viewModel.state.value.draft.selectedInterestIds)
    }

    @Test
    fun `load failure shows retry and recovers without losing state`() {
        var fail = true
        val repository = FakeProfileRepository {
            if (fail) AppResult.Failure(AppError.network()) else AppResult.Success(liveCatalog())
        }
        val viewModel = start(repository)

        compose.onNodeWithText("Couldn't load interests").assertIsDisplayed()
        fail = false
        compose.onNodeWithText("Try again").performClick()
        compose.waitForIdle()

        grid(coffeeId).assertIsDisplayed()
        assertFalse(viewModel.state.value.loadingInterests)
    }
}
