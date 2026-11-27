package com.example.security

import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class AppUpdateInfo(
    val currentVersionCode: Int = BuildConfig.VERSION_CODE,
    val currentVersionName: String = BuildConfig.VERSION_NAME,
    val latestVersionCode: Int = BuildConfig.VERSION_CODE,
    val latestVersionName: String = BuildConfig.VERSION_NAME,
    val downloadUrl: String = "",
    val releaseNotes: String = "",
    val isMandatory: Boolean = false,
    val lastCheckedEpochMs: Long = 0L,
    val checkError: String? = null
) {
    val isUpdateAvailable: Boolean
        get() = latestVersionCode > currentVersionCode && downloadUrl.isNotBlank()

    val isExamBlockedByMandatoryUpdate: Boolean
        get() = isUpdateAvailable && isMandatory
}

object AppUpdateChecker {

    // Matches APK filenames in public Google Drive folder such as "LFC_Exam_v2.apk" or "LFC-Exam-v1.2.apk"
    private val driveApkVersionCodeRegex =
        Regex("""(?:LFC[_\-\s]*Exam|update)[_\-\s]*v?(\d+)(?:\.(\d+))?[^"<>]*\.apk""", RegexOption.IGNORE_CASE)

    suspend fun fetchRemoteUpdateManifest(
        manifestUrl: String,
        fallbackVersionCode: Int,
        fallbackVersionName: String,
        fallbackDownloadUrl: String,
        fallbackNotes: String,
        fallbackMandatory: Boolean
    ): AppUpdateInfo = withContext(Dispatchers.IO) {
        val baseInfo = AppUpdateInfo(
            currentVersionCode = BuildConfig.VERSION_CODE,
            currentVersionName = BuildConfig.VERSION_NAME,
            latestVersionCode = fallbackVersionCode,
            latestVersionName = fallbackVersionName.ifBlank { BuildConfig.VERSION_NAME },
            downloadUrl = fallbackDownloadUrl,
            releaseNotes = fallbackNotes,
            isMandatory = fallbackMandatory,
            lastCheckedEpochMs = System.currentTimeMillis()
        )

        val cleanedManifestUrl = manifestUrl.trim()
        if (cleanedManifestUrl.isNotBlank()) {
            return@withContext checkJsonManifest(
                cleanedManifestUrl,
                baseInfo,
                fallbackVersionCode,
                fallbackVersionName,
                fallbackDownloadUrl,
                fallbackNotes,
                fallbackMandatory
            )
        }

        // If no JSON manifest URL is set, automatically inspect the public Google Drive folder for newer APK filenames
        if (fallbackDownloadUrl.contains("drive.google.com/drive/folders/", ignoreCase = true)) {
            return@withContext checkGoogleDrivePublicFolder(fallbackDownloadUrl, baseInfo)
        }

        baseInfo
    }

    private fun checkJsonManifest(
        cleanedUrl: String,
        baseInfo: AppUpdateInfo,
        fallbackVersionCode: Int,
        fallbackVersionName: String,
        fallbackDownloadUrl: String,
        fallbackNotes: String,
        fallbackMandatory: Boolean
    ): AppUpdateInfo {
        return runCatching {
            val conn = (URL(cleanedUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 6000
                readTimeout = 6000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Cache-Control", "no-cache")
            }
            try {
                if (conn.responseCode in 200..299) {
                    val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val json = JSONObject(body)
                    val remoteCode = json.optInt("versionCode", fallbackVersionCode)
                    val remoteName = json.optString("versionName", fallbackVersionName)
                        .ifBlank { "1.$remoteCode" }
                    val remoteDownload = json.optString("downloadUrl", fallbackDownloadUrl).trim()
                    val remoteNotes = json.optString(
                        "releaseNotes",
                        fallbackNotes.ifBlank { "Pembaruan keamanan dan perbaikan stabilitas LFC Exam." }
                    )
                    val remoteMandatory = json.optBoolean("mandatory", fallbackMandatory)
                    baseInfo.copy(
                        latestVersionCode = maxOf(remoteCode, fallbackVersionCode),
                        latestVersionName = remoteName,
                        downloadUrl = remoteDownload.ifBlank { fallbackDownloadUrl },
                        releaseNotes = remoteNotes,
                        isMandatory = remoteMandatory || fallbackMandatory,
                        checkError = null
                    )
                } else {
                    baseInfo.copy(checkError = "Server update merespons HTTP ${conn.responseCode}")
                }
            } finally {
                conn.disconnect()
            }
        }.getOrElse { e ->
            baseInfo.copy(checkError = "Gagal memeriksa server update (${e.localizedMessage ?: "Offline"})")
        }
    }

    private fun checkGoogleDrivePublicFolder(
        folderUrl: String,
        baseInfo: AppUpdateInfo
    ): AppUpdateInfo {
        return runCatching {
            val conn = (URL(folderUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 6000
                readTimeout = 6000
                setRequestProperty("Cache-Control", "no-cache")
            }
            try {
                if (conn.responseCode in 200..299) {
                    val html = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    var highestDetectedCode = baseInfo.latestVersionCode
                    var highestDetectedName = baseInfo.latestVersionName

                    for (match in driveApkVersionCodeRegex.findAll(html)) {
                        val major = match.groupValues.getOrNull(1)?.toIntOrNull() ?: continue
                        val minor = match.groupValues.getOrNull(2)?.toIntOrNull()
                        // Support both "LFC_Exam_v2.apk" (versionCode=2) and "LFC_Exam_v1.2.apk" (versionCode=2)
                        val detectedCode = when {
                            major > 1 && minor == null -> major
                            major == 1 && minor != null && minor > 0 -> 1 + minor
                            major > 1 && minor != null -> major * 10 + minor
                            else -> major
                        }
                        if (detectedCode > highestDetectedCode) {
                            highestDetectedCode = detectedCode
                            highestDetectedName = if (minor != null) "$major.$minor" else "$major.0"
                        }
                    }

                    baseInfo.copy(
                        latestVersionCode = highestDetectedCode,
                        latestVersionName = highestDetectedName,
                        checkError = null
                    )
                } else {
                    baseInfo
                }
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(baseInfo)
    }
}
