package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColor
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.ViolationType
import com.example.ui.theme.AcademicNavy900
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LockdownCrimson
import com.example.ui.theme.LockdownCrimsonDark
import com.example.ui.theme.LockdownCrimsonDeep
import com.example.ui.theme.SecurityEmerald
import com.example.viewmodel.LockdownState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LockdownOverlay(
    lockdown: LockdownState,
    violationCount: Int,
    onVerifyPin: (String) -> Unit,
    onScanQr: () -> Unit,
    onResumeCleanExam: () -> Unit,
    onFinishAndExit: () -> Unit
) {
    // Hard-block Android Back button during lockdown
    BackHandler(enabled = true) {}

    val infiniteTransition = rememberInfiniteTransition(label = "siren_pulse")
    val pulseColor by infiniteTransition.animateColor(
        initialValue = LockdownCrimson,
        targetValue = LockdownCrimsonDark,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 550),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_crimson"
    )

    var pinInput by remember { mutableStateOf("") }
    val timeText = remember(lockdown.timestamp) {
        SimpleDateFormat("HH:mm:ss", Locale("id", "ID")).format(Date(lockdown.timestamp))
    }

    val backgroundBrush = if (lockdown.proctorVerified) {
        Brush.verticalGradient(listOf(AcademicNavy900, Color(0xFF064E3B)))
    } else {
        Brush.verticalGradient(listOf(LockdownCrimsonDeep, pulseColor))
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(backgroundBrush)
            .safeDrawingPadding()
            .padding(20.dp)
            .testTag("lockdown_overlay"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Pulsing Siren / Verified Header Icon
            Box(
                modifier = Modifier
                    .size(76.dp)
                    .background(
                        color = if (lockdown.proctorVerified) SecurityEmerald else Color.White.copy(alpha = 0.18f),
                        shape = CircleShape
                    )
                    .border(
                        width = 2.dp,
                        color = Color.White.copy(alpha = 0.65f),
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (lockdown.proctorVerified) {
                        Icons.Default.CheckCircle
                    } else {
                        Icons.Default.NotificationsActive
                    },
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(40.dp)
                )
            }

            Text(
                text = if (lockdown.proctorVerified) {
                    "VERIFIKASI PENGAWAS BERHASIL"
                } else {
                    stringResource(R.string.lockdown_title)
                },
                style = MaterialTheme.typography.headlineMedium,
                color = Color.White,
                textAlign = TextAlign.Center
            )

            if (!lockdown.proctorVerified) {
                Surface(
                    color = Color.Black.copy(alpha = 0.35f),
                    shape = RoundedCornerShape(99.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = null,
                            tint = Color(0xFFFDE047),
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "SIRINE AKTIF • PELANGGARAN KE-$violationCount • $timeText",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White
                        )
                    }
                }
            }

            // Violation detail card
            Surface(
                color = Color.Black.copy(alpha = 0.30f),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        width = 1.dp,
                        color = Color.White.copy(alpha = 0.25f),
                        shape = RoundedCornerShape(18.dp)
                    )
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = ViolationType.labelIndonesian(lockdown.violationType),
                        style = MaterialTheme.typography.titleMedium,
                        color = Color(0xFFFECACA),
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = lockdown.violationDetail,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White
                    )
                    if (lockdown.sessionWasReset) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Surface(
                            color = Color.White.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                text = "Sesi login & cookie Moodle telah direset otomatis.",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFFFDE68A),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }

            // Proctor Verification Card
            Surface(
                color = Color.White,
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth(),
                tonalElevation = 8.dp
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (!lockdown.proctorVerified) {
                        Text(
                            text = "Otorisasi Pengawas untuk Mematikan Sirine",
                            style = MaterialTheme.typography.titleMedium,
                            color = AcademicNavy900
                        )
                        Text(
                            text = stringResource(R.string.lockdown_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF475569)
                        )

                        OutlinedTextField(
                            value = pinInput,
                            onValueChange = { next ->
                                if (next.length <= 6 && next.all { it.isDigit() }) {
                                    pinInput = next
                                }
                            },
                            label = { Text(stringResource(R.string.proctor_auth_pin_hint)) },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.titleLarge.copy(
                                fontFamily = JetBrainsMonoFamily,
                                color = AcademicNavy900
                            ),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            visualTransformation = PasswordVisualTransformation(),
                            isError = lockdown.authError != null,
                            supportingText = lockdown.authError?.let { err -> { Text(err) } },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = LockdownCrimson,
                                focusedLabelColor = LockdownCrimson,
                                unfocusedTextColor = AcademicNavy900,
                                focusedTextColor = AcademicNavy900
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("lockdown_pin_input")
                        )

                        Button(
                            onClick = { onVerifyPin(pinInput) },
                            enabled = pinInput.length == 6,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = LockdownCrimson,
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("lockdown_verify_pin_button")
                        ) {
                            Text("Matikan Sirine & Verifikasi PIN")
                        }

                        OutlinedButton(
                            onClick = onScanQr,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("lockdown_scan_qr_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.QrCodeScanner,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Scan QR Pengawas")
                        }
                    } else {
                        Text(
                            text = "Sirine Dimatikan — Pilih Tindakan Pengawas",
                            style = MaterialTheme.typography.titleMedium,
                            color = AcademicNavy900
                        )
                        Text(
                            text = "Pengawas dapat mengizinkan siswa memulai ulang login Moodle atau mengakhiri sesi ujian ini.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF475569)
                        )

                        Button(
                            onClick = onResumeCleanExam,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = CobaltPrimary,
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("lockdown_resume_exam_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Lanjutkan Ujian (Muat Ulang Bersih)")
                        }

                        OutlinedButton(
                            onClick = onFinishAndExit,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("lockdown_exit_exam_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ExitToApp,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Akhiri & Keluar ke Lobi")
                        }
                    }
                }
            }
        }
    }
}
