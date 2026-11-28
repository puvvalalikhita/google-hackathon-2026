package com.deliverex.live.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.deliverex.live.data.model.ApprovalItem
import com.deliverex.live.ui.DeliverExUiState
import com.deliverex.live.ui.LedgerFilter
import com.deliverex.live.ui.components.Base64ProofImage
import com.deliverex.live.ui.components.GlassCard
import com.deliverex.live.ui.components.StatusPill
import com.deliverex.live.ui.theme.LocalDeliverExPalette
import com.deliverex.live.ui.theme.formatInr

@Composable
fun ManagerOpsScreen(
    state: DeliverExUiState,
    onDecideApproval: (String, String) -> Unit,
    onOpenProofZoom: (String) -> Unit,
    onSetLedgerFilter: (LedgerFilter) -> Unit,
    onSetLedgerQuery: (String) -> Unit,
    onSelectStore: (String) -> Unit,
    onUnlockOwner: () -> Unit,
    onExportTallyXml: () -> Unit,
    onExportLedgerCsv: () -> Unit,
    onDownloadLedgerPdf: () -> Unit,
    onPushLedgerToOps: () -> Unit,
    onPushReceiptToOps: (title: String, message: String) -> Unit
) {
    val pal = LocalDeliverExPalette.current
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    var showPolicies by remember { mutableStateOf(false) }
    val erp = state.erpState
    val totalCash = erp.ledger.sumOf { it.cashReceived }
    val totalOk = erp.ledger.sumOf { it.deliveredQty }
    val totalDmg = erp.ledger.sumOf { it.damagedQty }
    val pendingCount = erp.approvals.count { it.status == "PENDING" }
    val settledCount = erp.customers.count { it.balanceDue == 0 }
    val totalDue = erp.customers.sumOf { it.balanceDue }

    val filteredLedger = erp.ledger.filter { entry ->
        val q = state.ledgerQuery.trim().lowercase()
        val matchesText = q.isBlank() ||
            entry.customerName.lowercase().contains(q) ||
            entry.invoiceId.lowercase().contains(q) ||
            entry.entryId.lowercase().contains(q)
        val matchesFilter = when (state.ledgerFilter) {
            LedgerFilter.ALL -> true
            LedgerFilter.SETTLED -> !entry.tallyStatus.contains("PENDING") && !entry.tallyStatus.contains("REJECTED")
            LedgerFilter.PENDING -> entry.tallyStatus.contains("PENDING")
        }
        matchesText && matchesFilter
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Khatabook-Style 2x2 Financial Summary Cards
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    KpiMiniCard("Today's Cash", formatInr(totalCash), "${erp.ledger.size} deliveries", pal.success, Modifier.weight(1f))
                    KpiMiniCard("Market Due", formatInr(totalDue), "$settledCount/${erp.customers.size} shops paid", pal.danger, Modifier.weight(1f))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    KpiMiniCard("Bags Delivered", "$totalOk OK", if (totalDmg > 0) "$totalDmg damaged" else "All intact", pal.cyan, Modifier.weight(1f))
                    KpiMiniCard("Approvals", if (pendingCount > 0) "$pendingCount Pending" else "All Clear", "Needs your review", if (pendingCount > 0) pal.warning else pal.success, Modifier.weight(1f))
                }
            }
        }

        // 2. Latest Official Receipt
        state.latestReceipt?.let { rcpt ->
            item {
                GlassCard(
                    borderColor = pal.success.copy(alpha = 0.5f),
                    backgroundColor = if (pal.isDark) Color(0xFF0A241D) else Color(0xFFECFDF5)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Latest Receipt", color = pal.success, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        StatusPill(rcpt.receiptId, pal.success)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(rcpt.messageText, color = pal.textPrimary, fontSize = 12.sp, lineHeight = 18.sp)
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onPushReceiptToOps("🧾 Receipt ${rcpt.receiptId}", rcpt.messageText)
                            },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = pal.success, contentColor = Color.White),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Send Receipt", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                val sendIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(android.content.Intent.EXTRA_TEXT, rcpt.messageText)
                                }
                                context.startActivity(android.content.Intent.createChooser(sendIntent, "Share Receipt"))
                            },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Share", color = pal.textPrimary, fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        // 3. Pending Approvals
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Pending Approvals", color = pal.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                StatusPill(if (pendingCount > 0) "$pendingCount Waiting" else "All Clear", if (pendingCount > 0) pal.warning else pal.success)
            }
        }

        if (erp.approvals.isEmpty()) {
            item {
                GlassCard {
                    Text(
                        "No pending approvals right now. Routine deliveries settle automatically.",
                        color = pal.textMuted,
                        fontSize = 13.sp
                    )
                }
            }
        } else {
            items(erp.approvals, key = { it.approvalId }) { apr ->
                ApprovalCard(
                    apr = apr,
                    baseUrl = state.baseUrl,
                    onDecide = { decision ->
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onDecideApproval(apr.approvalId, decision)
                    },
                    onZoomProof = { url -> onOpenProofZoom(url) }
                )
            }
        }

        // 4. Company Rules (collapsible)
        item {
            val expanded = state.showDemoControls || showPolicies
            GlassCard {
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { showPolicies = !showPolicies },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Company Rules (${state.policies.size})", color = pal.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text(if (expanded) "Hide" else "Show", color = pal.primary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
                if (expanded) {
                    Spacer(Modifier.height(8.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.policies.forEach { p ->
                            val active = state.highlightedPolicyIds.contains(p.id)
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (active) pal.primary.copy(alpha = 0.12f) else pal.surfaceCard,
                                border = BorderStroke(1.dp, if (active) pal.primary else pal.borderGlass)
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("${p.title} (${p.id})", color = pal.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                        if (active) StatusPill("Applied", pal.primary)
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(p.rule, color = pal.textSecondary, fontSize = 12.sp, lineHeight = 16.sp)
                                }
                            }
                        }
                    }
                }
            }
        }

        // 5. Account Book (Ledger)
        item {
            GlassCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Account Book", color = pal.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Surface(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onDownloadLedgerPdf()
                            },
                            shape = RoundedCornerShape(50),
                            color = pal.primary.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, pal.primary.copy(alpha = 0.45f))
                        ) {
                            Text("📄 PDF", color = pal.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
                        }
                        Surface(
                            onClick = onExportLedgerCsv,
                            shape = RoundedCornerShape(50),
                            color = pal.surfaceCard,
                            border = BorderStroke(1.dp, pal.borderGlass)
                        ) {
                            Text("📊 Excel", color = pal.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = state.ledgerQuery,
                    onValueChange = onSetLedgerQuery,
                    placeholder = { Text("Search shop or invoice...", fontSize = 13.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LedgerFilter.entries.forEach { mode ->
                        FilterChip(
                            selected = state.ledgerFilter == mode,
                            onClick = { onSetLedgerFilter(mode) },
                            label = { Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }, fontSize = 12.sp) }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                if (filteredLedger.isEmpty()) {
                    Text("No entries found.", color = pal.textMuted, fontSize = 13.sp)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        filteredLedger.forEach { entry ->
                            val badgeColor = when {
                                entry.tallyStatus.contains("PENDING") -> pal.warning
                                entry.tallyStatus.contains("REJECTED") -> pal.danger
                                else -> pal.success
                            }
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = pal.surfaceCard
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(entry.customerName, color = pal.textPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                        Text("${entry.invoiceId} • ${entry.driverName}", color = pal.textMuted, fontSize = 11.sp)
                                        Text(
                                            "${entry.deliveredQty} bags • ${formatInr(entry.cashReceived)}",
                                            style = TextStyle(fontFeatureSettings = "tnum"),
                                            color = pal.success,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                    val friendlyStatus = when {
                                        entry.tallyStatus.contains("PENDING") -> "Pending"
                                        entry.tallyStatus.contains("REJECTED") -> "Declined"
                                        else -> "Settled"
                                    }
                                    StatusPill(friendlyStatus, badgeColor)
                                }
                            }
                        }
                    }
                }
            }
        }

        // 6. Stock & Shop Balances
        item {
            GlassCard {
                Text("Shop Balances & Stock", color = pal.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    erp.inventory.forEach { inv ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(inv.itemName, color = pal.textSecondary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            Text("${inv.warehouseStock} in stock", color = pal.success, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("Open Customer Balances", color = pal.textMuted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    erp.customers.forEach { c ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (c.name == state.activeStore) pal.primary.copy(alpha = 0.10f) else pal.surfaceCard,
                            border = BorderStroke(1.dp, if (c.name == state.activeStore) pal.primary else pal.borderGlass),
                            modifier = Modifier.fillMaxWidth().clickable { onSelectStore(c.name) }
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(c.name, color = pal.textPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    Text("${c.pendingInvoiceId} • ${c.route}", color = pal.textMuted, fontSize = 11.sp)
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        if (c.balanceDue == 0) "Paid" else formatInr(c.balanceDue),
                                        style = TextStyle(fontFeatureSettings = "tnum"),
                                        color = if (c.balanceDue == 0) pal.success else pal.danger,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp
                                    )
                                    Text(
                                        if (c.balanceDue == 0) "Settled" else "Balance due",
                                        color = pal.textMuted,
                                        fontSize = 10.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun KpiMiniCard(
    label: String,
    value: String,
    sub: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val pal = LocalDeliverExPalette.current
    GlassCard(modifier = modifier, borderColor = pal.borderGlass) {
        Text(label, color = pal.textMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Text(
            value,
            style = TextStyle(fontFeatureSettings = "tnum"),
            color = accent,
            fontSize = 20.sp,
            fontWeight = FontWeight.ExtraBold
        )
        Spacer(Modifier.height(2.dp))
        Text(sub, color = pal.textSecondary, fontSize = 11.sp)
    }
}

@Composable
private fun ApprovalCard(
    apr: ApprovalItem,
    baseUrl: String,
    onDecide: (String) -> Unit,
    onZoomProof: (String) -> Unit
) {
    val pal = LocalDeliverExPalette.current
    val isPending = apr.status == "PENDING"
    val statusColor = when (apr.status) {
        "APPROVED" -> pal.success
        "REJECTED" -> pal.danger
        "TAKE_OVER" -> pal.cyan
        else -> pal.warning
    }

    GlassCard(
        borderColor = if (isPending) pal.warning.copy(alpha = 0.65f) else pal.borderGlass,
        backgroundColor = if (isPending) (if (pal.isDark) Color(0xFF241B0D) else Color(0xFFFFFBEB)) else pal.surfaceGlass
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                apr.customerName,
                color = pal.textPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                modifier = Modifier.weight(1f)
            )
            StatusPill(apr.status.lowercase().replaceFirstChar { it.uppercase() }, statusColor)
        }
        Spacer(Modifier.height(6.dp))
        Text(apr.summary, color = pal.textSecondary, fontSize = 13.sp, lineHeight = 18.sp)

        if (apr.discountRequested > 0 || apr.damagedQty > 0) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (apr.discountRequested > 0) StatusPill("Discount: -${formatInr(apr.discountRequested)}", pal.warning)
                if (apr.damagedQty > 0) StatusPill("${apr.damagedQty} Damaged Bags", pal.danger)
            }
        }

        if (!apr.proofImage.isNullOrBlank()) {
            Spacer(Modifier.height(10.dp))
            Base64ProofImage(
                dataUrl = apr.proofImage,
                baseUrl = baseUrl,
                modifier = Modifier.fillMaxWidth().height(130.dp),
                onClick = { onZoomProof(apr.proofImage) }
            )
            Text("Tap photo to zoom", color = pal.primary, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
        }

        if (isPending) {
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { onDecide("APPROVED") },
                    modifier = Modifier.weight(1f).height(44.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = pal.success, contentColor = Color.White),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("✓ Approve", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
                OutlinedButton(
                    onClick = { onDecide("REJECTED") },
                    modifier = Modifier.height(44.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Decline", color = pal.danger, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        } else {
            Spacer(Modifier.height(6.dp))
            Text("Decided by ${apr.managerName.ifBlank { "Owner" }} • ${apr.decidedAt.orEmpty()}", color = pal.textMuted, fontSize = 11.sp)
        }
    }
}
