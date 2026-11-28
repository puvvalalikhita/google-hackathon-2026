package com.deliverex.live.ui.screens

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.deliverex.live.data.model.WhatsAppMessage
import com.deliverex.live.ui.DeliverExUiState
import com.deliverex.live.ui.components.Base64ProofImage
import com.deliverex.live.ui.theme.LocalDeliverExPalette

@Composable
fun WhatsAppOpsScreen(
    state: DeliverExUiState,
    onToggleVoiceRecord: () -> Unit,
    onSendWhatsApp: (String, Bitmap?) -> Unit,
    onSendManagerPreset: (String) -> Unit,
    onSendDocumentUri: (Uri) -> Unit,
    onPlayOrStopAudio: (WhatsAppMessage) -> Unit,
    onOpenAttachment: (WhatsAppMessage) -> Unit,
    onConsumeSnap: (String) -> Unit,
    onToggleSnapShield: () -> Unit,
    onCycleSnapMode: () -> Unit,
    onSelectChatChannel: (String) -> Unit,
    onStartInAppCall: () -> Unit,
    onOpenProofZoom: (String) -> Unit
) {
    val pal = LocalDeliverExPalette.current
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val isManager = state.userRole == "MANAGER"
    val canSendManagerDocs = isManager || state.userRole == "DEMO"
    val activeChannel = if (isManager) "DIRECT" else state.opsChatChannel
    var inputText by remember { mutableStateOf("") }
    var showAttachTray by remember { mutableStateOf(false) }
    var pendingCamUri by remember { mutableStateOf<Uri?>(null) }
    val revealedSnapIds = remember { mutableStateMapOf<String, Boolean>() }
    val listState = rememberLazyListState()

    val visibleMessages = remember(state.erpState.whatsappMessages, activeChannel, isManager) {
        state.erpState.whatsappMessages.filter { msg ->
            val scope = msg.metadata.channelScope
            if (activeChannel == "AI" && !isManager) {
                scope == "ai_helper" || (scope == null && msg.sender == "bot" && msg.msgType != "receipt")
            } else {
                scope == "direct" ||
                    msg.sender == "manager" ||
                    msg.msgType == "receipt" ||
                    (scope == null && msg.sender == "driver" && msg.msgType in setOf("audio", "document", "image"))
            }
        }
    }

    LaunchedEffect(visibleMessages.size) {
        if (visibleMessages.isNotEmpty()) {
            listState.animateScrollToItem(visibleMessages.size - 1)
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        showAttachTray = false
        if (uri != null) {
            val bmp = com.deliverex.live.ui.components.decodeBitmapFromUri(context, uri)
            if (bmp != null) {
                onSendWhatsApp(
                    if (isManager) "Photo attached" else "${state.activeStore} delivery photo",
                    bmp
                )
            }
        }
    }

    val documentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        showAttachTray = false
        if (uri != null) onSendDocumentUri(uri)
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success: Boolean ->
        showAttachTray = false
        val uri = pendingCamUri
        if (success && uri != null) {
            val bmp = com.deliverex.live.ui.components.decodeBitmapFromUri(context, uri)
            if (bmp != null) {
                onSendWhatsApp(
                    if (isManager) "Camera photo" else "${state.activeStore} camera photo",
                    bmp
                )
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(pal.chatBg)
    ) {
        // 1. Clean WhatsApp-Caliber Adaptive Header
        Surface(
            color = pal.surfaceTopBar,
            shadowElevation = if (pal.isDark) 0.dp else 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    activeChannel == "AI" -> pal.cyan.copy(alpha = 0.16f)
                                    isManager -> pal.primary.copy(alpha = 0.16f)
                                    else -> pal.success.copy(alpha = 0.16f)
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = when {
                                activeChannel == "AI" -> "🤖"
                                isManager -> "🚚"
                                else -> "👩‍💼"
                            },
                            fontSize = 18.sp
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = when {
                                isManager -> state.driverName.ifBlank { "Raju Kumar" }
                                activeChannel == "DIRECT" -> state.tenantSettings.ownerName.ifBlank { state.ownerActor }.ifBlank { "Owner" }
                                else -> "AI Helper (Private)"
                            },
                            color = pal.textPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = when {
                                activeChannel == "AI" -> "Only you can see this chat"
                                state.snapShieldEnabled -> "🔒 Private • Screenshots blocked"
                                else -> "Direct messaging • Online"
                            },
                            color = if (state.snapShieldEnabled && activeChannel == "DIRECT") pal.success else pal.textMuted,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    IconButton(onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleSnapShield()
                    }, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = if (state.snapShieldEnabled) Icons.Default.Lock else Icons.Default.LockOpen,
                            contentDescription = "Screenshot shield",
                            tint = if (state.snapShieldEnabled) pal.success else pal.textMuted,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    IconButton(onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onCycleSnapMode()
                    }, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = when (state.snapMode) {
                                "VIEW_ONCE" -> Icons.Default.Whatshot
                                else -> Icons.Default.Timer
                            },
                            contentDescription = "Disappearing mode",
                            tint = when (state.snapMode) {
                                "VIEW_ONCE" -> pal.danger
                                "VANISH_60S" -> pal.warning
                                else -> pal.textMuted
                            },
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(pal.success)
                            .clickable {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onStartInAppCall()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.Call,
                            contentDescription = "In-App Voice Call",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                // Clean Segmented Switcher for Worker ONLY
                if (!isManager) {
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = pal.surfaceCard,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(modifier = Modifier.padding(3.dp)) {
                            val directSelected = activeChannel == "DIRECT"
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (directSelected) pal.surfaceGlass else Color.Transparent)
                                    .clickable { onSelectChatChannel("DIRECT") }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    state.tenantSettings.ownerName.ifBlank { state.ownerActor }.ifBlank { "Owner" },
                                    color = if (directSelected) pal.primary else pal.textMuted,
                                    fontSize = 13.sp,
                                    fontWeight = if (directSelected) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (!directSelected) pal.surfaceGlass else Color.Transparent)
                                    .clickable { onSelectChatChannel("AI") }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "AI Helper (Private)",
                                    color = if (!directSelected) pal.primary else pal.textMuted,
                                    fontSize = 13.sp,
                                    fontWeight = if (!directSelected) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        }
                    }
                }

                if (state.snapMode != "NORMAL") {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (state.snapMode == "VIEW_ONCE") "🔥 View-Once ON — next message clears after opening"
                        else "⏱️ 60s Disappearing Timer ON",
                        color = if (state.snapMode == "VIEW_ONCE") pal.danger else pal.warning,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                if (state.waSending) {
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(2.dp),
                        color = pal.primary,
                        trackColor = Color.Transparent
                    )
                }
            }
        }

        // 2. Spacious Message Feed (WhatsApp Light / Dark Wallpaper)
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (visibleMessages.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(top = 48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = pal.surfaceGlass,
                            shadowElevation = if (pal.isDark) 0.dp else 2.dp
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.padding(24.dp)
                            ) {
                                Text(text = if (activeChannel == "AI") "🤖" else "💬", fontSize = 36.sp)
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = when {
                                        isManager -> "Direct chat with ${state.driverName}"
                                        activeChannel == "DIRECT" -> "Message or call ${state.tenantSettings.ownerName.ifBlank { state.ownerActor }.ifBlank { "Owner" }}"
                                        else -> "Your private AI Assistant"
                                    },
                                    color = pal.textPrimary,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = when {
                                        isManager -> "Send voice notes, Ledger PDFs, GST bills, or tap the green call button."
                                        activeChannel == "DIRECT" -> "Speak in any language, send photos, or tap the green call button."
                                        else -> "Ask shop balances or log deliveries privately. ${state.tenantSettings.ownerName.ifBlank { "Owner" }} cannot see this tab."
                                    },
                                    color = pal.textMuted,
                                    fontSize = 12.sp,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }
            items(visibleMessages, key = { it.msgId }) { msg ->
                val isPlaying = state.playingAudioMsgId == msg.msgId
                val isRevealed = revealedSnapIds[msg.msgId] == true
                ChatMessageBubble(
                    msg = msg,
                    baseUrl = state.baseUrl,
                    viewerRole = state.userRole,
                    isPlayingAudio = isPlaying,
                    isSnapRevealed = isRevealed,
                    onRevealSnap = { revealedSnapIds[msg.msgId] = true },
                    onDismissSnapAndConsume = {
                        revealedSnapIds.remove(msg.msgId)
                        onConsumeSnap(msg.msgId)
                    },
                    onPlayOrStopAudio = { onPlayOrStopAudio(msg) },
                    onOpenAttachment = { onOpenAttachment(msg) },
                    onOpenProofZoom = onOpenProofZoom
                )
            }
        }

        // 3. Collapsible WhatsApp-Style Attachment Drawer
        AnimatedVisibility(visible = showAttachTray) {
            Surface(
                color = pal.surfaceGlass,
                shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
                border = BorderStroke(1.dp, pal.borderGlass),
                shadowElevation = if (pal.isDark) 0.dp else 6.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        if (canSendManagerDocs) {
                            AttachTile(Icons.Default.Description, "Ledger PDF", pal.primary) {
                                showAttachTray = false
                                onSendManagerPreset("ledger_pdf")
                            }
                            AttachTile(Icons.AutoMirrored.Filled.ReceiptLong, "GST Bill", pal.warning) {
                                showAttachTray = false
                                onSendManagerPreset("gst_pdf")
                            }
                            AttachTile(Icons.Default.TableChart, "Excel Sheet", pal.success) {
                                showAttachTray = false
                                onSendManagerPreset("eod_csv")
                            }
                        } else if (activeChannel == "AI") {
                            AttachTile(Icons.AutoMirrored.Filled.ReceiptLong, "Check Due", pal.cyan) {
                                showAttachTray = false
                                onSendWhatsApp("${state.activeStore} ka balance kitna hai?", null)
                            }
                        }
                        AttachTile(Icons.Default.AttachFile, "Any File", pal.cyan) {
                            documentLauncher.launch(arrayOf("application/pdf", "image/*", "*/*"))
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        AttachTile(Icons.Default.CameraAlt, "Camera", pal.danger) {
                            val uri = com.deliverex.live.ui.components.createTempCameraUri(context)
                            pendingCamUri = uri
                            cameraLauncher.launch(uri)
                        }
                        AttachTile(Icons.Default.PhotoLibrary, "Gallery", pal.tertiary) {
                            galleryLauncher.launch("image/*")
                        }
                    }
                }
            }
        }

        if (state.waRecording) {
            Surface(color = pal.danger, modifier = Modifier.fillMaxWidth()) {
                Text(
                    "🔴 Recording voice note... Tap Stop to send",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            }
        }

        // 4. Clean Floating Pill Composer Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(pal.chatBg)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(26.dp),
                color = pal.surfaceGlass,
                border = BorderStroke(1.dp, pal.borderGlass),
                shadowElevation = if (pal.isDark) 0.dp else 2.dp,
                modifier = Modifier.weight(1f)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                ) {
                    IconButton(
                        onClick = { showAttachTray = !showAttachTray },
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            imageVector = if (showAttachTray) Icons.Default.Close else Icons.Default.Add,
                            contentDescription = "Attach",
                            tint = pal.textMuted,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Box(
                        modifier = Modifier.weight(1f).padding(vertical = 8.dp, horizontal = 4.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (inputText.isEmpty()) {
                            Text(
                                text = when {
                                    isManager -> "Message ${state.driverName}..."
                                    activeChannel == "DIRECT" -> "Message ${state.tenantSettings.ownerName.ifBlank { state.ownerActor }.ifBlank { "Owner" }}..."
                                    else -> "Ask AI anything..."
                                },
                                color = pal.textMuted,
                                fontSize = 14.sp
                            )
                        }
                        BasicTextField(
                            value = inputText,
                            onValueChange = { inputText = it },
                            textStyle = TextStyle(color = pal.textPrimary, fontSize = 14.sp),
                            cursorBrush = SolidColor(pal.primary),
                            maxLines = 3,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            Spacer(Modifier.width(8.dp))

            val showSend = inputText.isNotBlank() && !state.waRecording
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            state.waRecording -> pal.danger
                            state.waSending -> pal.textMuted
                            else -> pal.success
                        }
                    )
                    .clickable(enabled = !state.waSending) {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        if (showSend) {
                            onSendWhatsApp(inputText, null)
                            inputText = ""
                            showAttachTray = false
                        } else {
                            onToggleVoiceRecord()
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = when {
                        state.waRecording -> Icons.Default.Stop
                        showSend -> Icons.AutoMirrored.Filled.Send
                        else -> Icons.Default.Mic
                    },
                    contentDescription = if (showSend) "Send" else "Voice note",
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
private fun AttachTile(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    val pal = LocalDeliverExPalette.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(tint.copy(alpha = 0.15f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.height(4.dp))
        Text(label, color = pal.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun ChatMessageBubble(
    msg: WhatsAppMessage,
    baseUrl: String,
    viewerRole: String,
    isPlayingAudio: Boolean,
    isSnapRevealed: Boolean,
    onRevealSnap: () -> Unit,
    onDismissSnapAndConsume: () -> Unit,
    onPlayOrStopAudio: () -> Unit,
    onOpenAttachment: () -> Unit,
    onOpenProofZoom: (String) -> Unit
) {
    val pal = LocalDeliverExPalette.current
    val isDriver = msg.sender == "driver"
    val isManager = msg.sender == "manager"
    val isMe = (viewerRole == "MANAGER" && isManager) || (viewerRole != "MANAGER" && isDriver)
    val isRecipient = (viewerRole == "MANAGER" && isDriver) || (viewerRole != "MANAGER" && isManager)
    val isViewOnceSealed = msg.metadata.viewOnce && !msg.metadata.expired && isRecipient && !isSnapRevealed

    val bubbleShape = if (isMe) {
        RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 4.dp)
    } else {
        RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 4.dp, bottomEnd = 18.dp)
    }

    val bg = when {
        msg.metadata.expired -> pal.surfaceCard
        isMe -> pal.bubbleSentBg
        else -> pal.bubbleRecvBg
    }
    val fg = when {
        msg.metadata.expired -> pal.textMuted
        isMe -> pal.bubbleSentText
        else -> pal.bubbleRecvText
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isMe) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            shape = bubbleShape,
            color = bg,
            shadowElevation = if (pal.isDark) 0.dp else 1.5.dp,
            border = if (msg.metadata.viewOnce && !msg.metadata.expired) BorderStroke(1.dp, pal.danger) else null,
            modifier = Modifier.widthIn(min = 120.dp, max = 300.dp)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (!isMe) {
                    Text(
                        text = when {
                            isDriver -> msg.driverName
                            isManager -> msg.metadata.senderLabel ?: "Owner"
                            else -> "Raju Bhai AI"
                        },
                        color = if (isManager) pal.primary else pal.cyan,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (msg.metadata.expired) {
                    Text(msg.body, color = pal.textMuted, fontSize = 13.sp)
                } else if (isViewOnceSealed) {
                    Surface(
                        onClick = onRevealSnap,
                        shape = RoundedCornerShape(12.dp),
                        color = pal.danger.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, pal.danger),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Whatshot, contentDescription = null, tint = pal.danger, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text("Tap to view once", color = pal.danger, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Text("Clears after opening", color = pal.textSecondary, fontSize = 10.sp)
                            }
                        }
                    }
                } else {
                    if (msg.msgType == "audio" && !msg.mediaDataUrl.isNullOrBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (pal.isDark) Color(0x22FFFFFF) else Color(0x14000000))
                                .clickable { onPlayOrStopAudio() }
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(if (isPlayingAudio) pal.danger else pal.success),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isPlayingAudio) Icons.Default.Stop else Icons.Default.PlayArrow,
                                    contentDescription = "Play voice",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    if (isPlayingAudio) "Playing voice note..." else "Voice note • Tap to play",
                                    color = fg,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                msg.metadata.detectedLanguage?.takeIf { it.isNotBlank() }?.let { lang ->
                                    Text(lang, color = pal.primary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }

                    if (msg.msgType == "image" && !msg.mediaDataUrl.isNullOrBlank()) {
                        Base64ProofImage(
                            dataUrl = msg.mediaDataUrl,
                            baseUrl = baseUrl,
                            modifier = Modifier.fillMaxWidth().height(150.dp),
                            onClick = { onOpenProofZoom(msg.mediaDataUrl) }
                        )
                    }

                    if (msg.msgType == "document" && !msg.mediaDataUrl.isNullOrBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (pal.isDark) Color(0x22FFFFFF) else Color(0x12000000))
                                .clickable { onOpenAttachment() }
                                .padding(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(pal.danger.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Description, contentDescription = null, tint = pal.danger, modifier = Modifier.size(20.dp))
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    msg.metadata.fileName ?: "Document.pdf",
                                    color = fg,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text("Tap to open or save", color = pal.textMuted, fontSize = 11.sp)
                            }
                        }
                    }

                    Text(msg.body, color = fg, fontSize = 14.sp, lineHeight = 20.sp)

                    if (msg.metadata.viewOnce && isRecipient && isSnapRevealed) {
                        OutlinedButton(
                            onClick = onDismissSnapAndConsume,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Done viewing • Clear now", color = pal.danger, fontSize = 12.sp)
                        }
                    }
                }

                Row(
                    modifier = Modifier.align(Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (msg.metadata.disappearSec > 0 && !msg.metadata.expired) {
                        Text("⏱️ ${msg.metadata.disappearSec}s", color = pal.warning, fontSize = 10.sp)
                    }
                    Text(
                        text = msg.createdAt.substringAfter(" ").take(5) + if (isMe) " ✓✓" else "",
                        color = fg.copy(alpha = 0.6f),
                        fontSize = 10.sp
                    )
                }
            }
        }
    }
}
