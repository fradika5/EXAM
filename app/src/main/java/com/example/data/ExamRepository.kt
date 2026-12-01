package com.example.data

import com.example.BuildConfig
import com.example.security.CryptoAuthEngine
import kotlinx.coroutines.flow.Flow

class ExamRepository(private val dao: ExamDao) {

    val configFlow: Flow<ExamConfigEntity?> = dao.observeConfig()
    val profilesFlow: Flow<List<ExamProfileEntity>> = dao.observeProfiles()
    val activeProfileFlow: Flow<ExamProfileEntity?> = dao.observeActiveProfile()
    val sessionsFlow: Flow<List<ExamSessionEntity>> = dao.observeSessions()
    val violationsFlow: Flow<List<ViolationLogEntity>> = dao.observeViolationLogs()

    suspend fun ensureDefaultsInitialized() {
        val existingConfig = dao.getConfigOnce()
        if (existingConfig == null) {
            val salt = CryptoAuthEngine.generateSalt()
            val hash = CryptoAuthEngine.hashPin(ExamConfigEntity.DEFAULT_ADMIN_PIN, salt)
            dao.upsertConfig(
                ExamConfigEntity(
                    id = 1,
                    sharedSecretKey = ExamConfigEntity.DEFAULT_SHARED_SECRET,
                    adminPinHash = hash,
                    adminPinSalt = salt,
                    customUserAgent = ExamConfigEntity.DEFAULT_USER_AGENT
                )
            )
        } else {
            // Automatically migrate any legacy 123456 PIN hash to 020717, update default Drive URL, and sync installed version
            val legacyHash = CryptoAuthEngine.hashPin(
                ExamConfigEntity.LEGACY_DEFAULT_PIN,
                existingConfig.adminPinSalt
            )
            val pinNeedsMigration = existingConfig.adminPinHash == legacyHash
            val urlNeedsMigration = existingConfig.updateDownloadUrl.isBlank() ||
                existingConfig.updateDownloadUrl == "https://s.id/link_edu"
            val versionNeedsSync = existingConfig.latestKnownVersionCode < BuildConfig.VERSION_CODE

            if (pinNeedsMigration || urlNeedsMigration || versionNeedsSync) {
                val newSalt = if (pinNeedsMigration) CryptoAuthEngine.generateSalt() else existingConfig.adminPinSalt
                val newHash = if (pinNeedsMigration) {
                    CryptoAuthEngine.hashPin(ExamConfigEntity.DEFAULT_ADMIN_PIN, newSalt)
                } else {
                    existingConfig.adminPinHash
                }
                val newDownloadUrl = if (urlNeedsMigration) {
                    ExamConfigEntity.DEFAULT_UPDATE_DOWNLOAD_URL
                } else {
                    existingConfig.updateDownloadUrl
                }
                val newVersionCode = maxOf(existingConfig.latestKnownVersionCode, BuildConfig.VERSION_CODE)
                val newVersionName = if (versionNeedsSync) {
                    BuildConfig.VERSION_NAME
                } else {
                    existingConfig.latestKnownVersionName
                }
                dao.upsertConfig(
                    existingConfig.copy(
                        adminPinHash = newHash,
                        adminPinSalt = newSalt,
                        updateDownloadUrl = newDownloadUrl,
                        latestKnownVersionCode = newVersionCode,
                        latestKnownVersionName = newVersionName,
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
        }

        val existingProfiles = dao.getAllProfilesOnce()
        if (existingProfiles.isEmpty()) {
            dao.insertProfile(
                ExamProfileEntity(
                    name = ExamProfileEntity.DEFAULT_EXAM_NAME,
                    examUrl = ExamProfileEntity.DEFAULT_EXAM_URL,
                    allowedDomainsCsv = "",
                    isActive = true
                )
            )
        } else if (existingProfiles.none { it.isActive }) {
            dao.setActiveProfile(existingProfiles.first().id)
        }
    }

    suspend fun getConfigOnce(): ExamConfigEntity {
        ensureDefaultsInitialized()
        return dao.getConfigOnce()!!
    }

    suspend fun saveConfig(config: ExamConfigEntity) {
        dao.upsertConfig(config.copy(id = 1, updatedAt = System.currentTimeMillis()))
    }

    suspend fun updateAdminPin(newPin: String) {
        val current = getConfigOnce()
        val salt = CryptoAuthEngine.generateSalt()
        val hash = CryptoAuthEngine.hashPin(newPin, salt)
        dao.upsertConfig(
            current.copy(
                adminPinHash = hash,
                adminPinSalt = salt,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun verifyAdminPin(pin: String): Boolean {
        val cleaned = pin.trim()
        val current = getConfigOnce()
        val candidateHash = CryptoAuthEngine.hashPin(cleaned, current.adminPinSalt)
        return candidateHash == current.adminPinHash
    }

    /**
     * Verifies either the 6-digit Dynamic TOTP PIN OR the Proctor Master PIN (020717 / custom admin PIN).
     */
    suspend fun verifyProctorExitOrMasterPin(pin: String): Boolean {
        val cleaned = pin.trim()
        val current = getConfigOnce()
        if (CryptoAuthEngine.verifyDynamicPin(cleaned, current.sharedSecretKey)) {
            return true
        }
        return verifyAdminPin(cleaned)
    }

    // --- Exam Profiles CRUD ---
    suspend fun createProfile(
        name: String,
        examUrl: String,
        allowedDomainsCsv: String,
        activateImmediately: Boolean = true
    ): Long {
        val normalizedUrl = normalizeUrl(examUrl)
        val id = dao.insertProfile(
            ExamProfileEntity(
                name = name.trim().ifBlank { "Ujian Moodle" },
                examUrl = normalizedUrl,
                allowedDomainsCsv = allowedDomainsCsv.trim(),
                isActive = false
            )
        )
        if (activateImmediately) {
            dao.setActiveProfile(id)
        }
        return id
    }

    suspend fun updateProfile(profile: ExamProfileEntity) {
        dao.updateProfile(
            profile.copy(
                name = profile.name.trim().ifBlank { "Ujian Moodle" },
                examUrl = normalizeUrl(profile.examUrl),
                allowedDomainsCsv = profile.allowedDomainsCsv.trim(),
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun deleteProfile(profile: ExamProfileEntity) {
        val all = dao.getAllProfilesOnce()
        if (all.size <= 1) return
        dao.deleteProfile(profile)
        if (profile.isActive) {
            val remaining = dao.getAllProfilesOnce()
            remaining.firstOrNull()?.let { dao.setActiveProfile(it.id) }
        }
    }

    suspend fun setActiveProfile(profileId: Long) {
        dao.setActiveProfile(profileId)
    }

    suspend fun applyQrConfiguration(payload: CryptoAuthEngine.ConfigQrPayload) {
        val currentConfig = getConfigOnce()
        dao.upsertConfig(
            currentConfig.copy(
                sharedSecretKey = payload.sharedSecret.ifBlank { currentConfig.sharedSecretKey },
                customUserAgent = payload.userAgent.ifBlank { currentConfig.customUserAgent },
                latestKnownVersionCode = maxOf(currentConfig.latestKnownVersionCode, payload.minVersionCode),
                updateDownloadUrl = payload.updateDownloadUrl.ifBlank { currentConfig.updateDownloadUrl },
                forceUpdateRequired = payload.forceUpdate || currentConfig.forceUpdateRequired,
                updatedAt = System.currentTimeMillis()
            )
        )
        val normalizedUrl = normalizeUrl(payload.examUrl)
        val existing = dao.getAllProfilesOnce().firstOrNull {
            it.examUrl.equals(normalizedUrl, ignoreCase = true)
        }
        if (existing != null) {
            dao.updateProfile(
                existing.copy(
                    name = payload.profileName.ifBlank { existing.name },
                    allowedDomainsCsv = payload.allowedDomainsCsv,
                    updatedAt = System.currentTimeMillis()
                )
            )
            dao.setActiveProfile(existing.id)
        } else {
            createProfile(
                name = payload.profileName.ifBlank { "Ujian QR Pengawas" },
                examUrl = normalizedUrl,
                allowedDomainsCsv = payload.allowedDomainsCsv,
                activateImmediately = true
            )
        }
    }

    // --- Sessions & Violation Logs CRUD ---
    suspend fun startSession(profileName: String, examUrl: String): Long {
        return dao.insertSession(
            ExamSessionEntity(
                profileName = profileName,
                examUrl = examUrl,
                startedAt = System.currentTimeMillis(),
                exitReason = ExamSessionEntity.EXIT_ACTIVE
            )
        )
    }

    suspend fun updateSessionResolvedHost(sessionId: Long, host: String) {
        dao.updateSessionResolvedHost(sessionId, host)
    }

    suspend fun recordViolation(
        sessionId: Long,
        type: String,
        detail: String,
        sessionWasReset: Boolean
    ): Long {
        if (sessionId > 0L) {
            dao.incrementSessionViolations(sessionId)
        }
        return dao.insertViolationLog(
            ViolationLogEntity(
                sessionId = sessionId,
                timestamp = System.currentTimeMillis(),
                type = type,
                detail = detail,
                sessionWasReset = sessionWasReset
            )
        )
    }

    suspend fun finishSession(sessionId: Long, exitReason: String) {
        if (sessionId > 0L) {
            dao.finishSession(
                sessionId = sessionId,
                endedAt = System.currentTimeMillis(),
                exitReason = exitReason
            )
        }
    }

    suspend fun deleteViolationLog(logId: Long) {
        dao.deleteViolationLogById(logId)
    }

    suspend fun clearAllAuditData() {
        dao.clearAllViolationLogs()
        dao.clearAllSessions()
    }

    companion object {
        fun normalizeUrl(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return ExamProfileEntity.DEFAULT_EXAM_URL
            return if (trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true)
            ) {
                trimmed
            } else {
                "https://$trimmed"
            }
        }
    }
}
