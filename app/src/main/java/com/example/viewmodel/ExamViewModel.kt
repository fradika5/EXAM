package com.example.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.ExamConfigEntity
import com.example.data.ExamProfileEntity
import com.example.data.ExamRepository
import com.example.data.ExamSessionEntity
import com.example.data.ViolationLogEntity
import com.example.data.ViolationType
import com.example.security.CryptoAuthEngine
import com.example.security.DeviceSecurityMonitor
import com.example.security.DeviceSecurityState
import com.example.security.SirenAlarmController
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AppScreen {
    LOBBY,
    EXAM,
    PROCTOR_HUB
}

enum class QrScannerMode {
    CONFIG_IMPORT,
    PROCTOR_EXIT,
    LOCKDOWN_UNLOCK
}

data class LockdownState(
    val isActive: Boolean = false,
    val violationType: String = "",
    val violationDetail: String = "",
    val timestamp: Long = 0L,
    val sessionWasReset: Boolean = false,
    val proctorVerified: Boolean = false,
    val authError: String? = null
)

data class ExamUiState(
    val isReady: Boolean = false,
    val screen: AppScreen = AppScreen.LOBBY,
    val config: ExamConfigEntity? = null,
    val profiles: List<ExamProfileEntity> = emptyList(),
    val activeProfile: ExamProfileEntity? = null,
    val sessions: List<ExamSessionEntity> = emptyList(),
    val violations: List<ViolationLogEntity> = emptyList(),
    val deviceState: DeviceSecurityState = DeviceSecurityState(),
    val dynamicPin: CryptoAuthEngine.DynamicPinSnapshot = CryptoAuthEngine.currentDynamicPin(
        ExamConfigEntity.DEFAULT_SHARED_SECRET
    ),
    val activeSessionId: Long = 0L,
    val resolvedHost: String = "",
    val sessionViolationCount: Int = 0,
    val webViewResetCounter: Int = 0,
    val lockdown: LockdownState = LockdownState(),
    val showProctorExitDialog: Boolean = false,
    val proctorExitError: String? = null,
    val qrScannerMode: QrScannerMode? = null,
    val showAdminLoginDialog: Boolean = false,
    val adminLoginError: String? = null,
    val blockedUrlBanner: String? = null,
    val statusMessage: String? = null
)

interface ExamHostBridge {
    fun requestStartLockTask()
    fun requestStopLockTask()
    fun updateSecureWindowFlags(secure: Boolean, immersive: Boolean)
}

class ExamViewModel(
    private val repository: ExamRepository,
    private val deviceMonitor: DeviceSecurityMonitor,
    private val sirenController: SirenAlarmController
) : ViewModel() {

    private val _uiState = MutableStateFlow(ExamUiState())
    val uiState: StateFlow<ExamUiState> = _uiState.asStateFlow()

    var hostBridge: ExamHostBridge? = null

    private var pinningGraceUntilMs: Long = 0L
    private var suppressFocusViolationUntilMs: Long = 0L
    private var wasPinnedInCurrentSession: Boolean = false
    private var lastViolationRecordedMs: Long = 0L

    init {
        viewModelScope.launch {
            repository.ensureDefaultsInitialized()
        }

        viewModelScope.launch {
            combine(
                repository.configFlow,
                repository.profilesFlow,
                repository.activeProfileFlow,
                repository.sessionsFlow,
                repository.violationsFlow
            ) { config, profiles, activeProfile, sessions, violations ->
                DataSnapshot(config, profiles, activeProfile, sessions, violations)
            }.collect { snap ->
                val secret = snap.config?.sharedSecretKey ?: ExamConfigEntity.DEFAULT_SHARED_SECRET
                _uiState.update { current ->
                    current.copy(
                        isReady = snap.config != null && snap.activeProfile != null,
                        config = snap.config,
                        profiles = snap.profiles,
                        activeProfile = snap.activeProfile ?: snap.profiles.firstOrNull(),
                        sessions = snap.sessions,
                        violations = snap.violations,
                        dynamicPin = CryptoAuthEngine.currentDynamicPin(secret)
                    )
                }
            }
        }

        viewModelScope.launch {
            deviceMonitor.state.collect { devState ->
                _uiState.update { it.copy(deviceState = devState) }
            }
        }

        // 1-second heartbeat for live TOTP PIN countdown + LockTask unpinning watchdog
        viewModelScope.launch {
            while (true) {
                delay(1000L)
                val state = _uiState.value
                val secret = state.config?.sharedSecretKey ?: ExamConfigEntity.DEFAULT_SHARED_SECRET
                _uiState.update {
                    it.copy(dynamicPin = CryptoAuthEngine.currentDynamicPin(secret))
                }

                if (state.screen == AppScreen.EXAM && state.config?.requireScreenPinning == true) {
                    val pinnedNow = deviceMonitor.checkScreenPinned()
                    if (pinnedNow) {
                        wasPinnedInCurrentSession = true
                    } else if (wasPinnedInCurrentSession &&
                        System.currentTimeMillis() > pinningGraceUntilMs &&
                        !state.lockdown.isActive
                    ) {
                        triggerViolation(
                            type = ViolationType.UNPINNED_SCREEN,
                            detail = "Siswa melepas kunci layar (Screen Pinning) saat ujian berlangsung."
                        )
                    }
                }
            }
        }
    }

    fun suppressFocusCheckTemporarily(durationMs: Long = 4000L) {
        suppressFocusViolationUntilMs = System.currentTimeMillis() + durationMs
    }

    fun startExam() {
        val state = _uiState.value
        val config = state.config ?: return
        val profile = state.activeProfile ?: return

        if (!state.deviceState.isOnline) {
            showStatus("Tidak ada koneksi internet. Sambungkan Wi-Fi atau data seluler terlebih dahulu.")
            return
        }
        if (config.detectAudioDevices && state.deviceState.hasForbiddenAudioDevice) {
            showStatus("Lepaskan headset atau perangkat audio Bluetooth sebelum memulai ujian.")
            return
        }
        if (state.deviceState.isInMultiWindow) {
            showStatus("Keluar dari mode Split-Screen sebelum memulai ujian.")
            return
        }

        if (config.blockCopyPaste) {
            deviceMonitor.clearClipboard()
        }
        if (config.enableDnd && state.deviceState.isDndPermissionGranted) {
            deviceMonitor.enableExamDnd()
        }

        wasPinnedInCurrentSession = false
        pinningGraceUntilMs = System.currentTimeMillis() + 5000L
        suppressFocusViolationUntilMs = System.currentTimeMillis() + 5000L

        viewModelScope.launch {
            val sessionId = repository.startSession(profile.name, profile.examUrl)
            _uiState.update {
                it.copy(
                    screen = AppScreen.EXAM,
                    activeSessionId = sessionId,
                    resolvedHost = "",
                    sessionViolationCount = 0,
                    lockdown = LockdownState(),
                    showProctorExitDialog = false,
                    proctorExitError = null,
                    blockedUrlBanner = null
                )
            }
            hostBridge?.updateSecureWindowFlags(
                secure = config.blockScreenshots,
                immersive = true
            )
            if (config.requireScreenPinning) {
                hostBridge?.requestStartLockTask()
            }
        }
    }

    fun onResolvedMoodleHost(host: String) {
        val sessionId = _uiState.value.activeSessionId
        _uiState.update { it.copy(resolvedHost = host) }
        if (sessionId > 0L) {
            viewModelScope.launch {
                repository.updateSessionResolvedHost(sessionId, host)
            }
        }
    }

    fun onBlockedDomainAttempt(url: String, reason: String) {
        _uiState.update { it.copy(blockedUrlBanner = reason) }
        val sessionId = _uiState.value.activeSessionId
        viewModelScope.launch {
            repository.recordViolation(
                sessionId = sessionId,
                type = ViolationType.BLOCKED_DOMAIN,
                detail = "$reason ($url)",
                sessionWasReset = false
            )
            delay(4000L)
            _uiState.update { current ->
                if (current.blockedUrlBanner == reason) current.copy(blockedUrlBanner = null) else current
            }
        }
    }

    fun onActivityUserLeaveHint() {
        val state = _uiState.value
        if (state.screen != AppScreen.EXAM) return
        if (System.currentTimeMillis() < suppressFocusViolationUntilMs) return
        if (state.config?.detectFocusLoss != true) return
        triggerViolation(
            type = ViolationType.APP_SWITCH,
            detail = "Siswa menekan tombol Home/Recents atau mencoba berpindah ke aplikasi lain."
        )
    }

    fun onActivityPaused() {
        val state = _uiState.value
        if (state.screen != AppScreen.EXAM) return
        if (System.currentTimeMillis() < suppressFocusViolationUntilMs) return
        if (state.config?.detectFocusLoss != true) return
        triggerViolation(
            type = ViolationType.FORCE_EXIT,
            detail = "Aplikasi keluar dari latar depan secara paksa saat sesi ujian berlangsung."
        )
    }

    fun onWindowFocusChanged(hasFocus: Boolean) {
        val state = _uiState.value
        if (hasFocus || state.screen != AppScreen.EXAM) return
        if (System.currentTimeMillis() < suppressFocusViolationUntilMs) return
        if (System.currentTimeMillis() < pinningGraceUntilMs) return
        if (state.config?.detectFocusLoss != true) return
        if (state.lockdown.isActive && state.lockdown.proctorVerified) return
        triggerViolation(
            type = ViolationType.FOCUS_LOST_OVERLAY,
            detail = "Terdeteksi aplikasi mengambang (floating app), panel notifikasi, atau hilangnya fokus layar."
        )
    }

    fun onMultiWindowDetected() {
        deviceMonitor.updateMultiWindowState(true)
        val state = _uiState.value
        if (state.screen != AppScreen.EXAM) return
        triggerViolation(
            type = ViolationType.SPLIT_SCREEN,
            detail = "Terdeteksi upaya membuka mode Split-Screen atau Multi-Window saat ujian."
        )
    }

    fun onAudioDeviceDetected(devices: List<String>) {
        val state = _uiState.value
        if (state.screen != AppScreen.EXAM) return
        if (state.config?.detectAudioDevices != true) return
        triggerViolation(
            type = ViolationType.AUDIO_DEVICE_CONNECTED,
            detail = "Perangkat audio terhubung saat ujian: ${devices.joinToString(", ")}."
        )
    }

    fun triggerViolation(type: String, detail: String) {
        val now = System.currentTimeMillis()
        val state = _uiState.value
        if (state.screen != AppScreen.EXAM) return

        // Always keep siren blasting loudly on repeated escape attempts
        sirenController.startSiren()

        // Debounce duplicate lifecycle callbacks firing within 1.5s of each other
        if (state.lockdown.isActive && (now - lastViolationRecordedMs) < 1500L) {
            return
        }
        lastViolationRecordedMs = now

        val shouldReset = state.config?.autoResetSessionOnViolation ?: true
        val sessionId = state.activeSessionId

        if (state.config?.blockCopyPaste == true) {
            deviceMonitor.clearClipboard()
        }

        _uiState.update { current ->
            current.copy(
                sessionViolationCount = current.sessionViolationCount + 1,
                webViewResetCounter = if (shouldReset) current.webViewResetCounter + 1 else current.webViewResetCounter,
                showProctorExitDialog = false,
                qrScannerMode = if (current.qrScannerMode == QrScannerMode.PROCTOR_EXIT) null else current.qrScannerMode,
                lockdown = LockdownState(
                    isActive = true,
                    violationType = type,
                    violationDetail = detail,
                    timestamp = now,
                    sessionWasReset = shouldReset,
                    proctorVerified = false,
                    authError = null
                )
            )
        }

        viewModelScope.launch {
            repository.recordViolation(
                sessionId = sessionId,
                type = type,
                detail = detail,
                sessionWasReset = shouldReset
            )
        }
    }

    // --- Voluntary Proctor Exit Dialog inside Exam ---
    fun openProctorExitDialog() {
        _uiState.update {
            it.copy(showProctorExitDialog = true, proctorExitError = null)
        }
    }

    fun dismissProctorExitDialog() {
        _uiState.update {
            it.copy(showProctorExitDialog = false, proctorExitError = null)
        }
    }

    fun verifyProctorPinForExit(pin: String) {
        val secret = _uiState.value.config?.sharedSecretKey ?: ExamConfigEntity.DEFAULT_SHARED_SECRET
        if (CryptoAuthEngine.verifyDynamicPin(pin, secret)) {
            finishExamAndReturnToLobby(ExamSessionEntity.EXIT_PROCTOR_PIN)
        } else {
            _uiState.update {
                it.copy(proctorExitError = "PIN dinamis pengawas salah atau sudah kedaluwarsa.")
            }
        }
    }

    // --- Lockdown Unlock Verification ---
    fun verifyProctorPinForLockdown(pin: String) {
        val secret = _uiState.value.config?.sharedSecretKey ?: ExamConfigEntity.DEFAULT_SHARED_SECRET
        if (CryptoAuthEngine.verifyDynamicPin(pin, secret)) {
            sirenController.stopSiren()
            _uiState.update {
                it.copy(
                    lockdown = it.lockdown.copy(
                        proctorVerified = true,
                        authError = null
                    )
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    lockdown = it.lockdown.copy(
                        authError = "PIN dinamis pengawas salah atau sudah kedaluwarsa."
                    )
                )
            }
        }
    }

    fun resumeExamAfterProctorUnlock() {
        val state = _uiState.value
        if (!state.lockdown.proctorVerified) return
        pinningGraceUntilMs = System.currentTimeMillis() + 4500L
        suppressFocusViolationUntilMs = System.currentTimeMillis() + 4500L
        _uiState.update {
            it.copy(
                lockdown = LockdownState(),
                webViewResetCounter = it.webViewResetCounter + 1
            )
        }
        if (state.config?.requireScreenPinning == true) {
            hostBridge?.requestStartLockTask()
        }
    }

    fun finishExamAfterProctorUnlock() {
        finishExamAndReturnToLobby(ExamSessionEntity.EXIT_PROCTOR_PIN)
    }

    private fun finishExamAndReturnToLobby(exitReason: String) {
        val sessionId = _uiState.value.activeSessionId
        sirenController.stopSiren()
        deviceMonitor.restorePreviousDnd()
        wasPinnedInCurrentSession = false
        hostBridge?.requestStopLockTask()
        hostBridge?.updateSecureWindowFlags(secure = false, immersive = false)

        viewModelScope.launch {
            repository.finishSession(sessionId, exitReason)
        }

        _uiState.update {
            it.copy(
                screen = AppScreen.LOBBY,
                activeSessionId = 0L,
                lockdown = LockdownState(),
                showProctorExitDialog = false,
                proctorExitError = null,
                qrScannerMode = null,
                blockedUrlBanner = null,
                statusMessage = "Sesi ujian diakhiri dengan otorisasi pengawas."
            )
        }
    }

    // --- Inline QR Scanner ---
    fun openQrScanner(mode: QrScannerMode) {
        if (mode != QrScannerMode.CONFIG_IMPORT) {
            suppressFocusCheckTemporarily(5000L)
        }
        _uiState.update {
            it.copy(
                qrScannerMode = mode,
                showProctorExitDialog = false
            )
        }
    }

    fun closeQrScanner() {
        _uiState.update { it.copy(qrScannerMode = null) }
    }

    fun onQrScanned(rawContent: String) {
        val mode = _uiState.value.qrScannerMode ?: return
        val secret = _uiState.value.config?.sharedSecretKey ?: ExamConfigEntity.DEFAULT_SHARED_SECRET

        when (mode) {
            QrScannerMode.CONFIG_IMPORT -> {
                val parsed = CryptoAuthEngine.parseConfigQrPayload(rawContent)
                if (parsed == null) {
                    _uiState.update {
                        it.copy(
                            qrScannerMode = null,
                            statusMessage = "QR tidak dikenali sebagai konfigurasi ExamGuard atau tautan ujian."
                        )
                    }
                    return
                }
                viewModelScope.launch {
                    repository.applyQrConfiguration(parsed)
                    _uiState.update {
                        it.copy(
                            qrScannerMode = null,
                            statusMessage = "Konfigurasi ujian diperbarui: ${parsed.profileName} (${parsed.examUrl})"
                        )
                    }
                }
            }

            QrScannerMode.PROCTOR_EXIT -> {
                if (CryptoAuthEngine.verifyExitQrPayload(rawContent, secret)) {
                    finishExamAndReturnToLobby(ExamSessionEntity.EXIT_PROCTOR_QR)
                } else {
                    _uiState.update {
                        it.copy(
                            qrScannerMode = null,
                            showProctorExitDialog = true,
                            proctorExitError = "QR Keluar pengawas tidak cocok dengan Secret Key perangkat ini atau sudah kedaluwarsa."
                        )
                    }
                }
            }

            QrScannerMode.LOCKDOWN_UNLOCK -> {
                if (CryptoAuthEngine.verifyExitQrPayload(rawContent, secret)) {
                    sirenController.stopSiren()
                    _uiState.update {
                        it.copy(
                            qrScannerMode = null,
                            lockdown = it.lockdown.copy(
                                proctorVerified = true,
                                authError = null
                            )
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            qrScannerMode = null,
                            lockdown = it.lockdown.copy(
                                authError = "QR Pengawas tidak valid atau kedaluwarsa."
                            )
                        )
                    }
                }
            }
        }
    }

    // --- Admin / Proctor Hub Authentication & CRUD ---
    fun openAdminLoginDialog() {
        _uiState.update { it.copy(showAdminLoginDialog = true, adminLoginError = null) }
    }

    fun dismissAdminLoginDialog() {
        _uiState.update { it.copy(showAdminLoginDialog = false, adminLoginError = null) }
    }

    fun submitAdminLogin(pin: String) {
        viewModelScope.launch {
            val valid = repository.verifyAdminPin(pin.trim())
            if (valid) {
                _uiState.update {
                    it.copy(
                        showAdminLoginDialog = false,
                        adminLoginError = null,
                        screen = AppScreen.PROCTOR_HUB
                    )
                }
            } else {
                _uiState.update {
                    it.copy(adminLoginError = "PIN Admin salah. Default awal adalah 123456.")
                }
            }
        }
    }

    fun exitProctorHub() {
        _uiState.update { it.copy(screen = AppScreen.LOBBY) }
    }

    // CRUD: Exam Profiles
    fun createExamProfile(name: String, url: String, allowedDomains: String) {
        viewModelScope.launch {
            repository.createProfile(name, url, allowedDomains, activateImmediately = true)
            showStatus("Profil ujian '$name' ditambahkan dan diaktifkan.")
        }
    }

    fun updateExamProfile(profile: ExamProfileEntity) {
        viewModelScope.launch {
            repository.updateProfile(profile)
            showStatus("Profil ujian '${profile.name}' diperbarui.")
        }
    }

    fun deleteExamProfile(profile: ExamProfileEntity) {
        viewModelScope.launch {
            repository.deleteProfile(profile)
            showStatus("Profil ujian dihapus.")
        }
    }

    fun selectActiveProfile(profileId: Long) {
        viewModelScope.launch {
            repository.setActiveProfile(profileId)
            showStatus("Profil ujian aktif diganti.")
        }
    }

    // CRUD: Security Configuration
    fun updateSecurityConfig(transform: (ExamConfigEntity) -> ExamConfigEntity) {
        val current = _uiState.value.config ?: return
        viewModelScope.launch {
            repository.saveConfig(transform(current))
        }
    }

    fun rotateSharedSecretKey() {
        val newSecret = CryptoAuthEngine.generateRandomSecretKey()
        updateSecurityConfig { it.copy(sharedSecretKey = newSecret) }
        showStatus("Secret Key TOTP diperbarui. Bagikan ulang via QR Konfigurasi ke perangkat siswa.")
    }

    fun updateSharedSecretKeyManual(newSecret: String) {
        val cleaned = newSecret.trim().uppercase()
        if (cleaned.length < 6) {
            showStatus("Secret Key minimal 6 karakter.")
            return
        }
        updateSecurityConfig { it.copy(sharedSecretKey = cleaned) }
        showStatus("Secret Key TOTP disimpan.")
    }

    fun changeAdminPin(newPin: String) {
        val cleaned = newPin.trim()
        if (cleaned.length < 4) {
            showStatus("PIN Admin minimal 4 karakter/digit.")
            return
        }
        viewModelScope.launch {
            repository.updateAdminPin(cleaned)
            showStatus("PIN Admin berhasil diperbarui.")
        }
    }

    // CRUD: Audit Logs
    fun deleteViolationLog(logId: Long) {
        viewModelScope.launch {
            repository.deleteViolationLog(logId)
            showStatus("Entri log pelanggaran dihapus.")
        }
    }

    fun clearAllAuditLogs() {
        viewModelScope.launch {
            repository.clearAllAuditData()
            showStatus("Seluruh riwayat sesi dan log pelanggaran telah dibersihkan.")
        }
    }

    fun showStatus(message: String) {
        _uiState.update { it.copy(statusMessage = message) }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    private data class DataSnapshot(
        val config: ExamConfigEntity?,
        val profiles: List<ExamProfileEntity>,
        val activeProfile: ExamProfileEntity?,
        val sessions: List<ExamSessionEntity>,
        val violations: List<ViolationLogEntity>
    )

    class Factory(
        private val repository: ExamRepository,
        private val deviceMonitor: DeviceSecurityMonitor,
        private val sirenController: SirenAlarmController
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ExamViewModel(repository, deviceMonitor, sirenController) as T
        }
    }
}
