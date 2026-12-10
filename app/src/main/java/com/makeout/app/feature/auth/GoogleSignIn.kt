package com.makeout.app.feature.auth

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.makeout.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed interface GoogleSignInResult {
    data class Success(val idToken: String, val nonce: String) : GoogleSignInResult
    data object Cancelled : GoogleSignInResult
    data object NotConfigured : GoogleSignInResult
    data object NoAccounts : GoogleSignInResult
    data class Failed(val message: String) : GoogleSignInResult
}

/**
 * Google Identity via Credential Manager.
 *
 * Nonce handling follows Supabase's documented native-Android flow:
 *  - generate a random raw nonce,
 *  - give Google the SHA-256 hash of it (Google embeds that hash in the ID
 *    token's `nonce` claim),
 *  - send the raw nonce to Supabase, which hashes it and compares.
 *
 * Passing the same unhashed value to both sides makes the Supabase check fail
 * with a nonce mismatch, so the hashing is not optional.
 */
object GoogleSignIn {

    suspend fun signIn(context: Context): GoogleSignInResult = withContext(Dispatchers.Main) {
        val clientId = BuildConfig.GOOGLE_WEB_CLIENT_ID
        if (clientId.isBlank()) return@withContext GoogleSignInResult.NotConfigured

        val nonce = generateNonce()
        val option = GetGoogleIdOption.Builder()
            .setServerClientId(clientId)
            // Show every account on the device: sign-in is not limited to a
            // test allow-list, and a member may have several Google accounts.
            .setFilterByAuthorizedAccounts(false)
            .setAutoSelectEnabled(false)
            .setNonce(sha256Hex(nonce))
            .build()

        val request = GetCredentialRequest.Builder()
            .addCredentialOption(option)
            .build()

        try {
            val manager = CredentialManager.create(context)
            val response = manager.getCredential(context, request)
            val credential = response.credential
            if (credential is CustomCredential &&
                credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                val token = GoogleIdTokenCredential.createFrom(credential.data)
                GoogleSignInResult.Success(token.idToken, nonce)
            } else {
                GoogleSignInResult.Failed("Unexpected credential type.")
            }
        } catch (e: GetCredentialCancellationException) {
            GoogleSignInResult.Cancelled
        } catch (e: NoCredentialException) {
            GoogleSignInResult.NoAccounts
        } catch (e: Exception) {
            GoogleSignInResult.Failed(e.message ?: "Google sign-in failed.")
        }
    }

    private fun generateNonce(): String {
        val bytes = ByteArray(32)
        java.security.SecureRandom().nextBytes(bytes)
        return android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
            .replace("+", "-").replace("/", "_").replace("=", "")
    }

    /** Lower-case hex SHA-256, the form Google puts in the ID token's nonce. */
    private fun sha256Hex(value: String): String =
        java.security.MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
