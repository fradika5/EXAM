package com.example.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.view.View
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.security.DomainPolicyGuard
import com.example.ui.theme.AcademicNavy900
import com.example.ui.theme.AcademicNavy950
import com.example.ui.theme.AlertAmber
import com.example.ui.theme.CobaltPrimaryLight
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LockdownCrimson
import com.example.ui.theme.SecurityEmerald
import com.example.viewmodel.ExamUiState
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private sealed interface WebJsDialogState {
    data class Alert(val message: String, val result: JsResult) : WebJsDialogState
    data class Confirm(val message: String, val result: JsResult) : WebJsDialogState
    data class Prompt(
        val message: String,
        val defaultValue: String,
        val result: JsPromptResult
    ) : WebJsDialogState
}

private class MoodleWebBridge(
    private val onPickerOpened: () -> Unit,
    private val onFormSubmitted: () -> Unit
) {
    @JavascriptInterface
    fun onNativeWebPickerOpened() {
        onPickerOpened()
    }

    @JavascriptInterface
    fun onFormSubmitted() {
        onFormSubmitted()
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ExamBrowserScreen(
    uiState: ExamUiState,
    onResolvedHost: (String) -> Unit,
    onBlockedDomain: (url: String, reason: String) -> Unit,
    onOpenProctorExit: () -> Unit,
    onRequestFileChooserGrace: () -> Unit,
    onNativeWebPickerOpened: () -> Unit,
    onWebFormSubmitted: () -> Unit
) {
    val activeProfile = uiState.activeProfile ?: return
    val config = uiState.config ?: return
    val startUrl = activeProfile.examUrl

    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var loadProgress by remember { mutableIntStateOf(0) }
    var loadErrorText by remember { mutableStateOf<String?>(null) }
    var clockText by remember { mutableStateOf(formatClockNow()) }
    var pendingFileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    var jsDialogState by remember { mutableStateOf<WebJsDialogState?>(null) }

    val domainGuard = remember(startUrl, activeProfile.allowedDomainsCsv, config.lockDomain) {
        DomainPolicyGuard(
            startUrl = startUrl,
            allowedDomainsCsv = activeProfile.allowedDomainsCsv,
            lockEnabled = config.lockDomain
        )
    }

    // Play-Policy compliant zero-permission document picker for Moodle assignment/quiz file uploads
    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        pendingFileCallback?.onReceiveValue(if (uri != null) arrayOf(uri) else null)
        pendingFileCallback = null
    }

    LaunchedEffect(Unit) {
        while (true) {
            clockText = formatClockNow()
            delay(15_000L)
        }
    }

    // Automatic Moodle session reset when violation occurs or proctor resumes clean exam
    LaunchedEffect(uiState.webViewResetCounter) {
        if (uiState.webViewResetCounter > 0) {
            val wv = webViewRef
            if (wv != null) {
                resetMoodleWebSession(wv, startUrl)
            }
        }
    }

    // Intercept Back button: allow navigating inside Moodle pages, NEVER exit Exam mode
    BackHandler(enabled = true) {
        val currentDialog = jsDialogState
        if (currentDialog != null) {
            when (currentDialog) {
                is WebJsDialogState.Alert -> currentDialog.result.confirm()
                is WebJsDialogState.Confirm -> currentDialog.result.cancel()
                is WebJsDialogState.Prompt -> currentDialog.result.cancel()
            }
            jsDialogState = null
            return@BackHandler
        }
        val wv = webViewRef
        if (wv != null && wv.canGoBack() && !uiState.lockdown.isActive) {
            wv.goBack()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            pendingFileCallback?.onReceiveValue(null)
            pendingFileCallback = null
            when (val d = jsDialogState) {
                is WebJsDialogState.Alert -> d.result.cancel()
                is WebJsDialogState.Confirm -> d.result.cancel()
                is WebJsDialogState.Prompt -> d.result.cancel()
                null -> Unit
            }
            jsDialogState = null
            webViewRef?.destroy()
            webViewRef = null
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(AcademicNavy900)
                .navigationBarsPadding()
                .testTag("exam_browser_screen")
        ) {
            // Ultra-slim institutional exam status & proctor command bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AcademicNavy900)
                    .statusBarsPadding()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    color = if (uiState.deviceState.isScreenPinned) {
                        SecurityEmerald.copy(alpha = 0.22f)
                    } else {
                        AlertAmber.copy(alpha = 0.24f)
                    },
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Shield,
                            contentDescription = null,
                            tint = if (uiState.deviceState.isScreenPinned) Color(0xFF34D399) else Color(0xFFFBBF24),
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = if (uiState.deviceState.isScreenPinned) {
                                stringResource(R.string.exam_locked_badge)
                            } else {
                                "TERPANTAU"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White
                        )
                    }
                }

                Text(
                    text = uiState.resolvedHost.ifBlank { activeProfile.name },
                    style = MaterialTheme.typography.labelMedium,
                    color = Color(0xFFCBD5E1),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                if (!uiState.deviceState.isOnline) {
                    Icon(
                        imageVector = Icons.Default.WifiOff,
                        contentDescription = "Offline",
                        tint = Color(0xFFF87171),
                        modifier = Modifier.size(16.dp)
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        imageVector = if (uiState.deviceState.isCharging) {
                            Icons.Default.BatteryChargingFull
                        } else {
                            Icons.Default.BatteryStd
                        },
                        contentDescription = null,
                        tint = Color(0xFF94A3B8),
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "${uiState.deviceState.batteryPercent}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFE2E8F0)
                    )
                }

                Text(
                    text = clockText,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                    color = Color.White
                )

                IconButton(
                    onClick = {
                        loadErrorText = null
                        webViewRef?.reload()
                    },
                    modifier = Modifier
                        .size(40.dp)
                        .testTag("exam_refresh_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = stringResource(R.string.cd_refresh_exam),
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Surface(
                    onClick = onOpenProctorExit,
                    color = LockdownCrimson.copy(alpha = 0.88f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.testTag("exam_proctor_exit_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ExitToApp,
                            contentDescription = stringResource(R.string.cd_proctor_exit),
                            tint = Color.White,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = stringResource(R.string.exam_exit_proctor),
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White
                        )
                    }
                }
            }

            if (loadProgress in 1..99) {
                LinearProgressIndicator(
                    progress = { loadProgress / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp),
                    color = CobaltPrimaryLight,
                    trackColor = AcademicNavy900
                )
            }

            AnimatedVisibility(visible = uiState.blockedUrlBanner != null) {
                Surface(
                    color = LockdownCrimson,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Block,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = uiState.blockedUrlBanner.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(Color.White)
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            webViewRef = this

                            // Disable OS Autofill & Save Password popups on login forms
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
                            }

                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.databaseEnabled = true
                            settings.loadsImagesAutomatically = true
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
                            settings.builtInZoomControls = true
                            settings.displayZoomControls = false
                            settings.setSupportMultipleWindows(false)
                            settings.javaScriptCanOpenWindowsAutomatically = false
                            settings.allowFileAccess = false
                            settings.allowContentAccess = true
                            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                            settings.cacheMode = WebSettings.LOAD_DEFAULT
                            @Suppress("DEPRECATION")
                            settings.saveFormData = false
                            if (config.customUserAgent.isNotBlank()) {
                                settings.userAgentString = config.customUserAgent
                            }

                            if (config.blockCopyPaste) {
                                isLongClickable = false
                                setOnLongClickListener { true }
                                isHapticFeedbackEnabled = false
                            }

                            addJavascriptInterface(
                                MoodleWebBridge(
                                    onPickerOpened = { post { onNativeWebPickerOpened() } },
                                    onFormSubmitted = { post { onWebFormSubmitted() } }
                                ),
                                "LfcExamBridge"
                            )

                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    loadProgress = newProgress
                                }

                                // Render Moodle JS alert/confirm/prompt inside Compose so no OS dialog steals window focus
                                override fun onJsAlert(
                                    view: WebView?,
                                    url: String?,
                                    message: String?,
                                    result: JsResult?
                                ): Boolean {
                                    if (result == null) return false
                                    jsDialogState = WebJsDialogState.Alert(message.orEmpty(), result)
                                    return true
                                }

                                override fun onJsConfirm(
                                    view: WebView?,
                                    url: String?,
                                    message: String?,
                                    result: JsResult?
                                ): Boolean {
                                    if (result == null) return false
                                    jsDialogState = WebJsDialogState.Confirm(message.orEmpty(), result)
                                    return true
                                }

                                override fun onJsPrompt(
                                    view: WebView?,
                                    url: String?,
                                    message: String?,
                                    defaultValue: String?,
                                    result: JsPromptResult?
                                ): Boolean {
                                    if (result == null) return false
                                    jsDialogState = WebJsDialogState.Prompt(
                                        message = message.orEmpty(),
                                        defaultValue = defaultValue.orEmpty(),
                                        result = result
                                    )
                                    return true
                                }

                                override fun onShowFileChooser(
                                    webView: WebView?,
                                    filePathCallback: ValueCallback<Array<Uri>>?,
                                    fileChooserParams: FileChooserParams?
                                ): Boolean {
                                    pendingFileCallback?.onReceiveValue(null)
                                    pendingFileCallback = filePathCallback
                                    onRequestFileChooserGrace()
                                    filePickerLauncher.launch(arrayOf("*/*"))
                                    return true
                                }
                            }

                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): Boolean {
                                    val targetUrl = request?.url?.toString() ?: return true
                                    return when (val decision = domainGuard.evaluateNavigation(targetUrl)) {
                                        DomainPolicyGuard.Decision.Allow -> false
                                        is DomainPolicyGuard.Decision.AllowAndCapturedHost -> {
                                            onResolvedHost(decision.host)
                                            false
                                        }
                                        is DomainPolicyGuard.Decision.Block -> {
                                            onBlockedDomain(targetUrl, decision.reason)
                                            true
                                        }
                                    }
                                }

                                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                    loadErrorText = null
                                    if (!url.isNullOrBlank()) {
                                        when (val decision = domainGuard.evaluateNavigation(url)) {
                                            is DomainPolicyGuard.Decision.AllowAndCapturedHost -> {
                                                onResolvedHost(decision.host)
                                            }
                                            is DomainPolicyGuard.Decision.Block -> {
                                                view?.stopLoading()
                                                onBlockedDomain(url, decision.reason)
                                            }
                                            DomainPolicyGuard.Decision.Allow -> Unit
                                        }
                                    }
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    view?.evaluateJavascript(
                                        DomainPolicyGuard.MOODLE_COMPAT_AND_AUTOFILL_JS,
                                        null
                                    )
                                    if (config.blockCopyPaste) {
                                        view?.evaluateJavascript(
                                            DomainPolicyGuard.ANTI_COPY_PASTE_JS,
                                            null
                                        )
                                    }
                                }

                                override fun onReceivedError(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                    error: WebResourceError?
                                ) {
                                    if (request?.isForMainFrame == true) {
                                        loadErrorText =
                                            "Gagal memuat halaman ujian (${error?.description ?: "Periksa koneksi internet"})."
                                    }
                                }
                            }

                            loadUrl(startUrl)
                        }
                    }
                )

                // Clean offline/error recovery overlay inside WebView viewport
                if (loadErrorText != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.background,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.WifiOff,
                                contentDescription = null,
                                tint = LockdownCrimson,
                                modifier = Modifier.size(52.dp)
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            Text(
                                text = "Halaman Ujian Tidak Dapat Dimuat",
                                style = MaterialTheme.typography.titleLarge
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = loadErrorText.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(20.dp))
                            Button(
                                onClick = {
                                    loadErrorText = null
                                    webViewRef?.loadUrl(startUrl)
                                },
                                modifier = Modifier.testTag("exam_retry_load_button")
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Muat Ulang Moodle")
                            }
                        }
                    }
                }
            }
        }

        // In-window Compose modal for Moodle JS alert/confirm/prompt (never triggers focus-loss violation)
        jsDialogState?.let { dialog ->
            WebJsDialogOverlay(
                dialog = dialog,
                onDismissed = { jsDialogState = null }
            )
        }
    }
}

@Composable
private fun WebJsDialogOverlay(
    dialog: WebJsDialogState,
    onDismissed: () -> Unit
) {
    var promptInput by remember(dialog) {
        mutableStateOf((dialog as? WebJsDialogState.Prompt)?.defaultValue.orEmpty())
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AcademicNavy950.copy(alpha = 0.65f))
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = {}
            )
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 420.dp)
                .testTag("moodle_js_dialog_overlay")
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = when (dialog) {
                        is WebJsDialogState.Alert -> "Informasi Ujian Moodle"
                        is WebJsDialogState.Confirm -> "Konfirmasi Ujian Moodle"
                        is WebJsDialogState.Prompt -> "Masukan Ujian Moodle"
                    },
                    style = MaterialTheme.typography.titleLarge
                )

                Text(
                    text = when (dialog) {
                        is WebJsDialogState.Alert -> dialog.message
                        is WebJsDialogState.Confirm -> dialog.message
                        is WebJsDialogState.Prompt -> dialog.message
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (dialog is WebJsDialogState.Prompt) {
                    OutlinedTextField(
                        value = promptInput,
                        onValueChange = { promptInput = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (dialog is WebJsDialogState.Confirm || dialog is WebJsDialogState.Prompt) {
                        OutlinedButton(
                            onClick = {
                                when (dialog) {
                                    is WebJsDialogState.Confirm -> dialog.result.cancel()
                                    is WebJsDialogState.Prompt -> dialog.result.cancel()
                                    else -> Unit
                                }
                                onDismissed()
                            }
                        ) {
                            Text("Batal")
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                    }

                    Button(
                        onClick = {
                            when (dialog) {
                                is WebJsDialogState.Alert -> dialog.result.confirm()
                                is WebJsDialogState.Confirm -> dialog.result.confirm()
                                is WebJsDialogState.Prompt -> dialog.result.confirm(promptInput)
                            }
                            onDismissed()
                        }
                    ) {
                        Text("OK")
                    }
                }
            }
        }
    }
}

private fun resetMoodleWebSession(webView: WebView, startUrl: String) {
    runCatching {
        webView.stopLoading()
        val cm = CookieManager.getInstance()
        cm.removeAllCookies(null)
        cm.flush()
        WebStorage.getInstance().deleteAllData()
        webView.clearCache(true)
        webView.clearFormData()
        webView.clearHistory()
        webView.loadUrl(startUrl)
    }
}

private fun formatClockNow(): String {
    return SimpleDateFormat("HH:mm", Locale("id", "ID")).format(Date())
}
