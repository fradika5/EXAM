package com.example.security

import android.util.Base64
import org.json.JSONObject
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object CryptoAuthEngine {

    const val TOTP_WINDOW_SECONDS: Long = 300L // 5-minute dynamic PIN window
    private const val EXIT_QR_PREFIX = "EXG_EXIT:"
    private const val CONFIG_QR_PREFIX = "EXG_CFG:"

    data class DynamicPinSnapshot(
        val pin: String,
        val secondsRemaining: Int,
        val progress: Float,
        val windowIndex: Long
    )

    data class ConfigQrPayload(
        val profileName: String,
        val examUrl: String,
        val allowedDomainsCsv: String,
        val userAgent: String,
        val sharedSecret: String,
        val minVersionCode: Int = 1,
        val updateDownloadUrl: String = "",
        val forceUpdate: Boolean = false
    )

    fun generateSalt(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun generateRandomSecretKey(): String {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val random = SecureRandom()
        return (1..4).joinToString("-") {
            (1..4).map { alphabet[random.nextInt(alphabet.length)] }.joinToString("")
        }
    }

    fun hashPin(pin: String, salt: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val input = "$salt:$pin".toByteArray(Charsets.UTF_8)
        return digest.digest(input).joinToString("") { "%02x".format(it) }
    }

    fun currentDynamicPin(secretKey: String, nowMs: Long = System.currentTimeMillis()): DynamicPinSnapshot {
        val epochSec = nowMs / 1000L
        val windowIndex = epochSec / TOTP_WINDOW_SECONDS
        val elapsedInWindow = (epochSec % TOTP_WINDOW_SECONDS).toInt()
        val secondsRemaining = (TOTP_WINDOW_SECONDS - elapsedInWindow).toInt().coerceAtLeast(1)
        val progress = secondsRemaining.toFloat() / TOTP_WINDOW_SECONDS.toFloat()
        val pin = computeTotpForWindow(secretKey, windowIndex)
        return DynamicPinSnapshot(
            pin = pin,
            secondsRemaining = secondsRemaining,
            progress = progress,
            windowIndex = windowIndex
        )
    }

    fun verifyDynamicPin(
        candidatePin: String,
        secretKey: String,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val cleaned = candidatePin.trim()
        if (cleaned.length != 6 || !cleaned.all { it.isDigit() }) return false
        val currentWindow = (nowMs / 1000L) / TOTP_WINDOW_SECONDS
        // Accept current window and +/- 1 window for offline device clock tolerance
        for (offset in -1L..1L) {
            if (constantTimeEquals(cleaned, computeTotpForWindow(secretKey, currentWindow + offset))) {
                return true
            }
        }
        return false
    }

    fun buildExitQrPayload(secretKey: String, nowMs: Long = System.currentTimeMillis()): String {
        val snapshot = currentDynamicPin(secretKey, nowMs)
        val sig = computeShortSignature(secretKey, "EXIT:${snapshot.pin}:${snapshot.windowIndex}")
        return "$EXIT_QR_PREFIX${snapshot.pin}|${snapshot.windowIndex}|$sig"
    }

    fun verifyExitQrPayload(
        rawQr: String,
        secretKey: String,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val trimmed = rawQr.trim()
        if (trimmed.startsWith(EXIT_QR_PREFIX)) {
            val parts = trimmed.removePrefix(EXIT_QR_PREFIX).split("|")
            if (parts.size < 3) return false
            val pin = parts[0]
            val windowIdx = parts[1].toLongOrNull() ?: return false
            val sig = parts[2]
            val currentWindow = (nowMs / 1000L) / TOTP_WINDOW_SECONDS
            if (kotlin.math.abs(currentWindow - windowIdx) > 1L) return false
            val expectedPin = computeTotpForWindow(secretKey, windowIdx)
            val expectedSig = computeShortSignature(secretKey, "EXIT:$pin:$windowIdx")
            return constantTimeEquals(pin, expectedPin) && constantTimeEquals(sig, expectedSig)
        }
        return verifyDynamicPin(trimmed, secretKey, nowMs)
    }

    fun buildConfigQrPayload(payload: ConfigQrPayload): String {
        val json = JSONObject().apply {
            put("n", payload.profileName)
            put("u", payload.examUrl)
            put("d", payload.allowedDomainsCsv)
            put("a", payload.userAgent)
            put("s", payload.sharedSecret)
            put("v", payload.minVersionCode)
            put("dl", payload.updateDownloadUrl)
            put("fu", payload.forceUpdate)
        }
        val encoded = Base64.encodeToString(
            json.toString().toByteArray(Charsets.UTF_8),
            Base64.NO_WRAP or Base64.URL_SAFE
        )
        return "$CONFIG_QR_PREFIX$encoded"
    }

    fun parseConfigQrPayload(rawQr: String): ConfigQrPayload? {
        val trimmed = rawQr.trim()
        if (trimmed.startsWith(CONFIG_QR_PREFIX)) {
            return runCatching {
                val b64 = trimmed.removePrefix(CONFIG_QR_PREFIX)
                val jsonStr = String(
                    Base64.decode(b64, Base64.NO_WRAP or Base64.URL_SAFE),
                    Charsets.UTF_8
                )
                val obj = JSONObject(jsonStr)
                val url = obj.optString("u").trim()
                if (url.isBlank()) return null
                ConfigQrPayload(
                    profileName = obj.optString("n", "Ujian LFC.Edu").trim(),
                    examUrl = url,
                    allowedDomainsCsv = obj.optString("d", "").trim(),
                    userAgent = obj.optString("a", "").trim(),
                    sharedSecret = obj.optString("s", "").trim(),
                    minVersionCode = obj.optInt("v", 1),
                    updateDownloadUrl = obj.optString("dl", "").trim(),
                    forceUpdate = obj.optBoolean("fu", false)
                )
            }.getOrNull()
        }
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("s.id/", ignoreCase = true)
        ) {
            return ConfigQrPayload(
                profileName = "Ujian LFC.Edu",
                examUrl = trimmed,
                allowedDomainsCsv = "",
                userAgent = "",
                sharedSecret = ""
            )
        }
        return null
    }

    private fun computeTotpForWindow(secretKey: String, windowIndex: Long): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secretKey.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        val counterBytes = ByteBuffer.allocate(8).putLong(windowIndex).array()
        val hash = mac.doFinal(counterBytes)
        val offset = hash[hash.size - 1].toInt() and 0x0F
        val binary = ((hash[offset].toInt() and 0x7F) shl 24) or
            ((hash[offset + 1].toInt() and 0xFF) shl 16) or
            ((hash[offset + 2].toInt() and 0xFF) shl 8) or
            (hash[offset + 3].toInt() and 0xFF)
        val otp = binary % 1_000_000
        return "%06d".format(otp)
    }

    private fun computeShortSignature(secretKey: String, data: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secretKey.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        val hash = mac.doFinal(data.toByteArray(Charsets.UTF_8))
        return hash.take(4).joinToString("") { "%02x".format(it) }
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        var diff = 0
        for (i in a.indices) {
            diff = diff or (a[i].code xor b[i].code)
        }
        return diff == 0
    }
}
