package com.deliverex.live.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data class HealthResponse(
    val status: String = "ok",
    @SerialName("gemini_configured") val geminiConfigured: Boolean = false,
    @SerialName("auth_mode") val authMode: String = "workflow_offline",
    @SerialName("live_model") val liveModel: String = "gemini-3.8-live",
    @SerialName("voice_note_model") val voiceNoteModel: String = "gemini-3.8-flash",
    @SerialName("whatsapp_configured") val whatsappConfigured: Boolean = false,
    val environment: String = "development",
    @SerialName("database_ok") val databaseOk: Boolean = true,
    @SerialName("storage_mode") val storageMode: String = "sqlite",
    @SerialName("gcs_bucket") val gcsBucket: String? = null,
    @SerialName("manager_auth_enforced") val managerAuthEnforced: Boolean = false,
    @SerialName("audit_chain_verified") val auditChainVerified: Boolean = true
)

@Serializable
data class AuditLogEntry(
    @SerialName("audit_id") val auditId: String = "",
    val seq: Int = 0,
    val timestamp: String = "",
    val actor: String = "",
    val role: String = "",
    val action: String = "",
    @SerialName("target_id") val targetId: String = "",
    val summary: String = "",
    @SerialName("integrity_hash") val integrityHash: String = ""
)

@Serializable
data class AuditSummary(
    @SerialName("total_count") val totalCount: Int = 0,
    @SerialName("chain_verified") val chainVerified: Boolean = true,
    @SerialName("storage_backend") val storageBackend: String = "sqlite",
    val latest: List<AuditLogEntry> = emptyList()
)

@Serializable
data class OwnerLoginResponse(
    val token: String = "",
    val role: String = "OWNER",
    val actor: String = "Priya Sharma (Area Manager)",
    @SerialName("expires_in") val expiresIn: Int = 86400
)

@Serializable
data class AuthSessionResponse(
    val authenticated: Boolean = false,
    @SerialName("token_valid") val tokenValid: Boolean = false,
    @SerialName("auth_enforced") val authEnforced: Boolean = false,
    val role: String = "GUEST",
    val actor: String = "Guest"
)

@Serializable
data class StateEnvelope(
    val state: ErpState = ErpState(),
    val policies: List<PolicyItem> = emptyList(),
    val tenant: TenantSettings? = null,
    val usage: UsageSummary? = null
)

@Serializable
data class TenantSettings(
    @SerialName("tenant_id") val tenantId: String = "default",
    @SerialName("company_name") val companyName: String = "DeliverEx Wholesale Pvt Ltd",
    @SerialName("owner_name") val ownerName: String = "Priya Sharma",
    val gstin: String = "07AABCD1234F1Z5",
    @SerialName("upi_vpa") val upiVpa: String = "deliverex.ops@icici",
    val city: String = "New Delhi",
    val plan: String = "GROWTH",
    @SerialName("discount_auto_limit_inr") val discountAutoLimitInr: Int = 200,
    @SerialName("cash_auto_limit_inr") val cashAutoLimitInr: Int = 50000,
    @SerialName("tally_host_url") val tallyHostUrl: String = "http://127.0.0.1:9000",
    @SerialName("voice_idle_timeout_sec") val voiceIdleTimeoutSec: Int = 120,
    @SerialName("monthly_voice_quota_min") val monthlyVoiceQuotaMin: Int = 600,
    @SerialName("business_type") val businessType: String = "Wholesale Distribution (Cement & Building Materials)",
    @SerialName("unit_label") val unitLabel: String = "bags",
    @SerialName("business_use_case") val businessUseCase: String = "Field delivery tracking, spot cash/UPI collection, damaged goods quarantine with photo proof, and manager approval for discounts above limit."
)

@Serializable
data class TenantUser(
    @SerialName("user_id") val userId: String = "",
    val name: String = "",
    val phone: String = "",
    val role: String = "DRIVER"
)

@Serializable
data class TenantSettingsEnvelope(
    val tenant: TenantSettings = TenantSettings(),
    val policies: List<PolicyItem> = emptyList(),
    val users: List<TenantUser> = emptyList()
)

@Serializable
data class EodSummary(
    @SerialName("total_deliveries") val totalDeliveries: Int = 0,
    @SerialName("total_delivered_bags") val totalDeliveredBags: Int = 0,
    @SerialName("total_damaged_bags") val totalDamagedBags: Int = 0,
    @SerialName("cash_to_deposit_inr") val cashToDepositInr: Int = 0,
    @SerialName("upi_reconciled_inr") val upiReconciledInr: Int = 0,
    @SerialName("total_collections_inr") val totalCollectionsInr: Int = 0,
    @SerialName("total_discounts_inr") val totalDiscountsInr: Int = 0,
    @SerialName("pending_approvals_count") val pendingApprovalsCount: Int = 0,
    @SerialName("total_market_outstanding_inr") val totalMarketOutstandingInr: Int = 0
)

@Serializable
data class EodDriverRow(
    @SerialName("driver_name") val driverName: String = "",
    val deliveries: Int = 0,
    @SerialName("delivered_bags") val deliveredBags: Int = 0,
    @SerialName("damaged_bags") val damagedBags: Int = 0,
    @SerialName("cash_to_deposit_inr") val cashToDepositInr: Int = 0,
    @SerialName("discounts_inr") val discountsInr: Int = 0,
    @SerialName("pending_approvals") val pendingApprovals: Int = 0,
    val status: String = "READY_TO_SETTLE"
)

@Serializable
data class EodReconciliationResponse(
    @SerialName("generated_at") val generatedAt: String = "",
    val company: String = "",
    val summary: EodSummary = EodSummary(),
    val drivers: List<EodDriverRow> = emptyList()
)

@Serializable
data class UsageSummary(
    val plan: String = "GROWTH",
    @SerialName("voice_minutes_used") val voiceMinutesUsed: Double = 0.0,
    @SerialName("monthly_quota_minutes") val monthlyQuotaMinutes: Int = 600,
    @SerialName("quota_pct") val quotaPct: Double = 0.0,
    @SerialName("total_turns") val totalTurns: Int = 0,
    @SerialName("total_sessions") val totalSessions: Int = 0,
    @SerialName("estimated_cost_inr") val estimatedCostInr: Double = 0.0,
    @SerialName("idle_timeout_sec") val idleTimeoutSec: Int = 120
)

@Serializable
data class UpiLinkResponse(
    @SerialName("payment_id") val paymentId: String = "",
    @SerialName("customer_id") val customerId: String = "",
    @SerialName("customer_name") val customerName: String = "",
    @SerialName("invoice_id") val invoiceId: String = "",
    @SerialName("amount_inr") val amountInr: Int = 0,
    @SerialName("upi_vpa") val upiVpa: String = "",
    @SerialName("upi_uri") val upiUri: String = "",
    val status: String = "PENDING"
)

@Serializable
data class TallyPushResponse(
    val ok: Boolean = false,
    @SerialName("target_url") val targetUrl: String = "",
    @SerialName("vouchers_sent") val vouchersSent: Int = 0,
    val error: String? = null,
    val hint: String? = null
)

@Serializable
data class ErpState(
    val customers: List<Customer> = emptyList(),
    val inventory: List<InventoryItem> = emptyList(),
    val ledger: List<LedgerEntry> = emptyList(),
    val approvals: List<ApprovalItem> = emptyList(),
    val receipts: List<ReceiptItem> = emptyList(),
    val insights: List<InsightItem> = emptyList(),
    @SerialName("whatsapp_messages") val whatsappMessages: List<WhatsAppMessage> = emptyList(),
    @SerialName("whatsapp_session") val whatsappSession: WhatsAppSession? = null,
    @SerialName("audit_summary") val auditSummary: AuditSummary? = null
)

@Serializable
data class Customer(
    @SerialName("customer_id") val customerId: String,
    val name: String,
    val aliases: String = "",
    val location: String,
    val route: String,
    val phone: String,
    @SerialName("pending_invoice_id") val pendingInvoiceId: String,
    @SerialName("invoice_amount") val invoiceAmount: Int,
    @SerialName("expected_bags") val expectedBags: Int,
    @SerialName("sku_code") val skuCode: String,
    @SerialName("balance_due") val balanceDue: Int,
    @SerialName("credit_limit") val creditLimit: Int,
    val status: String,
    @SerialName("owner_contact") val ownerContact: String = "",
    @SerialName("products_notes") val productsNotes: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    @SerialName("maps_url") val mapsUrl: String = ""
)

@Serializable
data class InventoryItem(
    @SerialName("sku_code") val skuCode: String,
    @SerialName("item_name") val itemName: String,
    @SerialName("warehouse_stock") val warehouseStock: Int,
    @SerialName("damaged_quarantine") val damagedQuarantine: Int = 0,
    @SerialName("unit_price") val unitPrice: Int,
    @SerialName("updated_at") val updatedAt: String = ""
)

@Serializable
data class LedgerEntry(
    @SerialName("entry_id") val entryId: String,
    val timestamp: String,
    @SerialName("driver_name") val driverName: String,
    @SerialName("customer_id") val customerId: String,
    @SerialName("customer_name") val customerName: String,
    @SerialName("invoice_id") val invoiceId: String,
    @SerialName("sku_code") val skuCode: String,
    @SerialName("delivered_qty") val deliveredQty: Int,
    @SerialName("damaged_qty") val damagedQty: Int = 0,
    @SerialName("cash_received") val cashReceived: Int,
    @SerialName("discount_amount") val discountAmount: Int = 0,
    val channel: String,
    @SerialName("tally_status") val tallyStatus: String,
    val notes: String? = null
)

@Serializable
data class ApprovalItem(
    @SerialName("approval_id") val approvalId: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("decided_at") val decidedAt: String? = null,
    @SerialName("driver_name") val driverName: String,
    @SerialName("customer_id") val customerId: String,
    @SerialName("customer_name") val customerName: String,
    @SerialName("entry_id") val entryId: String? = null,
    @SerialName("exception_type") val exceptionType: String,
    @SerialName("policy_ref") val policyRef: String,
    val summary: String,
    @SerialName("discount_requested") val discountRequested: Int = 0,
    @SerialName("damaged_qty") val damagedQty: Int = 0,
    @SerialName("proof_image") val proofImage: String? = null,
    @SerialName("manager_name") val managerName: String = "Priya Sharma (Area Manager)",
    val status: String = "PENDING"
)

@Serializable
data class ReceiptItem(
    @SerialName("receipt_id") val receiptId: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("driver_name") val driverName: String,
    @SerialName("customer_name") val customerName: String,
    @SerialName("invoice_id") val invoiceId: String,
    @SerialName("delivered_qty") val deliveredQty: Int,
    @SerialName("damaged_qty") val damagedQty: Int,
    @SerialName("cash_received") val cashReceived: Int,
    @SerialName("discount_approved") val discountApproved: Int,
    @SerialName("balance_remaining") val balanceRemaining: Int,
    val channel: String,
    @SerialName("message_text") val messageText: String
)

@Serializable
data class InsightItem(
    @SerialName("insight_id") val insightId: Int = 0,
    @SerialName("created_at") val createdAt: String,
    val route: String,
    val category: String,
    val severity: String,
    val title: String,
    val detail: String
)

@Serializable
data class WhatsAppMessage(
    @SerialName("msg_id") val msgId: String,
    @SerialName("created_at") val createdAt: String,
    val sender: String,
    @SerialName("driver_name") val driverName: String = "Raju Kumar",
    @SerialName("msg_type") val msgType: String = "text",
    val body: String,
    @SerialName("media_data_url") val mediaDataUrl: String? = null,
    val metadata: WhatsAppMetadata = WhatsAppMetadata()
)

@Serializable
data class WhatsAppMetadata(
    @SerialName("sender_label") val senderLabel: String? = null,
    val verified: Boolean = false,
    @SerialName("processing_ms") val processingMs: Double? = null,
    @SerialName("used_gemini") val usedGemini: Boolean = false,
    val transcript: String? = null,
    @SerialName("english_note") val englishNote: String? = null,
    @SerialName("detected_language") val detectedLanguage: String? = null,
    @SerialName("file_name") val fileName: String? = null,
    @SerialName("mime_type") val mimeType: String? = null,
    @SerialName("view_once") val viewOnce: Boolean = false,
    @SerialName("disappear_sec") val disappearSec: Int = 0,
    @SerialName("expires_at_ts") val expiresAtTs: Double? = null,
    val expired: Boolean = false,
    @SerialName("snap_protected") val snapProtected: Boolean = false,
    @SerialName("forwarded_to_owner") val forwardedToOwner: Boolean = false,
    @SerialName("viewed_by") val viewedBy: String? = null,
    @SerialName("channel_scope") val channelScope: String? = null
)

@Serializable
data class ActiveP2pCall(
    @SerialName("call_id") val callId: String = "",
    val status: String = "ENDED", // RINGING | CONNECTED | ENDED | DECLINED
    @SerialName("caller_role") val callerRole: String = "DRIVER",
    @SerialName("caller_name") val callerName: String = "Raju Kumar",
    @SerialName("callee_role") val calleeRole: String = "MANAGER",
    @SerialName("callee_name") val calleeName: String = "Priya Sharma",
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("duration_sec") val durationSec: Int = 0
)

@Serializable
data class ActiveCallEnvelope(
    @SerialName("active_call") val activeCall: ActiveP2pCall? = null
)

@Serializable
data class CallActionResponse(
    val ok: Boolean = false,
    val call: ActiveP2pCall? = null
)

@Serializable
data class WhatsAppSession(
    @SerialName("session_id") val sessionId: String = "default",
    @SerialName("driver_name") val driverName: String = "Raju Kumar",
    @SerialName("active_customer_id") val activeCustomerId: String? = null,
    @SerialName("active_customer_name") val activeCustomerName: String? = null,
    @SerialName("workflow_stage") val workflowStage: String = "IDLE",
    @SerialName("turn_count") val turnCount: Int = 0
)

@Serializable
data class PolicyItem(
    val id: String,
    val title: String,
    val category: String,
    val keywords: List<String> = emptyList(),
    val rule: String,
    @SerialName("auto_limit_inr") val autoLimitInr: Int? = null,
    @SerialName("escalation_owner") val escalationOwner: String = "Priya Sharma"
)

@Serializable
data class FrontlineGuidance(
    val intent: String = "READY",
    val language: String = "Hinglish / Tanglish",
    val sentiment: String = "CALM",
    @SerialName("coach_tip") val coachTip: String = "Greet store owner politely and confirm bag count before unloading.",
    @SerialName("suggested_phrase") val suggestedPhrase: String = "Namaste Seth ji, UltraTech bags check kar lijiye."
)

@Serializable
data class ApprovalDecisionResponse(
    val decision: String,
    val approval: ApprovalItem,
    val receipt: ReceiptItem? = null,
    val state: ErpState
)

@Serializable
data class AgentWorkflowResponse(
    @SerialName("user_text") val userText: String? = null,
    @SerialName("reply_text") val replyText: String = "",
    val intent: String = "GENERAL",
    @SerialName("is_barge_in") val isBargeIn: Boolean = false,
    @SerialName("processing_ms") val processingMs: Double = 280.0,
    val guidance: FrontlineGuidance? = null,
    val state: ErpState? = null,
    val result: JsonObject? = null
)

@Serializable
data class GoLiveCheckItem(
    val label: String = "",
    val ok: Boolean = false,
    val detail: String = ""
)

@Serializable
data class GoLiveCheckResponse(
    @SerialName("ready_for_production") val readyForProduction: Boolean = false,
    val score: Int = 0,
    val checks: List<GoLiveCheckItem> = emptyList()
)

data class TranscriptMessage(
    val id: String,
    val role: String, // "user", "assistant", "system", "barge_in"
    val text: String,
    val isFinal: Boolean = true,
    val timestamp: String = ""
)

data class ToolLogEntry(
    val id: String,
    val name: String,
    val argsSummary: String,
    val status: String,
    val elapsedMs: Double? = null
)
