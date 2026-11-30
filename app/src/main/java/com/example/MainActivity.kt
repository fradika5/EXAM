package com.example

import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.autofill.AutofillManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.ExamDatabase
import com.example.data.ExamRepository
import com.example.security.DeviceSecurityMonitor
import com.example.security.SirenAlarmController
import com.example.ui.ExamBrowserScreen
import com.example.ui.LobbyScreen
import com.example.ui.LockdownOverlay
import com.example.ui.ProctorAuthOverlay
import com.example.ui.ProctorHubScreen
import com.example.ui.QrScannerOverlay
import com.example.ui.theme.ExamGuardTheme
import com.example.viewmodel.AppScreen
import com.example.viewmodel.ExamHostBridge
import com.example.viewmodel.ExamViewModel
import com.example.viewmodel.QrScannerMode

class MainActivity : ComponentActivity(), ExamHostBridge {

    private lateinit var sirenController: SirenAlarmController
    private lateinit var deviceMonitor: DeviceSecurityMonitor
    private lateinit var viewModel: ExamViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        sirenController = SirenAlarmController(applicationContext)
        deviceMonitor = DeviceSecurityMonitor(
            context = applicationContext,
            onAudioDeviceConnected = { devices ->
                if (::viewModel.isInitialized) {
                    viewModel.onAudioDeviceDetected(devices)
                }
            }
        )

        val db = ExamDatabase.getInstance(applicationContext)
        val repository = ExamRepository(db.examDao())
        val factory = ExamViewModel.Factory(repository, deviceMonitor, sirenController)
        viewModel = ViewModelProvider(this, factory)[ExamViewModel::class.java]
        viewModel.hostBridge = this

        deviceMonitor.start()
        deviceMonitor.updateMultiWindowState(isInMultiWindowMode)

        setContent {
            ExamGuardTheme {
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()

                Box(modifier = Modifier.fillMaxSize()) {
                    when (uiState.screen) {
                        AppScreen.LOBBY -> {
                            LobbyScreen(
                                uiState = uiState,
                                onStartExam = viewModel::startExam,
                                onScanConfigQr = { viewModel.openQrScanner(QrScannerMode.CONFIG_IMPORT) },
                                onOpenAdminLogin = viewModel::openAdminLoginDialog,
                                onDismissAdminLogin = viewModel::dismissAdminLoginDialog,
                                onSubmitAdminLogin = viewModel::submitAdminLogin,
                                onOpenClearLogsAuth = viewModel::openClearLogsAuthDialog,
                                onDismissClearLogsAuth = viewModel::dismissClearLogsAuthDialog,
                                onSubmitClearLogsAuth = viewModel::submitClearLogsWithProctorCode,
                                onScanQrForClearLogs = { viewModel.openQrScanner(QrScannerMode.CLEAR_VIOLATION_LOGS) },
                                onSelectProfile = viewModel::selectActiveProfile,
                                onRequestDndPermission = {
                                    runCatching { startActivity(deviceMonitor.buildDndSettingsIntent()) }
                                },
                                onCheckAppUpdate = { viewModel.checkForAppUpdate(manual = true) },
                                onClearStatusMessage = viewModel::clearStatusMessage
                            )
                        }

                        AppScreen.EXAM -> {
                            ExamBrowserScreen(
                                uiState = uiState,
                                onResolvedHost = viewModel::onResolvedMoodleHost,
                                onBlockedDomain = viewModel::onBlockedDomainAttempt,
                                onOpenProctorExit = viewModel::openProctorExitDialog,
                                onRequestFileChooserGrace = {
                                    viewModel.suppressFocusCheckTemporarily(15_000L)
                                },
                                onNativeWebPickerOpened = viewModel::onNativeWebPickerOpened,
                                onWebFormSubmitted = viewModel::onWebFormSubmitted
                            )

                            if (uiState.showProctorExitDialog && !uiState.lockdown.isActive) {
                                ProctorAuthOverlay(
                                    errorText = uiState.proctorExitError,
                                    onVerifyPin = viewModel::verifyProctorPinForExit,
                                    onScanQr = { viewModel.openQrScanner(QrScannerMode.PROCTOR_EXIT) },
                                    onDismiss = viewModel::dismissProctorExitDialog
                                )
                            }

                            if (uiState.lockdown.isActive) {
                                LockdownOverlay(
                                    lockdown = uiState.lockdown,
                                    violationCount = uiState.sessionViolationCount,
                                    onVerifyPin = viewModel::verifyProctorPinForLockdown,
                                    onScanQr = { viewModel.openQrScanner(QrScannerMode.LOCKDOWN_UNLOCK) },
                                    onResumeCleanExam = viewModel::resumeExamAfterProctorUnlock,
                                    onFinishAndExit = viewModel::finishExamAfterProctorUnlock
                                )
                            }
                        }

                        AppScreen.PROCTOR_HUB -> {
                            ProctorHubScreen(
                                uiState = uiState,
                                onNavigateBack = viewModel::exitProctorHub,
                                onCreateProfile = viewModel::createExamProfile,
                                onUpdateProfile = viewModel::updateExamProfile,
                                onDeleteProfile = viewModel::deleteExamProfile,
                                onSelectActiveProfile = viewModel::selectActiveProfile,
                                onUpdateSecurityConfig = viewModel::updateSecurityConfig,
                                onSaveUpdatePolicy = viewModel::saveUpdatePolicy,
                                onCheckUpdateNow = { viewModel.checkForAppUpdate(manual = true) },
                                onRotateSecret = viewModel::rotateSharedSecretKey,
                                onSaveManualSecret = viewModel::updateSharedSecretKeyManual,
                                onChangeAdminPin = viewModel::changeAdminPin,
                                onDeleteViolationLog = viewModel::deleteViolationLog,
                                onClearAllLogs = viewModel::clearAllAuditLogs,
                                onClearStatusMessage = viewModel::clearStatusMessage
                            )
                        }
                    }

                    // Inline CameraX QR Scanner Overlay (used for both Config QR and Proctor Exit QR)
                    val scannerMode = uiState.qrScannerMode
                    if (scannerMode != null) {
                        QrScannerOverlay(
                            mode = scannerMode,
                            onRequestPermissionStart = {
                                viewModel.suppressFocusCheckTemporarily(10_000L)
                            },
                            onQrDetected = viewModel::onQrScanned,
                            onClose = viewModel::closeQrScanner
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        deviceMonitor.refreshAll(isInMultiWindowMode)
        if (::viewModel.isInitialized && viewModel.uiState.value.screen == AppScreen.EXAM) {
            val secure = viewModel.uiState.value.config?.blockScreenshots ?: true
            updateSecureWindowFlags(secure = secure, immersive = true)
            if (isInMultiWindowMode) {
                viewModel.onMultiWindowDetected()
            }
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (::viewModel.isInitialized) {
            viewModel.onActivityUserLeaveHint()
        }
    }

    override fun onPause() {
        super.onPause()
        if (::viewModel.isInitialized) {
            viewModel.onActivityPaused()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (::viewModel.isInitialized) {
            viewModel.onWindowFocusChanged(hasFocus)
            if (hasFocus && viewModel.uiState.value.screen == AppScreen.EXAM) {
                val secure = viewModel.uiState.value.config?.blockScreenshots ?: true
                updateSecureWindowFlags(secure = secure, immersive = true)
            }
        }
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        deviceMonitor.updateMultiWindowState(isInMultiWindowMode)
        if (isInMultiWindowMode && ::viewModel.isInitialized) {
            viewModel.onMultiWindowDetected()
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        // Prevent students from silencing the emergency siren via hardware volume keys
        if (sirenController.isSirenActive() &&
            (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
                keyCode == KeyEvent.KEYCODE_VOLUME_UP ||
                keyCode == KeyEvent.KEYCODE_VOLUME_MUTE)
        ) {
            sirenController.enforceMaxAlarmVolume()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun requestStartLockTask() {
        runCatching { startLockTask() }
    }

    override fun requestStopLockTask() {
        runCatching { stopLockTask() }
    }

    override fun cancelAutofill() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                getSystemService(AutofillManager::class.java)?.cancel()
            }
        }
    }

    override fun updateSecureWindowFlags(secure: Boolean, immersive: Boolean) {
        // Apply FLAG_SECURE on all physical student devices; skip on streaming emulators so preview stays visible
        if (secure && !isRunningOnEmulator()) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }

        if (secure || immersive) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        // Disable OS Autofill / Save Password popup while inside exam mode
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                window.decorView.importantForAutofill = if (immersive) {
                    View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
                } else {
                    View.IMPORTANT_FOR_AUTOFILL_AUTO
                }
                if (immersive) {
                    cancelAutofill()
                }
            }
        }

        runCatching {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            if (immersive) {
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    private fun isRunningOnEmulator(): Boolean {
        val fp = Build.FINGERPRINT.lowercase()
        val model = Build.MODEL.lowercase()
        val product = Build.PRODUCT.lowercase()
        val hardware = Build.HARDWARE.lowercase()
        val brand = Build.BRAND.lowercase()
        val device = Build.DEVICE.lowercase()
        return fp.contains("generic") ||
            fp.contains("emulator") ||
            model.contains("emulator") ||
            model.contains("android sdk built for") ||
            model.contains("cuttlefish") ||
            hardware.contains("goldfish") ||
            hardware.contains("ranchu") ||
            hardware.contains("cutf") ||
            product.contains("sdk_gphone") ||
            product.contains("emulator") ||
            product.contains("vsoc") ||
            (brand.startsWith("generic") && device.startsWith("generic"))
    }

    override fun onDestroy() {
        sirenController.stopSiren()
        deviceMonitor.restorePreviousDnd()
        deviceMonitor.stop()
        if (::viewModel.isInitialized) {
            viewModel.hostBridge = null
        }
        super.onDestroy()
    }
}
