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
import com.example.security.AppUpdateChecker
import com.example.security.AppUpdateInfo
import com.example.security.CryptoAuthEngine
import com.example.security.DeviceSecurityMonitor
import com.example.security.DeviceSecurityState
import com.example.security.SirenAlarmController
import kotlinx.coroutines.Job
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
    LOCKDOWN_UNLOCK,
    CLEAR_VIOLATION_LOGS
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
    val updateInfo: AppUpdateInfo = AppUpdateInfo(),
    val isCheckingUpdate: Boolean = false,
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
    val showClearLogsAuthDialog: Boolean = false,
    val clearLogsAuthError: String? = null,
    val blockedUrlBanner: String? = null,
    val statusMessage: String? = null
)

interface ExamHostBridge {
    fun requestStartLockTask()
    fun requestStopLockTask()
    fun updateSecureWindowFlags(secure: Boolean, immersive: Boolean)
    fun cancelAutofill()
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
    private var nativePickerGraceUntilMs: Long = 0L
    private var wasPinnedInCurrentSession: Boolean = false
    private var lastViolationRecordedMs: Long = 0L
    private var initialAutoUpdateChecked: Boolean = false
    private var windowCurrentlyHasFocus: Boolean = true
    private var pendingFocusLossJob: Job? = null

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
                val cfg = snap.config
                val secret = cfg?.sharedSecretKey ?: ExamConfigEntity.DEFAULT_SHARED_SECRET
                val localUpdateInfo = if (cfg != null) {
                    _uiState.value.updateInfo.copy(
                        latestVersionCode = maxOf(
                            _uiState.value.updateInfo.latestVersionCode,
                            cfg.latestKnownVersionCode
                        ),
                        latestVersionName = cfg.latestKnownVersionName,
                        downloadUrl = cfg.updateDownloadUrl,
                        releaseNotes = cfg.updateReleaseNotes,
                        isMandatory = cfg.forceUpdateRequired
                    )
                } else {
                    _uiState.value.updateInfo
                }

                _uiState.update { current ->
                    current.copy(
                        isReady = cfg != null && snap.activeProfile != null,
                        config = cfg,
                        profiles = snap.profiles,
                        activeProfile = snap.activeProfile ?: snap.profiles.firstOrNull(),
                        sessions = snap.sessions,
                        violations = snap.violations,
                        dynamicPin = CryptoAuthEngine.currentDynamicPin(secret),
                        updateInfo = localUpdateInfo
                    )
                }

                if (cfg != null && !initialAutoUpdateChecked) {
                    initialAutoUpdateChecked = true
                    if (cfg.autoCheckUpdateOnStart) {
                        checkForAppUpdate(manual = false)
                    }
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

    fun checkForAppUpdate(manual: Boolean = true) {
        val cfg = _uiState.value.config ?: return
        if (_uiState.value.isCheckingUpdate) return

        viewModelScope.launch {
            _uiState.update { it.copy(isCheckingUpdate = true) }
            val result = AppUpdateChecker.fetchRemoteUpdateManifest(
                manifestUrl = cfg.updateManifestUrl,
                fallbackVersionCode = cfg.latestKnownVersionCode,
                fallbackVersionName = cfg.latestKnownVersionName,
                fallbackDownloadUrl = cfg.updateDownloadUrl,
                fallbackNotes = cfg.updateReleaseNotes,
                fallbackMandatory = cfg.forceUpdateRequired
            )
            if (result.latestVersionCode > cfg.latestKnownVersionCode) {
                repository.saveConfig(
                    cfg.copy(
                        latestKnownVersionCode = result.latestVersionCode,
                        latestKnownVersionName = result.latestVersionName,
                        updateDownloadUrl = result.downloadUrl.ifBlank { cfg.updateDownloadUrl },
                        updateReleaseNotes = result.releaseNotes.ifBlank { cfg.updateReleaseNotes },
                        forceUpdateRequired = result.isMandatory
                    )
                )
            }
            _uiState.update {
                it.copy(
                    isCheckingUpdate = false,
                    updateInfo = result,
                    statusMessage = when {
                        !manual -> it.statusMessage
                        result.isUpdateAvailable ->
                            "Pembaruan LFC Exam v${result.latestVersionName} tersedia untuk diunduh."
                        result.checkError != null && cfg.updateManifestUrl.isNotBlank() ->
                            result.checkError
                        else -> "Aplikasi LFC Exam sudah menggunakan versi terbaru (v${result.currentVersionName})."
                    }
                )
            }
        }
    }

    fun suppressFocusCheckTemporarily(durationMs: Long = 4000L) {
        suppressFocusViolationUntilMs = maxOf(
            suppressFocusViolationUntilMs,
            System.currentTimeMillis() + durationMs
        )
        pendingFocusLossJob?.cancel()
        pendingFocusLossJob = null
    }

    fun onNativeWebPickerOpened() {
        if (_uiState.value.screen != AppScreen.EXAM) return
        // Allow native Android <select> or date picker dialog from Moodle quiz without false alarm
        nativePickerGraceUntilMs = System.currentTimeMillis() + NATIVE_PICKER_GRACE_MS
        pendingFocusLossJob?.cancel()
        pendingFocusLossJob = null
    }

    fun onWebFormSubmitted() {
        if (_uiState.value.screen != AppScreen.EXAM) return
        // Immediately cancel any Android Autofill / Save Password prompt triggered by Moodle login submit
        hostBridge?.cancelAutofill()
        suppressFocusCheckTemporarily(FORM_SUBMIT_AUTOFILL_SHIELD_MS)
    }

    fun startExam() {
        val state = _uiState.value
        val config = state.config ?: return
        val profile = state.activeProfile ?: return

        if (state.updateInfo.isExamBlockedByMandatoryUpdate) {
            showStatus("Wajib memperbarui aplikasi LFC Exam ke versi terbaru sebelum memulai ujian.")
            return
        }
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
        nativePickerGraceUntilMs = 0L
        pendingFocusLossJob?.cancel()
        pendingFocusLossJob = null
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
        windowCurrentlyHasFocus = hasFocus
        if (hasFocus) {
            // Focus returned cleanly: cancel any pending debounce timer and clear picker grace
            pendingFocusLossJob?.cancel()
            pendingFocusLossJob = null
            nativePickerGraceUntilMs = 0L
            return
        }

        val state = _uiState.value
        if (state.screen != AppScreen.EXAM) return
        val now = System.currentTimeMillis()
        if (now < suppressFocusViolationUntilMs) return
        if (now < pinningGraceUntilMs) return
        if (now < nativePickerGraceUntilMs) return
        if (state.config?.detectFocusLoss != true) return
        if (state.lockdown.isActive && state.lockdown.proctorVerified) return

        // 2-second debounce for window focus loss to ignore brief OS/IME/Autofill blips
        // while still catching persistent floating apps and notification shade pulls
        pendingFocusLossJob?.cancel()
        pendingFocusLossJob = viewModelScope.launch {
            delay(FOCUS_LOSS_DEBOUNCE_MS)
            val latest = _uiState.value
            val checkTime = System.currentTimeMillis()
            if (!windowCurrentlyHasFocus &&
                latest.screen == AppScreen.EXAM &&
                latest.config?.detectFocusLoss == true &&
                checkTime >= suppressFocusViolationUntilMs &&
                checkTime >= pinningGraceUntilMs &&
                checkTime >= nativePickerGraceUntilMs &&
                !(latest.lockdown.isActive && latest.lockdown.proctorVerified)
            ) {
                triggerViolation(
                    type = ViolationType.FOCUS_LOST_OVERLAY,
                    detail = "Fokus layar hilang menetap (> 2 detik). Terdeteksi aplikasi mengambang (floating app), panel notifikasi, atau overlay lain."
                )
            }
        }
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

        pendingFocusLossJob?.cancel()
        pendingFocusLossJob = null
        sirenController.startSiren()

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
        viewModelScope.launch {
            if (repository.verifyProctorExitOrMasterPin(pin)) {
                finishExamAndReturnToLobby(ExamSessionEntity.EXIT_PROCTOR_PIN)
            } else {
                _uiState.update {
                    it.copy(proctorExitError = "PIN pengawas salah atau sudah kedaluwarsa.")
                }
            }
        }
    }

    // --- Lockdown Unlock Verification ---
    fun verifyProctorPinForLockdown(pin: String) {
        viewModelScope.launch {
            if (repository.verifyProctorExitOrMasterPin(pin)) {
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
                            authError = "PIN pengawas salah atau sudah kedaluwarsa."
                        )
                    )
                }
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
        pendingFocusLossJob?.cancel()
        pendingFocusLossJob = null
        nativePickerGraceUntilMs = 0L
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
        if (mode != QrScannerMode.CONFIG_IMPORT && mode != QrScannerMode.CLEAR_VIOLATION_LOGS) {
            suppressFocusCheckTemporarily(5000L)
        }
        _uiState.update {
            it.copy(
                qrScannerMode = mode,
                showProctorExitDialog = false,
                showClearLogsAuthDialog = false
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
                            statusMessage = "QR tidak dikenali sebagai konfigurasi LFC Exam atau tautan ujian."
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
                viewModelScope.launch {
                    if (CryptoAuthEngine.verifyExitQrPayload(rawContent, secret) ||
                        repository.verifyAdminPin(rawContent)
                    ) {
                        finishExamAndReturnToLobby(ExamSessionEntity.EXIT_PROCTOR_QR)
                    } else {
                        _uiState.update {
                            it.copy(
                                qrScannerMode = null,
                                showProctorExitDialog = true,
                                proctorExitError = "QR Keluar pengawas tidak cocok atau sudah kedaluwarsa."
                            )
                        }
                    }
                }
            }

            QrScannerMode.LOCKDOWN_UNLOCK -> {
                viewModelScope.launch {
                    if (CryptoAuthEngine.verifyExitQrPayload(rawContent, secret) ||
                        repository.verifyAdminPin(rawContent)
                    ) {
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

            QrScannerMode.CLEAR_VIOLATION_LOGS -> {
                viewModelScope.launch {
                    if (CryptoAuthEngine.verifyExitQrPayload(rawContent, secret) ||
                        repository.verifyProctorExitOrMasterPin(rawContent)
                    ) {
                        repository.clearAllAuditData()
                        _uiState.update {
                            it.copy(
                                qrScannerMode = null,
                                showClearLogsAuthDialog = false,
                                clearLogsAuthError = null,
                                statusMessage = "Log pelanggaran berhasil dihapus dengan otorisasi QR Pengawas."
                            )
                        }
                    } else {
                        _uiState.update {
                            it.copy(
                                qrScannerMode = null,
                                showClearLogsAuthDialog = true,
                                clearLogsAuthError = "QR Pengawas tidak valid atau sudah kedaluwarsa."
                            )
                        }
                    }
                }
            }
        }
    }

    // --- Front-Page (Lobby) Violation Log Deletion with Proctor Auth ---
    fun openClearLogsAuthDialog() {
        _uiState.update {
            it.copy(
                showClearLogsAuthDialog = true,
                clearLogsAuthError = null
            )
        }
    }

    fun dismissClearLogsAuthDialog() {
        _uiState.update {
            it.copy(
                showClearLogsAuthDialog = false,
                clearLogsAuthError = null
            )
        }
    }

    fun submitClearLogsWithProctorCode(pin: String) {
        viewModelScope.launch {
            val valid = repository.verifyProctorExitOrMasterPin(pin.trim())
            if (valid) {
                repository.clearAllAuditData()
                _uiState.update {
                    it.copy(
                        showClearLogsAuthDialog = false,
                        clearLogsAuthError = null,
                        statusMessage = "Log pelanggaran berhasil dihapus dengan kode pengawas."
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        clearLogsAuthError = "Kode pengawas salah atau sudah kedaluwarsa."
                    )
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
                    it.copy(adminLoginError = "PIN Pengawas yang dimasukkan salah.")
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

    // CRUD: Security & Auto-Update Configuration
    fun updateSecurityConfig(transform: (ExamConfigEntity) -> ExamConfigEntity) {
        val current = _uiState.value.config ?: return
        viewModelScope.launch {
            repository.saveConfig(transform(current))
        }
    }

    fun saveUpdatePolicy(
        manifestUrl: String,
        downloadUrl: String,
        minVersionCode: Int,
        minVersionName: String,
        releaseNotes: String,
        mandatory: Boolean
    ) {
        val current = _uiState.value.config ?: return
        viewModelScope.launch {
            repository.saveConfig(
                current.copy(
                    updateManifestUrl = manifestUrl.trim(),
                    updateDownloadUrl = ExamRepository.normalizeUrl(downloadUrl),
                    latestKnownVersionCode = minVersionCode.coerceAtLeast(1),
                    latestKnownVersionName = minVersionName.trim().ifBlank { "1.$minVersionCode" },
                    updateReleaseNotes = releaseNotes.trim().ifBlank {
                        "Perbaikan performa dan keamanan LFC Exam."
                    },
                    forceUpdateRequired = mandatory
                )
            )
            showStatus("Pengaturan Auto-Update berhasil disimpan.")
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
            showStatus("PIN Pengawas minimal 4 karakter/digit.")
            return
        }
        viewModelScope.launch {
            repository.updateAdminPin(cleaned)
            showStatus("PIN Pengawas berhasil diperbarui.")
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

    companion object {
        private const val FOCUS_LOSS_DEBOUNCE_MS = 2000L
        private const val NATIVE_PICKER_GRACE_MS = 12_000L
        private const val FORM_SUBMIT_AUTOFILL_SHIELD_MS = 3500L
    }
}
