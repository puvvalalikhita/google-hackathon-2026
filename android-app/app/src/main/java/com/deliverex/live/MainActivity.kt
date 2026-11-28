package com.deliverex.live

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.deliverex.live.ui.DeliverExViewModel
import com.deliverex.live.ui.components.AppUpdateBanner
import com.deliverex.live.ui.components.DamagePhotoConfirmDialog
import com.deliverex.live.ui.components.ExportPreviewDialog
import com.deliverex.live.ui.components.LoginScreen
import com.deliverex.live.ui.components.OwnerPinDialog
import com.deliverex.live.ui.components.ProofLightboxDialog
import com.deliverex.live.ui.components.ServerAndPrivacyDialog
import com.deliverex.live.ui.components.StatusPill
import com.deliverex.live.ui.components.WorkerLogoBadge
import com.deliverex.live.ui.components.createTempCameraUri
import com.deliverex.live.ui.components.decodeBitmapFromUri
import com.deliverex.live.update.AppNotificationManager
import com.deliverex.live.ui.screens.CommercialSaaSScreen
import com.deliverex.live.ui.screens.InsightsRoiScreen
import com.deliverex.live.ui.screens.LiveCallScreen
import com.deliverex.live.ui.screens.ManagerOpsScreen
import com.deliverex.live.ui.screens.WhatsAppOpsScreen
import com.deliverex.live.ui.theme.DeliverExTheme
import com.deliverex.live.ui.theme.LocalDeliverExPalette

class MainActivity : ComponentActivity() {
    private var triggerUpdateOnLaunch by mutableStateOf(false)
    private var updateUrlFromNotif by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleUpdateIntent(intent)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        setContent {
            DeliverExRootApp(
                triggerUpdateOnLaunch = triggerUpdateOnLaunch,
                updateUrlFromNotif = updateUrlFromNotif,
                onConsumedUpdateIntent = {
                    triggerUpdateOnLaunch = false
                    updateUrlFromNotif = null
                }
            )
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleUpdateIntent(intent)
    }

    private fun handleUpdateIntent(intent: android.content.Intent?) {
        if (intent?.getBooleanExtra(AppNotificationManager.EXTRA_TRIGGER_UPDATE, false) == true) {
            triggerUpdateOnLaunch = true
            updateUrlFromNotif = intent.getStringExtra(AppNotificationManager.EXTRA_UPDATE_APK_URL)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeliverExRootApp(
    vm: DeliverExViewModel = viewModel(),
    triggerUpdateOnLaunch: Boolean = false,
    updateUrlFromNotif: String? = null,
    onConsumedUpdateIntent: () -> Unit = {}
) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var showSettings by remember { mutableStateOf(false) }
    var pendingCameraUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var pendingProofBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var zoomedProofUrl by remember { mutableStateOf<String?>(null) }

    var pendingActionAfterMic by remember { mutableStateOf<(() -> Unit)?>(null) }
    var pendingActionAfterCam by remember { mutableStateOf<(() -> Unit)?>(null) }

    val nativeCameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { ok ->
        val uri = pendingCameraUri
        if (ok && uri != null) {
            pendingProofBitmap = decodeBitmapFromUri(context, uri)
        }
    }

    val galleryProofLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            pendingProofBitmap = decodeBitmapFromUri(context, uri)
        }
    }

    fun launchNativeCamera() {
        val uri = createTempCameraUri(context)
        pendingCameraUri = uri
        nativeCameraLauncher.launch(uri)
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        pendingActionAfterMic?.invoke()
        pendingActionAfterMic = null
        if (!granted) {
            // Still allow interactive text/guided step mode cleanly
        }
    }

    val camPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            pendingActionAfterCam?.invoke()
        }
        pendingActionAfterCam = null
    }

    fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun hasCamPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    fun withMicPermission(action: () -> Unit) {
        if (hasMicPermission()) {
            action()
        } else {
            pendingActionAfterMic = action
            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    fun withCamPermission(action: () -> Unit) {
        if (hasCamPermission()) {
            action()
        } else {
            pendingActionAfterCam = action
            camPermLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    LaunchedEffect(state.onboardingCompleted) {
        if (state.onboardingCompleted && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            if (!AppNotificationManager.hasNotificationPermission(context)) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                vm.checkForAppUpdate(silent = true)
                vm.ensureActiveCallAliveOnResume()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Snapchat-style OS-level Anti-Screenshot & Anti-Screen-Recording Protection (FLAG_SECURE) in Ops Chat
    androidx.compose.runtime.DisposableEffect(selectedTab, state.snapShieldEnabled, state.onboardingCompleted) {
        val activity = context as? android.app.Activity
        val shouldSecure = state.onboardingCompleted && selectedTab == 1 && state.snapShieldEnabled
        if (shouldSecure) {
            activity?.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            activity?.window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        }
        onDispose {
            activity?.window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    // Keep screen awake during active calls & allow showing call controls over lock screen
    androidx.compose.runtime.DisposableEffect(state.activeP2pCall != null, state.callActive) {
        val activity = context as? android.app.Activity
        val inCall = state.activeP2pCall != null || state.callActive
        if (inCall) {
            activity?.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O_MR1) {
                activity?.setShowWhenLocked(true)
                activity?.setTurnScreenOn(true)
            }
        } else {
            activity?.window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O_MR1) {
                activity?.setShowWhenLocked(false)
                activity?.setTurnScreenOn(false)
            }
        }
        onDispose {
            activity?.window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    LaunchedEffect(triggerUpdateOnLaunch) {
        if (triggerUpdateOnLaunch) {
            vm.downloadAndInstallUpdate(updateUrlFromNotif)
            onConsumedUpdateIntent()
        }
    }

    LaunchedEffect(state.toastMessage) {
        val msg = state.toastMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            vm.clearToast()
        }
    }

    // Dynamically match Android status bar & nav bar icons to Light or Dark mode
    androidx.compose.runtime.SideEffect {
        val act = context as? ComponentActivity
        act?.enableEdgeToEdge(
            statusBarStyle = if (state.darkMode) {
                SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            } else {
                SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
            },
            navigationBarStyle = if (state.darkMode) {
                SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            } else {
                SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
            }
        )
    }

    DeliverExTheme(themeKey = state.themeKey, darkMode = state.darkMode) {
        val pal = LocalDeliverExPalette.current
        val pendingApprovals = state.erpState.approvals.count { it.status == "PENDING" }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(pal.bgDeep)
        ) {
            if (!state.onboardingCompleted) {
                LoginScreen(
                    initialName = state.driverName,
                    initialOwnerName = state.ownerActor.ifBlank { state.tenantSettings.ownerName },
                    initialLanguage = state.preferredLanguage,
                    onWorkerLogin = { name, lang ->
                        vm.loginAsWorker(name, lang)
                        selectedTab = 0
                    },
                    onManagerLogin = { ownerName, pin, onResult ->
                        vm.loginAsManager(ownerName, pin) { ok, err ->
                            if (ok) selectedTab = 2
                            onResult(ok, err)
                        }
                    },
                    onDemoLogin = {
                        vm.loginAsDemo()
                        selectedTab = 0
                    }
                )
            } else {
                // Keep selectedTab valid for current role
                LaunchedEffect(state.userRole) {
                    when (state.userRole) {
                        "DRIVER" -> if (selectedTab !in listOf(0, 1)) selectedTab = 0
                        "MANAGER" -> if (selectedTab !in listOf(1, 2, 3, 4)) selectedTab = 2
                    }
                }

                Scaffold(
                    containerColor = Color.Transparent,
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    topBar = {
                        TopAppBar(
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = pal.surfaceTopBar,
                                titleContentColor = pal.textPrimary
                            ),
                            title = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    WorkerLogoBadge(size = 34.dp)
                                    Spacer(Modifier.width(10.dp))
                                    Column {
                                        Text(
                                            text = when (state.userRole) {
                                                "MANAGER" -> state.ownerActor.ifBlank { state.tenantSettings.ownerName }.ifBlank { "Owner" }
                                                "DEMO" -> "Raju Bhai • Demo"
                                                else -> state.driverName.ifBlank { "Raju Bhai" }
                                            },
                                            color = pal.textPrimary,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 17.sp
                                        )
                                        Text(
                                            text = when {
                                                state.backendConnected -> if (state.userRole == "MANAGER") "● Owner • Online" else "● Live Assistant Ready"
                                                else -> "● Offline Practice"
                                            },
                                            color = if (state.backendConnected) pal.success else pal.warning,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            },
                            actions = {
                                IconButton(onClick = { vm.toggleDarkMode() }) {
                                    Icon(
                                        imageVector = if (state.darkMode) Icons.Default.LightMode else Icons.Default.DarkMode,
                                        contentDescription = "Switch Light/Dark Mode",
                                        tint = pal.primary
                                    )
                                }
                                IconButton(onClick = { vm.refreshFromServer() }) {
                                    Icon(Icons.Default.Refresh, contentDescription = "Sync", tint = pal.textMuted)
                                }
                                IconButton(onClick = { showSettings = true }) {
                                    Icon(Icons.Default.Settings, contentDescription = "Settings", tint = pal.textPrimary)
                                }
                                IconButton(onClick = { vm.logout() }) {
                                    Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "Switch Account", tint = pal.textMuted)
                                }
                            }
                        )
                    },
                    bottomBar = {
                        NavigationBar(
                            containerColor = pal.surfaceNavBar,
                            tonalElevation = if (pal.isDark) 0.dp else 4.dp
                        ) {
                            if (state.userRole == "DRIVER" || state.userRole == "DEMO") {
                                NavigationBarItem(
                                    selected = selectedTab == 0,
                                    onClick = { selectedTab = 0 },
                                    icon = { Icon(Icons.Default.PhoneInTalk, contentDescription = null) },
                                    label = { Text("Home", fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
                                )
                                NavigationBarItem(
                                    selected = selectedTab == 1,
                                    onClick = { selectedTab = 1 },
                                    icon = { Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null) },
                                    label = { Text("Chat", fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
                                )
                            }
                            if (state.userRole == "MANAGER" || state.userRole == "DEMO") {
                                NavigationBarItem(
                                    selected = selectedTab == 2,
                                    onClick = { selectedTab = 2 },
                                    icon = {
                                        BadgedBox(
                                            badge = {
                                                if (pendingApprovals > 0) {
                                                    Badge { Text(pendingApprovals.toString()) }
                                                }
                                            }
                                        ) {
                                            Icon(Icons.Default.AdminPanelSettings, contentDescription = null)
                                        }
                                    },
                                    label = { Text("Home", fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
                                )
                                if (state.userRole == "MANAGER") {
                                    NavigationBarItem(
                                        selected = selectedTab == 1,
                                        onClick = { selectedTab = 1 },
                                        icon = { Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null) },
                                        label = { Text("Chat", fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
                                    )
                                }
                                NavigationBarItem(
                                    selected = selectedTab == 3,
                                    onClick = { selectedTab = 3 },
                                    icon = { Icon(Icons.Default.Analytics, contentDescription = null) },
                                    label = { Text("Reports", fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
                                )
                                NavigationBarItem(
                                    selected = selectedTab == 4,
                                    onClick = { selectedTab = 4 },
                                    icon = { Icon(Icons.Default.Business, contentDescription = null) },
                                    label = { Text("Business", fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
                                )
                            }
                        }
                    }
                ) { innerPadding ->
                    Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                        state.availableUpdate?.let { upd ->
                            AppUpdateBanner(
                                versionName = upd.latestVersionName,
                                releaseNotes = upd.releaseNotes,
                                downloadProgress = state.updateDownloadProgress,
                                onUpdateClick = { vm.downloadAndInstallUpdate() }
                            )
                        }
                        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            when (selectedTab) {
                                0 -> LiveCallScreen(
                                    state = state,
                                    onToggleCall = { withMicPermission { vm.toggleLiveCall(hasMicPermission()) } },
                                    onToggleMute = { vm.toggleMicMute() },
                                    onEndTurn = { vm.forceEndTurn() },
                                    onToggleNoise = { vm.toggleMarketNoise() },
                                    onSelectStore = { vm.setActiveStore(it) },
                                    onSelectLanguage = { vm.setPreferredLanguage(it) },
                                    onToggleDemoControls = { vm.toggleDemoControls() },
                                    onRunGuidedStep = { step -> withMicPermission { vm.runGuidedStep(step, hasMicPermission()) } },
                                    onSendTextTurn = { text -> withMicPermission { vm.sendTextTurn(text, hasMicPermission()) } },
                                    onOpenCameraProof = { withCamPermission { launchNativeCamera() } },
                                    onOpenGalleryProof = { galleryProofLauncher.launch("image/*") },
                                    onOpenProofZoom = { zoomedProofUrl = it },
                                    onSendSampleDamageProof = { vm.submitSampleTornBagsProof() }
                                )
                                1 -> WhatsAppOpsScreen(
                                    state = state,
                                    onToggleVoiceRecord = { withMicPermission { vm.toggleWhatsAppVoiceRecording() } },
                                    onSendWhatsApp = { text, bmp -> vm.sendWhatsAppText(text, bmp) },
                                    onSendManagerPreset = { preset -> vm.sendManagerPresetAttachment(preset) },
                                    onSendDocumentUri = { uri -> vm.sendManagerDocument(uri) },
                                    onPlayOrStopAudio = { msg -> vm.playOrStopVoiceMessage(msg) },
                                    onOpenAttachment = { msg -> vm.openOrDownloadChatAttachment(msg) },
                                    onConsumeSnap = { msgId -> vm.consumeSnapMessage(msgId) },
                                    onToggleSnapShield = { vm.toggleSnapShield() },
                                    onCycleSnapMode = { vm.cycleSnapMode() },
                                    onSelectChatChannel = { vm.setOpsChatChannel(it) },
                                    onStartInAppCall = { withMicPermission { vm.startInAppCall() } },
                                    onOpenProofZoom = { zoomedProofUrl = it }
                                )
                                2 -> ManagerOpsScreen(
                                    state = state,
                                    onDecideApproval = { id, decision -> vm.decideApproval(id, decision) },
                                    onOpenProofZoom = { zoomedProofUrl = it },
                                    onSetLedgerFilter = { vm.setLedgerFilter(it) },
                                    onSetLedgerQuery = { vm.setLedgerQuery(it) },
                                    onSelectStore = {
                                        vm.setActiveStore(it)
                                        if (state.userRole == "DEMO") selectedTab = 0
                                    },
                                    onUnlockOwner = { vm.promptOwnerLogin() },
                                    onExportTallyXml = { vm.exportTallyXml() },
                                    onExportLedgerCsv = { vm.exportLedgerCsv() },
                                    onDownloadLedgerPdf = { vm.downloadAndShareLedgerPdf() },
                                    onPushLedgerToOps = { vm.pushLedgerToOps() },
                                    onPushReceiptToOps = { title, msg -> vm.pushReceiptToOps(title, msg) }
                                )
                                3 -> InsightsRoiScreen(
                                    state = state,
                                    onUpdateDailyCalls = { vm.updateRoi(it) },
                                    onResetDemo = { vm.resetDemo() },
                                    onOpenSettings = { showSettings = true },
                                    onCheckUpdate = { vm.checkForAppUpdate(silent = false) },
                                    onTestNotification = { vm.sendTestNotification() }
                                )
                                4 -> CommercialSaaSScreen(
                                    state = state,
                                    onRefreshCommercial = { vm.refreshCommercialHub() },
                                    onToggleDemoControls = { vm.toggleDemoControls() },
                                    onSaveTenantSettings = { name, gstin, vpa, limit, tally, idle, bizType, unitLbl, useCase, ownerName ->
                                        vm.saveTenantSettings(name, gstin, vpa, limit, tally, idle, bizType, unitLbl, useCase, ownerName)
                                    },
                                    onAddDeliveryShop = { cid, name, owner, loc, route, phone, bags, bal, credit, notes, lat, lng, mapsUrl ->
                                        vm.addDeliveryShop(cid, name, owner, loc, route, phone, bags, bal, credit, notes, lat, lng, mapsUrl)
                                    },
                                    onImportCustomersCsv = { vm.importCustomersCsv(it) },
                                    onExportTallyXml = { vm.exportTallyXml() },
                                    onPushTallyHttp = { vm.pushToTallyHttp(it) },
                                    onExportEodCsv = { vm.exportEodCsv() },
                                    onDownloadGstPdf = { vm.downloadAndShareLatestPdf() },
                                    onDownloadLedgerPdf = { vm.downloadAndShareLedgerPdf() },
                                    onGenerateUpiLink = { cid, amt -> vm.generateUpiLink(cid, amt) },
                                    onConfirmUpiPayment = { vm.confirmUpiPayment(it) }
                                )
                            }
                        }
                    }
                }
            }
        }

        pendingProofBitmap?.let { previewBmp ->
            DamagePhotoConfirmDialog(
                storeName = state.activeStore,
                bitmap = previewBmp,
                uploading = state.photoUploading,
                onConfirmUpload = { bags ->
                    pendingProofBitmap = null
                    vm.submitProofBitmap(
                        bitmap = previewBmp,
                        caption = "Torn Bags Photo (${state.activeStore})",
                        damagedBags = bags
                    )
                },
                onRetake = {
                    pendingProofBitmap = null
                    withCamPermission { launchNativeCamera() }
                },
                onDismiss = { pendingProofBitmap = null }
            )
        }

        zoomedProofUrl?.let { url ->
            ProofLightboxDialog(
                dataUrl = url,
                baseUrl = state.baseUrl,
                onDismiss = { zoomedProofUrl = null }
            )
        }

        if (state.showOwnerPinDialog) {
            OwnerPinDialog(
                ownerName = state.ownerActor.ifBlank { state.tenantSettings.ownerName },
                onUnlock = { pin -> vm.unlockOwnerWithPin(pin) },
                onDismiss = { vm.dismissOwnerPinDialog() }
            )
        }

        if (state.exportedTitle != null && state.exportedContent != null) {
            ExportPreviewDialog(
                title = state.exportedTitle!!,
                content = state.exportedContent!!,
                onDismiss = { vm.dismissExportDialog() }
            )
        }

        // WhatsApp-Style Full-App Two-Way In-App Voice Call Overlay (Worker <-> Priya Ma'am)
        state.activeP2pCall?.let { call ->
            val myRole = if (state.userRole == "MANAGER") "MANAGER" else "DRIVER"
            val isIncomingRinging = call.status == "RINGING" && call.calleeRole.equals(myRole, true)
            val isConnected = call.status == "CONNECTED"
            val peerName = if (call.callerRole.equals(myRole, true)) call.calleeName else call.callerName
            val mm = state.p2pCallSeconds / 60
            val ss = state.p2pCallSeconds % 60
            val timerStr = String.format("%02d:%02d", mm, ss)

            androidx.compose.ui.window.Dialog(
                onDismissRequest = {},
                properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
            ) {
                androidx.compose.material3.Surface(
                    modifier = Modifier.fillMaxWidth().padding(20.dp),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(26.dp),
                    color = pal.surfaceGlass,
                    shadowElevation = 8.dp,
                    border = androidx.compose.foundation.BorderStroke(
                        1.5.dp,
                        if (isConnected) pal.success else pal.primary
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        StatusPill(
                            text = when {
                                isConnected -> "🟢 LIVE IN-APP CALL • $timerStr"
                                isIncomingRinging -> "📞 INCOMING IN-APP CALL"
                                else -> "📞 RINGING..."
                            },
                            color = if (isConnected) pal.success else pal.primary
                        )
                        WorkerLogoBadge(size = 64.dp)
                        Text(peerName, color = pal.textPrimary, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                        Text(
                            text = when {
                                isConnected && state.p2pPeerConnected -> "🔊 Two-way voice linked • ${if (state.p2pSpeakerOn) "Speaker ON" else "Earpiece"}"
                                isConnected -> "🟡 Linking live audio with $peerName..."
                                isIncomingRinging -> "${call.callerName} is calling you directly in Chat"
                                else -> "Waiting for $peerName to pick up..."
                            },
                            color = pal.textMuted,
                            fontSize = 12.sp
                        )
                        Spacer(Modifier.padding(top = 4.dp))
                        if (isConnected) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                androidx.compose.material3.OutlinedButton(
                                    onClick = { vm.toggleP2pMute() },
                                    modifier = Modifier.weight(1f),
                                    shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)
                                ) {
                                    Text(
                                        if (state.p2pCallMuted) "🎙️ Unmute" else "🔇 Mute",
                                        fontWeight = FontWeight.Bold,
                                        color = pal.textPrimary,
                                        fontSize = 12.sp
                                    )
                                }
                                androidx.compose.material3.OutlinedButton(
                                    onClick = { vm.toggleP2pSpeaker() },
                                    modifier = Modifier.weight(1f),
                                    shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)
                                ) {
                                    Text(
                                        if (state.p2pSpeakerOn) "🔊 Speaker" else "📞 Earpiece",
                                        fontWeight = FontWeight.Bold,
                                        color = if (state.p2pSpeakerOn) pal.primary else pal.textPrimary,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                            androidx.compose.material3.Button(
                                onClick = { vm.endInAppCall("ended") },
                                modifier = Modifier.fillMaxWidth(),
                                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = pal.danger),
                                shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)
                            ) {
                                Text("📵 Hang Up", fontWeight = FontWeight.ExtraBold, color = Color.White)
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                if (isIncomingRinging) {
                                    androidx.compose.material3.Button(
                                        onClick = { vm.endInAppCall("declined") },
                                        modifier = Modifier.weight(1f),
                                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = pal.danger),
                                        shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)
                                    ) {
                                        Text("❌ Decline", fontWeight = FontWeight.ExtraBold, color = Color.White)
                                    }
                                    androidx.compose.material3.Button(
                                        onClick = { withMicPermission { vm.acceptIncomingP2pCall() } },
                                        modifier = Modifier.weight(1f),
                                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = pal.success),
                                        shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)
                                    ) {
                                        Text("📞 Pick Up", fontWeight = FontWeight.ExtraBold, color = Color(0xFF041016))
                                    }
                                } else {
                                    androidx.compose.material3.Button(
                                        onClick = { vm.endInAppCall("ended") },
                                        modifier = Modifier.fillMaxWidth(),
                                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = pal.danger),
                                        shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)
                                    ) {
                                        Text("📵 Cancel Call", fontWeight = FontWeight.ExtraBold, color = Color.White)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showSettings) {
            val isMgr = state.userRole == "MANAGER"
            ServerAndPrivacyDialog(
                currentUrl = state.baseUrl,
                currentDriverName = if (isMgr) state.ownerActor.ifBlank { state.tenantSettings.ownerName } else state.driverName,
                isManager = isMgr,
                offlineDemoMode = state.isOfflineDemo,
                activeThemeKey = state.themeKey,
                darkMode = state.darkMode,
                onToggleDarkMode = { vm.toggleDarkMode() },
                onSelectTheme = { vm.setTheme(it) },
                onSave = { url, displayName, offline ->
                    vm.updateServerSettings(url, displayName, offline)
                    showSettings = false
                },
                onDismiss = { showSettings = false }
            )
        }
    }
}
