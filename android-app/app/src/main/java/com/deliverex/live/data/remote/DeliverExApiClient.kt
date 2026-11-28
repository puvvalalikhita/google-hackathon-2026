package com.deliverex.live.data.remote

import com.deliverex.live.data.model.AgentWorkflowResponse
import com.deliverex.live.data.model.ApprovalDecisionResponse
import com.deliverex.live.data.model.AuthSessionResponse
import com.deliverex.live.data.model.EodReconciliationResponse
import com.deliverex.live.data.model.ErpState
import com.deliverex.live.data.model.GoLiveCheckItem
import com.deliverex.live.data.model.GoLiveCheckResponse
import com.deliverex.live.data.model.HealthResponse
import com.deliverex.live.data.model.OwnerLoginResponse
import com.deliverex.live.data.model.StateEnvelope
import com.deliverex.live.data.model.TallyPushResponse
import com.deliverex.live.data.model.TenantSettingsEnvelope
import com.deliverex.live.data.model.UpiLinkResponse
import com.deliverex.live.data.model.UsageSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.util.concurrent.TimeUnit

class OwnerAuthRequiredException(message: String = "Owner PIN authentication required") : Exception(message)

class DeliverExApiClient(
    private val baseUrlProvider: () -> String,
    private val ownerTokenProvider: () -> String = { "" }
) {
    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    // Dedicated WebSocket client with infinite readTimeout so live voice & VoIP calls never drop on silence
    val wsHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .pingInterval(15, TimeUnit.SECONDS)
        .build()

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private fun url(path: String): String = "${baseUrlProvider().trimEnd('/')}$path"

    private fun Request.Builder.withOwnerAuth(): Request.Builder {
        val tok = ownerTokenProvider().trim()
        if (tok.isNotEmpty()) {
            header("Authorization", "Bearer $tok")
        }
        return this
    }

    suspend fun fetchHealth(): HealthResponse = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url("/api/health")).get().build()
        httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("HTTP ${resp.code}: $body")
            json.decodeFromString<HealthResponse>(body)
        }
    }

    suspend fun fetchAuthSession(): AuthSessionResponse = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url("/api/auth/session")).withOwnerAuth().get().build()
        httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("HTTP ${resp.code}: $body")
            json.decodeFromString<AuthSessionResponse>(body)
        }
    }

    suspend fun loginOwner(pin: String, actor: String = "Priya Sharma (Area Manager)"): OwnerLoginResponse =
        withContext(Dispatchers.IO) {
            val payload = buildJsonObject {
                put("pin", pin)
                put("actor", actor)
            }.toString()
            val req = Request.Builder()
                .url(url("/api/auth/login"))
                .post(payload.toRequestBody(jsonMedia))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.code == 401) throw OwnerAuthRequiredException("Invalid Owner PIN")
                if (!resp.isSuccessful) error("HTTP ${resp.code}: $body")
                json.decodeFromString<OwnerLoginResponse>(body)
            }
        }

    suspend fun fetchState(): StateEnvelope = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url("/api/state")).get().build()
        httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("HTTP ${resp.code}: $body")
            json.decodeFromString<StateEnvelope>(body)
        }
    }

    suspend fun fetchGoLiveCheck(): GoLiveCheckResponse = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url("/api/go-live-check")).get().build()
        httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("HTTP ${resp.code}: $body")
            val root = json.parseToJsonElement(body).jsonObject
            val checks = root["checks"]?.jsonArray?.mapNotNull { el ->
                val obj = el.jsonObject
                GoLiveCheckItem(
                    label = obj["category"]?.jsonPrimitive?.content
                        ?: obj["name"]?.jsonPrimitive?.content
                        ?: obj["label"]?.jsonPrimitive?.content ?: "Check",
                    ok = obj["ok"]?.jsonPrimitive?.booleanOrNull
                        ?: (obj["status"]?.jsonPrimitive?.content == "PASS"),
                    detail = obj["summary"]?.jsonPrimitive?.content
                        ?: obj["detail"]?.jsonPrimitive?.content
                        ?: obj["message"]?.jsonPrimitive?.content ?: ""
                )
            } ?: emptyList()
            val ready = root["ready_for_production_go_live"]?.jsonPrimitive?.booleanOrNull
                ?: root["ready_for_production"]?.jsonPrimitive?.booleanOrNull
                ?: root["ready"]?.jsonPrimitive?.booleanOrNull ?: false
            val score = root["score_pct"]?.jsonPrimitive?.doubleOrNull?.toInt()
                ?: root["score"]?.jsonPrimitive?.doubleOrNull?.toInt()
                ?: if (checks.isEmpty()) 0 else ((checks.count { it.ok } * 100) / checks.size)
            GoLiveCheckResponse(readyForProduction = ready, score = score, checks = checks)
        }
    }

    suspend fun resetDemo(): ErpState = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(url("/api/reset"))
            .withOwnerAuth()
            .post("{}".toRequestBody(jsonMedia))
            .build()
        httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (resp.code == 401) throw OwnerAuthRequiredException()
            if (!resp.isSuccessful) error("HTTP ${resp.code}: $body")
            val obj = json.parseToJsonElement(body).jsonObject
            json.decodeFromJsonElement(ErpState.serializer(), obj["state"]!!)
        }
    }

    suspend fun sendAgentTurn(
        text: String,
        driverName: String,
        activeStore: String?
    ): AgentWorkflowResponse = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            put("text", text)
            put("driver_name", driverName)
            if (!activeStore.isNullOrBlank()) put("active_store", activeStore)
            put("channel", "GEMINI_LIVE_VOICE")
        }.toString()
        val req = Request.Builder()
            .url(url("/api/agent/turn"))
            .post(payload.toRequestBody(jsonMedia))
            .build()
        httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("HTTP ${resp.code}: $body")
            json.decodeFromString<AgentWorkflowResponse>(body)
        }
    }

    suspend fun runGuidedStep(step: Int): AgentWorkflowResponse = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(url("/api/agent/guided/$step"))
            .post("{}".toRequestBody(jsonMedia))
            .build()
        httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("HTTP ${resp.code}: $body")
            json.decodeFromString<AgentWorkflowResponse>(body)
        }
    }

    suspend fun uploadProofPhoto(
        dataUrl: String,
        caption: String,
        customerName: String?,
        damagedBags: Int,
        driverName: String
    ): ErpState = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            put("data_url", dataUrl)
            put("caption", caption)
            if (!customerName.isNullOrBlank()) put("customer_name", customerName)
            put("damaged_bags", damagedBags)
            put("auto_create_approval", true)
            put("driver_name", driverName)
        }.toString()
        val req = Request.Builder()
            .url(url("/api/proof-photo"))
            .post(payload.toRequestBody(jsonMedia))
            .build()
        httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("HTTP ${resp.code}: $body")
            val obj = json.parseToJsonElement(body).jsonObject
            json.decodeFromJsonElement(ErpState.serializer(), obj["state"]!!)
        }
    }

    suspend fun decideApproval(
        approvalId: String,
        decision: String
    ): ApprovalDecisionResponse = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            put("decision", decision)
        }.toString()
        val req = Request.Builder()
            .url(url("/api/approvals/$approvalId/decide"))
            .withOwnerAuth()
            .post(payload.toRequestBody(jsonMedia))
            .build()
        httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (resp.code == 401) throw OwnerAuthRequiredException()
            if (!resp.isSuccessful) error("HTTP ${resp.code}: $body")
            json.decodeFromString<ApprovalDecisionResponse>(body)
        }
    }

    suspend fun exportTallyXml(): String = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(url("/api/ledger/export/tally.xml"))
            .withOwnerAuth()
            .get()
            .build()
        httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (resp.code == 401) throw OwnerAuthRequiredException()
            if (!resp.isSuccessful) error("HTTP ${resp.code}: $body")
            body
        }
    }

    suspend fun exportLedgerCsv(): String = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(url("/api/ledger/export/ledger.csv"))
            .withOwnerAuth()
            .get()
            .build()
        httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (resp.code == 401) throw OwnerAuthRequiredException()
            if (!resp.isSuccessful) error("HTTP ${resp.code}: $body")
            body
        }
    }

    suspend fun uploadWhatsAppVoiceNote(
        audioFile: File? = null,
        text: String? = null,
        imageDataUrl: String? = null,
        activeStore: String? = null,
        driverName: String = "Raju Kumar",
        viewOnce: Boolean = false,
        disappearSec: Int = 0
    ): JsonObject = withContext(Dispatchers.IO) {
        val builder = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("driver_name", driverName)
            .addFormDataPart("view_once", viewOnce.toString())
            .addFormDataPart("disappear_sec", disappearSec.toString())
        if (!text.isNullOrBlank()) builder.addFormDataPart("text", text)
        if (!imageDataUrl.isNullOrBlank()) builder.addFormDataPart("image_data_url", imageDataUrl)
        if (!activeStore.isNullOrBlank()) builder.addFormDataPart("active_store", activeStore)
        if (audioFile != null && audioFile.exists()) {
            builder.addFormDataPart(
                "file",
                audioFile.name,
                audioFile.asRequestBody("audio/mp4".toMediaType())
            )
        }
        val req = Request.Builder()
            .url(url("/api/whatsapp/voice-note"))
            .post(builder.build())
            .build()
        httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("HTTP ${resp.code}: $body")
            json.parseToJsonElement(body).jsonObject
        }
    }

    suspend fun sendManagerChatMessage(
        text: String? = null,
        audioFile: File? = null,
        documentBytes: ByteArray? = null,
        documentName: String? = null,
        documentMime: String = "application/pdf",
        attachmentPreset: String = "",
        senderName: String = "Priya Sharma (Owner)",
        viewOnce: Boolean = false,
        disappearSec: Int = 0
    ): JsonObject = withContext(Dispatchers.IO) {
        val builder = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("sender_name", senderName)
            .addFormDataPart("attachment_preset", attachmentPreset)
            .addFormDataPart("view_once", viewOnce.toString())
            .addFormDataPart("disappear_sec", disappearSec.toString())
        if (!text.isNullOrBlank()) builder.addFormDataPart("text", text)
        if (audioFile != null && audioFile.exists()) {
            builder.addFormDataPart(
                "audio",
                audioFile.name,
                audioFile.asRequestBody("audio/mp4".toMediaType())
            )
        }
        if (documentBytes != null && documentBytes.isNotEmpty()) {
            val safeName = documentName?.ifBlank { "Document.pdf" } ?: "Document.pdf"
            val mediaType = runCatching { documentMime.toMediaType() }.getOrElse { "application/octet-stream".toMediaType() }
            builder.addFormDataPart(
                "document",
                safeName,
                documentBytes.toRequestBody(mediaType)
            )
        }
        val req = Request.Builder()
            .url(url("/api/chat/manager-send"))
            .withOwnerAuth()
            .post(builder.build())
            .build()
        httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("HTTP ${resp.code}: $body")
            json.parseToJsonElement(body).jsonObject
        }
    }

    suspend fun consumeSnapMessage(msgId: String, viewer: String): JsonObject = withContext(Dispatchers.IO) {
        val payload = buildJsonObject { put("viewer", viewer) }.toString()
        val req = Request.Builder()
            .url(url("/api/chat/messages/$msgId/consume"))
            .post(payload.toRequestBody(jsonMedia))
            .build()
        httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("HTTP ${resp.code}: $body")
            json.parseToJsonElement(body).jsonObject
        }
    }

    suspend fun downloadMediaToFile(mediaUrlOrDataUrl: String, destFile: File): File = withContext(Dispatchers.IO) {
        if (mediaUrlOrDataUrl.startsWith("data:") && mediaUrlOrDataUrl.contains(",")) {
            val b64 = mediaUrlOrDataUrl.substringAfter(",")
            val bytes = android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
            destFile.parentFile?.mkdirs()
            destFile.writeBytes(bytes)
            return@withContext destFile
        }
        val fullUrl = if (mediaUrlOrDataUrl.startsWith("http://") || mediaUrlOrDataUrl.startsWith("https://")) {
            mediaUrlOrDataUrl
        } else {
            url(mediaUrlOrDataUrl)
        }
        val req = Request.Builder().url(fullUrl).get().build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            val bytes = resp.body?.bytes() ?: error("Empty media response")
            destFile.parentFile?.mkdirs()
            destFile.writeBytes(bytes)
            destFile
        }
    }

    suspend fun pushLedgerToOps(): Boolean = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(url("/api/ops/push-ledger"))
            .post("{}".toRequestBody(jsonMedia))
            .build()
        httpClient.newCall(req).execute().use { resp ->
            resp.isSuccessful
        }
    }

    suspend fun pushReceiptToOps(title: String, message: String): Boolean = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            put("title", title)
            put("message", message)
        }.toString()
        val req = Request.Builder()
            .url(url("/api/ops/push-receipt"))
            .post(payload.toRequestBody(jsonMedia))
            .build()
        httpClient.newCall(req).execute().use { resp ->
            resp.isSuccessful
        }
    }

    // --- PHASE 1–3 COMMERCIAL SAAS APIS ---
    suspend fun roleLogin(role: String, pin: String): OwnerLoginResponse = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            put("role", role)
            put("pin", pin)
        }.toString()
        val req = Request.Builder()
            .url(url("/api/auth/role-login"))
            .post(payload.toRequestBody(jsonMedia))
            .build()
        httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (resp.code == 401) throw OwnerAuthRequiredException("Invalid PIN for $role")
            if (!resp.isSuccessful) error("HTTP ${resp.code}: $body")
            json.decodeFromString<OwnerLoginResponse>(body)
        }
    }

    suspend fun fetchTenantSettings(): TenantSettingsEnvelope = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url("/api/tenant/settings")).get().build()
        httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("HTTP ${resp.code}: $body")
            json.decodeFromString<TenantSettingsEnvelope>(body)
        }
    }

    suspend fun updateTenantSettings(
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
    ): TenantSettingsEnvelope = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            put("company_name", companyName)
            if (ownerName.isNotBlank()) put("owner_name", ownerName.trim())
            put("gstin", gstin)
            put("upi_vpa", upiVpa)
            put("discount_auto_limit_inr", discountLimitInr)
            put("tally_host_url", tallyHostUrl)
            put("voice_idle_timeout_sec", idleTimeoutSec)
            if (businessType.isNotBlank()) put("business_type", businessType.trim())
            if (unitLabel.isNotBlank()) put("unit_label", unitLabel.trim())
            if (businessUseCase.isNotBlank()) put("business_use_case", businessUseCase.trim())
        }.toString()
        val req = Request.Builder()
            .url(url("/api/tenant/settings"))
            .withOwnerAuth()
            .put(payload.toRequestBody(jsonMedia))
            .build()
        httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (resp.code == 401) throw OwnerAuthRequiredException()
            if (!resp.isSuccessful) error("HTTP ${resp.code}: $body")
            json.decodeFromString<TenantSettingsEnvelope>(body)
        }
    }

    suspend fun createCustomer(
        name: String,
        customerId: String? = null,
        ownerContact: String = "",
        location: String = "Local Wholesale Market",
        route: String = "Route-1",
        phone: String = "+91-98000-00000",
        expectedBags: Int = 20,
        balanceDue: Int = 10000,
        creditLimit: Int = 50000,
        productsNotes: String = "",
        latitude: Double? = null,
        longitude: Double? = null,
        mapsUrl: String = ""
    ): String = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            if (!customerId.isNullOrBlank()) put("customer_id", customerId.trim())
            put("name", name.trim())
            put("owner_contact", ownerContact.trim())
            put("location", location.trim().ifBlank { "Local Wholesale Market" })
            put("route", route.trim().ifBlank { "Route-1" })
            put("phone", phone.trim().ifBlank { "+91-98000-00000" })
            put("expected_bags", expectedBags.coerceAtLeast(1))
            put("invoice_amount", balanceDue.coerceAtLeast(0))
            put("balance_due", balanceDue.coerceAtLeast(0))
            put("credit_limit", creditLimit.coerceAtLeast(0))
            put("products_notes", productsNotes.trim())
            if (latitude != null) put("latitude", latitude)
            if (longitude != null) put("longitude", longitude)
            if (mapsUrl.isNotBlank()) put("maps_url", mapsUrl.trim())
        }.toString()
        val req = Request.Builder()
            .url(url("/api/onboarding/customers"))
            .withOwnerAuth()
            .post(payload.toRequestBody(jsonMedia))
            .build()
        httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (resp.code == 401) throw OwnerAuthRequiredException()
            if (!resp.isSuccessful) error("HTTP ${resp.code}: $body")
            val obj = json.parseToJsonElement(body).jsonObject
            obj["customer"]?.jsonObject?.get("name")?.jsonPrimitive?.content ?: name.trim()
        }
    }

    suspend fun importCustomersCsv(csvText: String): Int = withContext(Dispatchers.IO) {
        val payload = buildJsonObject { put("csv_text", csvText) }.toString()
        val req = Request.Builder()
            .url(url("/api/onboarding/customers/csv"))
            .withOwnerAuth()
            .post(payload.toRequestBody(jsonMedia))
            .build()
        httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (resp.code == 401) throw OwnerAuthRequiredException()
            if (!resp.isSuccessful) error("HTTP ${resp.code}: $body")
            val obj = json.parseToJsonElement(body).jsonObject
            obj["imported_count"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
        }
    }

    suspend fun fetchEodReconciliation(): EodReconciliationResponse = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url("/api/reconciliation/eod")).withOwnerAuth().get().build()
        httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (resp.code == 401) throw OwnerAuthRequiredException()
            if (!resp.isSuccessful) error("HTTP ${resp.code}: $body")
            json.decodeFromString<EodReconciliationResponse>(body)
        }
    }

    suspend fun exportEodCsv(): String = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url("/api/reconciliation/eod.csv")).withOwnerAuth().get().build()
        httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (resp.code == 401) throw OwnerAuthRequiredException()
            if (!resp.isSuccessful) error("HTTP ${resp.code}: $body")
            body
        }
    }

    suspend fun pushToTallyHttp(tallyUrl: String): TallyPushResponse = withContext(Dispatchers.IO) {
        val payload = buildJsonObject { put("tally_host_url", tallyUrl) }.toString()
        val req = Request.Builder()
            .url(url("/api/tally/push"))
            .withOwnerAuth()
            .post(payload.toRequestBody(jsonMedia))
            .build()
        httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (resp.code == 401) throw OwnerAuthRequiredException()
            if (!resp.isSuccessful) error("HTTP ${resp.code}: $body")
            json.decodeFromString<TallyPushResponse>(body)
        }
    }

    suspend fun fetchUsageSummary(): UsageSummary = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url("/api/usage/summary")).get().build()
        httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("HTTP ${resp.code}: $body")
            json.decodeFromString<UsageSummary>(body)
        }
    }

    suspend fun createUpiLink(customerId: String, amountInr: Int? = null): UpiLinkResponse = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            put("customer_id", customerId)
            if (amountInr != null && amountInr > 0) put("amount_inr", amountInr)
        }.toString()
        val req = Request.Builder()
            .url(url("/api/payments/upi-link"))
            .post(payload.toRequestBody(jsonMedia))
            .build()
        httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("HTTP ${resp.code}: $body")
            json.decodeFromString<UpiLinkResponse>(body)
        }
    }

    suspend fun confirmUpiPayment(paymentId: String): Boolean = withContext(Dispatchers.IO) {
        val payload = buildJsonObject { put("payment_id", paymentId) }.toString()
        val req = Request.Builder()
            .url(url("/api/payments/upi-confirm"))
            .withOwnerAuth()
            .post(payload.toRequestBody(jsonMedia))
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (resp.code == 401) throw OwnerAuthRequiredException()
            resp.isSuccessful
        }
    }

    suspend fun downloadLatestReceiptPdf(destFile: File): File = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url("/api/receipts/latest/pdf")).get().build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            val bytes = resp.body?.bytes() ?: error("Empty PDF response")
            destFile.parentFile?.mkdirs()
            destFile.writeBytes(bytes)
            destFile
        }
    }

    suspend fun sendDirectChatMessage(
        senderRole: String,
        senderName: String,
        text: String? = null,
        audioFile: File? = null,
        documentBytes: ByteArray? = null,
        documentName: String? = null,
        documentMime: String = "application/pdf",
        attachmentPreset: String = "",
        viewOnce: Boolean = false,
        disappearSec: Int = 0
    ): JsonObject = withContext(Dispatchers.IO) {
        val builder = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("sender_role", senderRole)
            .addFormDataPart("sender_name", senderName)
            .addFormDataPart("attachment_preset", attachmentPreset)
            .addFormDataPart("view_once", viewOnce.toString())
            .addFormDataPart("disappear_sec", disappearSec.toString())
        if (!text.isNullOrBlank()) builder.addFormDataPart("text", text)
        if (audioFile != null && audioFile.exists()) {
            builder.addFormDataPart(
                "audio",
                audioFile.name,
                audioFile.asRequestBody("audio/mp4".toMediaType())
            )
        }
        if (documentBytes != null && documentBytes.isNotEmpty()) {
            val safeName = documentName?.ifBlank { "Document.pdf" } ?: "Document.pdf"
            val mediaType = runCatching { documentMime.toMediaType() }.getOrElse { "application/octet-stream".toMediaType() }
            builder.addFormDataPart("document", safeName, documentBytes.toRequestBody(mediaType))
        }
        val req = Request.Builder()
            .url(url("/api/chat/direct-send"))
            .withOwnerAuth()
            .post(builder.build())
            .build()
        httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("HTTP ${resp.code}: $body")
            json.parseToJsonElement(body).jsonObject
        }
    }

    suspend fun fetchActiveP2pCall(): com.deliverex.live.data.model.ActiveP2pCall? = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url("/api/call/active")).get().build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            val body = resp.body?.string().orEmpty()
            if (body.isBlank()) return@use null
            json.decodeFromString<com.deliverex.live.data.model.ActiveCallEnvelope>(body).activeCall
        }
    }

    suspend fun initiateP2pCall(
        callerRole: String,
        callerName: String,
        calleeRole: String,
        calleeName: String
    ): com.deliverex.live.data.model.ActiveP2pCall = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            put("caller_role", callerRole)
            put("caller_name", callerName)
            put("callee_role", calleeRole)
            put("callee_name", calleeName)
        }.toString()
        val req = Request.Builder()
            .url(url("/api/call/initiate"))
            .post(payload.toRequestBody(jsonMedia))
            .build()
        httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("HTTP ${resp.code}: $body")
            json.decodeFromString<com.deliverex.live.data.model.CallActionResponse>(body).call
                ?: error("Call initiation failed")
        }
    }

    suspend fun acceptP2pCall(callId: String, acceptorName: String): com.deliverex.live.data.model.ActiveP2pCall = withContext(Dispatchers.IO) {
        val payload = buildJsonObject { put("acceptor_name", acceptorName) }.toString()
        val req = Request.Builder()
            .url(url("/api/call/$callId/accept"))
            .post(payload.toRequestBody(jsonMedia))
            .build()
        httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("HTTP ${resp.code}: $body")
            json.decodeFromString<com.deliverex.live.data.model.CallActionResponse>(body).call
                ?: error("Could not accept call")
        }
    }

    suspend fun endP2pCall(callId: String, endedBy: String, reason: String = "ended"): Boolean = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            put("ended_by", endedBy)
            put("reason", reason)
        }.toString()
        val req = Request.Builder()
            .url(url("/api/call/$callId/end"))
            .post(payload.toRequestBody(jsonMedia))
            .build()
        httpClient.newCall(req).execute().use { resp -> resp.isSuccessful }
    }

    suspend fun downloadLedgerStatementPdf(destFile: File): File = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url("/api/ledger/export/ledger.pdf")).get().build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            val bytes = resp.body?.bytes() ?: error("Empty Ledger PDF response")
            destFile.parentFile?.mkdirs()
            destFile.writeBytes(bytes)
            destFile
        }
    }
}
