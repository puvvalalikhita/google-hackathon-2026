package com.deliverex.live.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.deliverex.live.util.GoogleMapsHelper
import com.deliverex.live.util.ShopGoogleMapEmbed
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.deliverex.live.ui.DeliverExUiState
import com.deliverex.live.ui.components.GlassCard
import com.deliverex.live.ui.components.StatusPill
import com.deliverex.live.ui.theme.LocalDeliverExPalette
import com.deliverex.live.ui.theme.formatInr

private data class BusinessPreset(
    val chip: String,
    val type: String,
    val unit: String,
    val useCase: String
)

private val BUSINESS_PRESETS = listOf(
    BusinessPreset(
        chip = "Cement & Hardware",
        type = "Wholesale Distribution (Cement & Building Materials)",
        unit = "bags",
        useCase = "Track cement/hardware bag deliveries, spot cash & UPI collections, quarantine torn bags with photo proof, and escalate discounts above limit to Priya Ma'am."
    ),
    BusinessPreset(
        chip = "FMCG / Kirana",
        type = "FMCG & Kirana Wholesale Distributor",
        unit = "cartons",
        useCase = "Track grocery/FMCG carton deliveries across kirana stores, record partial cash/UPI payments, log expired or damaged packs with photo proof, and update party credit."
    ),
    BusinessPreset(
        chip = "Dairy / Beverages",
        type = "Dairy & Beverage Route Supply",
        unit = "crates",
        useCase = "Early morning crate delivery and empty crate return tracking, daily cash & UPI settlement, spoilage reporting with photo proof, and strict credit limit alerts."
    ),
    BusinessPreset(
        chip = "Pharma / Medical",
        type = "Pharmaceutical & Medical Supplies Distribution",
        unit = "boxes",
        useCase = "Chemist shop box deliveries, invoice settlement, cold-chain or damaged box alerts with visual proof, and owner approval for any credit extension or special discount."
    ),
    BusinessPreset(
        chip = "Textiles / Garments",
        type = "Wholesale Textiles & Garment Supply",
        unit = "bundles",
        useCase = "Track garment/fabric bundle deliveries to retail shops, record part-payments and pending balances, log defective pieces, and send GST receipts."
    )
)

@Composable
fun CommercialSaaSScreen(
    state: DeliverExUiState,
    onRefreshCommercial: () -> Unit,
    onToggleDemoControls: () -> Unit,
    onSaveTenantSettings: (String, String, String, Int, String, Int, String, String, String, String) -> Unit,
    onAddDeliveryShop: (String?, String, String, String, String, String, Int, Int, Int, String, Double?, Double?, String) -> Unit,
    onImportCustomersCsv: (String) -> Unit,
    onExportTallyXml: () -> Unit,
    onPushTallyHttp: (String) -> Unit,
    onExportEodCsv: () -> Unit,
    onDownloadGstPdf: () -> Unit,
    onDownloadLedgerPdf: () -> Unit,
    onGenerateUpiLink: (String, Int?) -> Unit,
    onConfirmUpiPayment: (String) -> Unit
) {
    val pal = LocalDeliverExPalette.current
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val tenant = state.tenantSettings
    val eod = state.eodReconciliation
    val usage = state.usageSummary

    var subTab by remember { mutableIntStateOf(0) } // 0 = Cash & PDFs, 1 = Shops, 2 = Collect UPI, 3 = Business

    // Business Profile & Use Case state
    var ownerName by remember(tenant.ownerName, state.ownerActor) {
        mutableStateOf(tenant.ownerName.ifBlank { state.ownerActor }.ifBlank { "Priya Sharma" })
    }
    var companyName by remember(tenant.companyName) { mutableStateOf(tenant.companyName) }
    var gstin by remember(tenant.gstin) { mutableStateOf(tenant.gstin) }
    var upiVpa by remember(tenant.upiVpa) { mutableStateOf(tenant.upiVpa) }
    var discountLimit by remember(tenant.discountAutoLimitInr) { mutableStateOf(tenant.discountAutoLimitInr.toString()) }
    var tallyUrl by remember(tenant.tallyHostUrl) { mutableStateOf(tenant.tallyHostUrl) }
    var idleTimeout by remember(tenant.voiceIdleTimeoutSec) { mutableStateOf(tenant.voiceIdleTimeoutSec.toString()) }
    var businessType by remember(tenant.businessType) { mutableStateOf(tenant.businessType) }
    var unitLabel by remember(tenant.unitLabel) { mutableStateOf(tenant.unitLabel.ifBlank { "bags" }) }
    var businessUseCase by remember(tenant.businessUseCase) { mutableStateOf(tenant.businessUseCase) }

    // Shop Form state (Add or Edit)
    var editingShopId by remember { mutableStateOf<String?>(null) }
    var shopName by remember { mutableStateOf("") }
    var shopOwner by remember { mutableStateOf("") }
    var shopLocation by remember { mutableStateOf("") }
    var shopRoute by remember { mutableStateOf("Route-1") }
    var shopPhone by remember { mutableStateOf("") }
    var shopBags by remember { mutableStateOf("20") }
    var shopBalance by remember { mutableStateOf("10000") }
    var shopCreditLimit by remember { mutableStateOf("50000") }
    var shopNotes by remember { mutableStateOf("") }
    var shopLat by remember { mutableStateOf<Double?>(null) }
    var shopLng by remember { mutableStateOf<Double?>(null) }
    var shopMapsUrl by remember { mutableStateOf("") }
    var csvText by remember { mutableStateOf("") }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        val granted = perms[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            perms[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            val coords = GoogleMapsHelper.getBestLastKnownLocation(context)
            if (coords != null) {
                shopLat = coords.first
                shopLng = coords.second
                shopMapsUrl = "https://www.google.com/maps/search/?api=1&query=${coords.first},${coords.second}"
                Toast.makeText(context, "📌 GPS pinned: ${String.format("%.5f", coords.first)}, ${String.format("%.5f", coords.second)}", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "Turn on GPS/Location or paste a Google Maps link", Toast.LENGTH_SHORT).show()
            }
        } else {
            Toast.makeText(context, "Location permission needed to pin current GPS", Toast.LENGTH_SHORT).show()
        }
    }

    var selectedCustomerId by remember(state.erpState.customers) {
        mutableStateOf(state.erpState.customers.firstOrNull()?.customerId.orEmpty())
    }
    var upiAmountText by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        onRefreshCommercial()
    }

    Column(modifier = Modifier.fillMaxSize().background(pal.bgDeep)) {
        // Clean Adaptive 4-Segment Sub-Tab Header
        Surface(
            color = pal.surfaceTopBar,
            shadowElevation = if (pal.isDark) 0.dp else 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text(
                    tenant.companyName,
                    color = pal.textPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "${tenant.businessType} • ${state.erpState.customers.size} Shops",
                    color = pal.textMuted,
                    fontSize = 12.sp,
                    maxLines = 1
                )
                Spacer(Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = pal.surfaceCard,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(modifier = Modifier.padding(3.dp)) {
                        listOf("Cash & PDFs", "Shops", "UPI", "Business").forEachIndexed { idx, title ->
                            val selected = subTab == idx
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) pal.surfaceGlass else Color.Transparent)
                                    .clickable { subTab = idx }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    title,
                                    color = if (selected) pal.primary else pal.textMuted,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            when (subTab) {
                0 -> {
                    item {
                        val s = eod?.summary
                        GlassCard {
                            Text("Today's Summary", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = pal.textPrimary)
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                CleanMetricTile(Modifier.weight(1f), "Cash Collected", formatInr(s?.cashToDepositInr ?: 0), pal.success)
                                CleanMetricTile(Modifier.weight(1f), "Market Due", formatInr(s?.totalMarketOutstandingInr ?: 0), pal.danger)
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                CleanMetricTile(Modifier.weight(1f), "UPI Paid", formatInr(s?.upiReconciledInr ?: 0), pal.cyan)
                                CleanMetricTile(Modifier.weight(1f), "Pending Approvals", "${s?.pendingApprovalsCount ?: 0}", pal.warning)
                            }
                        }
                    }

                    item {
                        GlassCard {
                            Text("Download & Share Statements", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = pal.textPrimary)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Clean, readable reports you can open on your phone or share with partners.",
                                fontSize = 12.sp,
                                color = pal.textMuted
                            )
                            Spacer(Modifier.height(12.dp))
                            Button(
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onDownloadLedgerPdf()
                                },
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = pal.primary, contentColor = pal.onPrimary),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text("📄 Account Ledger Statement PDF", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedButton(
                                    onClick = onDownloadGstPdf,
                                    modifier = Modifier.weight(1f).height(44.dp),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("🧾 GST Bill PDF", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = pal.textPrimary)
                                }
                                OutlinedButton(
                                    onClick = onExportEodCsv,
                                    modifier = Modifier.weight(1f).height(44.dp),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("📊 Excel / CSV", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = pal.textPrimary)
                                }
                            }
                        }
                    }

                    if (!eod?.drivers.isNullOrEmpty()) {
                        item {
                            GlassCard {
                                Text("Cash With Workers Today", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = pal.textPrimary)
                                Spacer(Modifier.height(8.dp))
                                eod?.drivers?.forEach { d ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column {
                                            Text(d.driverName, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = pal.textPrimary)
                                            Text("${d.deliveries} deliveries • ${d.deliveredBags} ${tenant.unitLabel.ifBlank { "bags" }}", fontSize = 11.sp, color = pal.textMuted)
                                        }
                                        Text(
                                            formatInr(d.cashToDepositInr),
                                            style = TextStyle(fontFeatureSettings = "tnum"),
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = pal.success
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                1 -> {
                    // DEDICATED SHOPS MANAGER TAB FOR PRIYA
                    item {
                        GlassCard(borderColor = pal.primary.copy(alpha = 0.5f)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        if (editingShopId == null) "Add New Delivery Shop" else "Edit Shop Details",
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = pal.textPrimary
                                    )
                                    Text(
                                        "Syncs instantly to Raju Bhai AI & Worker's Delivery Shop dropdown",
                                        fontSize = 11.sp,
                                        color = pal.textMuted
                                    )
                                }
                                if (editingShopId != null) {
                                    OutlinedButton(
                                        onClick = {
                                            editingShopId = null
                                            shopName = ""
                                            shopOwner = ""
                                            shopLocation = ""
                                            shopRoute = "Route-1"
                                            shopPhone = ""
                                            shopBags = "20"
                                            shopBalance = "10000"
                                            shopCreditLimit = "50000"
                                            shopNotes = ""
                                            shopLat = null
                                            shopLng = null
                                            shopMapsUrl = ""
                                        },
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Text("+ New", fontSize = 11.sp, color = pal.primary)
                                    }
                                } else {
                                    StatusPill("${state.erpState.customers.size} Active", pal.success)
                                }
                            }

                            Spacer(Modifier.height(10.dp))
                            OutlinedTextField(
                                value = shopName,
                                onValueChange = { shopName = it },
                                label = { Text("Shop Name * (e.g. Aravind Stores)") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp)
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = shopOwner,
                                    onValueChange = { shopOwner = it },
                                    label = { Text("Shop Owner / Contact") },
                                    modifier = Modifier.weight(1f),
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp)
                                )
                                OutlinedTextField(
                                    value = shopPhone,
                                    onValueChange = { shopPhone = it },
                                    label = { Text("Phone Number") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                    modifier = Modifier.weight(1f),
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp)
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = shopLocation,
                                    onValueChange = { shopLocation = it },
                                    label = { Text("Area / Market") },
                                    modifier = Modifier.weight(1f),
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp)
                                )
                                OutlinedTextField(
                                    value = shopRoute,
                                    onValueChange = { shopRoute = it },
                                    label = { Text("Delivery Route") },
                                    modifier = Modifier.weight(1f),
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp)
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = shopBags,
                                    onValueChange = { shopBags = it.filter { ch -> ch.isDigit() } },
                                    label = { Text("Expected ${unitLabel.ifBlank { "qty" }}") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.weight(1f),
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp)
                                )
                                OutlinedTextField(
                                    value = shopBalance,
                                    onValueChange = { shopBalance = it.filter { ch -> ch.isDigit() } },
                                    label = { Text("Due ₹") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.weight(1f),
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp)
                                )
                                OutlinedTextField(
                                    value = shopCreditLimit,
                                    onValueChange = { shopCreditLimit = it.filter { ch -> ch.isDigit() } },
                                    label = { Text("Credit ₹") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.weight(1f),
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp)
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = shopNotes,
                                onValueChange = { shopNotes = it },
                                label = { Text("Products Supplied / Special Delivery Notes for AI") },
                                placeholder = { Text("e.g. UltraTech 50kg & Putty • Morning delivery before 11 AM") },
                                minLines = 2,
                                maxLines = 4,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = shopMapsUrl,
                                onValueChange = { shopMapsUrl = it },
                                label = { Text("Google Maps Link or GPS (lat, lng)") },
                                placeholder = { Text("Paste Google Maps link or tap 'Use Current GPS' below") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        if (GoogleMapsHelper.hasLocationPermission(context)) {
                                            val coords = GoogleMapsHelper.getBestLastKnownLocation(context)
                                            if (coords != null) {
                                                shopLat = coords.first
                                                shopLng = coords.second
                                                shopMapsUrl = "https://www.google.com/maps/search/?api=1&query=${coords.first},${coords.second}"
                                                Toast.makeText(context, "📌 GPS pinned: ${String.format("%.5f", coords.first)}, ${String.format("%.5f", coords.second)}", Toast.LENGTH_SHORT).show()
                                            } else {
                                                Toast.makeText(context, "Turn on device GPS or paste a Google Maps link", Toast.LENGTH_SHORT).show()
                                            }
                                        } else {
                                            locationPermissionLauncher.launch(
                                                arrayOf(
                                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                                )
                                            )
                                        }
                                    },
                                    modifier = Modifier.weight(1f).height(42.dp),
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp)
                                ) {
                                    Text("📍 Use Current GPS", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = pal.primary)
                                }
                                OutlinedButton(
                                    onClick = {
                                        GoogleMapsHelper.openShopOnGoogleMaps(
                                            context = context,
                                            shopName = shopName.ifBlank { "Shop Location" },
                                            location = shopLocation,
                                            latitude = shopLat,
                                            longitude = shopLng,
                                            mapsUrl = shopMapsUrl
                                        )
                                    },
                                    modifier = Modifier.weight(1f).height(42.dp),
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp)
                                ) {
                                    Text("🗺️ Preview on Maps", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = pal.textPrimary)
                                }
                            }
                            if (shopLat != null && shopLng != null) {
                                Spacer(Modifier.height(6.dp))
                                StatusPill(
                                    text = "📌 GPS Pinned: ${String.format("%.5f", shopLat)}, ${String.format("%.5f", shopLng)}",
                                    color = pal.success
                                )
                            }
                            if ((shopLat != null && shopLng != null) || shopLocation.length >= 4) {
                                Spacer(Modifier.height(8.dp))
                                ShopGoogleMapEmbed(
                                    shopName = shopName.ifBlank { "Shop" },
                                    location = shopLocation,
                                    latitude = shopLat,
                                    longitude = shopLng,
                                    baseUrl = state.baseUrl,
                                    height = 175.dp,
                                    borderColor = pal.primary.copy(alpha = 0.3f)
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            Button(
                                onClick = {
                                    if (shopName.isNotBlank()) {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onAddDeliveryShop(
                                            editingShopId,
                                            shopName.trim(),
                                            shopOwner.trim(),
                                            shopLocation.trim(),
                                            shopRoute.trim().ifBlank { "Route-1" },
                                            shopPhone.trim(),
                                            shopBags.toIntOrNull() ?: 20,
                                            shopBalance.toIntOrNull() ?: 10000,
                                            shopCreditLimit.toIntOrNull() ?: 50000,
                                            shopNotes.trim(),
                                            shopLat,
                                            shopLng,
                                            shopMapsUrl.trim()
                                        )
                                        editingShopId = null
                                        shopName = ""
                                        shopOwner = ""
                                        shopLocation = ""
                                        shopRoute = "Route-1"
                                        shopPhone = ""
                                        shopBags = "20"
                                        shopBalance = "10000"
                                        shopCreditLimit = "50000"
                                        shopNotes = ""
                                        shopLat = null
                                        shopLng = null
                                        shopMapsUrl = ""
                                    }
                                },
                                enabled = shopName.isNotBlank(),
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = pal.success, contentColor = Color.White),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text(
                                    if (editingShopId == null) "+ Save Shop & Sync to AI" else "✓ Update Shop & Sync to AI",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp
                                )
                            }
                        }
                    }

                    item {
                        Text(
                            "ALL ROUTE SHOPS (${state.erpState.customers.size}) — TAP EDIT TO UPDATE",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = pal.textMuted,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                    }

                    items(state.erpState.customers, key = { it.customerId }) { c ->
                        GlassCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(c.name, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = pal.textPrimary)
                                    val sub = buildString {
                                        if (c.ownerContact.isNotBlank()) append("${c.ownerContact} • ")
                                        append(c.location)
                                        append(" • ${c.route}")
                                    }
                                    Text(sub, fontSize = 12.sp, color = pal.textMuted)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    OutlinedButton(
                                        onClick = {
                                            GoogleMapsHelper.openShopOnGoogleMaps(
                                                context = context,
                                                shopName = c.name,
                                                location = c.location,
                                                latitude = c.latitude,
                                                longitude = c.longitude,
                                                mapsUrl = c.mapsUrl
                                            )
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text("🗺️ Map", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = pal.success)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            editingShopId = c.customerId
                                            shopName = c.name
                                            shopOwner = c.ownerContact
                                            shopLocation = c.location
                                            shopRoute = c.route
                                            shopPhone = c.phone
                                            shopBags = c.expectedBags.toString()
                                            shopBalance = c.balanceDue.toString()
                                            shopCreditLimit = c.creditLimit.toString()
                                            shopNotes = c.productsNotes
                                            shopLat = c.latitude
                                            shopLng = c.longitude
                                            shopMapsUrl = c.mapsUrl
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text("Edit", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = pal.primary)
                                    }
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    "Due: ${formatInr(c.balanceDue)}",
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (c.balanceDue > 0) pal.danger else pal.success
                                )
                                Text(
                                    "${c.expectedBags} ${unitLabel.ifBlank { "bags" }} • Limit ${formatInr(c.creditLimit)}",
                                    fontSize = 12.sp,
                                    color = pal.textSecondary
                                )
                            }
                            if (c.phone.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text("📞 ${c.phone} • Invoice ${c.pendingInvoiceId}", fontSize = 11.sp, color = pal.textMuted)
                            }
                            if (c.productsNotes.isNotBlank()) {
                                Spacer(Modifier.height(6.dp))
                                Surface(
                                    color = pal.surfaceCard,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        "📝 ${c.productsNotes}",
                                        fontSize = 12.sp,
                                        color = pal.textSecondary,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }

                    item {
                        GlassCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Bulk Add Shops (1 per line or CSV)", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = pal.textPrimary)
                                OutlinedButton(
                                    onClick = {
                                        csvText = "name,location,route,phone,invoice_id,expected_bags,balance_due,sku_code\nSri Balaji Cement,Begum Bazar,Route-5,+91-98480-55112,INV-8891,25,19250,SKU-CEM-50"
                                    },
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text("Sample", fontSize = 11.sp, color = pal.primary)
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = csvText,
                                onValueChange = { csvText = it },
                                label = { Text("Paste shop names or CSV rows") },
                                minLines = 2,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            )
                            Spacer(Modifier.height(8.dp))
                            Button(
                                onClick = {
                                    if (csvText.isNotBlank()) {
                                        onImportCustomersCsv(csvText)
                                        csvText = ""
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().height(46.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = pal.primary, contentColor = pal.onPrimary),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text("Import Shops", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                2 -> {
                    item {
                        GlassCard {
                            Text("Collect Payment via UPI", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = pal.textPrimary)
                            Spacer(Modifier.height(4.dp))
                            Text("Pick a shop below to generate a direct UPI payment link.", fontSize = 12.sp, color = pal.textMuted)
                            Spacer(Modifier.height(12.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                state.erpState.customers.forEach { c ->
                                    FilterChip(
                                        selected = selectedCustomerId == c.customerId,
                                        onClick = { selectedCustomerId = c.customerId },
                                        label = { Text("${c.name} (${formatInr(c.balanceDue)})", fontSize = 12.sp) }
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = upiAmountText,
                                    onValueChange = { upiAmountText = it.filter { ch -> ch.isDigit() } },
                                    label = { Text("Amount ₹ (optional)") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.weight(1f),
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp)
                                )
                                Button(
                                    onClick = {
                                        if (selectedCustomerId.isNotBlank()) {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            onGenerateUpiLink(selectedCustomerId, upiAmountText.toIntOrNull())
                                        }
                                    },
                                    modifier = Modifier.height(54.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = pal.primary, contentColor = pal.onPrimary),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Text("Create Link", fontWeight = FontWeight.Bold)
                                }
                            }

                            state.lastUpiLink?.let { upi ->
                                Spacer(Modifier.height(14.dp))
                                Surface(
                                    color = pal.surfaceCard,
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, pal.success.copy(alpha = 0.5f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(14.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(upi.customerName, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = pal.textPrimary)
                                            StatusPill(formatInr(upi.amountInr), pal.success)
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        Text("UPI ID: ${upi.upiVpa} • ${upi.invoiceId}", fontSize = 12.sp, color = pal.textMuted)
                                        Spacer(Modifier.height(10.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            OutlinedButton(
                                                onClick = {
                                                    runCatching {
                                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(upi.upiUri)))
                                                    }
                                                },
                                                modifier = Modifier.weight(1f),
                                                shape = RoundedCornerShape(12.dp)
                                            ) {
                                                Text("Open UPI App", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = pal.primary)
                                            }
                                            Button(
                                                onClick = { onConfirmUpiPayment(upi.paymentId) },
                                                modifier = Modifier.weight(1f),
                                                colors = ButtonDefaults.buttonColors(containerColor = pal.success, contentColor = Color.White),
                                                shape = RoundedCornerShape(12.dp)
                                            ) {
                                                Text("✓ Mark Paid", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                else -> {
                    // BUSINESS PROFILE & AI USE CASE TAB
                    item {
                        GlassCard(borderColor = pal.primary.copy(alpha = 0.45f)) {
                            Text("Business Use Case & AI Setup", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = pal.textPrimary)
                            Text(
                                "Tell Raju Bhai AI what your business sells, your unit name, and your exact operating rules.",
                                fontSize = 12.sp,
                                color = pal.textMuted
                            )
                            Spacer(Modifier.height(10.dp))

                            Text("Quick Industry Presets:", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = pal.textMuted)
                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                BUSINESS_PRESETS.forEach { preset ->
                                    val selected = businessType.equals(preset.type, ignoreCase = true)
                                    FilterChip(
                                        selected = selected,
                                        onClick = {
                                            businessType = preset.type
                                            unitLabel = preset.unit
                                            businessUseCase = preset.useCase
                                        },
                                        label = { Text(preset.chip, fontSize = 12.sp) }
                                    )
                                }
                            }

                            Spacer(Modifier.height(10.dp))
                            OutlinedTextField(
                                value = ownerName,
                                onValueChange = { ownerName = it },
                                label = { Text("Owner / Manager Name (Shown Across App, Chat & AI)") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp)
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = companyName,
                                onValueChange = { companyName = it },
                                label = { Text("Your Wholesale Company Name (for GST Bills)") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp)
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = businessType,
                                    onValueChange = { businessType = it },
                                    label = { Text("Business Type / Industry") },
                                    modifier = Modifier.weight(1.4f),
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp)
                                )
                                OutlinedTextField(
                                    value = unitLabel,
                                    onValueChange = { unitLabel = it },
                                    label = { Text("Unit (bags/boxes)") },
                                    modifier = Modifier.weight(0.8f),
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp)
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = businessUseCase,
                                onValueChange = { businessUseCase = it },
                                label = { Text("Business Use Case & AI Instructions") },
                                placeholder = { Text("Describe products, delivery rules, credit terms, damage handling...") },
                                minLines = 3,
                                maxLines = 6,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = gstin,
                                    onValueChange = { gstin = it },
                                    label = { Text("GST Number") },
                                    modifier = Modifier.weight(1f),
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp)
                                )
                                OutlinedTextField(
                                    value = discountLimit,
                                    onValueChange = { discountLimit = it.filter { ch -> ch.isDigit() } },
                                    label = { Text("Max Discount ₹") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.weight(1f),
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp)
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = upiVpa,
                                onValueChange = { upiVpa = it },
                                label = { Text("Business UPI ID") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp)
                            )
                            Spacer(Modifier.height(12.dp))
                            Button(
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onSaveTenantSettings(
                                        companyName.trim(),
                                        gstin.trim(),
                                        upiVpa.trim(),
                                        discountLimit.toIntOrNull() ?: 200,
                                        tallyUrl.trim(),
                                        idleTimeout.toIntOrNull() ?: 120,
                                        businessType.trim(),
                                        unitLabel.trim().ifBlank { "bags" },
                                        businessUseCase.trim(),
                                        ownerName.trim()
                                    )
                                },
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = pal.primary, contentColor = pal.onPrimary),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text("Save Business Profile & Sync AI", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            }
                        }
                    }

                    item {
                        GlassCard {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Monthly Voice Usage", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = pal.textPrimary)
                                Text(
                                    "₹${String.format("%.2f", usage.estimatedCostInr)}",
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = pal.success
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "${usage.voiceMinutesUsed} of ${usage.monthlyQuotaMinutes} mins used • ${usage.totalSessions} voice sessions",
                                fontSize = 12.sp,
                                color = pal.textMuted
                            )
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(
                                progress = { (usage.quotaPct.toFloat() / 100f).coerceIn(0.03f, 1f) },
                                modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                                color = pal.primary,
                                trackColor = pal.surfaceCard
                            )
                        }
                    }

                    if (state.tenantUsers.isNotEmpty()) {
                        item {
                            GlassCard {
                                Text("Team Members", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = pal.textPrimary)
                                Spacer(Modifier.height(8.dp))
                                state.tenantUsers.forEach { u ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column {
                                            Text(u.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = pal.textPrimary)
                                            Text(u.phone, fontSize = 11.sp, color = pal.textMuted)
                                        }
                                        StatusPill(text = u.role.lowercase().replaceFirstChar { it.uppercase() }, color = pal.primary)
                                    }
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
private fun CleanMetricTile(modifier: Modifier, label: String, value: String, accent: Color) {
    val pal = LocalDeliverExPalette.current
    Surface(
        modifier = modifier,
        color = pal.surfaceCard,
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(label, fontSize = 11.sp, color = pal.textMuted, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(4.dp))
            Text(
                value,
                style = TextStyle(fontFeatureSettings = "tnum"),
                fontSize = 18.sp,
                fontWeight = FontWeight.ExtraBold,
                color = accent
            )
        }
    }
}
