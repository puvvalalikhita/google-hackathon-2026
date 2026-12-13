// ============================================================================
// Raju Bhai Web Parity Module (Full Android v2.4.2 Feature Parity)
// - Live Interactive Shop Map + 1-Tap Google Maps Redirect / Navigate
// - Priya's Add / Edit Delivery Shop Manager (GPS + Live Map Preview + Notes)
// - Priya's Business Use Case & Industry Presets (Synced to Firestore & AI)
// - Ops Chat 2.0: Direct (Priya) vs Private AI split, Snap Shield View-Once &
//   60s Disappear, Playable Voice Notes, PDF/File Uploads & Manager PDF Presets
// - Two-Way In-App VoIP Calling (/api/call/* + /ws/p2p-call/{id}/{role})
// ============================================================================

const WEB_BUSINESS_PRESETS = {
  cement: {
    type: "Wholesale Distribution (Cement & Building Materials)",
    unit: "bags",
    useCase: "Track cement/hardware bag deliveries, spot cash & UPI collections, quarantine torn bags with photo proof, and escalate discounts above limit to Priya Ma'am.",
  },
  fmcg: {
    type: "FMCG & Kirana Wholesale Distributor",
    unit: "cartons",
    useCase: "Track grocery/FMCG carton deliveries across kirana stores, record partial cash/UPI payments, log expired or damaged packs with photo proof, and update party credit.",
  },
  dairy: {
    type: "Dairy & Beverage Route Supply",
    unit: "crates",
    useCase: "Early morning crate delivery and empty crate return tracking, daily cash & UPI settlement, spoilage reporting with photo proof, and strict credit limit alerts.",
  },
  pharma: {
    type: "Pharmaceutical & Medical Supplies Distribution",
    unit: "boxes",
    useCase: "Chemist shop box deliveries, invoice settlement, cold-chain or damaged box alerts with visual proof, and owner approval for any credit extension or special discount.",
  },
  textiles: {
    type: "Wholesale Textiles & Garment Supply",
    unit: "bundles",
    useCase: "Track garment/fabric bundle deliveries to retail shops, record part-payments and pending balances, log defective pieces, and send GST receipts.",
  },
};

let opsChatChannel = "DIRECT"; // DIRECT | AI
let opsSnapMode = "STANDARD"; // STANDARD | VIEW_ONCE | DISAPPEAR_60S
let editingWebShopId = null;
let webShopLat = null;
let webShopLng = null;

// --- 1. WORKER EMBEDDED LIVE GOOGLE MAP + 1-TAP NAVIGATION ---
function getSelectedWorkerCustomer() {
  const name = document.getElementById("activeStoreSelect")?.value || "";
  const list = cachedErpState?.customers || [];
  return list.find((c) => (c.name || "").toLowerCase() === name.toLowerCase()) || list[0] || null;
}

function updateWorkerShopMap() {
  const shop = getSelectedWorkerCustomer();
  const frame = document.getElementById("workerShopMapFrame");
  const meta = document.getElementById("workerShopMeta");
  const badge = document.getElementById("workerShopPinBadge");
  const callBtn = document.getElementById("workerCallShopBtn");
  if (!shop || !frame) return;

  const hasCoords = shop.latitude != null && shop.longitude != null;
  const coordsQs = hasCoords ? `&lat=${encodeURIComponent(shop.latitude)}&lng=${encodeURIComponent(shop.longitude)}` : "";
  const targetUrl = `/api/map-embed?name=${encodeURIComponent(shop.name || "")}&location=${encodeURIComponent(shop.location || "")}${coordsQs}`;
  if (frame.dataset.loadedUrl !== targetUrl) {
    frame.dataset.loadedUrl = targetUrl;
    frame.src = targetUrl;
  }
  if (meta) {
    const ownerPart = shop.owner_contact ? `Owner: ${shop.owner_contact} • ` : "";
    const dueStr = Number(shop.balance_due || 0).toLocaleString("en-IN");
    meta.textContent = `📍 ${shop.location || "Market"} • ${shop.route || "Route-1"} • ${ownerPart}Due ₹${dueStr}`;
  }
  if (badge) {
    badge.textContent = hasCoords ? "📌 Exact Pin" : "📍 Maps";
  }
  if (callBtn) {
    callBtn.classList.toggle("hidden", !shop.phone);
  }
}

function navigateWorkerShop() {
  const shop = getSelectedWorkerCustomer();
  if (!shop) return;
  const dest = shop.latitude != null && shop.longitude != null
    ? `${shop.latitude},${shop.longitude}`
    : encodeURIComponent(`${shop.name || ""}, ${shop.location || ""}`);
  window.open(`https://www.google.com/maps/dir/?api=1&destination=${dest}`, "_blank", "noopener");
}

function openWorkerShopInMaps(shopObj = null) {
  const shop = shopObj || getSelectedWorkerCustomer();
  if (!shop) return;
  let url = (shop.maps_url || "").trim();
  if (!url.startsWith("http")) {
    const q = shop.latitude != null && shop.longitude != null
      ? `${shop.latitude},${shop.longitude}`
      : encodeURIComponent(`${shop.name || ""}, ${shop.location || ""}`);
    url = `https://www.google.com/maps/search/?api=1&query=${q}`;
  }
  window.open(url, "_blank", "noopener");
}

function callWorkerShop() {
  const shop = getSelectedWorkerCustomer();
  if (shop?.phone) window.location.href = `tel:${shop.phone}`;
}

function selectDriverShop(shopName) {
  const sel = document.getElementById("activeStoreSelect");
  if (sel && shopName) {
    sel.value = shopName;
    updateWorkerShopMap();
    document.getElementById("workerShopMapFrame")?.scrollIntoView({ behavior: "smooth", block: "center" });
  }
}

function renderDriverRouteShopsList() {
  const listEl = document.getElementById("driverRouteShopsList");
  const countEl = document.getElementById("driverRouteShopsCount");
  if (!listEl) return;
  const customers = cachedErpState?.customers || [];
  const unitLbl = latestTenantSettings?.unit_label || "bags";
  const activeName = (document.getElementById("activeStoreSelect")?.value || "").toLowerCase();
  if (countEl) countEl.textContent = `${customers.length} shop${customers.length === 1 ? "" : "s"}`;
  if (!customers.length) {
    listEl.innerHTML = `<div class="text-xs text-slate-400">Loading delivery shops...</div>`;
    return;
  }
  listEl.innerHTML = customers
    .map((c) => {
      const isSel = (c.name || "").toLowerCase() === activeName;
      const due = Number(c.balance_due || 0);
      return `<div class="rounded-xl p-2.5 border ${isSel ? "bg-emerald-500/15 border-emerald-400/50" : "bg-white/5 border-white/10"} space-y-1.5">
        <div class="flex items-start justify-between gap-2">
          <div class="min-w-0">
            <div class="text-xs font-extrabold text-white truncate">${escapeHtml(c.name)}</div>
            <div class="text-[10px] text-slate-300 truncate">📍 ${escapeHtml(c.location || "Market")} • ${escapeHtml(c.route || "Route-1")}</div>
          </div>
          <span class="mono text-[11px] font-bold shrink-0 ${due > 0 ? "text-amber-300" : "text-emerald-300"}">${due > 0 ? `₹${due.toLocaleString("en-IN")}` : "SETTLED"}</span>
        </div>
        <div class="flex items-center justify-between gap-1.5 text-[10px] text-slate-300">
          <span>${c.expected_bags || 0} ${escapeHtml(unitLbl)} • ${escapeHtml(c.pending_invoice_id || "")}</span>
          ${c.phone ? `<a href="tel:${escapeHtml(c.phone)}" class="text-emerald-300 font-bold hover:underline">📞 ${escapeHtml(c.phone)}</a>` : ""}
        </div>
        <div class="flex items-center gap-1.5 pt-0.5">
          <button type="button" onclick="selectDriverShop('${escapeHtml(c.name).replace(/'/g, "\\'")}')" class="flex-1 py-1.5 px-2 rounded-lg text-[10px] font-bold ${isSel ? "bg-emerald-500 text-slate-950" : "bg-white/10 text-white border border-white/15"}">${isSel ? "✓ Selected on Map" : "📍 Select Shop"}</button>
          <button type="button" onclick="openWorkerShopInMaps(cachedErpState.customers.find(x=>x.customer_id==='${escapeHtml(c.customer_id)}'))" class="py-1.5 px-2.5 rounded-lg text-[10px] font-bold bg-indigo-500/25 text-indigo-200 border border-indigo-400/40">🧭 Navigate</button>
        </div>
      </div>`;
    })
    .join("");
}

// --- 2. PRIYA'S BUSINESS USE CASE PRESETS ---
function applyBusinessPreset(key) {
  const p = WEB_BUSINESS_PRESETS[key];
  if (!p) return;
  const setV = (id, val) => { const el = document.getElementById(id); if (el) el.value = val; };
  setV("cfgBusinessType", p.type);
  setV("cfgUnitLabel", p.unit);
  setV("cfgBusinessUseCase", p.useCase);
  showGlassToast?.("🏢 Industry Preset Loaded", `${p.type} (Unit: ${p.unit}) — tap Save to sync to AI!`, "cyan");
}

// --- 3. OWNER'S ADD / EDIT SHOP MANAGER WITH EXACT PIN PICKER, GEOCODER & GPS ---
function setWebShopPinnedCoords(lat, lng, note = "") {
  webShopLat = Number(Number(lat).toFixed(6));
  webShopLng = Number(Number(lng).toFixed(6));
  const urlEl = document.getElementById("shopFormMapsUrl");
  if (urlEl) urlEl.value = `https://www.google.com/maps/search/?api=1&query=${webShopLat},${webShopLng}`;
  const pinEl = document.getElementById("shopFormGpsBadge");
  if (pinEl) {
    pinEl.textContent = `📌 Exact Pin: ${webShopLat}, ${webShopLng}${note ? ` (${note})` : " — click/drag map pin to fine-tune"}`;
    pinEl.classList.remove("hidden");
  }
}

function updateOwnerShopMapPreview(forceReload = false) {
  const wrap = document.getElementById("ownerShopMapPreviewWrap");
  const frame = document.getElementById("ownerShopMapFrame");
  const name = (document.getElementById("shopFormName")?.value || "Delivery Shop").trim();
  const loc = (document.getElementById("shopFormLocation")?.value || "").trim();
  if (!wrap || !frame) return;
  wrap.classList.remove("hidden");
  const coordsQs = webShopLat != null && webShopLng != null ? `&lat=${webShopLat}&lng=${webShopLng}` : "";
  const url = `/api/map-embed?pick=1&name=${encodeURIComponent(name)}&location=${encodeURIComponent(loc)}${coordsQs}`;
  if (forceReload || frame.dataset.loadedUrl !== url) {
    frame.dataset.loadedUrl = url;
    frame.src = url;
  }
}

// Listen for exact click / drag pin coordinates from the interactive map iframe
window.addEventListener("message", (ev) => {
  if (ev?.data?.type === "map_pin_picked" && typeof ev.data.lat === "number" && typeof ev.data.lng === "number") {
    setWebShopPinnedCoords(ev.data.lat, ev.data.lng, "Exact map pin");
    showGlassToast?.("📌 Exact Location Pinned", `${webShopLat}, ${webShopLng} — ready to save!`, "emerald");
  }
});

async function findShopLocationOnMap(explicitQuery = null) {
  const mapsInput = (document.getElementById("shopFormMapsUrl")?.value || "").trim();
  const locInput = (document.getElementById("shopFormLocation")?.value || "").trim();
  const nameInput = (document.getElementById("shopFormName")?.value || "").trim();
  const q = (explicitQuery ?? (mapsInput || (locInput ? (nameInput ? `${nameInput}, ${locInput}` : locInput) : nameInput))).trim();
  if (!q) {
    showGlassToast?.("Enter Location", "Type Area/Market Location or paste a Google Maps link first.", "amber");
    return;
  }
  try {
    const res = await fetch(`/api/geocode?q=${encodeURIComponent(q)}`);
    const data = await res.json().catch(() => ({}));
    if (data.ok && data.lat != null && data.lng != null) {
      setWebShopPinnedCoords(data.lat, data.lng, data.source === "nominatim" ? "Geocoded — drag pin if needed" : "Extracted from Maps link");
      updateOwnerShopMapPreview(true);
      showGlassToast?.("📍 Found on Map", `Pinned ${data.lat}, ${data.lng}. Click or drag the red pin to fine-tune!`, "emerald");
      return;
    }
    // Fallback: try just the Area/Market Location alone if Shop Name + Area didn't match OSM
    if (locInput && q !== locInput) {
      const res2 = await fetch(`/api/geocode?q=${encodeURIComponent(locInput)}`);
      const d2 = await res2.json().catch(() => ({}));
      if (d2.ok && d2.lat != null && d2.lng != null) {
        setWebShopPinnedCoords(d2.lat, d2.lng, "Area center — click/drag pin to exact shop");
        updateOwnerShopMapPreview(true);
        showGlassToast?.("📍 Area Found", `Centered on ${locInput}. Click or drag the red pin onto the exact shop!`, "cyan");
        return;
      }
    }
    updateOwnerShopMapPreview(true);
    showGlassToast?.("Drop Pin Manually", "Could not auto-match that text — switch to Satellite on the map and click the exact shop!", "amber");
  } catch {
    updateOwnerShopMapPreview(true);
  }
}

function useCurrentGpsForShop() {
  if (!navigator.geolocation) {
    showGlassToast?.("GPS Unavailable", "Paste a Google Maps link or click the red pin directly on the map.", "amber");
    updateOwnerShopMapPreview(true);
    return;
  }
  showGlassToast?.("📡 Locating...", "Getting best available GPS fix (sampling for 3s)...", "cyan");
  let bestPos = null;
  let finished = false;
  let watchId = null;

  const finalize = () => {
    if (finished) return;
    finished = true;
    if (watchId != null) navigator.geolocation.clearWatch(watchId);
    if (!bestPos) {
      showGlassToast?.("Location Unavailable", "Enable location permission, paste a Google Maps link, or click the map directly.", "amber");
      updateOwnerShopMapPreview(true);
      return;
    }
    const acc = Math.round(bestPos.coords.accuracy || 0);
    const isCoarseLaptop = acc > 150;
    setWebShopPinnedCoords(
      bestPos.coords.latitude,
      bestPos.coords.longitude,
      isCoarseLaptop ? `±${acc}m Wi-Fi/IP — drag pin on map for exact shop` : `±${acc}m GPS`
    );
    updateOwnerShopMapPreview(true);
    if (isCoarseLaptop) {
      showGlassToast?.(
        `📍 Laptop Wi-Fi Estimate (±${acc}m)`,
        "Laptops lack a GPS chip — click or drag the red pin on the map (or paste a Google Maps link) for the exact shop!",
        "amber"
      );
    } else {
      showGlassToast?.("📌 Exact GPS Pinned", `${webShopLat}, ${webShopLng} (±${acc}m) ready to save!`, "emerald");
    }
  };

  const timer = setTimeout(finalize, 3500);
  watchId = navigator.geolocation.watchPosition(
    (pos) => {
      if (!bestPos || (pos.coords.accuracy || 99999) < (bestPos.coords.accuracy || 99999)) {
        bestPos = pos;
      }
      // Stop immediately once we get a true high-accuracy GPS fix (<= 35m)
      if ((pos.coords.accuracy || 99999) <= 35) {
        clearTimeout(timer);
        finalize();
      }
    },
    (err) => {
      if (!bestPos) {
        clearTimeout(timer);
        finished = true;
        if (watchId != null) navigator.geolocation.clearWatch(watchId);
        showGlassToast?.("Location Blocked", `${err.message || "Permission denied"} — paste a Google Maps link or click on the map below!`, "amber");
        updateOwnerShopMapPreview(true);
      }
    },
    { enableHighAccuracy: true, maximumAge: 0, timeout: 8000 }
  );
}

function resetWebShopForm() {
  editingWebShopId = null;
  webShopLat = null;
  webShopLng = null;
  ["shopFormName", "shopFormOwner", "shopFormPhone", "shopFormLocation", "shopFormNotes", "shopFormMapsUrl"].forEach((id) => {
    const el = document.getElementById(id);
    if (el) el.value = "";
  });
  const setV = (id, v) => { const el = document.getElementById(id); if (el) el.value = v; };
  setV("shopFormRoute", "Route-1");
  setV("shopFormBags", "20");
  setV("shopFormBalance", "10000");
  setV("shopFormCredit", "50000");
  document.getElementById("shopFormGpsBadge")?.classList.add("hidden");
  updateOwnerShopMapPreview(true);
  const title = document.getElementById("shopFormTitle");
  if (title) title.textContent = "Add New Delivery Shop (Syncs to AI & Maps)";
  const btn = document.getElementById("shopFormSubmitBtn");
  if (btn) btn.textContent = "+ Save Shop & Sync to AI & Maps";
}

function editShopInWebForm(customerId) {
  const c = (cachedErpState?.customers || []).find((x) => x.customer_id === customerId);
  if (!c) return;
  editingWebShopId = c.customer_id;
  webShopLat = c.latitude ?? null;
  webShopLng = c.longitude ?? null;
  const setV = (id, v) => { const el = document.getElementById(id); if (el) el.value = v ?? ""; };
  setV("shopFormName", c.name);
  setV("shopFormOwner", c.owner_contact || "");
  setV("shopFormPhone", c.phone || "");
  setV("shopFormLocation", c.location || "");
  setV("shopFormRoute", c.route || "Route-1");
  setV("shopFormBags", c.expected_bags ?? 20);
  setV("shopFormBalance", c.balance_due ?? 0);
  setV("shopFormCredit", c.credit_limit ?? 50000);
  setV("shopFormNotes", c.products_notes || "");
  setV("shopFormMapsUrl", c.maps_url || "");
  const pinEl = document.getElementById("shopFormGpsBadge");
  if (pinEl) {
    if (webShopLat != null && webShopLng != null) {
      pinEl.textContent = `📌 GPS Pinned: ${webShopLat}, ${webShopLng}`;
      pinEl.classList.remove("hidden");
    } else {
      pinEl.classList.add("hidden");
    }
  }
  const title = document.getElementById("shopFormTitle");
  if (title) title.textContent = `Edit Shop: ${c.name}`;
  const btn = document.getElementById("shopFormSubmitBtn");
  if (btn) btn.textContent = "✓ Update Shop & Sync to AI & Maps";
  updateOwnerShopMapPreview();
  document.getElementById("shopFormName")?.scrollIntoView({ behavior: "smooth", block: "center" });
}

async function saveShopFromWebForm(event) {
  if (event) event.preventDefault();
  const name = (document.getElementById("shopFormName")?.value || "").trim();
  if (!name) {
    showGlassToast?.("Shop Name Required", "Enter a shop name like Aravind Stores.", "amber");
    return;
  }
  const payload = {
    customer_id: editingWebShopId || null,
    name,
    owner_contact: (document.getElementById("shopFormOwner")?.value || "").trim(),
    phone: (document.getElementById("shopFormPhone")?.value || "").trim() || "+91-98000-00000",
    location: (document.getElementById("shopFormLocation")?.value || "").trim() || "Wholesale Market",
    route: (document.getElementById("shopFormRoute")?.value || "").trim() || "Route-1",
    expected_bags: Number(document.getElementById("shopFormBags")?.value || 20),
    invoice_amount: Number(document.getElementById("shopFormBalance")?.value || 10000),
    balance_due: Number(document.getElementById("shopFormBalance")?.value || 10000),
    credit_limit: Number(document.getElementById("shopFormCredit")?.value || 50000),
    products_notes: (document.getElementById("shopFormNotes")?.value || "").trim(),
    latitude: webShopLat,
    longitude: webShopLng,
    maps_url: (document.getElementById("shopFormMapsUrl")?.value || "").trim(),
  };
  const res = await fetch("/api/onboarding/customers", {
    method: "POST",
    headers: getOwnerHeaders({ "Content-Type": "application/json" }),
    body: JSON.stringify(payload),
  });
  const data = await res.json().catch(() => ({}));
  if (!res.ok) {
    if (res.status === 401) openOwnerPinModal?.();
    showGlassToast?.("Save Shop Failed", data.detail || "Sign in as Owner/Manager (PIN 4242) first.", "rose");
    return;
  }
  if (data.state && typeof renderErpState === "function") renderErpState(data.state);
  populateUpiCustomerDropdown?.();
  renderOwnerShopCards();
  updateWorkerShopMap();
  const wasEdit = Boolean(editingWebShopId);
  resetWebShopForm();
  showGlassToast?.(
    wasEdit ? "✅ Shop Updated" : "✅ Shop Added",
    `'${name}' synced live to AI, Google Maps & Worker's Delivery Shop dropdown!`,
    "emerald"
  );
}

function renderOwnerShopCards() {
  const el = document.getElementById("commercialShopsList");
  if (!el) return;
  const customers = cachedErpState?.customers || [];
  const unitLbl = latestTenantSettings?.unit_label || "bags";
  el.innerHTML = customers.length
    ? customers
        .map(
          (c) => `<div class="rounded-2xl p-3 bg-white/5 border border-white/10 space-y-1.5">
            <div class="flex items-start justify-between gap-2">
              <div class="min-w-0">
                <div class="text-xs font-extrabold text-white truncate">${escapeHtml(c.name)}</div>
                <div class="text-[11px] text-slate-300 truncate">${c.owner_contact ? `${escapeHtml(c.owner_contact)} • ` : ""}${escapeHtml(c.location)} • ${escapeHtml(c.route)}</div>
              </div>
              <div class="flex items-center gap-1 shrink-0">
                <button type="button" onclick="openWorkerShopInMaps(cachedErpState.customers.find(x=>x.customer_id==='${escapeHtml(c.customer_id)}'))" class="px-2 py-1 rounded-lg text-[10px] font-bold bg-emerald-500/20 text-emerald-200 border border-emerald-400/35">🗺️ Map</button>
                <button type="button" onclick="editShopInWebForm('${escapeHtml(c.customer_id)}')" class="px-2 py-1 rounded-lg text-[10px] font-bold bg-cyan-500/20 text-cyan-200 border border-cyan-400/35">Edit</button>
              </div>
            </div>
            <div class="flex flex-wrap items-center justify-between gap-2 text-[11px]">
              <span class="mono font-bold ${Number(c.balance_due || 0) > 0 ? "text-rose-300" : "text-emerald-300"}">Due: ₹${Number(c.balance_due || 0).toLocaleString("en-IN")}</span>
              <span class="text-slate-300">${c.expected_bags || 0} ${escapeHtml(unitLbl)} • Limit ₹${Number(c.credit_limit || 50000).toLocaleString("en-IN")}</span>
            </div>
            ${c.phone ? `<div class="text-[10px] text-slate-400">📞 ${escapeHtml(c.phone)} • Invoice ${escapeHtml(c.pending_invoice_id || "")} ${c.latitude != null ? "• 📌 GPS Pinned" : ""}</div>` : ""}
            ${c.products_notes ? `<div class="text-[11px] text-slate-200 bg-black/25 rounded-lg px-2.5 py-1.5 border border-white/10">📝 ${escapeHtml(c.products_notes)}</div>` : ""}
          </div>`
        )
        .join("")
    : `<div class="text-xs text-slate-400">No shops yet — add your first delivery shop above.</div>`;
}

// --- 4. OPS CHAT 2.0: DIRECT vs PRIVATE AI, SNAP SHIELD, PLAYABLE AUDIO & PDFs ---
function setOpsChatChannel(ch) {
  opsChatChannel = ch === "AI" ? "AI" : "DIRECT";
  const dBtn = document.getElementById("chatTabDirect");
  const aBtn = document.getElementById("chatTabAi");
  const inp = document.getElementById("waChatInput");
  if (dBtn && aBtn) {
    dBtn.className = opsChatChannel === "DIRECT"
      ? "flex-1 py-1.5 px-2 rounded-lg text-[11px] font-bold bg-emerald-500/25 text-emerald-200 border border-emerald-400/40"
      : "flex-1 py-1.5 px-2 rounded-lg text-[11px] font-semibold text-slate-300 hover:bg-white/5";
    aBtn.className = opsChatChannel === "AI"
      ? "flex-1 py-1.5 px-2 rounded-lg text-[11px] font-bold bg-cyan-500/25 text-cyan-200 border border-cyan-400/40"
      : "flex-1 py-1.5 px-2 rounded-lg text-[11px] font-semibold text-slate-300 hover:bg-white/5";
  }
  if (inp) {
    inp.placeholder = opsChatChannel === "DIRECT"
      ? "Direct message to Priya Ma'am / Worker..."
      : "Ask AI privately (balance, delivery, SOP)...";
  }
  if (cachedErpState?.whatsapp_messages) renderWhatsAppMessages(cachedErpState.whatsapp_messages);
}

function getOwnerDisplayName() {
  const fromInput = document.getElementById("cfgOwnerName")?.value?.trim();
  const fromTenant = (latestTenantSettings?.owner_name || "").trim();
  return fromTenant || fromInput || "Priya Sharma";
}

function applyOwnerNameAcrossWeb(name) {
  const owner = (name || getOwnerDisplayName()).trim() || "Priya Sharma";
  const setText = (id, text) => { const el = document.getElementById(id); if (el) el.textContent = text; };
  setText("ownerHitlTitle", `👩‍💼 ${owner} • Manager HITL`);
  setText("ownerProfileTitle", `${owner} • Owner`);
  setText("ownerAuthModalTitle", `🔐 Owner / Manager Auth (${owner})`);
  const dBtn = document.getElementById("chatTabDirect") || document.getElementById("opsTabDirect");
  if (dBtn) dBtn.textContent = `👤 ${owner} (Direct)`;
  const inp = document.getElementById("waChatInput");
  if (inp && opsChatChannel === "DIRECT") {
    inp.placeholder = `Direct message to ${owner} / Worker...`;
  }
  if (typeof updateOwnerAuthUi === "function") updateOwnerAuthUi();
}

function cycleSnapSecurityMode() {
  const order = ["STANDARD", "VIEW_ONCE", "DISAPPEAR_60S"];
  opsSnapMode = order[(order.indexOf(opsSnapMode) + 1) % order.length];
  const btn = document.getElementById("snapModeBtn");
  if (btn) {
    btn.textContent = opsSnapMode === "VIEW_ONCE" ? "👻 View Once" : opsSnapMode === "DISAPPEAR_60S" ? "⏱️ 60s Disappear" : "🔒 Standard";
  }
}

async function consumeViewOnceMessage(msgId) {
  const viewer = activeWorkspaceRole === "DRIVER"
    ? (document.getElementById("workerNameInput")?.value || "Worker")
    : getOwnerDisplayName();
  const res = await fetch(`/api/chat/messages/${encodeURIComponent(msgId)}/consume?viewer=${encodeURIComponent(viewer)}`, {
    method: "POST",
  });
  if (res.ok) {
    const d = await res.json();
    if (d.state && typeof renderErpState === "function") renderErpState(d.state);
    showGlassToast?.("👻 Opened & Vanished", "Snap Shield wiped this View-Once message.", "amber");
  }
}

async function sendDirectChatFromWeb(text, fileObj = null, audioBlob = null) {
  const fd = new FormData();
  const isMgr = activeWorkspaceRole === "OWNER" || activeWorkspaceRole === "MANAGER";
  const workerName = (document.getElementById("workerNameInput")?.value || "Raju Kumar").trim() || "Raju Kumar";
  const ownerName = getOwnerDisplayName();
  fd.append("sender_role", isMgr ? "MANAGER" : "DRIVER");
  fd.append("sender_name", isMgr ? `${ownerName} (Owner)` : workerName);
  if (text) fd.append("text", text);
  if (opsSnapMode === "VIEW_ONCE") fd.append("view_once", "true");
  if (opsSnapMode === "DISAPPEAR_60S") fd.append("disappear_sec", "60");
  if (audioBlob) fd.append("audio", audioBlob, "voice_note.webm");
  if (fileObj) fd.append("document", fileObj, fileObj.name || "attachment");

  const res = await fetch("/api/chat/direct-send", {
    method: "POST",
    headers: getOwnerHeaders(),
    body: fd,
  });
  const data = await res.json().catch(() => ({}));
  if (!res.ok) {
    showGlassToast?.("Send Failed", data.detail || "Could not send direct message", "rose");
    return;
  }
  if (data.state && typeof renderErpState === "function") renderErpState(data.state);
}

async function sendManagerPresetFromWeb(preset) {
  const fd = new FormData();
  fd.append("preset", preset);
  fd.append("sender_name", `${getOwnerDisplayName()} (Owner)`);
  if (opsSnapMode === "VIEW_ONCE") fd.append("view_once", "true");
  if (opsSnapMode === "DISAPPEAR_60S") fd.append("disappear_sec", "60");
  const res = await fetch("/api/chat/manager-send", {
    method: "POST",
    headers: getOwnerHeaders(),
    body: fd,
  });
  const data = await res.json().catch(() => ({}));
  if (!res.ok) {
    if (res.status === 401) openOwnerPinModal?.();
    showGlassToast?.("Preset Failed", data.detail || "Sign in as Owner/Manager (4242) first.", "rose");
    return;
  }
  if (data.state && typeof renderErpState === "function") renderErpState(data.state);
  showGlassToast?.("📄 Sent to Direct Chat", preset === "ledger_pdf" ? "Account Ledger Statement PDF sent!" : "Official GST Bill PDF sent!", "emerald");
}

function handleWaFileSelected(event) {
  const file = event?.target?.files?.[0];
  if (!file) return;
  sendDirectChatFromWeb(`📎 ${file.name}`, file, null);
  event.target.value = "";
}

// --- 5. TWO-WAY IN-APP VOIP CALLING (WHATSAPP STYLE + LOW-LATENCY BINARY + WAKE LOCK) ---
let webVoipCallId = null;
let webVoipWs = null;
let webVoipMicCtx = null;
let webVoipStream = null;
let webVoipPlayCtx = null;
let webVoipNextPlay = 0;
let webVoipTimer = null;
let webVoipSec = 0;
let webVoipMuted = false;
let webVoipWakeLock = null;

async function acquireWebCallWakeLock() {
  try {
    if ("wakeLock" in navigator && !webVoipWakeLock) {
      webVoipWakeLock = await navigator.wakeLock.request("screen");
    }
  } catch {}
}

function releaseWebCallWakeLock() {
  try { webVoipWakeLock?.release(); } catch {}
  webVoipWakeLock = null;
}

function toggleWebVoipMute() {
  webVoipMuted = !webVoipMuted;
  const btn = document.getElementById("voipMuteBtn");
  if (btn) {
    btn.textContent = webVoipMuted ? "🔇 Unmute" : "🎙️ Mute";
    btn.className = webVoipMuted
      ? "btn-tactile flex-1 py-2.5 rounded-2xl bg-amber-500/25 border border-amber-400/50 text-amber-200 font-bold text-xs"
      : "btn-tactile flex-1 py-2.5 rounded-2xl bg-white/10 border border-white/20 text-white font-bold text-xs";
  }
  if (webVoipWs && webVoipWs.readyState === 1) {
    try { webVoipWs.send(JSON.stringify({ type: "mute_state", muted: webVoipMuted })); } catch {}
  }
}

function getWebVoipRole() {
  return activeWorkspaceRole === "DRIVER" ? "DRIVER" : "MANAGER";
}

function showVoipModal(title, statusText, showAccept = false) {
  const m = document.getElementById("voipCallModal");
  if (!m) return;
  m.classList.remove("hidden");
  document.getElementById("voipPeerTitle").textContent = title;
  document.getElementById("voipStatusText").textContent = statusText;
  document.getElementById("voipAcceptBtn")?.classList.toggle("hidden", !showAccept);
  document.getElementById("voipMuteBtn")?.classList.toggle("hidden", showAccept);
}

function hideVoipModal() {
  document.getElementById("voipCallModal")?.classList.add("hidden");
}

async function initiateWebVoipCall() {
  const myRole = getWebVoipRole();
  const calleeRole = myRole === "MANAGER" ? "DRIVER" : "MANAGER";
  const workerName = (document.getElementById("workerNameInput")?.value || "Raju Kumar").trim() || "Raju Kumar";
  const ownerName = getOwnerDisplayName();
  const callerName = myRole === "MANAGER" ? `${ownerName} (Owner)` : workerName;
  const calleeName = myRole === "MANAGER" ? workerName : `${ownerName} (Owner)`;
  const res = await fetch("/api/call/initiate", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({
      caller_role: myRole,
      caller_name: callerName,
      callee_role: calleeRole,
      callee_name: calleeName,
    }),
  });
  const data = await res.json().catch(() => ({}));
  if (!res.ok || !data.call?.call_id) {
    showGlassToast?.("Call Failed", data.detail || "Could not start VoIP call", "rose");
    return;
  }
  webVoipCallId = data.call.call_id;
  showVoipModal(calleeName, "📞 Ringing inside Raju Bhai...", false);
  connectWebVoipWs(webVoipCallId, myRole);
}

async function acceptWebVoipCall() {
  if (!webVoipCallId) return;
  const myRole = getWebVoipRole();
  const acceptor = myRole === "MANAGER" ? getOwnerDisplayName() : (document.getElementById("workerNameInput")?.value || "Raju Kumar");
  await fetch(`/api/call/${encodeURIComponent(webVoipCallId)}/accept`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ acceptor_name: acceptor }),
  });
  document.getElementById("voipAcceptBtn")?.classList.add("hidden");
  document.getElementById("voipStatusText").textContent = "🟢 Connected • Live Audio";
  connectWebVoipWs(webVoipCallId, myRole);
}

async function endWebVoipCall() {
  const cid = webVoipCallId;
  cleanupWebVoipLocal();
  if (cid) {
    await fetch(`/api/call/${encodeURIComponent(cid)}/end`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ ended_by: getWebVoipRole(), reason: "ended" }),
    }).catch(() => {});
  }
}

function cleanupWebVoipLocal() {
  webVoipCallId = null;
  webVoipMuted = false;
  releaseWebCallWakeLock();
  clearInterval(webVoipTimer);
  webVoipTimer = null;
  webVoipSec = 0;
  try { webVoipWs?.close(); } catch {}
  webVoipWs = null;
  try { webVoipStream?.getTracks().forEach((t) => t.stop()); } catch {}
  webVoipStream = null;
  try { webVoipMicCtx?.close(); } catch {}
  webVoipMicCtx = null;
  document.getElementById("voipLinkBadge")?.classList.add("hidden");
  document.getElementById("voipMuteBtn")?.classList.add("hidden");
  hideVoipModal();
}

const MULAW_BIAS = 0x84;
const MULAW_CLIP = 32635;
const MULAW_DECODE = new Float32Array(256);
for (let i = 0; i < 256; i++) {
  const mu = ~i & 0xff;
  const sign = mu & 0x80;
  const exp = (mu >> 4) & 0x07;
  const man = mu & 0x0f;
  let sample = (((man << 3) + MULAW_BIAS) << exp) - MULAW_BIAS;
  if (sign) sample = -sample;
  MULAW_DECODE[i] = sample / 32768.0;
}

function linearToMulawByte(s) {
  let sign = 0;
  if (s < 0) {
    sign = 0x80;
    s = -s;
  }
  if (s > MULAW_CLIP) s = MULAW_CLIP;
  s += MULAW_BIAS;
  let exp = 7;
  for (let mask = 0x4000; exp > 0 && (s & mask) === 0; exp--, mask >>= 1) {}
  const man = (s >> (exp + 3)) & 0x0f;
  return ~(sign | (exp << 4) | man) & 0xff;
}

function playWebVoipFloatSamples(floatSamples) {
  if (!webVoipPlayCtx || !floatSamples.length) return;
  if (webVoipPlayCtx.state === "suspended") webVoipPlayCtx.resume().catch(() => {});
  const buf = webVoipPlayCtx.createBuffer(1, floatSamples.length, 16000);
  buf.getChannelData(0).set(floatSamples);
  const src = webVoipPlayCtx.createBufferSource();
  src.buffer = buf;
  src.connect(webVoipPlayCtx.destination);
  const now = webVoipPlayCtx.currentTime;
  // Clamp jitter buffer drift to <= 140ms so audio stays snappy & real-time
  if (webVoipNextPlay < now || webVoipNextPlay > now + 0.14) {
    webVoipNextPlay = now + 0.02;
  }
  src.start(webVoipNextPlay);
  webVoipNextPlay += buf.duration;
}

async function connectWebVoipWs(callId, role) {
  if (webVoipWs) return;
  const proto = location.protocol === "https:" ? "wss:" : "ws:";
  webVoipWs = new WebSocket(`${proto}//${location.host}/ws/p2p-call/${encodeURIComponent(callId)}/${encodeURIComponent(role)}`);
  webVoipWs.binaryType = "arraybuffer";
  webVoipPlayCtx = webVoipPlayCtx || new (window.AudioContext || window.webkitAudioContext)({ sampleRate: 16000 });
  webVoipNextPlay = webVoipPlayCtx.currentTime;

  webVoipWs.onopen = async () => {
    acquireWebCallWakeLock();
    try {
      webVoipStream = await navigator.mediaDevices.getUserMedia({ audio: { echoCancellation: true, noiseSuppression: true, autoGainControl: true } });
      webVoipMicCtx = new (window.AudioContext || window.webkitAudioContext)({ sampleRate: 16000 });
      const src = webVoipMicCtx.createMediaStreamSource(webVoipStream);
      const proc = webVoipMicCtx.createScriptProcessor(512, 1, 1); // 32ms low-latency frames
      proc.onaudioprocess = (ev) => {
        if (webVoipMuted || !webVoipWs || webVoipWs.readyState !== 1) return;
        if (webVoipWs.bufferedAmount > 16384) return; // drop stale frames instead of building lag
        const input = ev.inputBuffer.getChannelData(0);
        const frame = new Uint8Array(input.length + 1);
        frame[0] = 0x02; // 16kHz G.711 u-law binary header
        for (let i = 0; i < input.length; i++) {
          const clamped = Math.max(-1, Math.min(1, input[i]));
          const pcm = clamped < 0 ? Math.round(clamped * 32768) : Math.round(clamped * 32767);
          frame[i + 1] = linearToMulawByte(pcm);
        }
        webVoipWs.send(frame.buffer);
      };
      src.connect(proc);
      proc.connect(webVoipMicCtx.destination);
    } catch {}
  };

  webVoipWs.onmessage = (evt) => {
    try {
      if (evt.data instanceof ArrayBuffer) {
        const bytes = new Uint8Array(evt.data);
        if (bytes.length < 2) return;
        if (bytes[0] === 0x02) {
          const out = new Float32Array(bytes.length - 1);
          for (let i = 1; i < bytes.length; i++) out[i - 1] = MULAW_DECODE[bytes[i]];
          playWebVoipFloatSamples(out);
        } else if (bytes[0] === 0x01) {
          const pcm16 = new Int16Array(evt.data, 1);
          const out = new Float32Array(pcm16.length);
          for (let i = 0; i < pcm16.length; i++) out[i] = pcm16[i] / 32768.0;
          playWebVoipFloatSamples(out);
        }
        return;
      }
      const msg = JSON.parse(evt.data);
      if (msg.type === "peer_joined" || msg.type === "call_accepted" || msg.type === "call_connected") {
        document.getElementById("voipAcceptBtn")?.classList.add("hidden");
        document.getElementById("voipMuteBtn")?.classList.remove("hidden");
        document.getElementById("voipLinkBadge")?.classList.remove("hidden");
        document.getElementById("voipStatusText").textContent = "🟢 Connected • 00:00";
        clearInterval(webVoipTimer);
        webVoipSec = 0;
        webVoipTimer = setInterval(() => {
          webVoipSec += 1;
          const mm = String(Math.floor(webVoipSec / 60)).padStart(2, "0");
          const ss = String(webVoipSec % 60).padStart(2, "0");
          const st = document.getElementById("voipStatusText");
          if (st) st.textContent = `🟢 Connected • ${mm}:${ss}`;
        }, 1000);
      } else if (msg.type === "call_ended") {
        cleanupWebVoipLocal();
      } else if ((msg.type === "audio_chunk" || msg.type === "audio") && msg.data && webVoipPlayCtx) {
        const raw = atob(msg.data);
        const bytes = new Uint8Array(raw.length);
        for (let i = 0; i < raw.length; i++) bytes[i] = raw.charCodeAt(i);
        const pcm16 = new Int16Array(bytes.buffer);
        const out = new Float32Array(pcm16.length);
        for (let i = 0; i < pcm16.length; i++) out[i] = pcm16[i] / 32768.0;
        playWebVoipFloatSamples(out);
      }
    } catch {}
  };
  webVoipWs.onclose = () => {
    if (webVoipCallId) cleanupWebVoipLocal();
  };
}

setInterval(async () => {
  if (webVoipCallId) return;
  try {
    const r = await fetch("/api/call/active");
    if (!r.ok) return;
    const d = await r.json();
    const call = d.active_call || d.call;
    if (call && call.status === "RINGING") {
      const myRole = getWebVoipRole();
      if ((call.caller_role || "").toUpperCase() !== myRole) {
        webVoipCallId = call.call_id;
        showVoipModal(call.caller_name || "Incoming Call", "📲 Incoming In-App Voice Call...", true);
      }
    }
  } catch {}
}, 2500);

// --- 6. HOOK EXISTING RENDERERS FOR SEAMLESS SYNC ---
window.addEventListener("DOMContentLoaded", () => {
  // Override tenant form loader & saver to include business_type, unit_label, business_use_case
  const _origRenderTenant = window.renderTenantSettingsForm;
  window.renderTenantSettingsForm = function (t) {
    if (_origRenderTenant) _origRenderTenant(t);
    const setV = (id, v) => { const el = document.getElementById(id); if (el && v != null) el.value = String(v); };
    setV("cfgOwnerName", t.owner_name || "Priya Sharma");
    setV("cfgBusinessType", t.business_type || "Wholesale Distribution (Cement & Building Materials)");
    setV("cfgUnitLabel", t.unit_label || "bags");
    setV("cfgBusinessUseCase", t.business_use_case || "");
    applyOwnerNameAcrossWeb(t.owner_name);
    renderOwnerShopCards();
  };

  window.saveTenantSettingsForm = async function (e) {
    if (e) e.preventDefault();
    const body = {
      owner_name: document.getElementById("cfgOwnerName")?.value.trim(),
      company_name: document.getElementById("cfgCompanyName")?.value.trim(),
      gstin: document.getElementById("cfgGstin")?.value.trim(),
      upi_vpa: document.getElementById("cfgUpiVpa")?.value.trim(),
      discount_auto_limit_inr: Number(document.getElementById("cfgDiscountLimit")?.value || 200),
      tally_host_url: document.getElementById("cfgTallyUrl")?.value.trim(),
      voice_idle_timeout_sec: Number(document.getElementById("cfgIdleTimeout")?.value || 120),
      business_type: document.getElementById("cfgBusinessType")?.value.trim(),
      unit_label: document.getElementById("cfgUnitLabel")?.value.trim() || "bags",
      business_use_case: document.getElementById("cfgBusinessUseCase")?.value.trim(),
    };
    const res = await fetch("/api/tenant/settings", {
      method: "PUT",
      headers: getOwnerHeaders({ "Content-Type": "application/json" }),
      body: JSON.stringify(body),
    });
    if (!res.ok) {
      if (res.status === 401) openOwnerPinModal?.();
      showGlassToast?.("🔐 Auth Required", "Sign in as Owner/Manager (PIN 4242) to save settings.", "amber");
      return;
    }
    const data = await res.json();
    latestTenantSettings = data.tenant;
    window.renderTenantSettingsForm(data.tenant);
    if (typeof renderEditablePolicies === "function") renderEditablePolicies(data.policies || []);
    showGlassToast?.("✅ Business Profile Synced", `${data.tenant.owner_name || "Owner"} • ${data.tenant.company_name} synced live to AI!`, "emerald");
  };

  // Hook renderErpState so Worker Map + Driver Shops List + Owner Shop Cards always stay synced
  const _origRenderErp = window.renderErpState;
  window.renderErpState = function (state) {
    if (_origRenderErp) _origRenderErp(state);
    populateUpiCustomerDropdown?.();
    updateWorkerShopMap();
    renderDriverRouteShopsList();
    renderOwnerShopCards();
  };

  // Hook WhatsApp send & render to support Direct vs Private AI, Snap Shield, Playable Audio & PDFs
  const _origUploadWa = window.uploadWhatsAppVoiceNote;
  window.uploadWhatsAppVoiceNote = async function (audioBlob, textFallback, imageDataUrl = null) {
    if (opsChatChannel === "DIRECT" && !imageDataUrl) {
      await sendDirectChatFromWeb(textFallback || "", null, audioBlob);
      return;
    }
    if (_origUploadWa) return _origUploadWa(audioBlob, textFallback, imageDataUrl);
  };

  window.renderWhatsAppMessages = function (messages) {
    const feed = document.getElementById("waChatFeed");
    if (!feed) return;
    const all = Array.isArray(messages) ? messages : [];
    const filtered = all.filter((m) => {
      const scope = (m.metadata?.channel_scope || "").toLowerCase();
      if (opsChatChannel === "DIRECT") {
        if (scope === "ai_helper") return false;
        return scope === "direct" || m.sender === "manager" || m.msg_type === "receipt" || m.msg_type === "audio" || m.msg_type === "document";
      }
      return scope !== "direct" && m.sender !== "manager";
    });
    feed.innerHTML = "";
    if (!filtered.length) {
      feed.innerHTML = `<div class="text-center text-xs text-slate-400 py-8">${
        opsChatChannel === "DIRECT"
          ? `Direct chat between Worker & ${escapeHtml(getOwnerDisplayName())}. Send voice notes, PDFs, or tap 📞 Call!`
          : "Private AI Helper (only visible to Worker). Ask balances or log deliveries privately!"
      }</div>`;
      return;
    }
    filtered.forEach((m) => {
      const meta = m.metadata || {};
      const timeStr = typeof formatWaTime === "function" ? formatWaTime(m.created_at) : "";
      const isDriver = m.sender === "driver";
      const isMgr = m.sender === "manager";
      const isViewOnce = Boolean(meta.view_once) && !meta.expired;
      const div = document.createElement("div");
      div.className = isDriver
        ? "wa-bubble-driver ml-auto subtile-4d bg-emerald-600/35 border-emerald-400/40 text-white text-xs p-2.5 rounded-2xl rounded-tr-none max-w-[88%] space-y-1.5"
        : "wa-bubble-incoming subtile-4d text-slate-100 text-xs p-2.5 rounded-2xl rounded-tl-none max-w-[92%] border-white/15 space-y-1.5";

      let contentHtml = "";
      if (isViewOnce) {
        contentHtml = `<button type="button" onclick="consumeViewOnceMessage('${escapeHtml(m.msg_id)}')" class="w-full text-left px-3 py-2 rounded-xl bg-amber-500/20 border border-amber-400/45 text-amber-200 font-bold text-xs">👻 Tap to Open (View Once • Snap Shield)</button>`;
      } else {
        let mediaHtml = "";
        if (m.msg_type === "image" && m.media_data_url) {
          mediaHtml = `<img src="${m.media_data_url}" onclick="openProofLightbox?.(this.src)" class="w-full max-h-36 object-cover rounded-xl border border-white/20 cursor-zoom-in" />`;
        } else if (m.msg_type === "audio" && m.media_data_url) {
          mediaHtml = `<audio controls preload="metadata" src="${m.media_data_url}" class="w-full h-9 rounded-lg"></audio>`;
        } else if (m.msg_type === "document" && m.media_data_url) {
          const fname = meta.file_name || "Document.pdf";
          mediaHtml = `<a href="${m.media_data_url}" target="_blank" rel="noopener" class="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-indigo-500/25 border border-indigo-400/40 text-indigo-200 font-bold text-[11px]">📄 Open ${escapeHtml(fname)}</a>`;
        }
        contentHtml = `${mediaHtml}<div class="whitespace-pre-wrap leading-relaxed">${escapeHtml(m.body)}</div>`;
      }

      const senderLabel = isDriver
        ? (m.driver_name || "Worker")
        : isMgr
        ? (meta.sender_label || `👩‍💼 ${getOwnerDisplayName()} (Owner)`)
        : (meta.sender_label || "Raju Bhai AI");
      div.innerHTML = `
        <div class="flex items-center justify-between gap-2 text-[10px]">
          <span class="font-bold ${isMgr ? "text-amber-300" : isDriver ? "text-emerald-200" : "text-cyan-300"}">${escapeHtml(senderLabel)}</span>
          <span class="mono text-[9px] text-slate-400">${timeStr}</span>
        </div>
        ${contentHtml}
      `;
      feed.appendChild(div);
    });
    feed.scrollTop = feed.scrollHeight;
  };

  document.getElementById("activeStoreSelect")?.addEventListener("change", () => {
    updateWorkerShopMap();
    renderDriverRouteShopsList();
  });
  document.getElementById("shopFormMapsUrl")?.addEventListener("change", () => {
    const val = (document.getElementById("shopFormMapsUrl")?.value || "").trim();
    if (val) findShopLocationOnMap(val);
  });
  let _locPreviewTimer = null;
  document.getElementById("shopFormLocation")?.addEventListener("input", () => {
    clearTimeout(_locPreviewTimer);
    _locPreviewTimer = setTimeout(() => updateOwnerShopMapPreview(), 500);
  });
  setOpsChatChannel("DIRECT");
  setTimeout(() => {
    updateWorkerShopMap();
    updateOwnerShopMapPreview();
    renderOwnerShopCards();
    applyOwnerNameAcrossWeb();
  }, 900);
});
