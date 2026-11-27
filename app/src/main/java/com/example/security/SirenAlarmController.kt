package com.example.security

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.sin

class SirenAlarmController(context: Context) {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val isPlaying = AtomicBoolean(false)
    private var previousAlarmVolume: Int = -1
    private var audioTrack: AudioTrack? = null
    private var sirenThread: Thread? = null

    fun isSirenActive(): Boolean = isPlaying.get()

    fun startSiren() {
        if (!isPlaying.compareAndSet(false, true)) {
            enforceMaxAlarmVolume()
            return
        }

        runCatching {
            previousAlarmVolume = audioManager.getStreamVolume(AudioManager.STREAM_ALARM)
            enforceMaxAlarmVolume()
        }

        startVibration()

        val sampleRate = 22050
        val bufferSamples = sampleRate // 1 second repeating urgent dual-tone sweep
        val pcmBuffer = ShortArray(bufferSamples)
        var phase = 0.0
        for (i in 0 until bufferSamples) {
            val t = i.toDouble() / sampleRate.toDouble()
            // Alternating urgent emergency siren sweep between 780Hz and 1380Hz
            val sweep = 0.5 * (1.0 - kotlin.math.cos(2.0 * PI * 1.5 * t))
            val freq = 780.0 + (600.0 * sweep)
            phase += 2.0 * PI * freq / sampleRate.toDouble()
            val harmonic = 0.78 * sin(phase) + 0.22 * sin(phase * 2.0)
            pcmBuffer[i] = (harmonic * Short.MAX_VALUE * 0.95).toInt().toShort()
        }

        sirenThread = Thread {
            var track: AudioTrack? = null
            try {
                val minBuf = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(bufferSamples * 2)

                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuf)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()

                audioTrack = track
                track.play()

                while (isPlaying.get()) {
                    enforceMaxAlarmVolume()
                    val written = track.write(pcmBuffer, 0, pcmBuffer.size)
                    if (written < 0) break
                }
            } catch (_: Throwable) {
                // Gracefully avoid crashes on headless/emulator audio hiccups
            } finally {
                runCatching {
                    track?.stop()
                    track?.release()
                }
                audioTrack = null
            }
        }.apply {
            name = "ExamGuardSirenThread"
            isDaemon = true
            start()
        }
    }

    fun enforceMaxAlarmVolume() {
        if (!isPlaying.get()) return
        runCatching {
            val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            val currentVol = audioManager.getStreamVolume(AudioManager.STREAM_ALARM)
            if (currentVol < maxVol) {
                audioManager.setStreamVolume(AudioManager.STREAM_ALARM, maxVol, 0)
            }
        }
    }

    fun stopSiren() {
        if (!isPlaying.compareAndSet(true, false)) return

        runCatching {
            audioTrack?.pause()
            audioTrack?.flush()
            audioTrack?.stop()
        }
        sirenThread?.interrupt()
        sirenThread = null
        stopVibration()

        if (previousAlarmVolume >= 0) {
            runCatching {
                audioManager.setStreamVolume(
                    AudioManager.STREAM_ALARM,
                    previousAlarmVolume,
                    0
                )
            }
            previousAlarmVolume = -1
        }
    }

    private fun startVibration() {
        runCatching {
            val pattern = longArrayOf(0L, 450L, 200L, 450L, 300L)
            val vibrator = getVibrator()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(VibrationEffect.createWaveform(pattern, 0))
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(pattern, 0)
            }
        }
    }

    private fun stopVibration() {
        runCatching {
            getVibrator()?.cancel()
        }
    }

    private fun getVibrator(): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }
}
