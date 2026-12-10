package com.makeout.app.feature.auth

import com.makeout.app.core.common.AppResult
import com.makeout.app.core.datastore.AuthSession
import com.makeout.app.domain.repository.AuthRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/** In-memory cooldown store that keeps the same absolute-timestamp contract. */
class FakeOtpCooldownStore : OtpCooldownStore {

    private val emails = mutableMapOf<String, Long>()
    private var network: Long? = null
    private var delivery: Long? = null
    private var verify: Long? = null

    override suspend fun emailFingerprint(normalizedEmail: String): String =
        "fp-" + normalizedEmail.hashCode().toUInt().toString(16)

    override suspend fun getEmailExpiry(normalizedEmail: String): Long? = emails[normalizedEmail]

    override suspend fun putEmailExpiry(normalizedEmail: String, expiresAtMillis: Long) {
        emails[normalizedEmail] = expiresAtMillis
    }

    override suspend fun getNetworkExpiry(): Long? = network

    override suspend fun putNetworkExpiry(expiresAtMillis: Long) {
        network = expiresAtMillis
    }

    override suspend fun getDeliveryExpiry(): Long? = delivery

    override suspend fun putDeliveryExpiry(expiresAtMillis: Long) {
        delivery = expiresAtMillis
    }

    override suspend fun getVerifyExpiry(): Long? = verify

    override suspend fun putVerifyExpiry(expiresAtMillis: Long) {
        verify = expiresAtMillis
    }

    override suspend fun clearExpired(nowMillis: Long) {
        emails.entries.removeAll { it.value <= nowMillis }
        if ((network ?: Long.MAX_VALUE) <= nowMillis) network = null
        if ((delivery ?: Long.MAX_VALUE) <= nowMillis) delivery = null
        if ((verify ?: Long.MAX_VALUE) <= nowMillis) verify = null
    }
}

class MutableTimeSource(var now: Long = 1_000_000L) : TimeSource {
    override fun nowMillis(): Long = now
}

class FakeAuthRepository(
    var configured: Boolean = true,
) : AuthRepository {

    override val session = MutableStateFlow<AuthSession?>(null)

    var requestResult: AppResult<Unit> = AppResult.Success(Unit)
    var verifyResult: AppResult<Unit> = AppResult.Success(Unit)
    var googleResult: AppResult<Unit> = AppResult.Success(Unit)
    var signOutResult: AppResult<Unit> = AppResult.Success(Unit)

    var requestCalls = 0
    var verifyCalls = 0
    var googleCalls = 0
    var signOutCalls = 0
    val signOutLocalOnly = mutableListOf<Boolean>()
    val requestedEmails = mutableListOf<String>()
    val verifiedCodes = mutableListOf<String>()

    /** Set to make a request suspend until the test releases it. */
    var requestGate: CompletableDeferred<Unit>? = null

    /** Completes as soon as the request reaches the repository. */
    var requestStarted: CompletableDeferred<Unit>? = null

    override fun isBackendConfigured(): Boolean = configured

    override suspend fun signInWithGoogle(idToken: String, nonce: String?): AppResult<Unit> {
        googleCalls++
        return googleResult
    }

    override suspend fun requestEmailOtp(email: String): AppResult<Unit> {
        requestCalls++
        requestedEmails += email
        requestStarted?.complete(Unit)
        requestGate?.await()
        return requestResult
    }

    override suspend fun verifyEmailOtp(email: String, code: String): AppResult<Unit> {
        verifyCalls++
        verifiedCodes += code
        return verifyResult
    }

    override suspend fun signOut(localOnly: Boolean): AppResult<Unit> {
        signOutCalls++
        signOutLocalOnly += localOnly
        if (signOutResult is AppResult.Success) session.value = null
        return signOutResult
    }

    override suspend fun deleteAccount(): AppResult<Unit> = AppResult.Success(Unit)

    override suspend fun currentUserId(): String? = null

    val sessionFlow: Flow<AuthSession?> get() = session
}

class FakeAuthDiagnostics : AuthDiagnostics {

    val events = mutableListOf<String>()

    override fun otpRequestStarted(attemptId: String, emailFingerprint: String, online: Boolean?) {
        events += "started:$emailFingerprint:$online"
    }

    override fun otpRequestSuppressed(reason: String) {
        events += "suppressed:$reason"
    }

    override fun otpRequestFinished(
        attemptId: String,
        durationMillis: Long,
        result: String,
        error: com.makeout.app.core.common.AppError?,
        cooldown: OtpCooldown?,
        online: Boolean?,
    ) {
        events += "finished:$result:${error?.code}:${cooldown?.scope}"
    }

    override fun otpVerificationFinished(
        success: Boolean,
        durationMillis: Long,
        error: com.makeout.app.core.common.AppError?,
    ) {
        events += "verified:$success:${error?.code}"
    }

    override fun cooldownRestored(scope: OtpCooldownScope, remainingSeconds: Int) {
        events += "restored:$scope:$remainingSeconds"
    }

    override fun recent(): List<String> = events.toList()
}

class FakeGoogleAuthLauncher(
    var result: GoogleSignInResult = GoogleSignInResult.Cancelled,
) : GoogleAuthLauncher {

    var calls = 0

    override suspend fun signIn(): GoogleSignInResult {
        calls++
        return result
    }
}
