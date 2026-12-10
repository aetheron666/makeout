package com.makeout.app.feature.auth

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Indirection over the static Google helper so the authentication ViewModel can
 * be exercised on the JVM without an Android `Context`.
 */
interface GoogleAuthLauncher {
    suspend fun signIn(): GoogleSignInResult
}

@Singleton
class GoogleAuthLauncherImpl @Inject constructor(
    @ApplicationContext private val context: Context,
) : GoogleAuthLauncher {
    override suspend fun signIn(): GoogleSignInResult = GoogleSignIn.signIn(context)
}
