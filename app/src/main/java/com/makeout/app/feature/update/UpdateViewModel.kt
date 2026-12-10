package com.makeout.app.feature.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.makeout.app.core.update.UpdateCheck
import com.makeout.app.core.update.UpdateManager
import com.makeout.app.core.update.UpdatePhase
import com.makeout.app.core.update.UpdateUiState
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class UpdateViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val updateManager: UpdateManager,
) : ViewModel() {

    private val _state = MutableStateFlow(
        UpdateUiState(
            phase = if (updateManager.isConfigured) UpdatePhase.CHECKING else UpdatePhase.ALLOWED,
            installedVersionName = updateManager.installedVersionName(),
            installedVersionCode = updateManager.installedVersionCode(),
        ),
    )
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    private var downloading = false

    init {
        if (updateManager.isConfigured) check() else refreshInstalled()
    }

    fun check() {
        if (!updateManager.isConfigured) {
            refreshInstalled()
            return
        }
        viewModelScope.launch {
            _state.update {
                it.copy(
                    phase = UpdatePhase.CHECKING,
                    error = null,
                    notice = null,
                    installedVersionName = updateManager.installedVersionName(),
                    installedVersionCode = updateManager.installedVersionCode(),
                )
            }
            when (val result = updateManager.check()) {
                is UpdateCheck.Required -> _state.update {
                    it.copy(phase = UpdatePhase.REQUIRED, info = result.info, error = null)
                }
                is UpdateCheck.Allowed -> _state.update {
                    it.copy(
                        phase = UpdatePhase.ALLOWED,
                        info = result.optional,
                        error = null,
                    )
                }
                is UpdateCheck.Unverified -> {
                    // Cached policy wins. With no cache at all, a first launch
                    // must not be locked out by a network failure.
                    if (result.cachedMin > 0 && _state.value.installedVersionCode < result.cachedMin) {
                        _state.update {
                            it.copy(phase = UpdatePhase.REQUIRED, error = result.reason)
                        }
                    } else {
                        _state.update {
                            it.copy(
                                phase = UpdatePhase.ALLOWED,
                                notice = "${result.reason} Your installed version can continue.",
                            )
                        }
                    }
                }
                UpdateCheck.Disabled -> _state.update { it.copy(phase = UpdatePhase.ALLOWED) }
            }
        }
    }

    /** Downloads, verifies and then opens Android's installer. */
    fun startUpdate() {
        val info = _state.value.info ?: run {
            check()
            return
        }
        if (downloading) return
        downloading = true
        viewModelScope.launch {
            _state.update {
                it.copy(
                    phase = UpdatePhase.DOWNLOADING,
                    downloadedBytes = 0,
                    totalBytes = info.apkSize,
                    error = null,
                )
            }
            try {
                val file = updateManager.download(info) { received, total ->
                    _state.update { it.copy(downloadedBytes = received, totalBytes = total) }
                }
                _state.update { it.copy(phase = UpdatePhase.VERIFYING) }
                updateManager.verify(info, file)

                if (!updateManager.canRequestInstall()) {
                    _state.update {
                        it.copy(
                            phase = UpdatePhase.REQUIRED,
                            error = "Allow MakeOut to install updates, then try again.",
                        )
                    }
                    downloadPermissionSettings()
                    return@launch
                }

                _state.update { it.copy(phase = UpdatePhase.INSTALLING) }
                updateManager.install(file)
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        phase = if (it.info == null) UpdatePhase.CHECKING else UpdatePhase.REQUIRED,
                        error = e.message ?: "The update failed.",
                    )
                }
            } finally {
                downloading = false
            }
        }
    }

    /** Called on every resume: re-reads the installed version after installation. */
    fun refreshInstalled() {
        val installedCode = updateManager.installedVersionCode()
        val installedName = updateManager.installedVersionName()
        val current = _state.value
        val required = current.info
        _state.update {
            it.copy(
                installedVersionCode = installedCode,
                installedVersionName = installedName,
            )
        }

        if (required != null && installedCode >= required.versionCode) {
            updateManager.clearDownloaded(required.versionCode)
            _state.update { it.copy(phase = UpdatePhase.ALLOWED, error = null) }
            return
        }
        if (current.phase == UpdatePhase.INSTALLING) {
            // The member returned without completing the install.
            _state.update {
                it.copy(phase = UpdatePhase.REQUIRED, error = "Installation was not completed. Try again.")
            }
        }
    }

    fun dismissNotice() = _state.update { it.copy(notice = null) }

    fun openInstallPermissionSettings() = downloadPermissionSettings()

    private fun downloadPermissionSettings() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O) return
        runCatching {
            context.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}"),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}
