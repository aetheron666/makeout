package com.makeout.app.core.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import com.makeout.app.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * GitHub Releases update policy.
 *
 * The app never holds a GitHub token. It reads the public release API for the
 * owner/repository configured at build time, then a small `makeout-update.json`
 * asset. The APK URL always comes from the release's own asset list, so the
 * manifest cannot redirect the download to another host.
 *
 * The last verified minimum version is cached locally. If GitHub is temporarily
 * unreachable the cached policy is used, and a first run with no cache is
 * allowed to continue rather than locking every member out. The UI still shows
 * the retry state, so the failure is never silent.
 */
@Singleton
class UpdateManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val json: Json,
    okHttpClient: OkHttpClient,
) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val http = okHttpClient.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
    private val downloadHttp = okHttpClient.newBuilder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.MINUTES)
        .writeTimeout(5, TimeUnit.MINUTES)
        .build()

    val isConfigured: Boolean
        get() = BuildConfig.UPDATE_ENABLED &&
            BuildConfig.UPDATE_REPO_OWNER.isNotBlank() &&
            BuildConfig.UPDATE_REPO_NAME.isNotBlank()

    fun installedVersionName(): String = try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    } catch (_: Exception) {
        ""
    }

    @Suppress("DEPRECATION")
    fun installedVersionCode(): Int = try {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode.toInt()
        else info.versionCode
    } catch (_: Exception) {
        0
    }

    /** Returns the decision and caches a verified minimum version. */
    suspend fun check(): UpdateCheck = withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext UpdateCheck.Disabled

        val installed = installedVersionCode()
        val cachedMin = prefs.getInt(KEY_MIN_SUPPORTED, 0)

        val release = try {
            fetchRelease()
        } catch (e: Exception) {
            return@withContext unverified("Could not reach the update service.", cachedMin, installed)
        } ?: return@withContext unverified("No published release was found.", cachedMin, installed)

        if (release.draft || release.prerelease) {
            return@withContext unverified("No stable release is published.", cachedMin, installed)
        }

        val manifestAsset = release.assets.firstOrNull { it.name == MANIFEST_ASSET }
            ?: return@withContext unverified("The release has no update manifest.", cachedMin, installed)

        val manifest = try {
            json.decodeFromString(ReleaseManifest.serializer(), downloadText(manifestAsset.downloadUrl))
        } catch (e: Exception) {
            return@withContext unverified("The update manifest is not valid.", cachedMin, installed)
        }

        if (manifest.versionCode <= 0 || manifest.sha256.isBlank()) {
            return@withContext unverified("The update manifest is incomplete.", cachedMin, installed)
        }

        val apkAsset = release.assets.firstOrNull { it.name == manifest.apkAsset }
            ?: release.assets.firstOrNull { it.name.endsWith(".apk", ignoreCase = true) }
            ?: return@withContext unverified("The release has no APK.", cachedMin, installed)

        if (!isTrustedGithubUrl(apkAsset.downloadUrl)) {
            return@withContext unverified("The APK is not hosted on the configured repository.", cachedMin, installed)
        }

        val info = UpdateInfo(
            versionName = manifest.versionName.ifBlank { release.tagName },
            versionCode = manifest.versionCode,
            minSupportedVersionCode = manifest.minSupportedVersionCode,
            forceUpdate = manifest.forceUpdate,
            releaseNotes = manifest.releaseNotes,
            apkUrl = apkAsset.downloadUrl,
            apkSize = apkAsset.size,
            sha256 = manifest.sha256.lowercase(),
            signingCertificateSha256 = manifest.signingCertificateSha256?.lowercase()?.takeIf { it.isNotBlank() },
        )

        // Cache only a policy that parsed correctly.
        if (manifest.minSupportedVersionCode > 0) {
            prefs.edit().putInt(KEY_MIN_SUPPORTED, manifest.minSupportedVersionCode).apply()
        }

        val required = (info.minSupportedVersionCode > 0 && installed < info.minSupportedVersionCode) ||
            (info.forceUpdate && installed < info.versionCode)

        when {
            required -> UpdateCheck.Required(info)
            info.versionCode > installed -> UpdateCheck.Allowed(latest = info, optional = info)
            else -> UpdateCheck.Allowed(latest = info)
        }
    }

    /** Cached-only decision, used after a process restart with no network. */
    fun cachedDecision(): UpdateCheck {
        if (!isConfigured) return UpdateCheck.Disabled
        val installed = installedVersionCode()
        val cachedMin = prefs.getInt(KEY_MIN_SUPPORTED, 0)
        return if (cachedMin > 0 && installed < cachedMin) {
            UpdateCheck.Required(null)
        } else {
            UpdateCheck.Allowed()
        }
    }

    private fun unverified(reason: String, cachedMin: Int, installed: Int): UpdateCheck =
        if (cachedMin > 0 && installed < cachedMin) UpdateCheck.Required(null)
        else UpdateCheck.Unverified(reason, cachedMin)

    private fun fetchRelease(): GithubRelease? {
        val url = "https://api.github.com/repos/${BuildConfig.UPDATE_REPO_OWNER}/${BuildConfig.UPDATE_REPO_NAME}/releases/latest"
        val text = downloadText(url)
        return json.decodeFromString(GithubRelease.serializer(), text)
    }

    private fun downloadText(url: String): String {
        require(isTrustedGithubUrl(url) || url.startsWith("https://api.github.com/"))
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "MakeOut-Android")
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IllegalStateException("HTTP ${response.code}")
            return response.body?.string() ?: throw IllegalStateException("Empty body")
        }
    }

    private fun isTrustedGithubUrl(url: String): Boolean =
        url.startsWith("https://github.com/${BuildConfig.UPDATE_REPO_OWNER}/${BuildConfig.UPDATE_REPO_NAME}/releases/download/") ||
            url.startsWith("https://objects.githubusercontent.com/")

    /**
     * Downloads to the updater's private cache, reporting bytes as they arrive.
     * The caller must call [verify] before installation.
     */
    suspend fun download(info: UpdateInfo, onProgress: (Long, Long) -> Unit): File =
        withContext(Dispatchers.IO) {
            require(isTrustedGithubUrl(info.apkUrl))
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            val target = File(dir, "MakeOut-${info.versionCode}.apk")
            if (target.exists()) target.delete()

            val request = Request.Builder()
                .url(info.apkUrl)
                .header("Accept", "application/vnd.android.package-archive")
                .header("User-Agent", "MakeOut-Android")
                .build()

            downloadHttp.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IllegalStateException("Download failed (HTTP ${response.code})")
                val body = response.body ?: throw IllegalStateException("Download returned no data")
                val total = body.contentLength().takeIf { it > 0 } ?: info.apkSize
                var received = 0L
                body.byteStream().use { input ->
                    target.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            received += read
                            onProgress(received, total)
                        }
                    }
                }
                if (info.apkSize > 0 && target.length() != info.apkSize) {
                    target.delete()
                    throw IllegalStateException("Downloaded file size does not match the release.")
                }
            }
            target
        }

    /**
     * SHA-256 plus signing identity. Throws on any mismatch; a rejected APK is
     * deleted and never handed to the installer.
     */
    fun verify(info: UpdateInfo, file: File) {
        if (!file.exists()) throw IllegalStateException("The update file is missing.")
        val digest = MessageDigest.getInstance("SHA-256").apply {
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    update(buffer, 0, read)
                }
            }
        }.digest().joinToString("") { "%02x".format(it) }

        if (!digest.equals(info.sha256, ignoreCase = true)) {
            file.delete()
            throw IllegalStateException("Checksum mismatch. The update was rejected.")
        }

        verifySigningIdentity(info, file)
    }

    @Suppress("DEPRECATION")
    private fun verifySigningIdentity(info: UpdateInfo, file: File) {
        val flags = PackageManager.GET_SIGNING_CERTIFICATES
        val archive = context.packageManager.getPackageArchiveInfo(file.absolutePath, flags)
            ?: throw IllegalStateException("The update package could not be read.").also { file.delete() }

        if (archive.packageName != BuildConfig.APPLICATION_ID) {
            file.delete()
            throw IllegalStateException("The update is for a different application.")
        }

        val expected = info.signingCertificateSha256 ?: return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            throw IllegalStateException("This device cannot verify the update signature.").also { file.delete() }
        }
        val signers = archive.signingInfo?.apkContentsSigners.orEmpty()
        val actual = signers.map { signer ->
            MessageDigest.getInstance("SHA-256").digest(signer.toByteArray())
                .joinToString("") { "%02x".format(it) }
        }
        if (actual.none { it.equals(expected, ignoreCase = true) }) {
            file.delete()
            throw IllegalStateException("The update is not signed by MakeOut's release key.")
        }
    }

    /** Opens Android's package installer for a verified file. */
    fun install(file: File) {
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${BuildConfig.APPLICATION_ID}.fileprovider",
            file,
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun canRequestInstall(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            context.packageManager.canRequestPackageInstalls()

    fun clearDownloaded(versionCode: Int) {
        File(context.cacheDir, "updates/MakeOut-$versionCode.apk").delete()
    }

    private companion object {
        const val PREFS = "makeout_update"
        const val KEY_MIN_SUPPORTED = "min_supported_version_code"
        const val MANIFEST_ASSET = "makeout-update.json"
    }
}
