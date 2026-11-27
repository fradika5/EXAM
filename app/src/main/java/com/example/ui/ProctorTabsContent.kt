package com.example.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.R
import com.example.data.ExamConfigEntity
import com.example.data.ExamProfileEntity
import com.example.data.ViolationLogEntity
import com.example.data.ViolationType
import com.example.security.CryptoAuthEngine
import com.example.security.QrCodeHelper
import com.example.ui.theme.AcademicNavy900
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LockdownCrimson
import com.example.ui.theme.LockdownCrimsonContainer
import com.example.ui.theme.OnLockdownCrimsonContainer
import com.example.ui.theme.OnSecurityEmeraldContainer
import com.example.ui.theme.SecurityEmerald
import com.example.ui.theme.SecurityEmeraldContainer
import com.example.viewmodel.ExamUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ProctorDynamicKeyTab(uiState: ExamUiState) {
    val config = uiState.config ?: return
    val pinSnap = uiState.dynamicPin
    val qrPayload = remember(config.sharedSecretKey, pinSnap.windowIndex) {
        CryptoAuthEngine.buildExitQrPayload(config.sharedSecretKey)
    }
    val qrBitmap: Bitmap? = remember(qrPayload) {
        QrCodeHelper.generateQrBitmap(qrPayload, 560)
    }

    val mins = pinSnap.secondsRemaining / 60
    val secs = pinSnap.secondsRemaining % 60
    val countdownLabel = "%02d:%02d".format(mins, secs)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Surface(
                color = AcademicNavy900,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "PIN KELUAR DINAMIS (OFFLINE TOTP)",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF93C5FD)
                    )
                    Text(
                        text = pinSnap.pin.chunked(3).joinToString(" "),
                        style = MaterialTheme.typography.displaySmall.copy(
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 40.sp,
                            letterSpacing = 4.sp
                        ),
                        color = Color.White,
                        modifier = Modifier.testTag("proctor_live_totp_pin")
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            progress = { pinSnap.progress },
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 3.dp,
                            color = Color(0xFF34D399),
                            trackColor = Color.White.copy(alpha = 0.2f)
                        )
                        Text(
                            text = "Berlaku $countdownLabel lagi (PIN Master Pengawas juga aktif)",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFCBD5E1)
                        )
                    }
                }
            }
        }

        item {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(22.dp),
                tonalElevation = 1.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(22.dp))
            ) {
                Column(
                    modifier = Modifier.padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "QR Code Keluar Pengawas",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Tunjukkan QR ini ke kamera perangkat siswa untuk mematikan sirine atau mengizinkan keluar aplikasi secara instan tanpa internet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    if (qrBitmap != null) {
                        Box(
                            modifier = Modifier
                                .background(Color.White, RoundedCornerShape(16.dp))
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
                                .padding(14.dp)
                        ) {
                            Image(
                                bitmap = qrBitmap.asImageBitmap(),
                                contentDescription = stringResource(R.string.cd_qr_code),
                                modifier = Modifier.size(210.dp)
                            )
                        }
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = "Secret Key: ${config.sharedSecretKey}",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ProctorProfilesCrudTab(
    uiState: ExamUiState,
    onCreateProfile: (name: String, url: String, allowedDomains: String) -> Unit,
    onUpdateProfile: (ExamProfileEntity) -> Unit,
    onDeleteProfile: (ExamProfileEntity) -> Unit,
    onSelectActiveProfile: (Long) -> Unit
) {
    val config = uiState.config ?: return
    var editingProfile by remember { mutableStateOf<ExamProfileEntity?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var qrPreviewProfile by remember { mutableStateOf<ExamProfileEntity?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Profil Ujian (SQLite CRUD)",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = "Tambah, ubah, aktifkan, atau bagikan QR profil LMS Moodle.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Button(
                    onClick = { showCreateDialog = true },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("add_profile_button")
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Tambah")
                }
            }
        }

        items(uiState.profiles, key = { it.id }) { profile ->
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        width = if (profile.isActive) 2.dp else 1.dp,
                        color = if (profile.isActive) CobaltPrimary else MaterialTheme.colorScheme.outlineVariant,
                        shape = RoundedCornerShape(18.dp)
                    )
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = profile.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (profile.isActive) {
                            Surface(
                                color = SecurityEmeraldContainer,
                                shape = RoundedCornerShape(99.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = null,
                                        tint = SecurityEmerald,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = "AKTIF",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = OnSecurityEmeraldContainer
                                    )
                                }
                            }
                        }
                    }

                    Text(
                        text = profile.examUrl,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                        color = CobaltPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (profile.allowedDomainsCsv.isNotBlank()) {
                        Text(
                            text = "Domain tambahan: ${profile.allowedDomainsCsv}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!profile.isActive) {
                            OutlinedButton(
                                onClick = { onSelectActiveProfile(profile.id) },
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Aktifkan")
                            }
                        }
                        OutlinedButton(
                            onClick = { qrPreviewProfile = profile },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("QR Setup")
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        IconButton(onClick = { editingProfile = profile }) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit Profil")
                        }
                        if (uiState.profiles.size > 1) {
                            IconButton(onClick = { onDeleteProfile(profile) }) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = "Hapus Profil",
                                    tint = LockdownCrimson
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        ProfileEditorDialog(
            initialProfile = null,
            onDismiss = { showCreateDialog = false },
            onSave = { name, url, domains ->
                onCreateProfile(name, url, domains)
                showCreateDialog = false
            }
        )
    }

    editingProfile?.let { existing ->
        ProfileEditorDialog(
            initialProfile = existing,
            onDismiss = { editingProfile = null },
            onSave = { name, url, domains ->
                onUpdateProfile(
                    existing.copy(
                        name = name,
                        examUrl = url,
                        allowedDomainsCsv = domains
                    )
                )
                editingProfile = null
            }
        )
    }

    qrPreviewProfile?.let { prof ->
        val cfgPayload = CryptoAuthEngine.buildConfigQrPayload(
            CryptoAuthEngine.ConfigQrPayload(
                profileName = prof.name,
                examUrl = prof.examUrl,
                allowedDomainsCsv = prof.allowedDomainsCsv,
                userAgent = config.customUserAgent,
                sharedSecret = config.sharedSecretKey,
                minVersionCode = config.latestKnownVersionCode,
                updateDownloadUrl = config.updateDownloadUrl,
                forceUpdate = config.forceUpdateRequired
            )
        )
        val bmp = remember(cfgPayload) { QrCodeHelper.generateQrBitmap(cfgPayload, 560) }
        AlertDialog(
            onDismissRequest = { qrPreviewProfile = null },
            title = { Text("QR Konfigurasi: ${prof.name}") },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Pindai QR ini dari menu 'Scan QR Ujian' di perangkat siswa untuk menyalin URL Moodle, Secret Key TOTP, dan syarat versi update sekaligus.",
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center
                    )
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = stringResource(R.string.cd_qr_code),
                            modifier = Modifier
                                .size(220.dp)
                                .background(Color.White, RoundedCornerShape(12.dp))
                                .padding(10.dp)
                        )
                    }
                    Text(
                        text = prof.examUrl,
                        style = MaterialTheme.typography.labelSmall,
                        color = CobaltPrimary
                    )
                }
            },
            confirmButton = {
                Button(onClick = { qrPreviewProfile = null }) {
                    Text("Tutup")
                }
            }
        )
    }
}

@Composable
private fun ProfileEditorDialog(
    initialProfile: ExamProfileEntity?,
    onDismiss: () -> Unit,
    onSave: (name: String, url: String, allowedDomains: String) -> Unit
) {
    var name by remember { mutableStateOf(initialProfile?.name ?: "") }
    var url by remember { mutableStateOf(initialProfile?.examUrl ?: "https://s.id/link_edu") }
    var domains by remember { mutableStateOf(initialProfile?.allowedDomainsCsv ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (initialProfile == null) "Tambah Profil Ujian" else "Ubah Profil Ujian")
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nama Ujian (misal: UAS Semester Ganjil)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("URL LMS Moodle") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = domains,
                    onValueChange = { domains = it },
                    label = { Text("Domain Tambahan Opsional (pisahkan koma)") },
                    placeholder = { Text("misal: accounts.google.com, cdn.sekolah.id") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name, url, domains) },
                enabled = name.isNotBlank() && url.isNotBlank()
            ) {
                Text("Simpan")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Batal") }
        }
    )
}

@Composable
fun ProctorSecurityTab(
    config: ExamConfigEntity,
    isCheckingUpdate: Boolean,
    onUpdateConfig: ((ExamConfigEntity) -> ExamConfigEntity) -> Unit,
    onSaveUpdatePolicy: (
        manifestUrl: String,
        downloadUrl: String,
        minVersionCode: Int,
        minVersionName: String,
        releaseNotes: String,
        mandatory: Boolean
    ) -> Unit,
    onCheckUpdateNow: () -> Unit,
    onRotateSecret: () -> Unit,
    onSaveManualSecret: (String) -> Unit,
    onChangeAdminPin: (String) -> Unit
) {
    var userAgentDraft by remember(config.customUserAgent) { mutableStateOf(config.customUserAgent) }
    var secretDraft by remember(config.sharedSecretKey) { mutableStateOf(config.sharedSecretKey) }
    var newAdminPin by remember { mutableStateOf("") }

    var manifestUrlDraft by remember(config.updateManifestUrl) { mutableStateOf(config.updateManifestUrl) }
    var downloadUrlDraft by remember(config.updateDownloadUrl) { mutableStateOf(config.updateDownloadUrl) }
    var minVersionCodeDraft by remember(config.latestKnownVersionCode) {
        mutableStateOf(config.latestKnownVersionCode.toString())
    }
    var minVersionNameDraft by remember(config.latestKnownVersionName) {
        mutableStateOf(config.latestKnownVersionName)
    }
    var releaseNotesDraft by remember(config.updateReleaseNotes) {
        mutableStateOf(config.updateReleaseNotes)
    }
    var forceUpdateDraft by remember(config.forceUpdateRequired) {
        mutableStateOf(config.forceUpdateRequired)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Auto-Update & App Version Management Card
        item {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.SystemUpdate,
                            contentDescription = null,
                            tint = CobaltPrimary
                        )
                        Column {
                            Text(
                                text = "Auto-Update & Kontrol Versi LFC Exam",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "Versi terpasang saat ini: v${BuildConfig.VERSION_NAME} (Code: ${BuildConfig.VERSION_CODE})",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    PolicyToggleRow(
                        title = "Cek Update Otomatis Saat Aplikasi Dibuka",
                        subtitle = "Periksa versi terbaru dari URL manifest JSON atau QR Setup",
                        checked = config.autoCheckUpdateOnStart,
                        onCheckedChange = { v -> onUpdateConfig { it.copy(autoCheckUpdateOnStart = v) } }
                    )

                    PolicyToggleRow(
                        title = "Wajib Update Sebelum Mulai Ujian",
                        subtitle = "Kunci tombol Mulai Ujian pada aplikasi siswa yang versinya lawas",
                        checked = forceUpdateDraft,
                        onCheckedChange = { forceUpdateDraft = it }
                    )

                    OutlinedTextField(
                        value = downloadUrlDraft,
                        onValueChange = { downloadUrlDraft = it },
                        label = { Text("Link Unduh APK Baru (Google Drive / Server / s.id)") },
                        placeholder = { Text("https://s.id/lfc_exam_apk") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = minVersionCodeDraft,
                            onValueChange = { next ->
                                if (next.all { it.isDigit() } && next.length <= 5) {
                                    minVersionCodeDraft = next
                                }
                            },
                            label = { Text("Kode Versi Baru") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = minVersionNameDraft,
                            onValueChange = { minVersionNameDraft = it },
                            label = { Text("Nama Versi (mis. 1.1)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    OutlinedTextField(
                        value = releaseNotesDraft,
                        onValueChange = { releaseNotesDraft = it },
                        label = { Text("Catatan Perbaikan Update") },
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = manifestUrlDraft,
                        onValueChange = { manifestUrlDraft = it },
                        label = { Text("URL JSON Auto-Update Server (Opsional)") },
                        placeholder = { Text("https://sekolah.id/lfcexam-version.json") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                onSaveUpdatePolicy(
                                    manifestUrlDraft,
                                    downloadUrlDraft,
                                    minVersionCodeDraft.toIntOrNull() ?: BuildConfig.VERSION_CODE,
                                    minVersionNameDraft,
                                    releaseNotesDraft,
                                    forceUpdateDraft
                                )
                            },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Simpan Pengaturan Update")
                        }
                        OutlinedButton(
                            onClick = onCheckUpdateNow,
                            enabled = !isCheckingUpdate,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(if (isCheckingUpdate) "Memeriksa..." else "Cek Sekarang")
                        }
                    }
                }
            }
        }

        item {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Kebijakan Anti-Curang", style = MaterialTheme.typography.titleMedium)
                    PolicyToggleRow(
                        title = "Screen Pinning (Kunci Layar)",
                        subtitle = "Aktifkan LockTask & deteksi jika pinning dilepas",
                        checked = config.requireScreenPinning,
                        onCheckedChange = { v -> onUpdateConfig { it.copy(requireScreenPinning = v) } }
                    )
                    PolicyToggleRow(
                        title = "Blokir Screenshot & Screen Record",
                        subtitle = "Terapkan FLAG_SECURE selama ujian berlangsung",
                        checked = config.blockScreenshots,
                        onCheckedChange = { v -> onUpdateConfig { it.copy(blockScreenshots = v) } }
                    )
                    PolicyToggleRow(
                        title = "Deteksi Floating App, Home & Fokus",
                        subtitle = "Picu sirine saat keluar paksa, split-screen, atau overlay",
                        checked = config.detectFocusLoss,
                        onCheckedChange = { v -> onUpdateConfig { it.copy(detectFocusLoss = v) } }
                    )
                    PolicyToggleRow(
                        title = "Kunci Domain LMS Moodle",
                        subtitle = "Izinkan redirect s.id lalu kunci pada domain Moodle tujuan",
                        checked = config.lockDomain,
                        onCheckedChange = { v -> onUpdateConfig { it.copy(lockDomain = v) } }
                    )
                    PolicyToggleRow(
                        title = "Blokir Copy-Paste & Menu Konteks",
                        subtitle = "Matikan salin teks & bersihkan clipboard otomatis",
                        checked = config.blockCopyPaste,
                        onCheckedChange = { v -> onUpdateConfig { it.copy(blockCopyPaste = v) } }
                    )
                    PolicyToggleRow(
                        title = "Deteksi Bluetooth & Headset",
                        subtitle = "Blokir mulai ujian & picu sirine jika perangkat audio terpasang",
                        checked = config.detectAudioDevices,
                        onCheckedChange = { v -> onUpdateConfig { it.copy(detectAudioDevices = v) } }
                    )
                    PolicyToggleRow(
                        title = "Aktifkan Mode Jangan Ganggu (DND)",
                        subtitle = "Bisukan notifikasi & panggilan selama ujian",
                        checked = config.enableDnd,
                        onCheckedChange = { v -> onUpdateConfig { it.copy(enableDnd = v) } }
                    )
                    PolicyToggleRow(
                        title = "Reset Sesi Moodle Otomatis",
                        subtitle = "Hapus cookie, WebStorage & cache saat terjadi pelanggaran",
                        checked = config.autoResetSessionOnViolation,
                        onCheckedChange = { v -> onUpdateConfig { it.copy(autoResetSessionOnViolation = v) } }
                    )
                }
            }
        }

        item {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("User-Agent Moodle & Kunci Keamanan", style = MaterialTheme.typography.titleMedium)

                    OutlinedTextField(
                        value = userAgentDraft,
                        onValueChange = { userAgentDraft = it },
                        label = { Text("Custom User-Agent WebView") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            onUpdateConfig { it.copy(customUserAgent = userAgentDraft.trim()) }
                        },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Simpan User-Agent")
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    OutlinedTextField(
                        value = secretDraft,
                        onValueChange = { secretDraft = it },
                        label = { Text("Shared Secret Key (PIN Dinamis TOTP)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onSaveManualSecret(secretDraft) },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Simpan Secret")
                        }
                        OutlinedButton(
                            onClick = onRotateSecret,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.Autorenew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Acak Baru")
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    OutlinedTextField(
                        value = newAdminPin,
                        onValueChange = { newAdminPin = it },
                        label = { Text("Ubah PIN Pengawas") },
                        placeholder = { Text("Masukkan PIN baru (minimal 4 digit)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(
                        onClick = {
                            onChangeAdminPin(newAdminPin)
                            newAdminPin = ""
                        },
                        enabled = newAdminPin.length >= 4,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Perbarui PIN Pengawas")
                    }
                }
            }
        }
    }
}

@Composable
private fun PolicyToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
fun ProctorAuditLogsTab(
    violations: List<ViolationLogEntity>,
    sessionCount: Int,
    onDeleteLog: (Long) -> Unit,
    onClearAllLogs: () -> Unit
) {
    var confirmClear by remember { mutableStateOf(false) }
    val dateFormat = remember { SimpleDateFormat("dd MMM HH:mm:ss", Locale("id", "ID")) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("Log Audit Pelanggaran", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = "$sessionCount sesi tercatat • ${violations.size} pelanggaran lokal",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (violations.isNotEmpty() || sessionCount > 0) {
                    OutlinedButton(
                        onClick = { confirmClear = true },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = LockdownCrimson),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("clear_all_logs_button")
                    ) {
                        Icon(Icons.Default.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Bersihkan")
                    }
                }
            }
        }

        if (violations.isEmpty()) {
            item {
                Surface(
                    color = SecurityEmeraldContainer.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = SecurityEmerald,
                            modifier = Modifier.size(40.dp)
                        )
                        Text(
                            text = "Belum Ada Pelanggaran Tercatat",
                            style = MaterialTheme.typography.titleMedium,
                            color = OnSecurityEmeraldContainer
                        )
                        Text(
                            text = "Seluruh aktivitas keluar paksa, floating app, atau akses domain ilegal akan tercatat otomatis di database SQLite perangkat ini.",
                            style = MaterialTheme.typography.bodySmall,
                            color = OnSecurityEmeraldContainer.copy(alpha = 0.85f),
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        } else {
            items(violations, key = { it.id }) { log ->
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .background(LockdownCrimsonContainer, RoundedCornerShape(10.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = LockdownCrimson,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = ViolationType.labelIndonesian(log.type),
                                style = MaterialTheme.typography.titleSmall,
                                color = OnLockdownCrimsonContainer
                            )
                            Text(
                                text = log.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = dateFormat.format(Date(log.timestamp)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (log.sessionWasReset) {
                                    Text(
                                        text = "• SESI DIRESET",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = LockdownCrimson
                                    )
                                }
                            }
                        }
                        IconButton(onClick = { onDeleteLog(log.id) }) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Hapus log",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Bersihkan Semua Log Audit?") },
            text = {
                Text("Tindakan ini akan menghapus seluruh riwayat sesi ujian dan catatan pelanggaran dari database SQLite lokal.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        onClearAllLogs()
                        confirmClear = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = LockdownCrimson)
                ) {
                    Text("Hapus Semua")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("Batal") }
            }
        )
    }
}
