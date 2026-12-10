package com.makeout.app.feature.profile

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.makeout.app.ads.AdConsentManager
import com.makeout.app.core.common.AppResult
import com.makeout.app.core.datastore.PreferencesStore
import com.makeout.app.core.designsystem.MakeOutTheme
import com.makeout.app.domain.model.DeletionRequest
import com.makeout.app.domain.model.DiscoveryIntent
import com.makeout.app.domain.model.GenderIdentity
import com.makeout.app.domain.model.MyProfile
import com.makeout.app.domain.repository.AccountRepository
import com.makeout.app.feature.auth.FakeAuthRepository
import com.makeout.app.feature.onboarding.FakeProfileRepository
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The Profile app bar after the mark was removed: the title starts the bar, the
 * subtitle stays, and the preferences button keeps its place. The logo resource
 * itself is untouched and still used elsewhere, so this only asserts that this
 * bar no longer renders the branded mark.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ProfileAppBarTest {

    @get:Rule
    val compose = createComposeRule()

    private class FakeAccountRepository : AccountRepository {
        override suspend fun requestDeletion(reason: String?): AppResult<DeletionRequest> =
            AppResult.Success(
                DeletionRequest(
                    reference = "MO-TEST",
                    status = "pending",
                    requestedAt = null,
                    updatedAt = null,
                ),
            )

        override suspend fun currentRequest(): AppResult<DeletionRequest?> = AppResult.Success(null)
    }

    /** A signed-in member with no photos, so the screen renders its real sections. */
    private val profile = MyProfile(
        id = "11111111-1111-1111-1111-111111111111",
        displayName = "Rae",
        birthDate = null,
        gender = GenderIdentity.WOMAN,
        intent = DiscoveryIntent.BOTH,
        bio = "",
        heightCm = null,
        maritalStatus = null,
        zodiac = null,
        city = null,
        interests = emptyList(),
        photos = emptyList(),
    )

    private fun renderProfile() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val viewModel = ProfileViewModel(
            profileRepository = FakeProfileRepository(initialProfile = profile),
            authRepository = FakeAuthRepository(),
            preferencesStore = PreferencesStore(context),
            adConsent = AdConsentManager(context),
            accountRepository = FakeAccountRepository(),
        )
        compose.setContent {
            MakeOutTheme {
                ProfileScreen(
                    onOpenPhoto = {},
                    onOpenLegalDoc = {},
                    onOpenEditProfile = {},
                    onOpenPrivacySettings = {},
                    viewModel = viewModel,
                )
            }
        }
    }

    @Test
    fun `the app bar keeps the title and subtitle without the logo`() {
        renderProfile()

        compose.onNodeWithText("Profile").assertIsDisplayed()
        compose.onNodeWithText("Your space, your rules").assertIsDisplayed()
        compose.onNodeWithContentDescription("MakeOut").assertDoesNotExist()
    }

    @Test
    fun `the preferences button stays in the app bar`() {
        renderProfile()

        compose.onNodeWithContentDescription("Discovery preferences").assertIsDisplayed()
    }

    @Test
    fun `sign out opens the confirmation dialog and cancel leaves the session alone`() {
        renderProfile()

        compose.onNodeWithText("Sign out").performScrollTo().performClick()
        compose.onNodeWithText("Sign out of MakeOut?").assertIsDisplayed()
        compose.onNodeWithText("You will need to sign in again to access your account and conversations.")
            .assertIsDisplayed()

        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Sign out of MakeOut?").assertDoesNotExist()
    }
}
