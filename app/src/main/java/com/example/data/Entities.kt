package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.BuildConfig

@Entity(tableName = "exam_config")
data class ExamConfigEntity(
    @PrimaryKey val id: Int = 1,
    val sharedSecretKey: String,
    val adminPinHash: String,
    val adminPinSalt: String,
    val customUserAgent: String = DEFAULT_USER_AGENT,
    val requireScreenPinning: Boolean = true,
    val blockScreenshots: Boolean = true,
    val detectFocusLoss: Boolean = true,
    val lockDomain: Boolean = true,
    val blockCopyPaste: Boolean = true,
    val detectAudioDevices: Boolean = true,
    val enableDnd: Boolean = true,
    val autoResetSessionOnViolation: Boolean = true,
    val autoCheckUpdateOnStart: Boolean = true,
    val updateManifestUrl: String = "",
    val latestKnownVersionCode: Int = BuildConfig.VERSION_CODE,
    val latestKnownVersionName: String = BuildConfig.VERSION_NAME,
    val updateDownloadUrl: String = DEFAULT_UPDATE_DOWNLOAD_URL,
    val updateReleaseNotes: String = "Perbaikan performa dan keamanan LFC Exam.",
    val forceUpdateRequired: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
) {
    companion object {
        const val DEFAULT_USER_AGENT = "LFCExam-Moodle/1.1 (Android; SafeExam)"
        const val DEFAULT_SHARED_SECRET = "LFC-EXAM-EDU-2026"
        const val DEFAULT_ADMIN_PIN = "020717"
        const val LEGACY_DEFAULT_PIN = "123456"
        const val DEFAULT_UPDATE_DOWNLOAD_URL =
            "https://drive.google.com/drive/folders/1fvoybrDOGtRdGtxR6M6a_pWzgLsxYDhY?usp=sharing"
    }
}

@Entity(tableName = "exam_profiles")
data class ExamProfileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val examUrl: String,
    val allowedDomainsCsv: String = "",
    val isActive: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    companion object {
        const val DEFAULT_EXAM_NAME = "LMS Moodle LFC.Edu"
        const val DEFAULT_EXAM_URL = "https://s.id/link_edu"
    }
}

@Entity(tableName = "exam_sessions")
data class ExamSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val profileName: String,
    val examUrl: String,
    val resolvedHost: String = "",
    val startedAt: Long = System.currentTimeMillis(),
    val endedAt: Long? = null,
    val violationCount: Int = 0,
    val exitReason: String = EXIT_ACTIVE
) {
    companion object {
        const val EXIT_ACTIVE = "ACTIVE"
        const val EXIT_PROCTOR_PIN = "PROCTOR_PIN"
        const val EXIT_PROCTOR_QR = "PROCTOR_QR"
    }
}

@Entity(tableName = "violation_logs")
data class ViolationLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val timestamp: Long = System.currentTimeMillis(),
    val type: String,
    val detail: String,
    val sessionWasReset: Boolean = true
)

object ViolationType {
    const val FORCE_EXIT = "FORCE_EXIT"
    const val APP_SWITCH = "APP_SWITCH"
    const val FOCUS_LOST_OVERLAY = "FOCUS_LOST_OVERLAY"
    const val SPLIT_SCREEN = "SPLIT_SCREEN"
    const val UNPINNED_SCREEN = "UNPINNED_SCREEN"
    const val AUDIO_DEVICE_CONNECTED = "AUDIO_DEVICE_CONNECTED"
    const val BLOCKED_DOMAIN = "BLOCKED_DOMAIN"

    fun labelIndonesian(type: String): String = when (type) {
        FORCE_EXIT -> "Percobaan Keluar Paksa"
        APP_SWITCH -> "Pindah Aplikasi / Home / Recents"
        FOCUS_LOST_OVERLAY -> "Floating App / Kehilangan Fokus"
        SPLIT_SCREEN -> "Mode Split-Screen / Multi-Window"
        UNPINNED_SCREEN -> "Kunci Layar (Pinning) Dilepas"
        AUDIO_DEVICE_CONNECTED -> "Headset / Bluetooth Terdeteksi"
        BLOCKED_DOMAIN -> "Akses Domain Luar Diblokir"
        else -> "Pelanggaran Keamanan"
    }
}
