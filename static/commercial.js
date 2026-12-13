// DeliverEx Live — Commercial SaaS Hub (Phase 1–3)
// Multi-Tenant Onboarding, RBAC Role Switcher, Prod/Demo Toggle, TallyPrime Push,
// EOD Reconciliation, UPI QR, GST PDF Receipts, Usage Metering, GPS Stamping & Offline PWA Queue.

let activeWorkspaceRole = "OWNER"; // DRIVER | MANAGER | OWNER
let isProductionMode = false;
let latestTenantSettings = null;
let lastKnownGps = null;
let deferredInstallPrompt = null;
let idleCallWatcher = null;
let lastVoiceActivityMs = Date.now();
const OFFLINE_QUEUE_KEY = "deliverex_offline_queue_v1";

// --- PWA REGISTRATION & INSTALL BUTTON ---
if ("serviceWorker" in navigator) {
  window.addEventListener("load", () => {
    navigator.serviceWorker.register("/sw.js").catch(() => {});
  });
}

window.addEventListener("beforeinstallprompt", (e) => {
  e.preventDefault();
  deferredInstallPrompt = e;
  document.getElementById("pwaInstallBtn")?.classList.remove("hidden");
});

async function triggerPwaInstall() {
  if (!deferredInstallPrompt) {
    showGlassToast?.("📲 Install App", "Use your browser menu -> 'Add to Home Screen' / 'Install App'.", "cyan");
    return;
  }
  deferredInstallPrompt.prompt();
  await deferredInstallPrompt.userChoice;
  deferredInstallPrompt = null;
  document.getElementById("pwaInstallBtn")?.classList.add("hidden");
}

// --- GPS GEOTAG STAMPING FOR FIELD PROOF PHOTOS ---
function refreshDriverGps(silent = true) {
  const badge = document.getElementById("gpsStampBadge");
  if (!navigator.geolocation) {
    if (badge) badge.textContent = "GPS N/A";
    return;
  }
  navigator.geolocation.getCurrentPosition(
    (pos) => {
      lastKnownGps = {
        lat: Number(pos.coords.latitude.toFixed(5)),
        lng: Number(pos.coords.longitude.toFixed(5)),
        acc: Math.round(pos.coords.accuracy || 0),
        ts: new Date().toISOString().slice(0, 19).replace("T", " "),
      };
      if (badge) badge.textContent = `📍 ${lastKnownGps.lat}, ${lastKnownGps.lng}`;
      if (!silent) showGlassToast?.("📍 GPS Locked", `Coordinates ${lastKnownGps.lat}, ${lastKnownGps.lng} (±${lastKnownGps.acc}m)`, "emerald");
    },
    () => {
      if (badge && !lastKnownGps) badge.textContent = "📍 GPS Standby";
    },
    { enableHighAccuracy: false, timeout: 4000, maximumAge: 60000 }
  );
}

// Stamp GPS onto proof photo uploads seamlessly
const _origFetch = window.fetch.bind(window);
window.fetch = async function (input, init) {
  const url = typeof input === "string" ? input : input?.url || "";
  if (url.includes("/api/proof-photo") && init && typeof init.body === "string") {
    try {
      const payload = JSON.parse(init.body);
      if (lastKnownGps && payload.caption && !payload.caption.includes("GPS:")) {
        payload.caption = `${payload.caption} [GPS: ${lastKnownGps.lat},${lastKnownGps.lng} @ ${lastKnownGps.ts}]`;
        init = { ...init, body: JSON.stringify(payload) };
      }
    } catch {}
  }

  // Offline Resilience: queue delivery turns & proof photos cleanly when network drops
  if (!navigator.onLine && init?.method === "POST" && (url.includes("/api/agent/turn") || url.includes("/api/proof-photo") || url.includes("/api/whatsapp/message"))) {
    enqueueOfflineRequest(url, init.body);
    return new Response(
      JSON.stringify({
        queued_offline: true,
        intent: "OFFLINE_QUEUED",
        reply_text: "Network offline — saved locally to Offline Queue. It will sync to Tally automatically when signal returns!",
      }),
      { status: 202, headers: { "Content-Type": "application/json" } }
    );
  }
  return _origFetch(input, init);
};

// --- OFFLINE QUEUE ---
function getOfflineQueue() {
  try {
    return JSON.parse(localStorage.getItem(OFFLINE_QUEUE_KEY) || "[]");
  } catch {
    return [];
  }
}

function saveOfflineQueue(items) {
  try {
    localStorage.setItem(OFFLINE_QUEUE_KEY, JSON.stringify(items));
  } catch {}
  renderOfflineQueueBadge();
}

function enqueueOfflineRequest(url, bodyStr) {
  const q = getOfflineQueue();
  q.push({ id: `OFF-${Date.now()}`, url, body: bodyStr, ts: new Date().toLocaleTimeString() });
  saveOfflineQueue(q);
  showGlassToast?.("📡 Saved Offline", `Queued locally (${q.length} pending). Will auto-sync when online.`, "amber");
}

function renderOfflineQueueBadge() {
  const q = getOfflineQueue();
  const el = document.getElementById("offlineQueueBadge");
  if (!el) return;
  const online = navigator.onLine;
  el.textContent = q.length > 0 ? `📡 Queue: ${q.length}` : online ? "🟢 Online" : "🟠 Offline";
  el.className = q.length > 0
    ? "text-[10px] font-bold px-2 py-0.5 rounded-full bg-amber-500/20 text-amber-200 border border-amber-400/40 cursor-pointer"
    : online
    ? "text-[10px] font-bold px-2 py-0.5 rounded-full bg-emerald-500/15 text-emerald-300 border border-emerald-400/30"
    : "text-[10px] font-bold px-2 py-0.5 rounded-full bg-rose-500/20 text-rose-200 border border-rose-400/40";
}

async function flushOfflineQueue() {
  const q = getOfflineQueue();
  if (!q.length) {
    showGlassToast?.("📡 Offline Queue", "No pending offline updates to sync.", "cyan");
    return;
  }
  if (!navigator.onLine) {
    showGlassToast?.("📡 Still Offline", "Waiting for internet connection to sync.", "amber");
    return;
  }
  const remaining = [];
  let synced = 0;
  for (const item of q) {
    try {
      const r = await _origFetch(item.url, {
        method: "POST",
        headers: getOwnerHeaders({ "Content-Type": "application/json" }),
        body: item.body,
      });
      if (r.ok) synced += 1;
      else remaining.push(item);
    } catch {
      remaining.push(item);
    }
  }
  saveOfflineQueue(remaining);
  showGlassToast?.("✅ Offline Sync Complete", `Synced ${synced} queued field update(s) to Tally/ERP.`, "emerald");
  if (typeof fetchInitialState === "function") fetchInitialState();
}

window.addEventListener("online", () => {
  renderOfflineQueueBadge();
  if (getOfflineQueue().length > 0) flushOfflineQueue();
});
window.addEventListener("offline", renderOfflineQueueBadge);

// --- PRODUCTION VS DEMO MODE TOGGLE ---
function applyProdDemoMode(prod) {
  isProductionMode = Boolean(prod);
  try {
    localStorage.setItem("deliverex_prod_mode", isProductionMode ? "1" : "0");
  } catch {}
  const btn = document.getElementById("prodDemoToggleBtn");
  if (btn) {
    btn.textContent = isProductionMode ? "🚀 Live Prod" : "🎬 Demo Mode";
    btn.className = isProductionMode
      ? "btn-tactile flex-1 min-h-[34px] px-2 py-1 rounded-xl text-[11px] font-bold bg-emerald-500/20 text-emerald-200 border border-emerald-400/40"
      : "btn-tactile flex-1 min-h-[34px] px-2 py-1 rounded-xl text-[11px] font-bold bg-amber-500/20 text-amber-200 border border-amber-400/40";
  }

  // Hide hackathon demo triggers & simulators cleanly in Live Production mode
  const hideIds = ["autoDemoBtn", "noiseToggleBtn"];
  hideIds.forEach((id) => document.getElementById(id)?.classList.toggle("hidden", isProductionMode));
  document.querySelectorAll(".demo-only-block").forEach((el) => el.classList.toggle("hidden", isProductionMode));
}

function toggleProdDemoMode() {
  applyProdDemoMode(!isProductionMode);
  showGlassToast?.(
    isProductionMode ? "🚀 Live Production UI" : "🎬 Sales Demo Mode",
    isProductionMode ? "Demo triggers & simulators hidden for clean customer operations." : "Demo stage triggers (1–4) & autopilot enabled.",
    isProductionMode ? "emerald" : "amber"
  );
}

// --- ROLE-BASED WORKSPACE SWITCHER (DRIVER | MANAGER | OWNER) ---
function applyWorkspaceRole(role) {
  activeWorkspaceRole = (role || "OWNER").toUpperCase();
  const sel = document.getElementById("workspaceRoleSelect");
  if (sel) sel.value = activeWorkspaceRole;

  const isDriverOnly = activeWorkspaceRole === "DRIVER";
  const opsView = document.getElementById("opsView");
  const phoneBtn = document.getElementById("callToggleBtn");
  const driverCol = phoneBtn ? phoneBtn.closest("#opsView > * > *") : null;
  const mainGrid = driverCol ? driverCol.parentElement : null;

  if (opsView && mainGrid && driverCol) {
    Array.from(opsView.children).forEach((child) => {
      child.style.display = isDriverOnly && child !== mainGrid ? "none" : "";
    });
    Array.from(mainGrid.children).forEach((col) => {
      col.style.display = isDriverOnly && col !== driverCol ? "none" : "";
    });
    driverCol.classList.toggle("xl:col-span-12", isDriverOnly);
    driverCol.classList.toggle("xl:col-span-5", !isDriverOnly);
    driverCol.classList.toggle("xl:sticky", !isDriverOnly);
    driverCol.classList.toggle("xl:top-4", !isDriverOnly);
    driverCol.classList.toggle("max-w-2xl", isDriverOnly);
    driverCol.classList.toggle("mx-auto", isDriverOnly);
    driverCol.classList.toggle("w-full", isDriverOnly);
    const chassis = document.getElementById("driverHandsetChassis");
    if (chassis) {
      chassis.classList.toggle("xl:max-h-[calc(100vh-2rem)]", !isDriverOnly);
    }
  }
  const driverShopsCard = document.getElementById("driverRouteShopsCard");
  if (driverShopsCard) driverShopsCard.classList.toggle("hidden", !isDriverOnly);
  if (typeof renderDriverRouteShopsList === "function") renderDriverRouteShopsList();
  if (typeof updateWorkerShopMap === "function") updateWorkerShopMap();

  ["viewCommercialBtn", "viewRolesBtn", "viewInsightsBtn"].forEach((id) => {
    const btn = document.getElementById(id);
    if (btn) btn.style.display = isDriverOnly ? "none" : "";
  });
  if (isDriverOnly && typeof switchMainView === "function") switchMainView("ops");
  if (window.RajuLayout && typeof window.RajuLayout.refresh === "function") window.RajuLayout.refresh();
}

function onWorkspaceRoleChange() {
  const role = document.getElementById("workspaceRoleSelect")?.value || "OWNER";
  applyWorkspaceRole(role);
  showGlassToast?.(
    `👤 Role View: ${role}`,
    role === "DRIVER"
      ? "Clean field handset mode — voice call, camera proof & WhatsApp only."
      : role === "MANAGER"
      ? "Area Manager mode — Live Ops, 1-Tap Approvals & Handoffs."
      : "Owner/Admin mode — Full SaaS Settings, Tally Sync & Reconciliation.",
    "cyan"
  );
}

async function signInWithRolePin() {
  const role = document.getElementById("roleLoginSelect")?.value || "OWNER";
  const pin = (document.getElementById("roleLoginPin")?.value || "").trim();
  if (!pin) {
    showGlassToast?.("🔐 PIN Required", "Enter PIN (Driver: 1111, Manager: 4242, Owner: 9999).", "amber");
    return;
  }
  try {
    const res = await _origFetch("/api/auth/role-login", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ role, pin }),
    });
    if (!res.ok) {
      const err = await res.json().catch(() => ({}));
      showGlassToast?.("🔐 Sign-In Failed", err.detail || "Invalid PIN", "rose");
      return;
    }
    const data = await res.json();
    ownerToken = data.token;
    try { localStorage.setItem("deliverex_owner_token", ownerToken); } catch {}
    applyWorkspaceRole(data.role);
    document.getElementById("roleLoginPin").value = "";
    const statusEl = document.getElementById("commercialAuthStatus");
    if (statusEl) statusEl.textContent = `Authenticated: ${data.actor} (${data.role})`;
    showGlassToast?.("✅ Signed In", `Welcome ${data.actor} (${data.role})`, "emerald");
    refreshCommercialHub();
  } catch (e) {
    showGlassToast?.("Error", String(e), "rose");
  }
}

// --- IDLE CALL COST GUARDRAIL ---
function startIdleCallGuardrail() {
  clearInterval(idleCallWatcher);
  lastVoiceActivityMs = Date.now();
  idleCallWatcher = setInterval(() => {
    if (typeof callActive === "undefined" || !callActive) return;
    const timeoutSec = Number(latestTenantSettings?.voice_idle_timeout_sec || 120);
    if (timeoutSec <= 0) return;
    const idleSec = Math.floor((Date.now() - lastVoiceActivityMs) / 1000);
    if (idleSec >= timeoutSec) {
      showGlassToast?.("⏱️ Idle Call Auto-Ended", `Saved voice API cost after ${timeoutSec}s of inactivity.`, "amber");
      if (typeof stopLiveCall === "function") stopLiveCall();
    }
  }, 5000);
}
["click", "keydown", "input"].forEach((ev) => window.addEventListener(ev, () => { lastVoiceActivityMs = Date.now(); }, { passive: true }));

// --- COMMERCIAL SAAS HUB DATA LOADER ---
async function refreshCommercialHub() {
  try {
    const [tRes, eodRes, usgRes, audRes] = await Promise.all([
      _origFetch("/api/tenant/settings").then((r) => r.json()),
      _origFetch("/api/reconciliation/eod", { headers: getOwnerHeaders() }).then((r) => (r.ok ? r.json() : null)),
      _origFetch("/api/usage/summary").then((r) => r.json()),
      _origFetch("/api/audit-logs?limit=12", { headers: getOwnerHeaders() }).then((r) => (r.ok ? r.json() : null)),
    ]);

    if (tRes?.tenant) {
      latestTenantSettings = tRes.tenant;
      renderTenantSettingsForm(tRes.tenant);
      renderEditablePolicies(tRes.policies || []);
      renderTenantUsers(tRes.users || []);
    }
    if (eodRes) {
      renderEodReconciliation(eodRes);
    } else {
      const tbody = document.getElementById("eodDriverTableBody");
      if (tbody) {
        tbody.innerHTML = `<tr><td colspan="5" class="py-4 text-center"><button type="button" onclick="openOwnerPinModal(() => refreshCommercialHub())" class="btn-tactile px-3 py-1.5 rounded-xl bg-amber-500/20 text-amber-200 border border-amber-400/45 text-xs font-bold">🔐 Unlock with Owner PIN (4242) to view EOD Cash Reconciliation</button></td></tr>`;
      }
    }
    if (usgRes) renderUsageSummary(usgRes);
    if (audRes) {
      renderCommercialAuditLogs(audRes);
    } else {
      const audEl = document.getElementById("commercialAuditList");
      if (audEl) {
        audEl.innerHTML = `<div class="py-3 text-center"><button type="button" onclick="openOwnerPinModal(() => refreshCommercialHub())" class="btn-tactile px-3 py-1.5 rounded-xl bg-amber-500/20 text-amber-200 border border-amber-400/45 text-xs font-bold">🔐 Unlock with Owner PIN (4242) to inspect SHA-256 Audit Trail</button></div>`;
      }
    }
    populateUpiCustomerDropdown();
  } catch {}
}

function renderTenantSettingsForm(t) {
  const setVal = (id, v) => { const el = document.getElementById(id); if (el && v !== undefined && v !== null) el.value = String(v); };
  setVal("cfgCompanyName", t.company_name);
  setVal("cfgGstin", t.gstin);
  setVal("cfgUpiVpa", t.upi_vpa);
  setVal("cfgDiscountLimit", t.discount_auto_limit_inr);
  setVal("cfgTallyUrl", t.tally_host_url);
  setVal("cfgIdleTimeout", t.voice_idle_timeout_sec);
  const hdr = document.getElementById("commercialCompanyBadge");
  if (hdr) hdr.textContent = `${t.company_name} • ${t.plan || "GROWTH"} • GSTIN ${t.gstin || "N/A"}`;
}

async function saveTenantSettingsForm(e) {
  if (e) e.preventDefault();
  const body = {
    company_name: document.getElementById("cfgCompanyName")?.value.trim(),
    gstin: document.getElementById("cfgGstin")?.value.trim(),
    upi_vpa: document.getElementById("cfgUpiVpa")?.value.trim(),
    discount_auto_limit_inr: Number(document.getElementById("cfgDiscountLimit")?.value || 200),
    tally_host_url: document.getElementById("cfgTallyUrl")?.value.trim(),
    voice_idle_timeout_sec: Number(document.getElementById("cfgIdleTimeout")?.value || 120),
  };
  const res = await _origFetch("/api/tenant/settings", {
    method: "PUT",
    headers: getOwnerHeaders({ "Content-Type": "application/json" }),
    body: JSON.stringify(body),
  });
  if (!res.ok) {
    showGlassToast?.("🔐 Auth Required", "Sign in as Owner/Manager to update settings.", "amber");
    return;
  }
  const data = await res.json();
  latestTenantSettings = data.tenant;
  renderTenantSettingsForm(data.tenant);
  renderEditablePolicies(data.policies || []);
  showGlassToast?.("✅ Workspace Saved", `Discount cap Rs ${data.tenant.discount_auto_limit_inr} & Tally settings updated.`, "emerald");
}

function renderTenantUsers(users) {
  const el = document.getElementById("commercialUsersList");
  if (!el) return;
  el.innerHTML = users
    .map(
      (u) => `<div class="flex items-center justify-between text-[11px] px-2.5 py-1.5 rounded-lg bg-white/5 border border-white/10">
        <span class="font-semibold text-white">${escapeHtml(u.name)} <span class="text-slate-400">(${escapeHtml(u.phone)})</span></span>
        <span class="mono text-[10px] font-bold px-2 py-0.5 rounded bg-cyan-500/20 text-cyan-200">${escapeHtml(u.role)}</span>
      </div>`
    )
    .join("");
}

function renderEditablePolicies(policies) {
  const el = document.getElementById("commercialPoliciesList");
  if (!el) return;
  el.innerHTML = policies
    .map(
      (p) => `<div class="rounded-xl p-2.5 bg-white/5 border border-white/10 space-y-1">
        <div class="flex items-center justify-between gap-2">
          <span class="mono text-[11px] font-bold text-amber-300">${escapeHtml(p.id)} • ${escapeHtml(p.title)}</span>
          ${p.auto_limit_inr != null ? `<span class="mono text-[10px] px-2 py-0.5 rounded bg-emerald-500/20 text-emerald-200">Cap: ₹${Number(p.auto_limit_inr).toLocaleString("en-IN")}</span>` : ""}
        </div>
        <p class="text-[11px] text-slate-300 leading-snug">${escapeHtml(p.rule)}</p>
      </div>`
    )
    .join("");
}

function fillSampleCustomerCsv() {
  const el = document.getElementById("csvCustomersInput");
  if (el) {
    el.value = "name,location,route,phone,invoice_id,expected_bags,balance_due,sku_code\nSri Balaji Cement,Begum Bazar Hyderabad,Route-5 (Hyderabad),+91-98480-55112,INV-8891,25,19250,SKU-CEM-50\nMahalaxmi Hardware,Pune Chakan,Route-6 (Pune),+91-98220-44110,INV-8892,15,11625,SKU-ACC-50";
  }
}

async function submitCustomerCsvImport() {
  const csv_text = (document.getElementById("csvCustomersInput")?.value || "").trim();
  if (!csv_text) {
    showGlassToast?.("CSV Empty", "Paste CSV rows or click 'Load Sample CSV' first.", "amber");
    return;
  }
  const res = await _origFetch("/api/onboarding/customers/csv", {
    method: "POST",
    headers: getOwnerHeaders({ "Content-Type": "application/json" }),
    body: JSON.stringify({ csv_text }),
  });
  const data = await res.json().catch(() => ({}));
  if (!res.ok) {
    showGlassToast?.("Import Failed", data.detail || "Check CSV format", "rose");
    return;
  }
  if (data.state && typeof renderErpState === "function") renderErpState(data.state);
  populateUpiCustomerDropdown();
  refreshCommercialHub();
  showGlassToast?.("✅ Shops Imported", `Onboarded ${data.imported_count} shop(s) into live ERP & Active Store selector.`, "emerald");
}

function renderEodReconciliation(eod) {
  const s = eod.summary || {};
  const setTxt = (id, v) => { const el = document.getElementById(id); if (el) el.textContent = v; };
  setTxt("eodCashDeposit", `₹${Number(s.cash_to_deposit_inr || 0).toLocaleString("en-IN")}`);
  setTxt("eodUpiReconciled", `₹${Number(s.upi_reconciled_inr || 0).toLocaleString("en-IN")}`);
  setTxt("eodPendingApprovals", String(s.pending_approvals_count || 0));
  setTxt("eodOutstanding", `₹${Number(s.total_market_outstanding_inr || 0).toLocaleString("en-IN")}`);

  const tbody = document.getElementById("eodDriverTableBody");
  if (!tbody) return;
  const rows = eod.drivers || [];
  tbody.innerHTML = rows.length
    ? rows
        .map(
          (d) => `<tr class="border-b border-white/5 text-[11px]">
            <td class="py-2 pr-2 font-bold text-white">${escapeHtml(d.driver_name)}</td>
            <td class="py-2 pr-2 mono text-slate-200">${d.deliveries} (${d.delivered_bags} ok / ${d.damaged_bags} dmg)</td>
            <td class="py-2 pr-2 mono font-bold text-emerald-300">₹${Number(d.cash_to_deposit_inr || 0).toLocaleString("en-IN")}</td>
            <td class="py-2 pr-2 mono text-amber-200">₹${Number(d.discounts_inr || 0).toLocaleString("en-IN")}</td>
            <td class="py-2"><span class="mono text-[10px] px-2 py-0.5 rounded-full ${d.pending_approvals > 0 ? "bg-amber-500/20 text-amber-200" : "bg-emerald-500/20 text-emerald-200"}">${escapeHtml(d.status)}</span></td>
          </tr>`
        )
        .join("")
    : `<tr><td colspan="5" class="py-3 text-center text-xs text-slate-400">No deliveries logged yet today.</td></tr>`;
}

async function triggerDirectTallyPush() {
  const tally_host_url = document.getElementById("cfgTallyUrl")?.value.trim() || "http://127.0.0.1:9000";
  const statusEl = document.getElementById("tallyPushStatus");
  if (statusEl) statusEl.textContent = `Pushing vouchers to ${tally_host_url}...`;
  const res = await _origFetch("/api/tally/push", {
    method: "POST",
    headers: getOwnerHeaders({ "Content-Type": "application/json" }),
    body: JSON.stringify({ tally_host_url }),
  });
  const data = await res.json().catch(() => ({}));
  if (data.ok) {
    if (statusEl) statusEl.textContent = `✅ Synced ${data.vouchers_sent} vouchers to TallyPrime (${data.target_url})`;
    showGlassToast?.("✅ TallyPrime Synced", `Pushed ${data.vouchers_sent} vouchers live to ${data.target_url}`, "emerald");
  } else {
    if (statusEl) statusEl.textContent = `⚠️ ${data.hint || data.error || "TallyPrime unreachable — use Download Tally XML"}`;
    showGlassToast?.("TallyPrime Offline", data.hint || "Download Tally XML to import manually.", "amber");
  }
}

function downloadFileWithAuth(url, filename) {
  _origFetch(url, { headers: getOwnerHeaders() })
    .then((r) => {
      if (!r.ok) throw new Error("Sign in as Owner/Manager first");
      return r.blob();
    })
    .then((blob) => {
      const a = document.createElement("a");
      a.href = URL.createObjectURL(blob);
      a.download = filename;
      a.click();
      setTimeout(() => URL.revokeObjectURL(a.href), 2000);
    })
    .catch((e) => showGlassToast?.("Download Failed", e.message, "rose"));
}

// --- UPI QR PAYMENT LINK & RECONCILIATION ---
function populateUpiCustomerDropdown() {
  const sel = document.getElementById("upiCustomerSelect");
  const activeSel = document.getElementById("activeStoreSelect");
  const customers = cachedErpState?.customers || [];
  if (sel && customers.length) {
    const prev = sel.value;
    sel.innerHTML = customers
      .map((c) => `<option value="${escapeHtml(c.customer_id)}">${escapeHtml(c.name)} (${escapeHtml(c.pending_invoice_id)} • ₹${Number(c.balance_due || 0).toLocaleString("en-IN")})</option>`)
      .join("");
    if (prev) sel.value = prev;
  }
  // Also sync newly onboarded shops into the Driver Active Store selector!
  if (activeSel && customers.length) {
    const cur = activeSel.value;
    activeSel.innerHTML = customers
      .map((c) => `<option value="${escapeHtml(c.name)}">${escapeHtml(c.name)} (${escapeHtml(c.pending_invoice_id)} • ${escapeHtml(c.location)})</option>`)
      .join("");
    if (cur && [...activeSel.options].some((o) => o.value === cur)) activeSel.value = cur;
  }
}

let lastUpiPaymentId = "";
async function generateUpiPaymentLink() {
  const customer_id = document.getElementById("upiCustomerSelect")?.value;
  const rawAmt = document.getElementById("upiAmountInput")?.value;
  const amount_inr = rawAmt ? Number(rawAmt) : null;
  if (!customer_id) return;

  const res = await _origFetch("/api/payments/upi-link", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ customer_id, amount_inr }),
  });
  const data = await res.json();
  if (!res.ok) {
    showGlassToast?.("UPI Error", data.detail || "Could not create UPI link", "rose");
    return;
  }
  lastUpiPaymentId = data.payment_id;
  const box = document.getElementById("upiLinkResultBox");
  if (box) {
    box.classList.remove("hidden");
    box.innerHTML = `
      <div class="flex items-center justify-between gap-2 text-xs">
        <span class="font-bold text-emerald-300">${escapeHtml(data.payment_id)} • ₹${Number(data.amount_inr).toLocaleString("en-IN")}</span>
        <button type="button" onclick="confirmLastUpiPayment('${escapeHtml(data.payment_id)}')" class="btn-tactile px-2.5 py-1 rounded-lg bg-emerald-500 text-slate-950 font-extrabold text-[11px]">✓ Mark Paid (UTR)</button>
      </div>
      <div class="mono text-[10px] text-cyan-200 break-all mt-1.5 select-all bg-black/40 p-2 rounded-lg border border-white/10">${escapeHtml(data.upi_uri)}</div>
      <div class="text-[10px] text-slate-400 mt-1">Payee VPA: ${escapeHtml(data.upi_vpa)} • Invoice: ${escapeHtml(data.invoice_id)}</div>
    `;
  }
  showGlassToast?.("📲 UPI Link Ready", `Generated ₹${Number(data.amount_inr).toLocaleString("en-IN")} link for ${data.customer_name}`, "emerald");
}

async function confirmLastUpiPayment(paymentId) {
  const res = await _origFetch("/api/payments/upi-confirm", {
    method: "POST",
    headers: getOwnerHeaders({ "Content-Type": "application/json" }),
    body: JSON.stringify({ payment_id: paymentId || lastUpiPaymentId }),
  });
  const data = await res.json().catch(() => ({}));
  if (!res.ok) {
    showGlassToast?.("UPI Confirm Failed", data.detail || "Sign in as Owner first", "rose");
    return;
  }
  if (data.state && typeof renderErpState === "function") renderErpState(data.state);
  refreshCommercialHub();
  showGlassToast?.("✅ UPI Reconciled", `${data.utr_ref} • ₹${Number(data.amount_inr).toLocaleString("en-IN")} settled!`, "emerald");
}

// --- USAGE METERING & AUDIT TRAIL ---
function renderUsageSummary(u) {
  const setTxt = (id, v) => { const el = document.getElementById(id); if (el) el.textContent = v; };
  setTxt("usageMinutesText", `${u.voice_minutes_used} / ${u.monthly_quota_minutes} min`);
  setTxt("usageCostText", `₹${Number(u.estimated_cost_inr || 0).toFixed(2)}`);
  setTxt("usageSessionsText", `${u.total_sessions} calls • ${u.total_turns} turns`);
  const bar = document.getElementById("usageQuotaBar");
  if (bar) bar.style.width = `${Math.max(4, Number(u.quota_pct || 0))}%`;
}

function renderCommercialAuditLogs(aud) {
  const el = document.getElementById("commercialAuditList");
  const badge = document.getElementById("commercialChainBadge");
  if (badge) {
    badge.textContent = aud.chain_verified ? `✓ SHA-256 Verified (${aud.total_count})` : "⚠ Chain Mismatch";
  }
  if (!el) return;
  const rows = aud.entries || [];
  el.innerHTML = rows.length
    ? rows
        .map(
          (r) => `<div class="text-[11px] px-2.5 py-1.5 rounded-lg bg-white/5 border border-white/10 flex items-center justify-between gap-2">
            <div class="min-w-0">
              <span class="mono text-[10px] font-bold text-cyan-300">${escapeHtml(r.action)}</span>
              <span class="text-slate-200 ml-1.5">${escapeHtml(r.summary)}</span>
            </div>
            <span class="mono text-[9px] text-slate-400 shrink-0">${escapeHtml((r.timestamp || "").slice(11, 19))}</span>
          </div>`
        )
        .join("")
    : `<div class="text-xs text-slate-400">No audit entries yet.</div>`;
}

// --- INIT ON PAGE LOAD ---
window.addEventListener("DOMContentLoaded", () => {
  const params = new URLSearchParams(window.location.search);
  const savedProd = localStorage.getItem("deliverex_prod_mode");
  if (params.get("demo") === "1") applyProdDemoMode(false);
  else if (params.get("demo") === "0" || savedProd === "1") applyProdDemoMode(true);
  else applyProdDemoMode(false);

  renderOfflineQueueBadge();
  refreshDriverGps(true);
  startIdleCallGuardrail();
  setTimeout(refreshCommercialHub, 600);
});
