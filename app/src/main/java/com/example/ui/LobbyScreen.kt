package com.example.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.DoNotDisturbOn
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Headset
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Splitscreen
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.ViolationLogEntity
import com.example.ui.theme.AcademicNavy800
import com.example.ui.theme.AcademicNavy900
import com.example.ui.theme.AlertAmber
import com.example.ui.theme.AlertAmberContainer
import com.example.ui.theme.CobaltContainer
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.CobaltPrimaryLight
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LockdownCrimson
import com.example.ui.theme.LockdownCrimsonContainer
import com.example.ui.theme.OnAlertAmberContainer
import com.example.ui.theme.OnCobaltContainer
import com.example.ui.theme.OnLockdownCrimsonContainer
import com.example.ui.theme.OnSecurityEmeraldContainer
import com.example.ui.theme.SecurityEmerald
import com.example.ui.theme.SecurityEmeraldContainer
import com.example.viewmodel.ExamUiState

@Composable
fun LobbyScreen(
    uiState: ExamUiState,
    onStartExam: () -> Unit,
    onScanConfigQr: () -> Unit,
    onOpenAdminLogin: () -> Unit,
    onDismissAdminLogin: () -> Unit,
    onSubmitAdminLogin: (String) -> Unit,
    onOpenClearLogsAuth: () -> Unit = {},
    onDismissClearLogsAuth: () -> Unit = {},
    onSubmitClearLogsAuth: (String) -> Unit = {},
    onScanQrForClearLogs: () -> Unit = {},
    onSelectProfile: (Long) -> Unit,
    onRequestDndPermission: () -> Unit,
    onCheckAppUpdate: () -> Unit,
    onClearStatusMessage: () -> Unit
) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showSelfUpdateDialog by remember { mutableStateOf(false) }

    LaunchedEffect(uiState.statusMessage) {
        val msg = uiState.statusMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            onClearStatusMessage()
        }
    }

    val config = uiState.config
    val device = uiState.deviceState
    val activeProfile = uiState.activeProfile
    val updateInfo = uiState.updateInfo
    val audioBlocking = (config?.detectAudioDevices == true) && device.hasForbiddenAudioDevice
    val canStartExam = uiState.isReady &&
        device.isOnline &&
        !audioBlocking &&
        !device.isInMultiWindow &&
        !updateInfo.isExamBlockedByMandatoryUpdate

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = innerPadding.calculateBottomPadding())
                .navigationBarsPadding(),
            contentPadding = PaddingValues(bottom = 28.dp)
        ) {
            // Institutional Navy Command Header with LFC.Edu Logo
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(AcademicNavy900, AcademicNavy800)
                            )
                        )
                        .statusBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 22.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 640.dp)
                            .align(Alignment.Center),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.ic_examguard_badge),
                                    contentDescription = stringResource(R.string.cd_app_logo),
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .size(52.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(Color.White)
                                        .border(
                                            1.dp,
                                            Color.White.copy(alpha = 0.35f),
                                            RoundedCornerShape(14.dp)
                                        )
                                        .padding(4.dp)
                                )
                                Column {
                                    Text(
                                        text = stringResource(R.string.app_name),
                                        style = MaterialTheme.typography.headlineSmall,
                                        color = Color.White
                                    )
                                    Text(
                                        text = stringResource(R.string.app_subtitle),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color(0xFF94A3B8)
                                    )
                                }
                            }

                            Surface(
                                onClick = {
                                    onCheckAppUpdate()
                                    showSelfUpdateDialog = true
                                },
                                color = if (updateInfo.isUpdateAvailable) {
                                    AlertAmber.copy(alpha = 0.25f)
                                } else {
                                    SecurityEmerald.copy(alpha = 0.2f)
                                },
                                shape = RoundedCornerShape(99.dp),
                                modifier = Modifier
                                    .border(
                                        1.dp,
                                        if (updateInfo.isUpdateAvailable) {
                                            AlertAmber.copy(alpha = 0.7f)
                                        } else {
                                            SecurityEmerald.copy(alpha = 0.55f)
                                        },
                                        RoundedCornerShape(99.dp)
                                    )
                                    .testTag("check_update_badge_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        imageVector = if (updateInfo.isUpdateAvailable) {
                                            Icons.Default.SystemUpdate
                                        } else {
                                            Icons.Default.Security
                                        },
                                        contentDescription = null,
                                        tint = if (updateInfo.isUpdateAvailable) {
                                            Color(0xFFFBBF24)
                                        } else {
                                            Color(0xFF34D399)
                                        },
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = if (uiState.isCheckingUpdate) {
                                            "CEK..."
                                        } else if (updateInfo.isUpdateAvailable) {
                                            "UPDATE v${updateInfo.latestVersionName}"
                                        } else {
                                            "v${updateInfo.currentVersionName} • UPDATE"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White
                                    )
                                }
                            }
                        }

                        // Active Exam Target Banner inside Header
                        Surface(
                            color = Color.White.copy(alpha = 0.08f),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    1.dp,
                                    Color.White.copy(alpha = 0.14f),
                                    RoundedCornerShape(16.dp)
                                )
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Language,
                                        contentDescription = null,
                                        tint = CobaltPrimaryLight,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = stringResource(R.string.lobby_target_exam).uppercase(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFF93C5FD)
                                    )
                                }
                                Text(
                                    text = activeProfile?.name ?: "Memuat profil...",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = activeProfile?.examUrl ?: "https://s.id/link_edu",
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontFamily = JetBrainsMonoFamily
                                    ),
                                    color = Color(0xFFCBD5E1),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            // Main Centered Content Container
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 640.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        // Auto-Update Banner Card when a newer version is available
                        if (updateInfo.isUpdateAvailable) {
                            Surface(
                                color = if (updateInfo.isMandatory) LockdownCrimsonContainer else CobaltContainer,
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(
                                        1.dp,
                                        if (updateInfo.isMandatory) LockdownCrimson else CobaltPrimary,
                                        RoundedCornerShape(18.dp)
                                    )
                                    .testTag("app_update_available_card")
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.SystemUpdate,
                                            contentDescription = null,
                                            tint = if (updateInfo.isMandatory) LockdownCrimson else CobaltPrimary,
                                            modifier = Modifier.size(24.dp)
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = if (updateInfo.isMandatory) {
                                                    "Pembaruan Wajib LFC Exam v${updateInfo.latestVersionName}"
                                                } else {
                                                    "Pembaruan LFC Exam v${updateInfo.latestVersionName} Tersedia"
                                                },
                                                style = MaterialTheme.typography.titleMedium,
                                                color = if (updateInfo.isMandatory) {
                                                    OnLockdownCrimsonContainer
                                                } else {
                                                    OnCobaltContainer
                                                }
                                            )
                                            Text(
                                                text = updateInfo.releaseNotes.ifBlank {
                                                    "Tersedia perbaikan keamanan dan peningkatan performa aplikasi."
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = if (updateInfo.isMandatory) {
                                                    OnLockdownCrimsonContainer.copy(alpha = 0.88f)
                                                } else {
                                                    OnCobaltContainer.copy(alpha = 0.88f)
                                                }
                                            )
                                        }
                                    }

                                    Button(
                                        onClick = {
                                            runCatching {
                                                val intent = Intent(
                                                    Intent.ACTION_VIEW,
                                                    Uri.parse(updateInfo.downloadUrl)
                                                ).apply {
                                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                }
                                                context.startActivity(intent)
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = if (updateInfo.isMandatory) LockdownCrimson else CobaltPrimary,
                                            contentColor = Color.White
                                        ),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("download_update_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.SystemUpdate,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Unduh & Pasang Pembaruan Sekarang")
                                    }
                                }
                            }
                        }

                        // Quick Profile Selector if multiple profiles exist in SQLite
                        if (uiState.profiles.size > 1) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "Pilih Profil Ujian Tersimpan",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(uiState.profiles, key = { it.id }) { profile ->
                                        FilterChip(
                                            selected = profile.isActive,
                                            onClick = { onSelectProfile(profile.id) },
                                            label = { Text(profile.name) }
                                        )
                                    }
                                }
                            }
                        }

                        // Pre-Flight Security Checklist Card
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(20.dp),
                            tonalElevation = 2.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    1.dp,
                                    MaterialTheme.colorScheme.outlineVariant,
                                    RoundedCornerShape(20.dp)
                                )
                        ) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.lobby_checklist_title),
                                    style = MaterialTheme.typography.titleMedium
                                )

                                ChecklistRow(
                                    icon = Icons.Default.Wifi,
                                    title = "Koneksi Internet",
                                    subtitle = if (device.isOnline) {
                                        "Terhubung — siap mengakses Moodle"
                                    } else {
                                        "Offline — aktifkan Wi-Fi atau data seluler"
                                    },
                                    status = if (device.isOnline) CheckStatus.PASS else CheckStatus.FAIL
                                )

                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                                ChecklistRow(
                                    icon = Icons.Default.Headset,
                                    title = "Headset & Audio Bluetooth",
                                    subtitle = if (!device.hasForbiddenAudioDevice) {
                                        "Aman — tidak ada headset/Bluetooth terhubung"
                                    } else {
                                        "Terdeteksi: ${device.connectedAudioDevices.joinToString(", ")}"
                                    },
                                    status = when {
                                        !device.hasForbiddenAudioDevice -> CheckStatus.PASS
                                        config?.detectAudioDevices == true -> CheckStatus.FAIL
                                        else -> CheckStatus.WARN
                                    }
                                )

                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                                ChecklistRow(
                                    icon = Icons.Default.Splitscreen,
                                    title = "Integritas Layar Penuh",
                                    subtitle = if (!device.isInMultiWindow) {
                                        "Layar tunggal penuh siap dikunci (Screen Pinning)"
                                    } else {
                                        "Mode Split-Screen aktif — matikan sebelum ujian"
                                    },
                                    status = if (!device.isInMultiWindow) CheckStatus.PASS else CheckStatus.FAIL
                                )

                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                                ChecklistRow(
                                    icon = Icons.Default.DoNotDisturbOn,
                                    title = "Mode Jangan Ganggu (DND)",
                                    subtitle = if (device.isDndPermissionGranted) {
                                        "Izin aktif — notifikasi dibisukan otomatis saat ujian"
                                    } else {
                                        "Direkomendasikan agar notifikasi tidak mengganggu fokus"
                                    },
                                    status = if (device.isDndPermissionGranted) CheckStatus.PASS else CheckStatus.WARN,
                                    trailingAction = if (!device.isDndPermissionGranted) {
                                        {
                                            TextButton(
                                                onClick = onRequestDndPermission,
                                                modifier = Modifier.testTag("enable_dnd_permission_button")
                                            ) {
                                                Text("Aktifkan")
                                            }
                                        }
                                    } else null
                                )
                            }
                        }

                        // Primary CTA: Start Secure Exam
                        Button(
                            onClick = onStartExam,
                            enabled = canStartExam,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = CobaltPrimary,
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                                .testTag("start_exam_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.lobby_start_exam),
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White
                            )
                        }

                        // Secondary Actions Row: Scan QR & Proctor Mode
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            LobbyActionCard(
                                icon = Icons.Default.QrCodeScanner,
                                title = stringResource(R.string.lobby_scan_config_qr),
                                subtitle = "Ganti URL & Secret via QR",
                                accent = CobaltPrimary,
                                onClick = onScanConfigQr,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("scan_config_qr_button")
                            )

                            LobbyActionCard(
                                icon = Icons.Default.AdminPanelSettings,
                                title = stringResource(R.string.lobby_proctor_mode),
                                subtitle = "PIN Keluar, CRUD & Update",
                                accent = AcademicNavy800,
                                onClick = onOpenAdminLogin,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("open_proctor_mode_button")
                            )
                        }

                        // Local Violation Summary Strip (with direct front-page clear via Proctor Code)
                        if (uiState.violations.isNotEmpty()) {
                            val latestViolation = uiState.violations.first()
                            Surface(
                                color = LockdownCrimsonContainer,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(
                                        1.dp,
                                        LockdownCrimson.copy(alpha = 0.35f),
                                        RoundedCornerShape(16.dp)
                                    )
                                    .clickable { onOpenClearLogsAuth() }
                                    .testTag("lobby_violation_summary_card")
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Warning,
                                            contentDescription = null,
                                            tint = LockdownCrimson,
                                            modifier = Modifier.size(22.dp)
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "${uiState.violations.size} Pelanggaran Tercatat Lokal",
                                                style = MaterialTheme.typography.titleSmall,
                                                color = OnLockdownCrimsonContainer
                                            )
                                            Text(
                                                text = "Terakhir: ${latestViolation.detail}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = OnLockdownCrimsonContainer.copy(alpha = 0.88f),
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Button(
                                            onClick = onOpenClearLogsAuth,
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = LockdownCrimson,
                                                contentColor = Color.White
                                            ),
                                            shape = RoundedCornerShape(10.dp),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                            modifier = Modifier.testTag("clear_violation_logs_lobby_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.DeleteSweep,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = "Hapus Log",
                                                style = MaterialTheme.typography.labelMedium
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Anti-cheat capability summary footer
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Selama ujian: screenshot diblokir, copy-paste dimatikan, domain dikunci, dan keluar paksa memicu sirine + reset sesi Moodle.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (uiState.showAdminLoginDialog) {
        AdminLoginDialog(
            errorText = uiState.adminLoginError,
            onDismiss = onDismissAdminLogin,
            onSubmit = onSubmitAdminLogin
        )
    }

    if (uiState.showClearLogsAuthDialog) {
        ClearLogsProctorAuthDialog(
            violations = uiState.violations,
            errorText = uiState.clearLogsAuthError,
            onDismiss = onDismissClearLogsAuth,
            onSubmitPin = onSubmitClearLogsAuth,
            onScanQr = onScanQrForClearLogs
        )
    }

    if (showSelfUpdateDialog) {
        val driveUrl = updateInfo.downloadUrl.ifBlank {
            config?.updateDownloadUrl ?: "https://drive.google.com/drive/folders/1fvoybrDOGtRdGtxR6M6a_pWzgLsxYDhY?usp=sharing"
        }
        AlertDialog(
            onDismissRequest = { showSelfUpdateDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Default.SystemUpdate,
                    contentDescription = null,
                    tint = CobaltPrimary
                )
            },
            title = { Text("Pusat Pembaruan LFC Exam") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Versi terpasang: v${updateInfo.currentVersionName} (Build ${updateInfo.currentVersionCode})",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = if (updateInfo.isUpdateAvailable) {
                            "Tersedia versi baru v${updateInfo.latestVersionName}! Silakan buka Google Drive LFC.Edu untuk mengunduh dan memasang APK terbaru."
                        } else {
                            "Anda dapat mengunduh APK pembaruan terbaru kapan saja langsung dari folder Google Drive resmi LFC.Edu tanpa harus menunggu pengawas."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSelfUpdateDialog = false
                        runCatching {
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(driveUrl)).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(intent)
                        }
                    },
                    modifier = Modifier.testTag("open_drive_update_folder_button")
                ) {
                    Text("Buka Google Drive Update")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSelfUpdateDialog = false }) {
                    Text("Tutup")
                }
            }
        )
    }
}

private enum class CheckStatus { PASS, WARN, FAIL }

@Composable
private fun ChecklistRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    status: CheckStatus,
    trailingAction: (@Composable () -> Unit)? = null
) {
    val (badgeBg, badgeTint, statusIcon) = when (status) {
        CheckStatus.PASS -> Triple(SecurityEmeraldContainer, OnSecurityEmeraldContainer, Icons.Default.CheckCircle)
        CheckStatus.WARN -> Triple(AlertAmberContainer, OnAlertAmberContainer, Icons.Default.Warning)
        CheckStatus.FAIL -> Triple(LockdownCrimsonContainer, OnLockdownCrimsonContainer, Icons.Default.Error)
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .background(badgeBg, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = badgeTint,
                modifier = Modifier.size(20.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (trailingAction != null) {
            trailingAction()
        } else {
            Icon(
                imageVector = statusIcon,
                contentDescription = null,
                tint = when (status) {
                    CheckStatus.PASS -> SecurityEmerald
                    CheckStatus.WARN -> AlertAmber
                    CheckStatus.FAIL -> LockdownCrimson
                },
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun LobbyActionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(18.dp),
        tonalElevation = 1.dp,
        modifier = modifier.border(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant,
            RoundedCornerShape(18.dp)
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(accent.copy(alpha = 0.12f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(22.dp)
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun AdminLoginDialog(
    errorText: String?,
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit
) {
    var pin by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.AdminPanelSettings,
                contentDescription = null
            )
        },
        title = { Text(stringResource(R.string.admin_login_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Khusus pengawas ujian. Masukkan kode keamanan pengawas untuk membuka panel kontrol.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(
                    value = pin,
                    onValueChange = { pin = it },
                    label = { Text(stringResource(R.string.admin_login_hint)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    visualTransformation = PasswordVisualTransformation(),
                    isError = errorText != null,
                    supportingText = errorText?.let { err -> { Text(err) } },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_login_pin_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(pin) },
                enabled = pin.isNotBlank(),
                modifier = Modifier.testTag("admin_login_submit_button")
            ) {
                Text("Masuk")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) {
                Text("Batal")
            }
        }
    )
}

@Composable
private fun ClearLogsProctorAuthDialog(
    violations: List<ViolationLogEntity>,
    errorText: String?,
    onDismiss: () -> Unit,
    onSubmitPin: (String) -> Unit,
    onScanQr: () -> Unit
) {
    var pin by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.DeleteSweep,
                contentDescription = null,
                tint = LockdownCrimson
            )
        },
        title = { Text("Hapus Log Pelanggaran") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Masukkan Kode/PIN Pengawas (atau PIN Dinamis 6-digit) untuk menghapus ${violations.size} catatan pelanggaran secara langsung tanpa membuka Mode Pengawas.",
                    style = MaterialTheme.typography.bodySmall
                )

                Surface(
                    color = LockdownCrimsonContainer.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Ringkasan Pelanggaran Terbaru:",
                            style = MaterialTheme.typography.labelSmall,
                            color = OnLockdownCrimsonContainer
                        )
                        violations.take(3).forEachIndexed { index, log ->
                            Text(
                                text = "${index + 1}. [${log.type}] ${log.detail}",
                                style = MaterialTheme.typography.bodySmall,
                                color = OnLockdownCrimsonContainer,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (violations.size > 3) {
                            Text(
                                text = "+ ${violations.size - 3} pelanggaran lainnya",
                                style = MaterialTheme.typography.labelSmall,
                                color = OnLockdownCrimsonContainer.copy(alpha = 0.8f)
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = pin,
                    onValueChange = { pin = it },
                    label = { Text("Kode / PIN Pengawas") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    visualTransformation = PasswordVisualTransformation(),
                    isError = errorText != null,
                    supportingText = errorText?.let { err -> { Text(err) } },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("clear_logs_pin_input")
                )

                OutlinedButton(
                    onClick = onScanQr,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("scan_qr_clear_logs_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.QrCodeScanner,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Scan QR Pengawas")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmitPin(pin) },
                enabled = pin.isNotBlank(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = LockdownCrimson,
                    contentColor = Color.White
                ),
                modifier = Modifier.testTag("confirm_clear_logs_button")
            ) {
                Text("Hapus Log")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) {
                Text("Batal")
            }
        }
    )
}

