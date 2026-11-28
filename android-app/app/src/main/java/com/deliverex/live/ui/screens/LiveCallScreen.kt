package com.deliverex.live.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.platform.LocalContext
import com.deliverex.live.util.GoogleMapsHelper
import com.deliverex.live.util.ShopGoogleMapEmbed
import com.deliverex.live.ui.theme.formatInr
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.deliverex.live.data.model.TranscriptMessage
import com.deliverex.live.ui.DeliverExUiState
import com.deliverex.live.ui.components.GlassCard
import com.deliverex.live.ui.components.LatencySparkline
import com.deliverex.live.ui.components.StatusPill
import com.deliverex.live.ui.components.VoiceOrbVisualizer
import com.deliverex.live.ui.theme.LocalDeliverExPalette

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveCallScreen(
    state: DeliverExUiState,
    onToggleCall: () -> Unit,
    onToggleMute: () -> Unit,
    onEndTurn: () -> Unit,
    onToggleNoise: () -> Unit,
    onSelectStore: (String) -> Unit,
    onSelectLanguage: (String) -> Unit,
    onToggleDemoControls: () -> Unit,
    onRunGuidedStep: (Int) -> Unit,
    onSendTextTurn: (String) -> Unit,
    onOpenCameraProof: () -> Unit,
    onOpenGalleryProof: () -> Unit,
    onOpenProofZoom: (String) -> Unit,
    onSendSampleDamageProof: () -> Unit
) {
    val pal = LocalDeliverExPalette.current
    val context = LocalContext.current
    var textInput by remember { mutableStateOf("") }
    var storeDropdownExpanded by remember { mutableStateOf(false) }

    val selectedCustomer = remember(state.erpState.customers, state.activeStore) {
        state.erpState.customers.firstOrNull { it.name.equals(state.activeStore, ignoreCase = true) }
    }

    val languages = listOf("Hinglish", "हिंदी", "Tanglish", "తెలుగు", "मराठी", "ગુજરાતી", "ಕನ್ನಡ", "বাংলা", "English")
    val stores = remember(state.erpState.customers) {
        state.erpState.customers.map { it.name }.ifEmpty {
            listOf("Krishna Hardware", "Shri Ganesh Stores", "Bharat Traders", "Murugan Builders")
        }
    }

    val mm = (state.callSeconds / 60).toString().padStart(2, '0')
    val ss = (state.callSeconds % 60).toString().padStart(2, '0')

    val friendlyStatus = when {
        !state.callActive -> "Tap Start Call & speak in ${state.preferredLanguage}"
        state.micMuted -> "🔇 Mic muted — tap Unmute to speak"
        state.voiceStage.contains("SPEAK", ignoreCase = true) -> "🔊 AI Speaking — speak anytime to interrupt"
        state.voiceStage.contains("BARGE", ignoreCase = true) -> "⚡ Caught your interruption — listening"
        else -> "🎙️ Listening — speak naturally in ${state.preferredLanguage}"
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Clean Language Chips
        item {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                languages.forEach { lang ->
                    val selected = state.preferredLanguage == lang
                    Surface(
                        onClick = { onSelectLanguage(lang) },
                        shape = RoundedCornerShape(50),
                        color = if (selected) pal.primary else pal.surfaceGlass,
                        border = BorderStroke(1.dp, if (selected) pal.primary else pal.borderGlass),
                        shadowElevation = if (!pal.isDark && selected) 2.dp else 0.dp
                    ) {
                        Text(
                            text = lang,
                            color = if (selected) pal.onPrimary else pal.textSecondary,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                        )
                    }
                }
            }
        }

        // 2. Hero Voice Assistant Card
        item {
            GlassCard(
                borderColor = if (state.callActive) pal.success.copy(alpha = 0.6f) else pal.borderGlass
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (state.callActive) "Voice Active • $mm:$ss" else "Voice Assistant",
                            color = if (state.callActive) pal.success else pal.primary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = state.activeStore,
                            color = pal.textPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    StatusPill(
                        text = state.preferredLanguage,
                        color = pal.primary
                    )
                }

                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    VoiceOrbVisualizer(
                        energy = if (state.micMuted) 0.02f else state.voiceEnergy,
                        callActive = state.callActive,
                        stage = state.voiceStage,
                        modifier = Modifier.size(96.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = friendlyStatus,
                            color = pal.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            lineHeight = 19.sp
                        )
                        if (state.showDemoControls) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                StatusPill("TTFA ${state.latencyHistory.lastOrNull() ?: 290}ms", pal.success)
                                StatusPill("⚡ ${state.interruptionCount} Barge-In", pal.warning)
                            }
                            LatencySparkline(
                                values = state.latencyHistory,
                                modifier = Modifier.fillMaxWidth().height(22.dp)
                            )
                        } else {
                            Text(
                                text = "Tell me shop name, bags delivered, damaged bags, or cash collected.",
                                color = pal.textMuted,
                                fontSize = 12.sp,
                                lineHeight = 16.sp
                            )
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onToggleCall,
                        modifier = Modifier.weight(1f).height(54.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (state.callActive) pal.danger else pal.success,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Icon(
                            if (state.callActive) Icons.Default.CallEnd else Icons.Default.Call,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (state.callActive) "End Call" else "Start Voice Call",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                    }

                    if (state.callActive) {
                        OutlinedButton(
                            onClick = onToggleMute,
                            modifier = Modifier.height(54.dp),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Icon(
                                if (state.micMuted) Icons.Default.MicOff else Icons.Default.Mic,
                                contentDescription = "Mute toggle",
                                tint = if (state.micMuted) pal.danger else pal.textPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    if (state.callActive && state.liveGeminiReady && state.showDemoControls) {
                        OutlinedButton(
                            onClick = onEndTurn,
                            modifier = Modifier.height(54.dp),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Icon(Icons.Default.RecordVoiceOver, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                    }

                    if (state.showDemoControls) {
                        OutlinedButton(
                            onClick = onToggleNoise,
                            modifier = Modifier.height(54.dp),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Icon(Icons.Default.GraphicEq, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }

        // 3. Shop Selection & Damage Photo
        item {
            GlassCard {
                Text(
                    "Delivery Shop & Photo Proof",
                    color = pal.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(10.dp))
                ExposedDropdownMenuBox(
                    expanded = storeDropdownExpanded,
                    onExpandedChange = { storeDropdownExpanded = !storeDropdownExpanded }
                ) {
                    OutlinedTextField(
                        value = state.activeStore,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Select Delivery Shop") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = storeDropdownExpanded) },
                        modifier = Modifier
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = true)
                            .fillMaxWidth(),
                        singleLine = true
                    )
                    ExposedDropdownMenu(
                        expanded = storeDropdownExpanded,
                        onDismissRequest = { storeDropdownExpanded = false }
                    ) {
                        stores.forEach { store ->
                            DropdownMenuItem(
                                text = { Text(store) },
                                onClick = {
                                    onSelectStore(store)
                                    storeDropdownExpanded = false
                                }
                            )
                        }
                    }
                }

                // Selected Shop Google Maps Location & 1-Tap Navigation Card
                selectedCustomer?.let { shop ->
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = pal.surfaceCard,
                        border = BorderStroke(1.dp, pal.primary.copy(alpha = 0.25f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "📍 ${shop.location} • ${shop.route}",
                                        color = pal.textPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    val subInfo = buildString {
                                        if (shop.ownerContact.isNotBlank()) append("Owner: ${shop.ownerContact} • ")
                                        append("Due: ${formatInr(shop.balanceDue)}")
                                    }
                                    Text(subInfo, color = pal.textMuted, fontSize = 11.sp)
                                }
                                StatusPill(
                                    text = if (shop.latitude != null && shop.longitude != null) "📌 Exact Pin" else "📍 Maps",
                                    color = if (shop.latitude != null && shop.longitude != null) pal.success else pal.primary
                                )
                            }
                            ShopGoogleMapEmbed(
                                shopName = shop.name,
                                location = shop.location,
                                latitude = shop.latitude,
                                longitude = shop.longitude,
                                baseUrl = state.baseUrl,
                                height = 195.dp,
                                borderColor = pal.primary.copy(alpha = 0.3f)
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        GoogleMapsHelper.navigateToShopOnGoogleMaps(
                                            context = context,
                                            shopName = shop.name,
                                            location = shop.location,
                                            latitude = shop.latitude,
                                            longitude = shop.longitude,
                                            mapsUrl = shop.mapsUrl
                                        )
                                    },
                                    modifier = Modifier.weight(1.2f).height(44.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = pal.primary, contentColor = pal.onPrimary),
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp)
                                ) {
                                    Text("🧭 Redirect / Navigate", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                                OutlinedButton(
                                    onClick = {
                                        GoogleMapsHelper.openShopOnGoogleMaps(
                                            context = context,
                                            shopName = shop.name,
                                            location = shop.location,
                                            latitude = shop.latitude,
                                            longitude = shop.longitude,
                                            mapsUrl = shop.mapsUrl
                                        )
                                    },
                                    modifier = Modifier.weight(0.9f).height(44.dp),
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp)
                                ) {
                                    Text("🗺️ Open Maps", fontWeight = FontWeight.SemiBold, fontSize = 12.sp, color = pal.primary)
                                }
                                if (shop.phone.isNotBlank()) {
                                    OutlinedButton(
                                        onClick = {
                                            runCatching {
                                                context.startActivity(
                                                    Intent(Intent.ACTION_DIAL, Uri.parse("tel:${shop.phone}"))
                                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                )
                                            }
                                        },
                                        modifier = Modifier.height(42.dp),
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp)
                                    ) {
                                        Text("📞", fontSize = 13.sp)
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onOpenCameraProof,
                        enabled = !state.photoUploading,
                        modifier = Modifier.weight(1f).height(50.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = pal.cyan, contentColor = Color(0xFF070B14)),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Take Photo", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                    }

                    OutlinedButton(
                        onClick = onOpenGalleryProof,
                        enabled = !state.photoUploading,
                        modifier = Modifier.weight(1f).height(50.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Gallery", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }

                if (state.userRole == "DEMO") {
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = onSendSampleDamageProof,
                        enabled = !state.photoUploading,
                        modifier = Modifier.fillMaxWidth().height(42.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("🧪 Send Sample Torn Bag Photo (Demo)", fontSize = 12.sp)
                    }
                }

                if (state.photoUploading) {
                    Spacer(Modifier.height(8.dp))
                    androidx.compose.material3.LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = pal.cyan
                    )
                    Spacer(Modifier.height(4.dp))
                    Text("⏳ Uploading torn bag photo to ${state.tenantSettings.ownerName.ifBlank { "Owner" }}...", color = pal.cyan, fontSize = 11.sp)
                }

                state.lastUploadedProofUrl?.let { uploadedUrl ->
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = pal.success.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, pal.success.copy(alpha = 0.45f))
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            com.deliverex.live.ui.components.Base64ProofImage(
                                dataUrl = uploadedUrl,
                                baseUrl = state.baseUrl,
                                modifier = Modifier.size(56.dp),
                                onClick = { onOpenProofZoom(uploadedUrl) }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text("✅ Photo Uploaded", color = pal.success, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                                Text("Sent to ${state.tenantSettings.ownerName.ifBlank { "Owner" }} for ${state.activeStore}. Tap thumbnail to preview.", color = pal.textSecondary, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }

        // 4. Helpful Tip Card
        item {
            GlassCard(borderColor = pal.primary.copy(alpha = 0.25f)) {
                Text(
                    "💡 Quick Tip",
                    color = pal.primary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(6.dp))
                Text(state.guidance.coachTip, color = pal.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium, lineHeight = 19.sp)
                if (state.guidance.suggestedPhrase.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = pal.surfaceCard
                    ) {
                        Text(
                            text = "Say: \"${state.guidance.suggestedPhrase}\"",
                            color = pal.textSecondary,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        }

        // 5. Recent Conversation & Type Message Box
        item {
            GlassCard {
                Text(
                    "Recent Conversation",
                    color = pal.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(8.dp))

                if (state.transcripts.isEmpty()) {
                    Text(
                        "Your voice conversation or typed delivery updates will appear here.",
                        color = pal.textMuted,
                        fontSize = 12.sp
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.transcripts.takeLast(10).forEach { msg ->
                            TranscriptBubble(msg)
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = textInput,
                        onValueChange = { textInput = it },
                        placeholder = { Text("Type update in ${state.preferredLanguage}...", fontSize = 13.sp) },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    Spacer(Modifier.width(6.dp))
                    IconButton(
                        onClick = {
                            if (textInput.isNotBlank()) {
                                onSendTextTurn(textInput)
                                textInput = ""
                            }
                        },
                        modifier = Modifier
                            .size(50.dp)
                            .background(pal.primary, RoundedCornerShape(14.dp))
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send update", tint = Color(0xFF070B14))
                    }
                }
            }
        }

        // 6. Demo / Judge Shortcuts (Shown ONLY in Hackathon Demo login)
        if (state.userRole == "DEMO") {
            item {
                GlassCard(backgroundColor = Color(0x880B1220)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onToggleDemoControls() },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "🧪 Demo & Test Shortcuts",
                            color = pal.primary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Icon(
                            if (state.showDemoControls) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            contentDescription = null,
                            tint = Color.White
                        )
                    }

                    if (state.showDemoControls) {
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            GuidedStepChip("1. Deliver 20 Bags", pal.success) { onRunGuidedStep(1) }
                            GuidedStepChip("2. ⚡ Interrupt (2 Torn + ₹500)", pal.warning) { onRunGuidedStep(2) }
                            GuidedStepChip("3. Escalate Priya", pal.danger) { onRunGuidedStep(3) }
                            GuidedStepChip("4. Chennai Tanglish", pal.cyan) { onRunGuidedStep(4) }
                        }
                    }
                }
            }
        }

        if (state.showDemoControls && state.toolLogs.isNotEmpty()) {
            item {
                Text(
                    "RECENT AGENT TOOL CALLS",
                    color = Color(0xFF94A3B8),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }
            items(state.toolLogs.take(5), key = { it.id }) { log ->
                GlassCard(backgroundColor = Color(0xAA0B1324)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("⚙ ${log.name}()", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        StatusPill(
                            text = if (log.elapsedMs != null) "${log.status} • ${log.elapsedMs.toInt()}ms" else log.status,
                            color = if (log.status == "ESCALATED") pal.warning else pal.success
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(log.argsSummary, color = Color(0xFF94A3B8), fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                }
            }
        }
    }
}

@Composable
private fun GuidedStepChip(
    label: String,
    accent: Color,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = accent.copy(alpha = 0.16f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.FlashOn, contentDescription = null, tint = accent, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun TranscriptBubble(msg: TranscriptMessage) {
    val pal = LocalDeliverExPalette.current
    when (msg.role) {
        "barge_in" -> {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                StatusPill("⚡ You interrupted — AI updated", pal.warning)
            }
        }
        "system" -> {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = pal.primary.copy(alpha = 0.10f),
                border = BorderStroke(1.dp, pal.primary.copy(alpha = 0.25f))
            ) {
                Text(
                    msg.text,
                    color = pal.textSecondary,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(8.dp)
                )
            }
        }
        "user" -> {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = pal.bubbleSentBg,
                modifier = Modifier.fillMaxWidth().padding(start = 24.dp)
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Text("YOU", color = pal.primary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(2.dp))
                    Text(msg.text, color = pal.bubbleSentText, fontSize = 13.sp, lineHeight = 18.sp)
                }
            }
        }
        else -> {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = pal.surfaceCard,
                modifier = Modifier.fillMaxWidth().padding(end = 24.dp)
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Text("RAJU BHAI AI", color = pal.success, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(2.dp))
                    Text(msg.text, color = pal.textPrimary, fontSize = 13.sp, lineHeight = 18.sp)
                }
            }
        }
    }
}
