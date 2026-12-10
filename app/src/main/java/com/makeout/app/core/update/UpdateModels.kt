package com.makeout.app.core.update

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * `makeout-update.json`, published as a release asset.
 *
 * The APK URL is taken from the release asset list, not from this file, so a
 * manifest cannot point the app at an arbitrary host.
 */
@Serializable
data class ReleaseManifest(
    val versionName: String = "",
    val versionCode: Int = 0,
    val minSupportedVersionCode: Int = 0,
    val forceUpdate: Boolean = false,
    val releaseNotes: List<String> = emptyList(),
    val apkAsset: String = "",
    val sha256: String = "",
    val signingCertificateSha256: String? = null,
)

@Serializable
data class GithubAsset(
    val name: String = "",
    @SerialName("browser_download_url") val downloadUrl: String = "",
    val size: Long = 0,
)

@Serializable
data class GithubRelease(
    @SerialName("tag_name") val tagName: String = "",
    val name: String = "",
    val body: String = "",
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    @SerialName("published_at") val publishedAt: String? = null,
    val assets: List<GithubAsset> = emptyList(),
)

/** A validated release plus the exact APK asset it names. */
data class UpdateInfo(
    val versionName: String,
    val versionCode: Int,
    val minSupportedVersionCode: Int,
    val forceUpdate: Boolean,
    val releaseNotes: List<String>,
    val apkUrl: String,
    val apkSize: Long,
    val sha256: String,
    val signingCertificateSha256: String?,
)

sealed interface UpdateCheck {
    /** The current installation is allowed to run. */
    data class Allowed(val latest: UpdateInfo? = null, val optional: UpdateInfo? = null) : UpdateCheck

    /** The installed version is below the server's minimum. */
    data class Required(val info: UpdateInfo?) : UpdateCheck

    /**
     * The check could not be verified. [cachedMin] is the last policy that was
     * verified on this device; the caller must not assume either state.
     */
    data class Unverified(val reason: String, val cachedMin: Int) : UpdateCheck

    /** No repository is configured for this distribution channel. */
    data object Disabled : UpdateCheck
}

enum class UpdatePhase { CHECKING, ALLOWED, REQUIRED, DOWNLOADING, VERIFYING, INSTALLING, FAILED }

data class UpdateUiState(
    val phase: UpdatePhase = UpdatePhase.CHECKING,
    val info: UpdateInfo? = null,
    val installedVersionName: String = "",
    val installedVersionCode: Int = 0,
    val downloadedBytes: Long = 0,
    val totalBytes: Long = 0,
    val error: String? = null,
    val offline: Boolean = false,
    /** Non-blocking warning, e.g. GitHub could not be reached on this launch. */
    val notice: String? = null,
) {
    val progress: Float
        get() = if (totalBytes > 0) (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
}
