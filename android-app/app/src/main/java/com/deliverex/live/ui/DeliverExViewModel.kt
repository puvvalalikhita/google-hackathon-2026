package com.deliverex.live.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.util.Base64
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.deliverex.live.audio.LiveAudioEngine
import com.deliverex.live.data.local.OfflineDemoEngine
import com.deliverex.live.data.local.ServerPreferences
import com.deliverex.live.data.model.EodReconciliationResponse
import com.deliverex.live.data.model.ErpState
import com.deliverex.live.data.model.FrontlineGuidance
import com.deliverex.live.data.model.GoLiveCheckResponse
import com.deliverex.live.data.model.HealthResponse
import com.deliverex.live.data.model.PolicyItem
import com.deliverex.live.data.model.ReceiptItem
import com.deliverex.live.data.model.TenantSettings
import com.deliverex.live.data.model.TenantUser
import com.deliverex.live.data.model.ToolLogEntry
import com.deliverex.live.data.model.TranscriptMessage
import com.deliverex.live.data.model.UpiLinkResponse
import com.deliverex.live.data.model.UsageSummary
import com.deliverex.live.data.remote.DeliverExApiClient
import com.deliverex.live.data.remote.LiveCallWebSocketClient
import com.deliverex.live.data.remote.LiveWsEvent
import com.deliverex.live.data.remote.OwnerAuthRequiredException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayOutputStream
import java.util.UUID

enum class LedgerFilter { ALL, SETTLED, PENDING }

data class RoiCalculation(
    val dailyCalls: Int = 250,
    val aiCostPerCall: Double = 2.20,
    val humanCostPerCall: Double = 30.0,
    val monthlySavingsInr: Long = ((30.0 - 2.20) * 250 * 30).toLong(),
    val roiMultiple: Double = 13.6
)

data class DeliverExUiState(
    val baseUrl: String = "",
    val themeKey: String = "khatabook",
    val darkMode: Boolean = false,
    val driverName: String = "Raju Kumar",
    val activeStore: String = "Krishna Hardware",
    val backendConnected: Boolean = false,
    val isOfflineDemo: Boolean = true,
    val health: HealthResponse = HealthResponse(),
    val goLiveCheck: GoLiveCheckResponse? = null,
    val erpState: ErpState = ErpState(),
    val policies: List<PolicyItem> = emptyList(),
    val highlightedPolicyIds: Set<String> = emptySet(),
    val guidance: FrontlineGuidance = FrontlineGuidance(),
    val callActive: Boolean = false,
    val liveGeminiReady: Boolean = false,
    val callSeconds: Int = 0,
    val voiceEnergy: Float = 0.04f,
    val voiceStage: String = "STANDBY",
    val voiceStageDetail: String = "Tap Start Live Call for Hinglish / Tanglish voice & vision ops",
    val noiseFloorDb: Int = 42,
    val interruptionCount: Int = 0,
    val latencyHistory: List<Int> = listOf(295, 270, 310),
    val transcripts: List<TranscriptMessage> = emptyList(),
    val toolLogs: List<ToolLogEntry> = emptyList(),
    val latestReceipt: ReceiptItem? = null,
    val ledgerFilter: LedgerFilter = LedgerFilter.ALL,
    val ledgerQuery: String = "",
    val waRecording: Boolean = false,
    val waSending: Boolean = false,
    val opsChatChannel: String = "DIRECT", // DIRECT (Priya <-> Worker) | AI (Worker private AI)
    val snapShieldEnabled: Boolean = true,
    val snapMode: String = "NORMAL", // NORMAL | VIEW_ONCE | VANISH_60S
    val playingAudioMsgId: String? = null,
    val activeP2pCall: com.deliverex.live.data.model.ActiveP2pCall? = null,
    val p2pCallSeconds: Int = 0,
    val p2pCallMuted: Boolean = false,
    val p2pSpeakerOn: Boolean = true,
    val p2pPeerConnected: Boolean = false,
    val roi: RoiCalculation = RoiCalculation(),
    val ownerAuthenticated: Boolean = false,
    val ownerAuthEnforced: Boolean = false,
    val ownerActor: String = "Priya Sharma",
    val showOwnerPinDialog: Boolean = false,
    val exportedTitle: String? = null,
    val exportedContent: String? = null,
    val userRole: String = "DRIVER", // DRIVER | MANAGER | DEMO
    val preferredLanguage: String = "Hinglish",
    val onboardingCompleted: Boolean = false,
    val showDemoControls: Boolean = false,
    val micMuted: Boolean = false,
    val photoUploading: Boolean = false,
    val lastUploadedProofUrl: String? = null,
    val availableUpdate: com.deliverex.live.update.AppUpdateInfo? = null,
    val updateDownloadProgress: Int? = null,
    val checkingUpdate: Boolean = false,
    val tenantSettings: TenantSettings = TenantSettings(),
    val tenantUsers: List<TenantUser> = emptyList(),
    val eodReconciliation: EodReconciliationResponse? = null,
    val usageSummary: UsageSummary = UsageSummary(),
    val lastUpiLink: UpiLinkResponse? = null,
    val tallyPushStatus: String? = null,
    val toastMessage: String? = null,
    val isRefreshing: Boolean = false
)

class DeliverExViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = ServerPreferences(application)
    private val offlineEngine = OfflineDemoEngine()
    private val apiClient = DeliverExApiClient(
        baseUrlProvider = { prefs.baseUrl },
        ownerTokenProvider = { prefs.ownerToken }
    )
    private var pendingOwnerAction: (() -> Unit)? = null
    private val wsClient = LiveCallWebSocketClient(apiClient.wsHttpClient, apiClient.json)
    private val p2pCallClient = com.deliverex.live.data.remote.P2pCallWebSocketClient(apiClient.wsHttpClient, apiClient.json)
    private val audioEngine = LiveAudioEngine(application)

    private val _uiState = MutableStateFlow(
        DeliverExUiState(
            baseUrl = prefs.baseUrl,
            themeKey = prefs.themeKey,
            darkMode = prefs.darkMode,
            driverName = prefs.driverName,
            ownerActor = prefs.ownerName,
            activeStore = prefs.activeStore,
            userRole = prefs.userRole,
            preferredLanguage = prefs.preferredLanguage,
            onboardingCompleted = prefs.onboardingCompleted,
            showDemoControls = prefs.userRole == "DEMO",
            erpState = offlineEngine.snapshot(),
            policies = offlineEngine.policies
        )
    )
    val uiState: StateFlow<DeliverExUiState> = _uiState.asStateFlow()

    private var callTimerJob: Job? = null
    private var p2pTimerJob: Job? = null
    private var p2pPollJob: Job? = null
    private var activeP2pAudioCallId: String? = null
    private var lastRungCallId: String? = null
    private var openStreamBubbleId: String? = null
    private var openStreamRole: String? = null
    private var chatMediaPlayer: android.media.MediaPlayer? = null

    init {
        com.deliverex.live.update.AppNotificationManager.ensureChannels(application)
        com.deliverex.live.update.AppUpdateManager.schedulePeriodicUpdateCheck(application)
        com.deliverex.live.update.NtfyStreamListener.start(
            context = application,
            onUpdatePush = { checkForAppUpdate(silent = false) }
        )
        refreshFromServer()
        checkForAppUpdate(silent = true)
        startP2pCallPoller()
    }

    private fun myP2pRole(): String = if (_uiState.value.userRole == "MANAGER") "MANAGER" else "DRIVER"

    private fun startP2pCallPoller() {
        p2pPollJob?.cancel()
        p2pPollJob = viewModelScope.launch {
            while (isActive) {
                delay(2500)
                if (!_uiState.value.onboardingCompleted || prefs.offlineDemoMode) continue
                val remoteCall = runCatching { apiClient.fetchActiveP2pCall() }.getOrNull()
                val current = _uiState.value.activeP2pCall
                val myRole = myP2pRole()
                if (remoteCall != null && (remoteCall.status == "RINGING" || remoteCall.status == "CONNECTED")) {
                    val isForMe = remoteCall.calleeRole.equals(myRole, true) || remoteCall.callerRole.equals(myRole, true)
                    if (isForMe) {
                        if (remoteCall.status == "RINGING" && remoteCall.calleeRole.equals(myRole, true) && lastRungCallId != remoteCall.callId) {
                            lastRungCallId = remoteCall.callId
                            com.deliverex.live.update.AppNotificationManager.playInAppChime(getApplication())
                            com.deliverex.live.update.AppNotificationManager.notifyOpsAlert(
                                context = getApplication(),
                                title = "📞 Incoming Call: ${remoteCall.callerName}",
                                message = "Tap to pick up in-app voice call!"
                            )
                        }
                        if (current == null || current.callId != remoteCall.callId || current.status != remoteCall.status) {
                            _uiState.update { it.copy(activeP2pCall = remoteCall) }
                            if (remoteCall.status == "CONNECTED") {
                                if (!p2pCallClient.isOpenFor(remoteCall.callId)) {
                                    connectP2pSocket(remoteCall, myRole)
                                }
                                beginFullDuplexP2pAudio(remoteCall)
                            }
                        } else if (remoteCall.status == "CONNECTED" && !p2pCallClient.isOpenFor(remoteCall.callId)) {
                            // Auto-reconnect P2P audio socket if network briefly blipped during an active call
                            connectP2pSocket(remoteCall, myRole)
                        }
                    }
                } else if (current != null && (current.status == "RINGING" || current.status == "CONNECTED")) {
                    cleanupP2pCallLocal("Call ended")
                }
            }
        }
    }

    fun setOpsChatChannel(channel: String) {
        _uiState.update { it.copy(opsChatChannel = channel) }
    }

    fun startInAppCall() {
        viewModelScope.launch {
            if (prefs.offlineDemoMode || !_uiState.value.backendConnected) {
                _uiState.update { it.copy(toastMessage = "Connect to internet to place in-app voice call") }
                return@launch
            }
            stopLiveCall()
            stopVoiceMessagePlayback()
            val isMgr = _uiState.value.userRole == "MANAGER"
            val resolvedOwner = _uiState.value.tenantSettings.ownerName.ifBlank { _uiState.value.ownerActor }.ifBlank { "Owner" }
            val callerRole = if (isMgr) "MANAGER" else "DRIVER"
            val callerName = if (isMgr) resolvedOwner else _uiState.value.driverName.ifBlank { "Raju Kumar" }
            val calleeRole = if (isMgr) "DRIVER" else "MANAGER"
            val calleeName = if (isMgr) _uiState.value.driverName.ifBlank { "Raju Kumar" } else resolvedOwner

            runCatching {
                apiClient.initiateP2pCall(callerRole, callerName, calleeRole, calleeName)
            }.onSuccess { call ->
                lastRungCallId = call.callId
                _uiState.update {
                    it.copy(
                        activeP2pCall = call,
                        p2pCallSeconds = 0,
                        p2pCallMuted = false,
                        toastMessage = "📞 Calling $calleeName..."
                    )
                }
                connectP2pSocket(call, callerRole)
            }.onFailure { err ->
                _uiState.update { it.copy(toastMessage = "Call failed: ${err.message}") }
            }
        }
    }

    fun acceptIncomingP2pCall() {
        val call = _uiState.value.activeP2pCall ?: return
        viewModelScope.launch {
            stopLiveCall()
            stopVoiceMessagePlayback()
            val myRole = myP2pRole()
            val resolvedOwner = _uiState.value.tenantSettings.ownerName.ifBlank { _uiState.value.ownerActor }.ifBlank { "Owner" }
            val acceptor = if (myRole == "MANAGER") resolvedOwner else _uiState.value.driverName.ifBlank { "Raju Kumar" }
            runCatching { apiClient.acceptP2pCall(call.callId, acceptor) }
                .onSuccess { accepted ->
                    _uiState.update { it.copy(activeP2pCall = accepted, p2pCallSeconds = 0, p2pCallMuted = false) }
                    connectP2pSocket(accepted, myRole)
                    beginFullDuplexP2pAudio(accepted)
                }
                .onFailure { err ->
                    _uiState.update { it.copy(activeP2pCall = null, toastMessage = "Call no longer active: ${err.message}") }
                }
        }
    }

    fun endInAppCall(reason: String = "ended") {
        val call = _uiState.value.activeP2pCall
        val actor = if (_uiState.value.userRole == "MANAGER") _uiState.value.ownerActor else _uiState.value.driverName
        cleanupP2pCallLocal(if (reason == "declined") "📵 Call declined" else "📵 Call ended")
        if (call != null) {
            viewModelScope.launch {
                runCatching { apiClient.endP2pCall(call.callId, actor, reason) }
                refreshFromServer()
            }
        }
    }

    fun toggleP2pMute() {
        val next = !_uiState.value.p2pCallMuted
        _uiState.update { it.copy(p2pCallMuted = next) }
        p2pCallClient.sendMuteState(next)
    }

    fun toggleP2pSpeaker() {
        val next = !_uiState.value.p2pSpeakerOn
        _uiState.update { it.copy(p2pSpeakerOn = next) }
        audioEngine.setP2pSpeakerphone(next)
    }

    fun ensureActiveCallAliveOnResume() {
        val call = _uiState.value.activeP2pCall ?: return
        if (call.status == "CONNECTED") {
            audioEngine.setP2pSpeakerphone(_uiState.value.p2pSpeakerOn)
            if (!p2pCallClient.isOpenFor(call.callId)) {
                connectP2pSocket(call, myP2pRole())
            }
        }
    }

    private fun connectP2pSocket(call: com.deliverex.live.data.model.ActiveP2pCall, role: String) {
        p2pCallClient.connect(
            baseUrl = prefs.baseUrl,
            callId = call.callId,
            role = role,
            onEvent = { evt ->
                when (evt) {
                    is com.deliverex.live.data.remote.P2pCallWsEvent.SocketOpened -> {
                        val cur = _uiState.value.activeP2pCall
                        if (cur != null && cur.callId == call.callId && cur.status == "CONNECTED") {
                            beginFullDuplexP2pAudio(cur)
                        }
                    }
                    is com.deliverex.live.data.remote.P2pCallWsEvent.CallState -> {
                        if (evt.peers >= 2) {
                            _uiState.update { it.copy(p2pPeerConnected = true) }
                        }
                        if (evt.call.status == "CONNECTED") {
                            _uiState.update { it.copy(activeP2pCall = evt.call) }
                            beginFullDuplexP2pAudio(evt.call)
                        }
                    }
                    is com.deliverex.live.data.remote.P2pCallWsEvent.PeerJoined -> {
                        _uiState.update { it.copy(p2pPeerConnected = evt.peers >= 2) }
                    }
                    is com.deliverex.live.data.remote.P2pCallWsEvent.BinaryAudioChunk -> {
                        if (!_uiState.value.p2pPeerConnected) {
                            _uiState.update { it.copy(p2pPeerConnected = true) }
                        }
                        audioEngine.enqueueBinaryVoipFrame(evt.frame)
                    }
                    is com.deliverex.live.data.remote.P2pCallWsEvent.AudioChunk -> {
                        if (!_uiState.value.p2pPeerConnected) {
                            _uiState.update { it.copy(p2pPeerConnected = true) }
                        }
                        audioEngine.enqueuePcm16k(evt.base64Pcm16k)
                    }
                    is com.deliverex.live.data.remote.P2pCallWsEvent.CallAccepted -> {
                        _uiState.update { it.copy(activeP2pCall = evt.call, toastMessage = "🟢 Call connected!") }
                        beginFullDuplexP2pAudio(evt.call)
                    }
                    is com.deliverex.live.data.remote.P2pCallWsEvent.CallEnded -> {
                        cleanupP2pCallLocal("📵 Call ended")
                        refreshFromServer()
                    }
                    is com.deliverex.live.data.remote.P2pCallWsEvent.PeerMuted -> {
                        _uiState.update { it.copy(toastMessage = if (evt.muted) "🔇 Other side muted" else "🎙️ Other side unmuted") }
                    }
                    else -> Unit
                }
            }
        )
    }

    private fun beginFullDuplexP2pAudio(call: com.deliverex.live.data.model.ActiveP2pCall) {
        if (activeP2pAudioCallId == call.callId) return
        activeP2pAudioCallId = call.callId
        val myRole = myP2pRole()
        val peerName = if (call.callerRole.equals(myRole, true)) call.calleeName else call.callerName
        // Start Microphone Foreground Service + WakeLock + WifiLock BEFORE AudioRecord so screen-off never silences mic/speaker
        com.deliverex.live.audio.OngoingCallForegroundService.start(
            context = getApplication(),
            peerName = peerName.ifBlank { "Voice Call" },
            subtitle = "Two-way voice call active • Safe to turn screen off"
        )
        audioEngine.configureP2pCallAudio(speakerOn = _uiState.value.p2pSpeakerOn)
        p2pTimerJob?.cancel()
        p2pTimerJob = viewModelScope.launch {
            while (isActive && _uiState.value.activeP2pCall?.status == "CONNECTED") {
                delay(1000)
                _uiState.update { it.copy(p2pCallSeconds = it.p2pCallSeconds + 1) }
            }
        }
        audioEngine.startP2pMicCaptureBinary(
            onBinaryFrame = { frame ->
                if (!_uiState.value.p2pCallMuted) {
                    p2pCallClient.sendBinaryAudioFrame(frame)
                }
            },
            onError = { err ->
                _uiState.update { it.copy(toastMessage = err) }
            }
        )
    }

    private fun cleanupP2pCallLocal(msg: String?) {
        activeP2pAudioCallId = null
        p2pTimerJob?.cancel()
        p2pCallClient.disconnect()
        audioEngine.stopMicCapture()
        audioEngine.stopP2pPlayback()
        if (!_uiState.value.callActive) {
            com.deliverex.live.audio.OngoingCallForegroundService.stop(getApplication())
        }
        _uiState.update {
            it.copy(
                activeP2pCall = null,
                p2pCallSeconds = 0,
                p2pCallMuted = false,
                p2pSpeakerOn = true,
                p2pPeerConnected = false,
                toastMessage = msg ?: it.toastMessage
            )
        }
    }

    fun pushLedgerToOps() {
        viewModelScope.launch {
            if (_uiState.value.backendConnected && !prefs.offlineDemoMode) {
                runCatching { apiClient.pushLedgerToOps() }
                    .onSuccess { ok ->
                        if (ok) {
                            com.deliverex.live.update.AppNotificationManager.playInAppChime(getApplication())
                            _uiState.update { it.copy(toastMessage = "📡 Ledger pushed to Raju Bhai Ops channel (ntfy)!") }
                        } else {
                            _uiState.update { it.copy(toastMessage = "Could not push ledger to ntfy channel") }
                        }
                    }
                    .onFailure { err ->
                        _uiState.update { it.copy(toastMessage = "Ledger push error: ${err.message}") }
                    }
            } else {
                _uiState.update { it.copy(toastMessage = "Connect to server to push live ledger via ntfy") }
            }
        }
    }

    fun pushReceiptToOps(title: String, message: String) {
        viewModelScope.launch {
            if (_uiState.value.backendConnected && !prefs.offlineDemoMode) {
                runCatching { apiClient.pushReceiptToOps(title, message) }
                    .onSuccess { ok ->
                        if (ok) {
                            com.deliverex.live.update.AppNotificationManager.playInAppChime(getApplication())
                            _uiState.update { it.copy(toastMessage = "📡 Receipt sent via Raju Bhai Ops Push (ntfy)!") }
                        } else {
                            _uiState.update { it.copy(toastMessage = "Could not send receipt via ntfy") }
                        }
                    }
                    .onFailure { err ->
                        _uiState.update { it.copy(toastMessage = "Receipt push error: ${err.message}") }
                    }
            } else {
                _uiState.update { it.copy(toastMessage = "Connect to server to send receipt via ntfy") }
            }
        }
    }

    fun checkForAppUpdate(silent: Boolean = false) {
        viewModelScope.launch {
            if (!silent) _uiState.update { it.copy(checkingUpdate = true) }
            val info = com.deliverex.live.update.AppUpdateManager.fetchLatestVersion(prefs.baseUrl)
            if (info != null && com.deliverex.live.update.AppUpdateManager.isNewerVersion(info)) {
                _uiState.update {
                    it.copy(
                        availableUpdate = info,
                        checkingUpdate = false,
                        toastMessage = if (!silent) "🚀 Raju Bhai v${info.latestVersionName} update is available!" else it.toastMessage
                    )
                }
                val ctx = getApplication<Application>()
                if (!silent || com.deliverex.live.update.AppUpdateManager.lastNotifiedVersion(ctx) < info.latestVersionCode) {
                    com.deliverex.live.update.AppNotificationManager.notifyUpdateAvailable(
                        context = ctx,
                        versionName = info.latestVersionName,
                        releaseNotes = info.releaseNotes,
                        apkUrl = info.apkUrl
                    )
                    com.deliverex.live.update.AppUpdateManager.markVersionNotified(ctx, info.latestVersionCode)
                }
            } else {
                _uiState.update {
                    it.copy(
                        availableUpdate = null,
                        checkingUpdate = false,
                        toastMessage = if (!silent) "✅ Raju Bhai v${com.deliverex.live.BuildConfig.VERSION_NAME} is up to date!" else it.toastMessage
                    )
                }
            }
        }
    }

    fun downloadAndInstallUpdate(apkUrlOverride: String? = null) {
        val url = apkUrlOverride?.takeIf { it.isNotBlank() } ?: _uiState.value.availableUpdate?.apkUrl.orEmpty()
        if (url.isBlank()) {
            checkForAppUpdate(silent = false)
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(updateDownloadProgress = 1, toastMessage = "⬇️ Downloading Raju Bhai update...") }
            val result = com.deliverex.live.update.AppUpdateManager.downloadAndInstallApk(
                context = getApplication(),
                apkUrl = url,
                onProgress = { pct -> _uiState.update { it.copy(updateDownloadProgress = pct) } }
            )
            result.onSuccess {
                _uiState.update { it.copy(updateDownloadProgress = null, toastMessage = "📦 Opening installer for Raju Bhai update...") }
            }.onFailure { err ->
                _uiState.update { it.copy(updateDownloadProgress = null, toastMessage = "Update download failed: ${err.message}") }
            }
        }
    }

    fun sendTestNotification() {
        val ctx = getApplication<Application>()
        com.deliverex.live.update.AppNotificationManager.notifyOpsAlert(
            context = ctx,
            title = "🔔 Raju Bhai Alerts Active",
            message = "Push notifications & chime sound are working loud and clear!"
        )
        com.deliverex.live.update.AppNotificationManager.playInAppChime(ctx)
        _uiState.update { it.copy(toastMessage = "🔔 Test notification & chime sound played!") }
    }

    fun refreshFromServer() {
        checkForAppUpdate(silent = true)
        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshing = true) }
            if (prefs.offlineDemoMode) {
                applyOfflineSnapshot("Offline Preview Mode enabled")
                return@launch
            }

            runCatching {
                val health = apiClient.fetchHealth()
                val env = apiClient.fetchState()
                val goLive = runCatching { apiClient.fetchGoLiveCheck() }.getOrNull()
                val authSession = runCatching { apiClient.fetchAuthSession() }.getOrNull()
                listOf(health, env, goLive, authSession)
            }.onSuccess { results ->
                val health = results[0] as HealthResponse
                val env = results[1] as com.deliverex.live.data.model.StateEnvelope
                val goLive = results[2] as GoLiveCheckResponse?
                val authSession = results[3] as com.deliverex.live.data.model.AuthSessionResponse?
                val remoteOwner = env.tenant?.ownerName?.trim().orEmpty()
                if (remoteOwner.isNotBlank()) {
                    prefs.ownerName = remoteOwner
                }
                val effectiveOwner = remoteOwner
                    .ifBlank { authSession?.actor?.takeIf { it.isNotBlank() && it != "Guest" && it != "Local Dev" }.orEmpty() }
                    .ifBlank { prefs.ownerName }
                _uiState.update {
                    it.copy(
                        backendConnected = true,
                        isOfflineDemo = false,
                        health = health,
                        erpState = env.state,
                        policies = env.policies,
                        tenantSettings = env.tenant ?: it.tenantSettings,
                        usageSummary = env.usage ?: it.usageSummary,
                        goLiveCheck = goLive,
                        latestReceipt = env.state.receipts.firstOrNull(),
                        ownerAuthenticated = authSession?.tokenValid == true,
                        ownerAuthEnforced = authSession?.authEnforced ?: health.managerAuthEnforced,
                        ownerActor = effectiveOwner,
                        isRefreshing = false
                    )
                }
            }.onFailure {
                applyOfflineSnapshot("Backend unreachable — running built-in Interactive Demo Engine")
            }
        }
    }

    private fun applyOfflineSnapshot(banner: String) {
        val snap = offlineEngine.snapshot()
        _uiState.update {
            it.copy(
                backendConnected = false,
                isOfflineDemo = true,
                erpState = snap,
                policies = offlineEngine.policies,
                latestReceipt = snap.receipts.firstOrNull(),
                isRefreshing = false,
                toastMessage = banner
            )
        }
    }

    fun updateServerSettings(newUrl: String, newDisplayName: String, forceOffline: Boolean) {
        prefs.baseUrl = newUrl
        prefs.offlineDemoMode = forceOffline
        val isManager = _uiState.value.userRole == "MANAGER"
        val cleanName = newDisplayName.trim()
        if (isManager && cleanName.isNotBlank()) {
            prefs.ownerName = cleanName
            _uiState.update {
                it.copy(
                    baseUrl = prefs.baseUrl,
                    ownerActor = cleanName,
                    tenantSettings = it.tenantSettings.copy(ownerName = cleanName),
                    isOfflineDemo = forceOffline,
                    toastMessage = "✅ Owner name updated to $cleanName"
                )
            }
            if (!forceOffline) {
                val t = _uiState.value.tenantSettings
                viewModelScope.launch {
                    runCatching {
                        apiClient.updateTenantSettings(
                            companyName = t.companyName,
                            gstin = t.gstin,
                            upiVpa = t.upiVpa,
                            discountLimitInr = t.discountAutoLimitInr,
                            tallyHostUrl = t.tallyHostUrl,
                            idleTimeoutSec = t.voiceIdleTimeoutSec,
                            businessType = t.businessType,
                            unitLabel = t.unitLabel,
                            businessUseCase = t.businessUseCase,
                            ownerName = cleanName
                        )
                    }.onSuccess { env ->
                        _uiState.update {
                            it.copy(
                                tenantSettings = env.tenant,
                                ownerActor = env.tenant.ownerName.ifBlank { cleanName },
                                toastMessage = "✅ Owner name '$cleanName' synced to server & AI!"
                            )
                        }
                    }
                    refreshFromServer()
                }
                return
            }
        } else {
            prefs.driverName = newDisplayName
            _uiState.update {
                it.copy(
                    baseUrl = prefs.baseUrl,
                    driverName = prefs.driverName,
                    isOfflineDemo = forceOffline
                )
            }
        }
        refreshFromServer()
    }

    fun setTheme(themeKey: String) {
        prefs.themeKey = themeKey
        _uiState.update { it.copy(themeKey = themeKey) }
    }

    fun toggleDarkMode() {
        val next = !_uiState.value.darkMode
        prefs.darkMode = next
        _uiState.update { it.copy(darkMode = next) }
    }

    fun setActiveStore(storeName: String) {
        prefs.activeStore = storeName
        _uiState.update { it.copy(activeStore = storeName) }
    }

    fun toggleMarketNoise() {
        _uiState.update { state ->
            val nextDb = if (state.noiseFloorDb >= 70) 42 else 78
            state.copy(
                noiseFloorDb = nextDb,
                toastMessage = if (nextDb == 78) "78 dB Busy Mandi noise floor simulated (AEC/NS active)" else "Ambient noise floor normal (42 dB)"
            )
        }
    }

    fun toggleLiveCall(hasMicPermission: Boolean) {
        if (_uiState.value.callActive) {
            stopLiveCall()
        } else {
            startLiveCall(hasMicPermission)
        }
    }

    private fun startLiveCall(hasMicPermission: Boolean) {
        _uiState.update {
            it.copy(
                callActive = true,
                callSeconds = 0,
                voiceStage = "CONNECTING",
                voiceStageDetail = if (it.backendConnected) "Opening real-time bridge to Raju Bhai AI..." else "Interactive Demo Call Active — speak or type!",
                transcripts = if (it.transcripts.isEmpty()) {
                    listOf(
                        TranscriptMessage(
                            id = UUID.randomUUID().toString(),
                            role = "system",
                            text = if (it.backendConnected) "Connected to Raju Bhai Live AI (${it.baseUrl})" else "Offline Practice Call active — ready!"
                        )
                    )
                } else it.transcripts
            )
        }

        callTimerJob?.cancel()
        callTimerJob = viewModelScope.launch {
            while (isActive) {
                delay(1000)
                _uiState.update { it.copy(callSeconds = it.callSeconds + 1) }
            }
        }

        if (_uiState.value.backendConnected && !prefs.offlineDemoMode) {
            if (hasMicPermission) {
                com.deliverex.live.audio.OngoingCallForegroundService.start(
                    context = getApplication(),
                    peerName = "Raju Bhai AI",
                    subtitle = "Live AI voice assistant active"
                )
            }
            wsClient.connect(
                baseUrl = _uiState.value.baseUrl,
                driverName = _uiState.value.driverName,
                preferredLanguage = _uiState.value.preferredLanguage
            ) { event ->
                viewModelScope.launch { handleWsEvent(event, hasMicPermission) }
            }
        } else {
            _uiState.update {
                it.copy(
                    voiceStage = "DEMO READY",
                    voiceStageDetail = "Tap Guided Step 1 → Step 2 (Interrupt!) or send a Hinglish/Tanglish turn."
                )
            }
        }
    }

    fun stopLiveCall() {
        callTimerJob?.cancel()
        callTimerJob = null
        wsClient.disconnect()
        audioEngine.stopMicCapture()
        audioEngine.flushPlayback()
        if (activeP2pAudioCallId == null) {
            com.deliverex.live.audio.OngoingCallForegroundService.stop(getApplication())
        }
        openStreamBubbleId = null
        openStreamRole = null
        _uiState.update {
            it.copy(
                callActive = false,
                liveGeminiReady = false,
                micMuted = false,
                callSeconds = 0,
                voiceEnergy = 0.04f,
                voiceStage = "STANDBY",
                voiceStageDetail = "Call ended — ready for next route delivery check-in."
            )
        }
    }

    private fun handleWsEvent(event: LiveWsEvent, hasMicPermission: Boolean) {
        when (event) {
            is LiveWsEvent.Status -> {
                _uiState.update {
                    it.copy(
                        liveGeminiReady = event.connected,
                        voiceStage = if (event.connected) "LIVE LISTENING" else "WORKFLOW READY",
                        voiceStageDetail = event.message
                    )
                }
                if (event.connected && hasMicPermission) {
                    audioEngine.startMicCapture(
                        onAudioChunk = { b64, rms, speaking ->
                            if (_uiState.value.micMuted) return@startMicCapture
                            val energy = (rms * 18f).coerceIn(0.05f, 1f)
                            _uiState.update { s -> s.copy(voiceEnergy = energy) }
                            wsClient.sendAudioChunk(b64, speaking)
                        },
                        onError = { err ->
                            appendTranscript("system", err, true)
                        }
                    )
                }
            }

            is LiveWsEvent.AudioOut -> {
                val energy = audioEngine.playPcm24kBase64(event.base64Pcm24k)
                _uiState.update {
                    it.copy(
                        voiceEnergy = energy,
                        voiceStage = "AI SPEAKING",
                        voiceStageDetail = "Gemini Live speaking — interrupt anytime!"
                    )
                }
            }

            is LiveWsEvent.Latency -> {
                _uiState.update {
                    it.copy(latencyHistory = (it.latencyHistory + event.ttfaMs).takeLast(14))
                }
            }

            is LiveWsEvent.Interrupted -> {
                audioEngine.flushPlayback()
                openStreamBubbleId = null
                openStreamRole = null
                appendTranscript("barge_in", "⚡ Mid-Sentence Barge-In — AI Audio Flushed", true)
                _uiState.update {
                    it.copy(
                        interruptionCount = event.count,
                        voiceStage = "BARGE-IN",
                        voiceStageDetail = "Interrupted mid-sentence — adapting to driver correction!"
                    )
                }
            }

            is LiveWsEvent.Transcript -> {
                appendTranscript(event.role, event.text, event.isFinal)
            }

            is LiveWsEvent.TurnComplete -> {
                openStreamBubbleId = null
                openStreamRole = null
                _uiState.update {
                    it.copy(
                        voiceEnergy = 0.05f,
                        voiceStage = "LISTENING",
                        voiceStageDetail = "Turn complete — listening for next update."
                    )
                }
            }

            is LiveWsEvent.ToolCallStart -> {
                val entry = ToolLogEntry(
                    id = UUID.randomUUID().toString(),
                    name = event.name,
                    argsSummary = event.argsSummary,
                    status = "RUNNING"
                )
                _uiState.update {
                    it.copy(
                        toolLogs = (listOf(entry) + it.toolLogs).take(30),
                        voiceStage = "TOOL RUNNING",
                        voiceStageDetail = "Executing ${event.name}()..."
                    )
                }
            }

            is LiveWsEvent.ToolCallResult -> {
                val entry = ToolLogEntry(
                    id = UUID.randomUUID().toString(),
                    name = event.name,
                    argsSummary = event.argsSummary,
                    status = event.status,
                    elapsedMs = event.elapsedMs
                )
                _uiState.update { state ->
                    val nextPolicies = state.highlightedPolicyIds + event.matchedPolicyIds
                    state.copy(
                        toolLogs = (listOf(entry) + state.toolLogs).take(30),
                        highlightedPolicyIds = nextPolicies,
                        guidance = event.guidance ?: state.guidance,
                        activeStore = event.customerName ?: state.activeStore
                    )
                }
            }

            is LiveWsEvent.WorkflowReply -> {
                appendTranscript("assistant", event.text, true)
                audioEngine.speakTts(event.text)
                _uiState.update {
                    it.copy(
                        guidance = event.guidance ?: it.guidance,
                        voiceStage = event.intent,
                        voiceStageDetail = "AI replied (${event.intent})"
                    )
                }
            }

            is LiveWsEvent.ErpStateUpdate -> {
                _uiState.update {
                    it.copy(
                        erpState = event.state,
                        latestReceipt = event.state.receipts.firstOrNull() ?: it.latestReceipt
                    )
                }
            }

            is LiveWsEvent.ManagerDecision -> {
                val ownerLbl = _uiState.value.tenantSettings.ownerName.ifBlank { _uiState.value.ownerActor }.ifBlank { "Owner" }
                _uiState.update {
                    it.copy(
                        latestReceipt = event.receipt ?: it.latestReceipt,
                        toastMessage = "$ownerLbl ${event.decision} ${event.approval.customerName}"
                    )
                }
                appendTranscript(
                    "system",
                    "👩‍💼 $ownerLbl ${event.decision} ${event.approval.customerName} (${event.approval.policyRef})",
                    true
                )
            }

            is LiveWsEvent.Error -> {
                appendTranscript("system", "⚠️ ${event.message}", true)
            }

            is LiveWsEvent.Closed -> {
                audioEngine.stopMicCapture()
            }
        }
    }

    fun forceEndTurn() {
        wsClient.sendForceEndTurn()
    }

    fun runGuidedStep(step: Int, hasMicPermission: Boolean) {
        if (!_uiState.value.callActive) {
            startLiveCall(hasMicPermission)
        }
        if (step == 2) {
            audioEngine.flushPlayback()
        }

        viewModelScope.launch {
            if (_uiState.value.backendConnected && !prefs.offlineDemoMode) {
                wsClient.sendGuidedStep(step)
                runCatching { apiClient.runGuidedStep(step) }
                    .onSuccess { res ->
                        if (!_uiState.value.liveGeminiReady) {
                            res.userText?.let { appendTranscript("user", it, true) }
                            if (res.isBargeIn) {
                                appendTranscript("barge_in", "⚡ Barge-In Detected — Audio Flushed", true)
                            }
                            if (res.replyText.isNotBlank()) {
                                appendTranscript("assistant", res.replyText, true)
                                audioEngine.speakTts(res.replyText)
                            }
                            _uiState.update {
                                it.copy(
                                    erpState = res.state ?: it.erpState,
                                    guidance = res.guidance ?: it.guidance,
                                    interruptionCount = if (res.isBargeIn) it.interruptionCount + 1 else it.interruptionCount,
                                    latencyHistory = (it.latencyHistory + res.processingMs.toInt().coerceAtLeast(180)).takeLast(14),
                                    latestReceipt = res.state?.receipts?.firstOrNull() ?: it.latestReceipt
                                )
                            }
                        }
                    }
            } else {
                val out = offlineEngine.runGuidedStep(step, _uiState.value.driverName)
                applyOfflineTurnOutput(out)
            }
        }
    }

    fun sendTextTurn(text: String, hasMicPermission: Boolean) {
        val clean = text.trim()
        if (clean.isBlank()) return
        if (!_uiState.value.callActive) {
            startLiveCall(hasMicPermission)
        }
        viewModelScope.launch {
            if (_uiState.value.backendConnected && !prefs.offlineDemoMode) {
                if (_uiState.value.liveGeminiReady) {
                    wsClient.sendTextTurn(clean, _uiState.value.driverName, _uiState.value.activeStore)
                } else {
                    appendTranscript("user", clean, true)
                    runCatching {
                        apiClient.sendAgentTurn(clean, _uiState.value.driverName, _uiState.value.activeStore)
                    }.onSuccess { res ->
                        if (res.isBargeIn) appendTranscript("barge_in", "⚡ Barge-In Detected", true)
                        if (res.replyText.isNotBlank()) {
                            appendTranscript("assistant", res.replyText, true)
                            audioEngine.speakTts(res.replyText)
                        }
                        _uiState.update {
                            it.copy(
                                erpState = res.state ?: it.erpState,
                                guidance = res.guidance ?: it.guidance,
                                latestReceipt = res.state?.receipts?.firstOrNull() ?: it.latestReceipt
                            )
                        }
                    }.onFailure { err ->
                        _uiState.update { it.copy(toastMessage = "Turn error: ${err.message}") }
                    }
                }
            } else {
                val out = offlineEngine.processTurn(clean, _uiState.value.driverName, _uiState.value.activeStore)
                applyOfflineTurnOutput(out)
            }
        }
    }

    private fun applyOfflineTurnOutput(out: OfflineDemoEngine.OfflineTurnOutput) {
        if (out.isBargeIn) {
            audioEngine.flushPlayback()
            appendTranscript("barge_in", "⚡ Mid-Sentence Barge-In — AI Audio Flushed", true)
        }
        appendTranscript("user", out.userText, true)
        appendTranscript("assistant", out.replyText, true)
        audioEngine.speakTts(out.replyText)
        val log = ToolLogEntry(
            id = UUID.randomUUID().toString(),
            name = "deliverex_workflow",
            argsSummary = "{\"intent\":\"${out.intent}\",\"sops\":${out.matchedPolicies}}",
            status = if (out.matchedPolicies.contains("SOP-4.2")) "ESCALATED" else "SYNCED",
            elapsedMs = 240.0
        )
        _uiState.update {
            it.copy(
                erpState = out.state,
                guidance = out.guidance,
                highlightedPolicyIds = it.highlightedPolicyIds + out.matchedPolicies,
                interruptionCount = if (out.isBargeIn) it.interruptionCount + 1 else it.interruptionCount,
                latencyHistory = (it.latencyHistory + (210..340).random()).takeLast(14),
                toolLogs = (listOf(log) + it.toolLogs).take(30),
                latestReceipt = out.receipt ?: out.state.receipts.firstOrNull() ?: it.latestReceipt,
                voiceStage = out.intent,
                voiceStageDetail = out.guidance.coachTip
            )
        }
    }

    fun submitProofBitmap(bitmap: Bitmap, caption: String, damagedBags: Int) {
        viewModelScope.launch {
            val dataUrl = withContext(Dispatchers.Default) {
                val scaled = Bitmap.createScaledBitmap(bitmap, 640, (bitmap.height * 640f / bitmap.width.coerceAtLeast(1)).toInt().coerceAtLeast(360), true)
                val out = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, 78, out)
                "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            }
            submitProofDataUrl(dataUrl, caption, damagedBags)
        }
    }

    fun submitSampleTornBagsProof() {
        viewModelScope.launch {
            val dataUrl = withContext(Dispatchers.Default) {
                generateSampleDamageProofDataUrl(_uiState.value.activeStore)
            }
            submitProofDataUrl(
                dataUrl = dataUrl,
                caption = "Field Camera: 2 Torn UltraTech Cement Bags at ${_uiState.value.activeStore}",
                damagedBags = 2
            )
        }
    }

    private suspend fun submitProofDataUrl(dataUrl: String, caption: String, damagedBags: Int) {
        val store = _uiState.value.activeStore
        _uiState.update { it.copy(photoUploading = true, toastMessage = "⏳ Uploading photo for $store...") }
        if (_uiState.value.backendConnected && !prefs.offlineDemoMode) {
            if (_uiState.value.liveGeminiReady) {
                wsClient.sendVideoFrame(
                    dataUrl = dataUrl,
                    caption = caption,
                    customerName = store,
                    damagedBags = damagedBags,
                    prompt = "Driver showed $damagedBags torn cement bags at $store on camera. Verify visually and attach proof to Manager Priya's approval card."
                )
            }
            runCatching {
                apiClient.uploadProofPhoto(dataUrl, caption, store, damagedBags, _uiState.value.driverName)
            }.onSuccess { state ->
                val proofUrl = state.approvals.firstOrNull {
                    it.customerName.equals(store, ignoreCase = true) && !it.proofImage.isNullOrBlank()
                }?.proofImage ?: state.approvals.firstOrNull { !it.proofImage.isNullOrBlank() }?.proofImage ?: dataUrl
                val ownerLbl = _uiState.value.tenantSettings.ownerName.ifBlank { _uiState.value.ownerActor }.ifBlank { "Owner" }
                _uiState.update {
                    it.copy(
                        erpState = state,
                        photoUploading = false,
                        lastUploadedProofUrl = proofUrl,
                        toastMessage = "✅ Photo uploaded & sent to $ownerLbl for approval!"
                    )
                }
                com.deliverex.live.update.AppNotificationManager.notifyOpsAlert(
                    context = getApplication(),
                    title = "📷 Photo Uploaded — $store",
                    message = "Damaged bag photo ($damagedBags bags) sent to $ownerLbl for 1-tap approval."
                )
                appendTranscript("system", "📷 Photo uploaded for $store ($damagedBags torn bags).", true)
            }.onFailure { err ->
                _uiState.update { it.copy(photoUploading = false, toastMessage = "Photo upload failed: ${err.message}") }
            }
        } else {
            val state = offlineEngine.attachVisualProof(dataUrl, caption, store, damagedBags, _uiState.value.driverName)
            val ownerLbl = _uiState.value.tenantSettings.ownerName.ifBlank { _uiState.value.ownerActor }.ifBlank { "Owner" }
            _uiState.update {
                it.copy(
                    erpState = state,
                    photoUploading = false,
                    lastUploadedProofUrl = dataUrl,
                    highlightedPolicyIds = it.highlightedPolicyIds + "SOP-5.1",
                    toastMessage = "✅ Photo uploaded & attached to $ownerLbl's approval!"
                )
            }
            appendTranscript("system", "📷 Photo attached for $store ($damagedBags torn bags).", true)
        }
    }

    private val inFlightApprovals = mutableSetOf<String>()

    fun decideApproval(approvalId: String, decision: String) {
        if (!inFlightApprovals.add(approvalId)) return
        val ownerLbl = _uiState.value.tenantSettings.ownerName.ifBlank { _uiState.value.ownerActor }.ifBlank { "Owner" }
        viewModelScope.launch {
            try {
                if (_uiState.value.backendConnected && !prefs.offlineDemoMode) {
                    runCatching { apiClient.decideApproval(approvalId, decision) }
                        .onSuccess { res ->
                            _uiState.update {
                                it.copy(
                                    erpState = res.state,
                                    latestReceipt = res.receipt ?: it.latestReceipt,
                                    toastMessage = "$ownerLbl $decision ${res.approval.customerName}"
                                )
                            }
                            com.deliverex.live.update.AppNotificationManager.notifyOpsAlert(
                                context = getApplication(),
                                title = if (decision == "APPROVED") "✅ Approved — ${res.approval.customerName}" else "📋 Approval $decision",
                                message = if (res.receipt != null) "Official receipt is ready to share!" else "$ownerLbl updated approval for ${res.approval.customerName}."
                            )
                            if (decision == "APPROVED") {
                                audioEngine.speakTts("$ownerLbl ne ${res.approval.customerName} ka approval de diya hai aur receipt bhej di gayi hai.")
                            }
                        }
                        .onFailure { err ->
                            val msg = err.message.orEmpty()
                            when {
                                err is OwnerAuthRequiredException -> promptOwnerLogin { decideApproval(approvalId, decision) }
                                msg.contains("already", ignoreCase = true) -> {
                                    refreshFromServer()
                                    _uiState.update { it.copy(toastMessage = "✅ Already decided — synced latest status") }
                                }
                                else -> _uiState.update { it.copy(toastMessage = "Approval error: $msg") }
                            }
                        }
                } else {
                    val res = offlineEngine.decideApproval(approvalId, decision)
                    _uiState.update {
                        it.copy(
                            erpState = res.state,
                            latestReceipt = res.receipt ?: it.latestReceipt,
                            toastMessage = "$ownerLbl $decision ${res.approval.customerName}"
                        )
                    }
                    if (decision == "APPROVED") {
                        audioEngine.speakTts("$ownerLbl ne approval de diya hai aur receipt bhej di gayi hai.")
                    }
                }
            } finally {
                inFlightApprovals.remove(approvalId)
            }
        }
    }

    fun toggleSnapShield() {
        _uiState.update {
            val next = !it.snapShieldEnabled
            it.copy(
                snapShieldEnabled = next,
                toastMessage = if (next) "🔒 Snap Shield ON — Screenshots & screen recording blocked in Ops Chat" else "🔓 Snap Shield paused"
            )
        }
    }

    fun cycleSnapMode() {
        _uiState.update {
            val next = when (it.snapMode) {
                "NORMAL" -> "VIEW_ONCE"
                "VIEW_ONCE" -> "VANISH_60S"
                else -> "NORMAL"
            }
            val label = when (next) {
                "VIEW_ONCE" -> "🔥 View-Once mode active (next message self-destructs after opening)"
                "VANISH_60S" -> "⏱️ 60s Disappearing mode active (Snapchat timer)"
                else -> "🔓 Standard Ops Chat mode"
            }
            it.copy(snapMode = next, toastMessage = label)
        }
    }

    private fun currentSnapFlags(): Pair<Boolean, Int> = when (_uiState.value.snapMode) {
        "VIEW_ONCE" -> true to 0
        "VANISH_60S" -> false to 60
        else -> false to 0
    }

    fun toggleWhatsAppVoiceRecording() {
        if (!_uiState.value.waRecording) {
            stopVoiceMessagePlayback()
            audioEngine.startWhatsAppRecording()
                .onSuccess {
                    _uiState.update { it.copy(waRecording = true, toastMessage = "🎙️ Recording voice message (speak in any language)...") }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(toastMessage = "Mic unavailable: ${err.message}") }
                }
        } else {
            val file = audioEngine.stopWhatsAppRecording()
            _uiState.update { it.copy(waRecording = false) }
            if (file != null) {
                viewModelScope.launch {
                    _uiState.update { it.copy(waSending = true) }
                    val (viewOnce, disappearSec) = currentSnapFlags()
                    val isManager = _uiState.value.userRole == "MANAGER"
                    val isDirectChannel = isManager || _uiState.value.opsChatChannel == "DIRECT"
                    if (_uiState.value.backendConnected && !prefs.offlineDemoMode) {
                        runCatching {
                            if (isDirectChannel) {
                                apiClient.sendDirectChatMessage(
                                    senderRole = if (isManager) "MANAGER" else "DRIVER",
                                    senderName = if (isManager) _uiState.value.ownerActor.ifBlank { "Priya Sharma (Owner)" } else _uiState.value.driverName,
                                    audioFile = file,
                                    viewOnce = viewOnce,
                                    disappearSec = disappearSec
                                )
                            } else {
                                apiClient.uploadWhatsAppVoiceNote(
                                    audioFile = file,
                                    text = null,
                                    activeStore = _uiState.value.activeStore,
                                    driverName = _uiState.value.driverName,
                                    viewOnce = viewOnce,
                                    disappearSec = disappearSec
                                )
                            }
                        }.onSuccess { obj ->
                            val newState = obj["state"]?.let {
                                runCatching { apiClient.json.decodeFromJsonElement(ErpState.serializer(), it) }.getOrNull()
                            }
                            _uiState.update {
                                it.copy(
                                    erpState = newState ?: it.erpState,
                                    waSending = false,
                                    toastMessage = when {
                                        isManager -> "🎙️ Voice note sent to worker!"
                                        isDirectChannel -> "🎙️ Voice note sent directly to ${_uiState.value.tenantSettings.ownerName.ifBlank { "Owner" }}!"
                                        else -> "🎙️ AI transcribed & tallied your update!"
                                    }
                                )
                            }
                            com.deliverex.live.update.AppNotificationManager.playInAppChime(getApplication())
                        }.onFailure { err ->
                            _uiState.update { it.copy(waSending = false, toastMessage = "Voice note upload failed: ${err.message}") }
                        }
                    } else {
                        val state = offlineEngine.sendWhatsAppTurn(
                            "🎤 [Voice Note] ${_uiState.value.activeStore} update",
                            _uiState.value.driverName,
                            _uiState.value.activeStore
                        )
                        _uiState.update { it.copy(erpState = state, waSending = false) }
                    }
                    file.delete()
                }
            }
        }
    }

    fun sendWhatsAppText(text: String, imageBitmap: Bitmap? = null) {
        val clean = text.trim()
        if (clean.isBlank() && imageBitmap == null) return

        viewModelScope.launch {
            _uiState.update { it.copy(waSending = true) }
            val (viewOnce, disappearSec) = currentSnapFlags()
            val isManager = _uiState.value.userRole == "MANAGER"
            val isDirectChannel = isManager || _uiState.value.opsChatChannel == "DIRECT"
            val imageBytes = imageBitmap?.let { bmp ->
                withContext(Dispatchers.Default) {
                    val scaled = Bitmap.createScaledBitmap(bmp, 720, (bmp.height * 720f / bmp.width.coerceAtLeast(1)).toInt().coerceAtLeast(360), true)
                    val out = ByteArrayOutputStream()
                    scaled.compress(Bitmap.CompressFormat.JPEG, 80, out)
                    out.toByteArray()
                }
            }
            val imageDataUrl = imageBytes?.let { "data:image/jpeg;base64," + Base64.encodeToString(it, Base64.NO_WRAP) }

            if (_uiState.value.backendConnected && !prefs.offlineDemoMode) {
                runCatching {
                    if (isDirectChannel) {
                        apiClient.sendDirectChatMessage(
                            senderRole = if (isManager) "MANAGER" else "DRIVER",
                            senderName = if (isManager) _uiState.value.ownerActor.ifBlank { "Priya Sharma (Owner)" } else _uiState.value.driverName,
                            text = clean.ifBlank { null },
                            documentBytes = imageBytes,
                            documentName = if (imageBytes != null) "Photo_${System.currentTimeMillis()}.jpg" else null,
                            documentMime = "image/jpeg",
                            viewOnce = viewOnce,
                            disappearSec = disappearSec
                        )
                    } else {
                        apiClient.uploadWhatsAppVoiceNote(
                            audioFile = null,
                            text = clean.ifBlank { "${_uiState.value.activeStore} ke damaged bags ki photo proof" },
                            imageDataUrl = imageDataUrl,
                            activeStore = _uiState.value.activeStore,
                            driverName = _uiState.value.driverName,
                            viewOnce = viewOnce,
                            disappearSec = disappearSec
                        )
                    }
                }.onSuccess { obj ->
                    val newState = obj["state"]?.let {
                        runCatching { apiClient.json.decodeFromJsonElement(ErpState.serializer(), it) }.getOrNull()
                    }
                    _uiState.update {
                        it.copy(
                            erpState = newState ?: it.erpState,
                            latestReceipt = newState?.receipts?.firstOrNull() ?: it.latestReceipt,
                            waSending = false
                        )
                    }
                    com.deliverex.live.update.AppNotificationManager.playInAppChime(getApplication())
                }.onFailure { err ->
                    _uiState.update { it.copy(waSending = false, toastMessage = "Ops Chat send error: ${err.message}") }
                }
            } else {
                val state = offlineEngine.sendWhatsAppTurn(
                    clean.ifBlank { "${_uiState.value.activeStore} photo proof" },
                    _uiState.value.driverName,
                    _uiState.value.activeStore,
                    imageDataUrl
                )
                _uiState.update {
                    it.copy(
                        erpState = state,
                        latestReceipt = state.receipts.firstOrNull() ?: it.latestReceipt,
                        waSending = false
                    )
                }
            }
        }
    }

    fun sendManagerPresetAttachment(preset: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(waSending = true) }
            val (viewOnce, disappearSec) = currentSnapFlags()
            runCatching {
                apiClient.sendManagerChatMessage(
                    attachmentPreset = preset,
                    senderName = _uiState.value.ownerActor.ifBlank { "Priya Sharma (Owner)" },
                    viewOnce = viewOnce,
                    disappearSec = disappearSec
                )
            }.onSuccess { obj ->
                val newState = obj["state"]?.let {
                    runCatching { apiClient.json.decodeFromJsonElement(ErpState.serializer(), it) }.getOrNull()
                }
                _uiState.update {
                    it.copy(
                        erpState = newState ?: it.erpState,
                        waSending = false,
                        toastMessage = "✅ Sent ${preset.uppercase()} to Ops Chat!"
                    )
                }
                com.deliverex.live.update.AppNotificationManager.playInAppChime(getApplication())
            }.onFailure { err ->
                _uiState.update { it.copy(waSending = false, toastMessage = "Attachment error: ${err.message}") }
            }
        }
    }

    fun sendManagerDocument(uri: android.net.Uri) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            _uiState.update { it.copy(waSending = true) }
            val (viewOnce, disappearSec) = currentSnapFlags()
            runCatching {
                val mime = ctx.contentResolver.getType(uri) ?: "application/pdf"
                var displayName = "Document.pdf"
                ctx.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) displayName = c.getString(idx) ?: displayName
                    }
                }
                val bytes = withContext(Dispatchers.IO) {
                    ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Could not read file")
                }
                if (bytes.size > 8 * 1024 * 1024) error("File too large (max 8 MB)")
                val isMgr = _uiState.value.userRole == "MANAGER"
                apiClient.sendDirectChatMessage(
                    senderRole = if (isMgr) "MANAGER" else "DRIVER",
                    senderName = if (isMgr) _uiState.value.ownerActor.ifBlank { "Priya Sharma (Owner)" } else _uiState.value.driverName,
                    documentBytes = bytes,
                    documentName = displayName,
                    documentMime = mime,
                    viewOnce = viewOnce,
                    disappearSec = disappearSec
                )
            }.onSuccess { obj ->
                val newState = obj["state"]?.let {
                    runCatching { apiClient.json.decodeFromJsonElement(ErpState.serializer(), it) }.getOrNull()
                }
                _uiState.update {
                    it.copy(
                        erpState = newState ?: it.erpState,
                        waSending = false,
                        toastMessage = "📎 File sent in Secure Ops Chat!"
                    )
                }
                com.deliverex.live.update.AppNotificationManager.playInAppChime(getApplication())
            }.onFailure { err ->
                _uiState.update { it.copy(waSending = false, toastMessage = "File upload failed: ${err.message}") }
            }
        }
    }

    fun stopVoiceMessagePlayback() {
        runCatching {
            chatMediaPlayer?.stop()
            chatMediaPlayer?.release()
        }
        chatMediaPlayer = null
        _uiState.update { it.copy(playingAudioMsgId = null) }
    }

    fun playOrStopVoiceMessage(msg: com.deliverex.live.data.model.WhatsAppMessage) {
        if (_uiState.value.playingAudioMsgId == msg.msgId) {
            stopVoiceMessagePlayback()
            return
        }
        val media = msg.mediaDataUrl
        if (media.isNullOrBlank()) {
            _uiState.update { it.copy(toastMessage = "Audio clip unavailable or already cleared") }
            return
        }
        stopVoiceMessagePlayback()
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val ext = when {
                media.contains("webm", ignoreCase = true) || msg.metadata.mimeType?.contains("webm") == true -> "webm"
                media.contains("ogg", ignoreCase = true) -> "ogg"
                media.contains("mpeg", ignoreCase = true) || media.endsWith(".mp3") -> "mp3"
                else -> "m4a"
            }
            val exportsDir = java.io.File(ctx.cacheDir, "exports").apply { mkdirs() }
            val audioFile = java.io.File(exportsDir, "voice_${msg.msgId}.$ext")
            runCatching {
                if (!audioFile.exists() || audioFile.length() == 0L) {
                    apiClient.downloadMediaToFile(media, audioFile)
                }
                audioFile
            }.onSuccess { readyFile ->
                runCatching {
                    val mp = android.media.MediaPlayer().apply {
                        setAudioAttributes(
                            android.media.AudioAttributes.Builder()
                                .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
                                .build()
                        )
                        setDataSource(readyFile.absolutePath)
                        setOnCompletionListener {
                            it.release()
                            if (chatMediaPlayer == it) chatMediaPlayer = null
                            _uiState.update { st -> st.copy(playingAudioMsgId = null) }
                            val isRecipient = (msg.sender == "driver" && _uiState.value.userRole == "MANAGER") ||
                                (msg.sender == "manager" && _uiState.value.userRole != "MANAGER")
                            if (msg.metadata.viewOnce && isRecipient) {
                                consumeSnapMessage(msg.msgId)
                            }
                        }
                        setOnErrorListener { player, _, _ ->
                            player.release()
                            if (chatMediaPlayer == player) chatMediaPlayer = null
                            _uiState.update { st -> st.copy(playingAudioMsgId = null, toastMessage = "Could not play audio clip") }
                            true
                        }
                        prepare()
                        start()
                    }
                    chatMediaPlayer = mp
                    _uiState.update { it.copy(playingAudioMsgId = msg.msgId) }
                }.onFailure { err ->
                    _uiState.update { it.copy(playingAudioMsgId = null, toastMessage = "Playback error: ${err.message}") }
                }
            }.onFailure { err ->
                _uiState.update { it.copy(toastMessage = "Audio download error: ${err.message}") }
            }
        }
    }

    fun openOrDownloadChatAttachment(msg: com.deliverex.live.data.model.WhatsAppMessage) {
        val media = msg.mediaDataUrl
        if (media.isNullOrBlank()) {
            _uiState.update { it.copy(toastMessage = "Attachment unavailable or vanished") }
            return
        }
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val fileName = msg.metadata.fileName?.ifBlank { null } ?: "RajuBhai_${msg.msgId}.pdf"
            val mime = msg.metadata.mimeType?.ifBlank { null } ?: when {
                fileName.endsWith(".xml", true) -> "application/xml"
                fileName.endsWith(".csv", true) -> "text/csv"
                fileName.endsWith(".png", true) -> "image/png"
                fileName.endsWith(".jpg", true) || fileName.endsWith(".jpeg", true) -> "image/jpeg"
                else -> "application/pdf"
            }
            val exportsDir = java.io.File(ctx.cacheDir, "exports").apply { mkdirs() }
            val outFile = java.io.File(exportsDir, fileName)
            runCatching { apiClient.downloadMediaToFile(media, outFile) }
                .onSuccess { file ->
                    if (!msg.metadata.viewOnce) {
                        withContext(Dispatchers.IO) {
                            runCatching {
                                val bytes = file.readBytes()
                                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                                    val values = android.content.ContentValues().apply {
                                        put(android.provider.MediaStore.Downloads.DISPLAY_NAME, fileName)
                                        put(android.provider.MediaStore.Downloads.MIME_TYPE, mime)
                                        put(android.provider.MediaStore.Downloads.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS)
                                    }
                                    ctx.contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)?.let { uri ->
                                        ctx.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                                    }
                                }
                            }
                        }
                    }
                    runCatching {
                        val uri = androidx.core.content.FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
                        val viewIntent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                            setDataAndType(uri, mime)
                            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        runCatching { ctx.startActivity(viewIntent) }.getOrElse {
                            val share = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                type = mime
                                putExtra(android.content.Intent.EXTRA_STREAM, uri)
                                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            ctx.startActivity(android.content.Intent.createChooser(share, "Open $fileName").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    }
                    val isRecipient = (msg.sender == "driver" && _uiState.value.userRole == "MANAGER") ||
                        (msg.sender == "manager" && _uiState.value.userRole != "MANAGER")
                    if (msg.metadata.viewOnce && isRecipient) {
                        consumeSnapMessage(msg.msgId)
                    }
                    _uiState.update { it.copy(toastMessage = "📄 Opened $fileName") }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(toastMessage = "Could not open file: ${err.message}") }
                }
        }
    }

    fun consumeSnapMessage(msgId: String) {
        viewModelScope.launch {
            val viewer = if (_uiState.value.userRole == "MANAGER") _uiState.value.ownerActor else _uiState.value.driverName
            runCatching { apiClient.consumeSnapMessage(msgId, viewer) }
                .onSuccess { obj ->
                    val newState = obj["state"]?.let {
                        runCatching { apiClient.json.decodeFromJsonElement(ErpState.serializer(), it) }.getOrNull()
                    }
                    if (newState != null) {
                        _uiState.update { it.copy(erpState = newState) }
                    }
                }
        }
    }

    fun resetDemo() {
        viewModelScope.launch {
            stopLiveCall()
            if (_uiState.value.backendConnected && !prefs.offlineDemoMode) {
                runCatching { apiClient.resetDemo() }
                    .onSuccess { state ->
                        _uiState.update {
                            it.copy(
                                erpState = state,
                                transcripts = emptyList(),
                                toolLogs = emptyList(),
                                highlightedPolicyIds = emptySet(),
                                interruptionCount = 0,
                                latestReceipt = null,
                                guidance = FrontlineGuidance(),
                                toastMessage = "Demo reset cleanly!"
                            )
                        }
                    }
                    .onFailure { err ->
                        if (err is OwnerAuthRequiredException) {
                            promptOwnerLogin { resetDemo() }
                        } else {
                            _uiState.update { it.copy(toastMessage = "Reset failed: ${err.message}") }
                        }
                    }
            } else {
                val env = offlineEngine.reset()
                _uiState.update {
                    it.copy(
                        erpState = env.state,
                        transcripts = emptyList(),
                        toolLogs = emptyList(),
                        highlightedPolicyIds = emptySet(),
                        interruptionCount = 0,
                        latestReceipt = null,
                        guidance = FrontlineGuidance(),
                        toastMessage = "Offline demo reset!"
                    )
                }
            }
        }
    }

    fun promptOwnerLogin(onUnlocked: (() -> Unit)? = null) {
        pendingOwnerAction = onUnlocked
        _uiState.update { it.copy(showOwnerPinDialog = true) }
    }

    fun dismissOwnerPinDialog() {
        pendingOwnerAction = null
        _uiState.update { it.copy(showOwnerPinDialog = false) }
    }

    fun unlockOwnerWithPin(pin: String) {
        viewModelScope.launch {
            if (!_uiState.value.backendConnected || prefs.offlineDemoMode) {
                _uiState.update {
                    it.copy(
                        ownerAuthenticated = true,
                        ownerActor = "Priya Sharma (Demo)",
                        showOwnerPinDialog = false,
                        toastMessage = "🔓 Owner mode unlocked"
                    )
                }
                pendingOwnerAction?.invoke()
                pendingOwnerAction = null
                return@launch
            }
            runCatching { apiClient.loginOwner(pin) }
                .onSuccess { resp ->
                    prefs.ownerToken = resp.token
                    _uiState.update {
                        it.copy(
                            ownerAuthenticated = true,
                            ownerActor = resp.actor,
                            showOwnerPinDialog = false,
                            toastMessage = "🔓 ${resp.actor} verified"
                        )
                    }
                    pendingOwnerAction?.invoke()
                    pendingOwnerAction = null
                }
                .onFailure { err ->
                    _uiState.update { it.copy(toastMessage = err.message ?: "Invalid Owner PIN") }
                }
        }
    }

    fun exportTallyXml() {
        viewModelScope.launch {
            if (_uiState.value.backendConnected && !prefs.offlineDemoMode) {
                runCatching { apiClient.exportTallyXml() }
                    .onSuccess { xml ->
                        _uiState.update { it.copy(exportedTitle = "TallyPrime XML Vouchers", exportedContent = xml) }
                        refreshFromServer()
                    }
                    .onFailure { err ->
                        if (err is OwnerAuthRequiredException) promptOwnerLogin { exportTallyXml() }
                        else _uiState.update { it.copy(toastMessage = "Tally export error: ${err.message}") }
                    }
            } else {
                _uiState.update { it.copy(exportedTitle = "TallyPrime XML Vouchers", exportedContent = offlineEngine.exportTallyXml()) }
            }
        }
    }

    fun exportLedgerCsv() {
        viewModelScope.launch {
            if (_uiState.value.backendConnected && !prefs.offlineDemoMode) {
                runCatching { apiClient.exportLedgerCsv() }
                    .onSuccess { csv ->
                        _uiState.update { it.copy(exportedTitle = "Raju Bhai Ledger CSV", exportedContent = csv) }
                        refreshFromServer()
                    }
                    .onFailure { err ->
                        if (err is OwnerAuthRequiredException) promptOwnerLogin { exportLedgerCsv() }
                        else _uiState.update { it.copy(toastMessage = "CSV export error: ${err.message}") }
                    }
            } else {
                _uiState.update { it.copy(exportedTitle = "Raju Bhai Ledger CSV", exportedContent = offlineEngine.exportLedgerCsv()) }
            }
        }
    }

    fun dismissExportDialog() {
        _uiState.update { it.copy(exportedTitle = null, exportedContent = null) }
    }

    fun completeOnboarding(role: String, name: String, language: String) {
        val cleanName = name.trim().ifBlank { if (role == "MANAGER") "Priya Sharma" else "Raju Kumar" }
        prefs.userRole = role
        prefs.driverName = cleanName
        prefs.preferredLanguage = language
        prefs.onboardingCompleted = true
        _uiState.update {
            it.copy(
                userRole = role,
                driverName = cleanName,
                preferredLanguage = language,
                onboardingCompleted = true,
                showDemoControls = role == "DEMO"
            )
        }
        refreshFromServer()
    }

    fun loginAsWorker(name: String, language: String) {
        completeOnboarding("DRIVER", name, language)
    }

    fun loginAsManager(ownerName: String, pin: String, onResult: (Boolean, String?) -> Unit) {
        val cleanOwner = ownerName.trim().ifBlank { prefs.ownerName.ifBlank { "Priya Sharma" } }
        viewModelScope.launch {
            if (!_uiState.value.backendConnected || prefs.offlineDemoMode) {
                if (pin.trim() == "4242") {
                    prefs.userRole = "MANAGER"
                    prefs.ownerName = cleanOwner
                    prefs.onboardingCompleted = true
                    _uiState.update {
                        it.copy(
                            userRole = "MANAGER",
                            onboardingCompleted = true,
                            ownerAuthenticated = true,
                            ownerActor = cleanOwner,
                            tenantSettings = it.tenantSettings.copy(ownerName = cleanOwner),
                            showDemoControls = false
                        )
                    }
                    onResult(true, null)
                } else {
                    onResult(false, "Invalid Manager PIN (demo PIN: 4242)")
                }
                return@launch
            }
            runCatching { apiClient.loginOwner(pin.trim(), actor = cleanOwner) }
                .onSuccess { resp ->
                    val effectiveOwner = resp.actor.ifBlank { cleanOwner }
                    prefs.ownerToken = resp.token
                    prefs.userRole = "MANAGER"
                    prefs.ownerName = effectiveOwner
                    prefs.onboardingCompleted = true
                    _uiState.update {
                        it.copy(
                            userRole = "MANAGER",
                            onboardingCompleted = true,
                            ownerAuthenticated = true,
                            ownerActor = effectiveOwner,
                            tenantSettings = it.tenantSettings.copy(ownerName = effectiveOwner),
                            showDemoControls = false,
                            toastMessage = "🔓 Welcome, $effectiveOwner!"
                        )
                    }
                    refreshFromServer()
                    onResult(true, null)
                }
                .onFailure { err ->
                    onResult(false, err.message ?: "Invalid Manager PIN")
                }
        }
    }

    fun loginAsDemo() {
        completeOnboarding("DEMO", "Raju Kumar", _uiState.value.preferredLanguage)
        // Auto-unlock demo PIN so hackathon judges can test approvals smoothly
        if (!_uiState.value.ownerAuthenticated) {
            unlockOwnerWithPin("4242")
        }
    }

    fun logout() {
        stopLiveCall()
        prefs.onboardingCompleted = false
        _uiState.update {
            it.copy(
                onboardingCompleted = false,
                showDemoControls = false,
                toastMessage = "Signed out — choose an account to sign in"
            )
        }
    }

    fun switchRole(role: String) {
        prefs.userRole = role
        _uiState.update {
            it.copy(
                userRole = role,
                showDemoControls = role == "DEMO"
            )
        }
    }

    fun setPreferredLanguage(language: String) {
        prefs.preferredLanguage = language
        _uiState.update { it.copy(preferredLanguage = language) }
    }

    fun toggleDemoControls() {
        _uiState.update { it.copy(showDemoControls = !it.showDemoControls) }
    }

    fun toggleMicMute() {
        _uiState.update { state ->
            val next = !state.micMuted
            state.copy(
                micMuted = next,
                voiceStageDetail = if (next) "Microphone muted — tap Unmute to speak" else "Listening — speak naturally in ${state.preferredLanguage}"
            )
        }
    }

    fun setLedgerFilter(filter: LedgerFilter) {
        _uiState.update { it.copy(ledgerFilter = filter) }
    }

    fun setLedgerQuery(query: String) {
        _uiState.update { it.copy(ledgerQuery = query) }
    }

    fun updateRoi(dailyCalls: Int) {
        val clamped = dailyCalls.coerceIn(25, 2000)
        val savings = ((30.0 - 2.20) * clamped * 30).toLong()
        _uiState.update {
            it.copy(
                roi = it.roi.copy(
                    dailyCalls = clamped,
                    monthlySavingsInr = savings,
                    roiMultiple = 13.6
                )
            )
        }
    }

    fun clearToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    private fun appendTranscript(role: String, text: String, isFinal: Boolean) {
        _uiState.update { state ->
            val list = state.transcripts.toMutableList()
            if (!isFinal && openStreamRole == role && openStreamBubbleId != null) {
                val idx = list.indexOfFirst { it.id == openStreamBubbleId }
                if (idx >= 0) {
                    list[idx] = list[idx].copy(text = list[idx].text + text)
                    return@update state.copy(transcripts = list)
                }
            }
            val newId = UUID.randomUUID().toString()
            list.add(TranscriptMessage(id = newId, role = role, text = text, isFinal = isFinal))
            if (!isFinal) {
                openStreamBubbleId = newId
                openStreamRole = role
            } else {
                openStreamBubbleId = null
                openStreamRole = null
            }
            state.copy(transcripts = list)
        }
    }

    private fun generateSampleDamageProofDataUrl(storeName: String): String {
        val bmp = Bitmap.createBitmap(640, 380, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(AndroidColor.rgb(18, 26, 42))

        val bagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.rgb(180, 155, 118) }
        val tearPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.rgb(225, 29, 72)
            strokeWidth = 6f
            style = Paint.Style.STROKE
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.WHITE
            textSize = 26f
            isFakeBoldText = true
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.rgb(56, 189, 248)
            textSize = 20f
        }

        canvas.drawRoundRect(50f, 80f, 290f, 300f, 24f, 24f, bagPaint)
        canvas.drawRoundRect(340f, 80f, 580f, 300f, 24f, 24f, bagPaint)
        canvas.drawLine(110f, 140f, 220f, 230f, tearPaint)
        canvas.drawLine(410f, 130f, 510f, 240f, tearPaint)
        canvas.drawText("ULTRATECH 50KG • TORN", 70f, 190f, textPaint)
        canvas.drawText("PROOF: $storeName", 50f, 48f, subPaint)
        canvas.drawText("AI VISION VERIFIED: 2 DAMAGED BAGS", 50f, 348f, subPaint)

        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 82, out)
        return "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    // --- PHASE 1–3 COMMERCIAL SAAS VIEWMODEL ACTIONS ---
    fun refreshCommercialHub() {
        viewModelScope.launch {
            if (prefs.offlineDemoMode) return@launch
            runCatching {
                val tenantEnv = runCatching { apiClient.fetchTenantSettings() }.getOrNull()
                val eod = runCatching { apiClient.fetchEodReconciliation() }.getOrNull()
                val usage = runCatching { apiClient.fetchUsageSummary() }.getOrNull()
                Triple(tenantEnv, eod, usage)
            }.onSuccess { (tenantEnv, eod, usage) ->
                _uiState.update { st ->
                    st.copy(
                        tenantSettings = tenantEnv?.tenant ?: st.tenantSettings,
                        tenantUsers = tenantEnv?.users ?: st.tenantUsers,
                        policies = tenantEnv?.policies?.takeIf { it.isNotEmpty() } ?: st.policies,
                        eodReconciliation = eod ?: st.eodReconciliation,
                        usageSummary = usage ?: st.usageSummary
                    )
                }
            }
        }
    }

    fun saveTenantSettings(
        companyName: String,
        gstin: String,
        upiVpa: String,
        discountLimitInr: Int,
        tallyHostUrl: String,
        idleTimeoutSec: Int,
        businessType: String = "",
        unitLabel: String = "bags",
        businessUseCase: String = "",
        ownerName: String = ""
    ) {
        val cleanOwner = ownerName.trim().ifBlank { prefs.ownerName }
        viewModelScope.launch {
            runCatching {
                apiClient.updateTenantSettings(
                    companyName = companyName,
                    gstin = gstin,
                    upiVpa = upiVpa,
                    discountLimitInr = discountLimitInr,
                    tallyHostUrl = tallyHostUrl,
                    idleTimeoutSec = idleTimeoutSec,
                    businessType = businessType,
                    unitLabel = unitLabel,
                    businessUseCase = businessUseCase,
                    ownerName = cleanOwner
                )
            }.onSuccess { env ->
                val savedOwner = env.tenant.ownerName.ifBlank { cleanOwner }
                prefs.ownerName = savedOwner
                _uiState.update {
                    it.copy(
                        tenantSettings = env.tenant,
                        ownerActor = savedOwner,
                        policies = env.policies.ifEmpty { it.policies },
                        toastMessage = "✅ Saved $savedOwner • ${env.tenant.companyName} & synced to AI!"
                    )
                }
                refreshCommercialHub()
            }.onFailure { err ->
                if (err is OwnerAuthRequiredException) {
                    promptOwnerLogin()
                } else {
                    _uiState.update { it.copy(toastMessage = "Save failed: ${err.message}") }
                }
            }
        }
    }

    fun addDeliveryShop(
        customerId: String?,
        name: String,
        ownerContact: String,
        location: String,
        route: String,
        phone: String,
        expectedBags: Int,
        balanceDue: Int,
        creditLimit: Int,
        productsNotes: String,
        latitude: Double? = null,
        longitude: Double? = null,
        mapsUrl: String = ""
    ) {
        val cleanName = name.trim()
        if (cleanName.isBlank()) {
            _uiState.update { it.copy(toastMessage = "Please enter a shop name") }
            return
        }
        viewModelScope.launch {
            runCatching {
                apiClient.createCustomer(
                    name = cleanName,
                    customerId = customerId,
                    ownerContact = ownerContact,
                    location = location,
                    route = route,
                    phone = phone,
                    expectedBags = expectedBags,
                    balanceDue = balanceDue,
                    creditLimit = creditLimit,
                    productsNotes = productsNotes,
                    latitude = latitude,
                    longitude = longitude,
                    mapsUrl = mapsUrl
                )
            }.onSuccess { savedName ->
                val verb = if (customerId.isNullOrBlank()) "Added" else "Updated"
                _uiState.update {
                    it.copy(toastMessage = "✅ $verb '$savedName' — synced to AI, Maps & Worker dropdown!")
                }
                refreshFromServer()
                refreshCommercialHub()
            }.onFailure { err ->
                if (err is OwnerAuthRequiredException) promptOwnerLogin {
                    addDeliveryShop(
                        customerId, cleanName, ownerContact, location, route, phone,
                        expectedBags, balanceDue, creditLimit, productsNotes, latitude, longitude, mapsUrl
                    )
                }
                else _uiState.update { it.copy(toastMessage = "Save shop error: ${err.message}") }
            }
        }
    }

    fun importCustomersCsv(csvText: String) {
        viewModelScope.launch {
            runCatching { apiClient.importCustomersCsv(csvText) }
                .onSuccess { count ->
                    _uiState.update { it.copy(toastMessage = "✅ Onboarded $count shop(s) into live ERP!") }
                    refreshFromServer()
                    refreshCommercialHub()
                }
                .onFailure { err ->
                    if (err is OwnerAuthRequiredException) promptOwnerLogin()
                    else _uiState.update { it.copy(toastMessage = "CSV import error: ${err.message}") }
                }
        }
    }

    fun pushToTallyHttp(tallyUrl: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(tallyPushStatus = "Pushing vouchers to $tallyUrl...") }
            runCatching { apiClient.pushToTallyHttp(tallyUrl) }
                .onSuccess { resp ->
                    val msg = if (resp.ok) {
                        "✅ Pushed ${resp.vouchersSent} vouchers to TallyPrime (${resp.targetUrl})"
                    } else {
                        "⚠️ ${resp.hint ?: resp.error ?: "TallyPrime unreachable — use ⬇️ Tally XML"}"
                    }
                    _uiState.update { it.copy(tallyPushStatus = msg, toastMessage = msg) }
                }
                .onFailure { err ->
                    if (err is OwnerAuthRequiredException) promptOwnerLogin()
                    else _uiState.update { it.copy(tallyPushStatus = "Error: ${err.message}", toastMessage = "Tally push error: ${err.message}") }
                }
        }
    }

    fun exportEodCsv() {
        viewModelScope.launch {
            runCatching { apiClient.exportEodCsv() }
                .onSuccess { csv ->
                    _uiState.update {
                        it.copy(
                            exportedTitle = "End-of-Day Cash Reconciliation (CSV)",
                            exportedContent = csv,
                            toastMessage = "✅ EOD Reconciliation CSV ready to share"
                        )
                    }
                }
                .onFailure { err ->
                    if (err is OwnerAuthRequiredException) promptOwnerLogin()
                    else _uiState.update { it.copy(toastMessage = "EOD CSV error: ${err.message}") }
                }
        }
    }

    fun generateUpiLink(customerId: String, amountInr: Int?) {
        viewModelScope.launch {
            runCatching { apiClient.createUpiLink(customerId, amountInr) }
                .onSuccess { link ->
                    _uiState.update {
                        it.copy(
                            lastUpiLink = link,
                            toastMessage = "📲 UPI Link ready: ₹${link.amountInr} (${link.customerName})"
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(toastMessage = "UPI link error: ${err.message}") }
                }
        }
    }

    fun confirmUpiPayment(paymentId: String) {
        viewModelScope.launch {
            runCatching { apiClient.confirmUpiPayment(paymentId) }
                .onSuccess { ok ->
                    if (ok) {
                        _uiState.update { it.copy(lastUpiLink = null, toastMessage = "✅ UPI payment $paymentId reconciled!") }
                        refreshFromServer()
                        refreshCommercialHub()
                    }
                }
                .onFailure { err ->
                    if (err is OwnerAuthRequiredException) promptOwnerLogin()
                    else _uiState.update { it.copy(toastMessage = "UPI confirm error: ${err.message}") }
                }
        }
    }

    fun downloadAndShareLatestPdf() {
        downloadAndOpenPdf(
            prefix = "RajuBhai_GST_Receipt",
            fetcher = { dest -> apiClient.downloadLatestReceiptPdf(dest) },
            label = "GST Receipt PDF"
        )
    }

    fun downloadAndShareLedgerPdf() {
        downloadAndOpenPdf(
            prefix = "RajuBhai_Ledger_Statement",
            fetcher = { dest -> apiClient.downloadLedgerStatementPdf(dest) },
            label = "Ledger Statement PDF"
        )
    }

    private fun downloadAndOpenPdf(
        prefix: String,
        fetcher: suspend (java.io.File) -> java.io.File,
        label: String
    ) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val exportsDir = java.io.File(ctx.cacheDir, "exports").apply { mkdirs() }
            val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmm", java.util.Locale.US).format(java.util.Date())
            val fileName = "${prefix}_$stamp.pdf"
            val outFile = java.io.File(exportsDir, fileName)
            runCatching { fetcher(outFile) }
                .onSuccess { file ->
                    val savedToDownloads = withContext(Dispatchers.IO) {
                        runCatching {
                            val bytes = file.readBytes()
                            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                                val values = android.content.ContentValues().apply {
                                    put(android.provider.MediaStore.Downloads.DISPLAY_NAME, fileName)
                                    put(android.provider.MediaStore.Downloads.MIME_TYPE, "application/pdf")
                                    put(android.provider.MediaStore.Downloads.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS)
                                }
                                val uri = ctx.contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                                    ?: error("Could not create PDF in Downloads")
                                ctx.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                                    ?: error("Could not write PDF stream")
                            } else {
                                @Suppress("DEPRECATION")
                                val dir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
                                dir.mkdirs()
                                java.io.File(dir, fileName).writeBytes(bytes)
                            }
                            true
                        }.getOrDefault(false)
                    }

                    val opened = runCatching {
                        val uri = androidx.core.content.FileProvider.getUriForFile(
                            ctx,
                            "${ctx.packageName}.fileprovider",
                            file
                        )
                        val viewIntent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                            setDataAndType(uri, "application/pdf")
                            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        runCatching { ctx.startActivity(viewIntent) }.getOrElse {
                            val share = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                type = "application/pdf"
                                putExtra(android.content.Intent.EXTRA_STREAM, uri)
                                putExtra(android.content.Intent.EXTRA_SUBJECT, fileName)
                                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            val chooser = android.content.Intent.createChooser(share, "Open / Share $label").apply {
                                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            ctx.startActivity(chooser)
                        }
                        true
                    }.getOrDefault(false)

                    com.deliverex.live.update.AppNotificationManager.playInAppChime(ctx)
                    val msg = when {
                        savedToDownloads -> "📄 Saved $fileName to Downloads!"
                        opened -> "📄 $label ready to view/share!"
                        else -> "📄 $label downloaded ($fileName)"
                    }
                    _uiState.update { it.copy(toastMessage = msg) }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(toastMessage = "$label error: ${err.message}") }
                }
        }
    }

    override fun onCleared() {
        super.onCleared()
        p2pPollJob?.cancel()
        cleanupP2pCallLocal(null)
        com.deliverex.live.audio.OngoingCallForegroundService.stop(getApplication())
        stopVoiceMessagePlayback()
        callTimerJob?.cancel()
        wsClient.disconnect()
        audioEngine.release()
    }
}
