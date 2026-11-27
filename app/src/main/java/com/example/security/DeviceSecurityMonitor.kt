package com.example.security

import android.app.ActivityManager
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class DeviceSecurityState(
    val isOnline: Boolean = true,
    val connectedAudioDevices: List<String> = emptyList(),
    val isDndPermissionGranted: Boolean = false,
    val isDndActive: Boolean = false,
    val isScreenPinned: Boolean = false,
    val isInMultiWindow: Boolean = false,
    val batteryPercent: Int = 100,
    val isCharging: Boolean = false
) {
    val hasForbiddenAudioDevice: Boolean
        get() = connectedAudioDevices.isNotEmpty()
}

class DeviceSecurityMonitor(
    context: Context,
    private val onAudioDeviceConnected: (List<String>) -> Unit
) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val notificationManager =
        appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val activityManager =
        appContext.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager

    private val _state = MutableStateFlow(DeviceSecurityState())
    val state: StateFlow<DeviceSecurityState> = _state.asStateFlow()

    private var isStarted = false
    private var previousInterruptionFilter: Int? = null

    private val audioCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            val forbidden = refreshAudioDevices()
            if (forbidden.isNotEmpty()) {
                onAudioDeviceConnected(forbidden)
            }
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            refreshAudioDevices()
        }
    }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            _state.update { it.copy(isOnline = true) }
        }

        override fun onLost(network: Network) {
            _state.update { it.copy(isOnline = checkNetworkConnected()) }
        }

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            val hasNet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            _state.update { it.copy(isOnline = hasNet) }
        }
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent == null) return
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val pct = if (level >= 0 && scale > 0) (level * 100) / scale else 100
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
            _state.update { it.copy(batteryPercent = pct, isCharging = charging) }
        }
    }

    fun start() {
        if (isStarted) {
            refreshAll()
            return
        }
        isStarted = true
        runCatching {
            audioManager.registerAudioDeviceCallback(audioCallback, Handler(Looper.getMainLooper()))
        }
        runCatching {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            connectivityManager.registerNetworkCallback(request, networkCallback)
        }
        runCatching {
            val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appContext.registerReceiver(batteryReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                appContext.registerReceiver(batteryReceiver, filter)
            }
        }
        refreshAll()
    }

    fun stop() {
        if (!isStarted) return
        isStarted = false
        runCatching { audioManager.unregisterAudioDeviceCallback(audioCallback) }
        runCatching { connectivityManager.unregisterNetworkCallback(networkCallback) }
        runCatching { appContext.unregisterReceiver(batteryReceiver) }
    }

    fun refreshAll(isMultiWindow: Boolean? = null) {
        val online = runCatching { checkNetworkConnected() }.getOrDefault(true)
        val forbiddenAudio = runCatching { queryForbiddenAudioDevices() }.getOrDefault(emptyList())
        val dndGranted = runCatching { notificationManager.isNotificationPolicyAccessGranted }.getOrDefault(false)
        val dndActive = runCatching {
            notificationManager.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
        }.getOrDefault(false)
        val pinned = checkScreenPinned()
        _state.update { current ->
            current.copy(
                isOnline = online,
                connectedAudioDevices = forbiddenAudio,
                isDndPermissionGranted = dndGranted,
                isDndActive = dndActive,
                isScreenPinned = pinned,
                isInMultiWindow = isMultiWindow ?: current.isInMultiWindow
            )
        }
    }

    fun updateMultiWindowState(isMultiWindow: Boolean) {
        _state.update { it.copy(isInMultiWindow = isMultiWindow) }
    }

    fun checkScreenPinned(): Boolean {
        val pinned = runCatching {
            activityManager.lockTaskModeState != ActivityManager.LOCK_TASK_MODE_NONE
        }.getOrDefault(false)
        _state.update { it.copy(isScreenPinned = pinned) }
        return pinned
    }

    fun enableExamDnd(): Boolean {
        if (!notificationManager.isNotificationPolicyAccessGranted) return false
        return runCatching {
            if (previousInterruptionFilter == null) {
                previousInterruptionFilter = notificationManager.currentInterruptionFilter
            }
            // ALARMS-only silences calls/WhatsApp/notifications while keeping our alarm-stream siren loud!
            notificationManager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALARMS)
            refreshAll()
            true
        }.getOrDefault(false)
    }

    fun restorePreviousDnd() {
        val prev = previousInterruptionFilter ?: return
        if (!notificationManager.isNotificationPolicyAccessGranted) {
            previousInterruptionFilter = null
            return
        }
        runCatching {
            notificationManager.setInterruptionFilter(prev)
        }
        previousInterruptionFilter = null
        refreshAll()
    }

    fun buildDndSettingsIntent(): Intent {
        return Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun clearClipboard() {
        runCatching {
            val clipboard = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                clipboard.clearPrimaryClip()
            } else {
                clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
            }
        }
    }

    private fun refreshAudioDevices(): List<String> {
        val forbidden = queryForbiddenAudioDevices()
        _state.update { it.copy(connectedAudioDevices = forbidden) }
        return forbidden
    }

    private fun queryForbiddenAudioDevices(): List<String> {
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val labels = mutableListOf<String>()
        for (device in outputs) {
            val label = when (device.type) {
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth Audio (A2DP)"
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth Headset (SCO)"
                AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Headset Kabel"
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "Headphone Kabel"
                AudioDeviceInfo.TYPE_USB_HEADSET -> "Headset USB"
                AudioDeviceInfo.TYPE_USB_DEVICE -> "Perangkat Audio USB"
                else -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        (device.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                            device.type == AudioDeviceInfo.TYPE_BLE_SPEAKER)
                    ) {
                        "Bluetooth LE Audio"
                    } else {
                        null
                    }
                }
            }
            if (label != null && label !in labels) {
                labels.add(label)
            }
        }
        return labels
    }

    private fun checkNetworkConnected(): Boolean {
        val activeNetwork = connectivityManager.activeNetwork ?: return false
        val caps = connectivityManager.getNetworkCapabilities(activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
}
