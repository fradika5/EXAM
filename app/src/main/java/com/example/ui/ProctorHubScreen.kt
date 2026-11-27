package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.ExamConfigEntity
import com.example.data.ExamProfileEntity
import com.example.ui.theme.AcademicNavy900
import com.example.viewmodel.ExamUiState

private data class ProctorTabItem(
    val labelRes: Int,
    val icon: ImageVector,
    val tag: String
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProctorHubScreen(
    uiState: ExamUiState,
    onNavigateBack: () -> Unit,
    onCreateProfile: (name: String, url: String, allowedDomains: String) -> Unit,
    onUpdateProfile: (ExamProfileEntity) -> Unit,
    onDeleteProfile: (ExamProfileEntity) -> Unit,
    onSelectActiveProfile: (Long) -> Unit,
    onUpdateSecurityConfig: ((ExamConfigEntity) -> ExamConfigEntity) -> Unit,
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
    onChangeAdminPin: (String) -> Unit,
    onDeleteViolationLog: (Long) -> Unit,
    onClearAllLogs: () -> Unit,
    onClearStatusMessage: () -> Unit
) {
    BackHandler(enabled = true) { onNavigateBack() }

    val tabs = remember {
        listOf(
            ProctorTabItem(R.string.admin_tab_key, Icons.Default.Key, "tab_proctor_key"),
            ProctorTabItem(R.string.admin_tab_profiles, Icons.Default.Bookmark, "tab_proctor_profiles"),
            ProctorTabItem(R.string.admin_tab_security, Icons.Default.Security, "tab_proctor_security"),
            ProctorTabItem(R.string.admin_tab_logs, Icons.Default.History, "tab_proctor_logs")
        )
    }

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.statusMessage) {
        val msg = uiState.statusMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            onClearStatusMessage()
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 680.dp

        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = "Panel Pengawas • LFC Exam",
                            style = MaterialTheme.typography.titleLarge,
                            color = Color.White
                        )
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = onNavigateBack,
                            modifier = Modifier.testTag("proctor_hub_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.cd_navigate_back),
                                tint = Color.White
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = AcademicNavy900)
                )
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar {
                        tabs.forEachIndexed { index, tab ->
                            NavigationBarItem(
                                selected = selectedTab == index,
                                onClick = { selectedTab = index },
                                icon = { Icon(tab.icon, contentDescription = null) },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag(tab.tag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail {
                        tabs.forEachIndexed { index, tab ->
                            NavigationRailItem(
                                selected = selectedTab == index,
                                onClick = { selectedTab = index },
                                icon = { Icon(tab.icon, contentDescription = null) },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag(tab.tag)
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    val cfg = uiState.config
                    when (selectedTab) {
                        0 -> ProctorDynamicKeyTab(uiState = uiState)
                        1 -> ProctorProfilesCrudTab(
                            uiState = uiState,
                            onCreateProfile = onCreateProfile,
                            onUpdateProfile = onUpdateProfile,
                            onDeleteProfile = onDeleteProfile,
                            onSelectActiveProfile = onSelectActiveProfile
                        )
                        2 -> if (cfg != null) {
                            ProctorSecurityTab(
                                config = cfg,
                                isCheckingUpdate = uiState.isCheckingUpdate,
                                onUpdateConfig = onUpdateSecurityConfig,
                                onSaveUpdatePolicy = onSaveUpdatePolicy,
                                onCheckUpdateNow = onCheckUpdateNow,
                                onRotateSecret = onRotateSecret,
                                onSaveManualSecret = onSaveManualSecret,
                                onChangeAdminPin = onChangeAdminPin
                            )
                        }
                        3 -> ProctorAuditLogsTab(
                            violations = uiState.violations,
                            sessionCount = uiState.sessions.size,
                            onDeleteLog = onDeleteViolationLog,
                            onClearAllLogs = onClearAllLogs
                        )
                    }
                }
            }
        }
    }
}
