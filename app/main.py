import hashlib
import hmac
import json
import os
import asyncio
from contextlib import asynccontextmanager
from pathlib import Path
from typing import Any, Dict, List, Optional

import httpx
from dotenv import load_dotenv
from fastapi import Depends, FastAPI, File, Form, Header, HTTPException, Query, Request, UploadFile, WebSocket
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse, PlainTextResponse, Response
from fastapi.staticfiles import StaticFiles
from pydantic import BaseModel

from app.database import (
    add_whatsapp_message,
    append_audit_log,
    check_db_health,
    consume_whatsapp_message,
    get_all_ledger_entries,
    get_audit_logs,
    get_full_state,
    get_storage_mode,
    init_db,
)
from app.commercial import (
    authenticate_user_pin,
    build_eod_reconciliation_csv,
    compute_eod_reconciliation,
    confirm_upi_payment,
    create_upi_payment_request,
    ensure_commercial_tables,
    get_tenant_policies,
    get_tenant_settings,
    get_usage_summary,
    import_customers_csv,
    list_tenant_users,
    list_tenants,
    push_vouchers_to_tally_http,
    record_usage_metric,
    register_tenant,
    update_tenant_settings,
    upsert_customer_record,
    upsert_sku_record,
    upsert_tenant_policy,
    upsert_tenant_user,
)
from app.gemini_live import ACTIVE_SESSIONS, LiveBridgeSession
from app.pdf_receipt import build_gst_receipt_pdf, build_ledger_statement_pdf
from app.policies import COMPANY_POLICIES, get_active_policies
from app.security import (
    extract_bearer,
    get_owner_pin,
    is_manager_auth_enforced,
    issue_token,
    require_owner_session,
    verify_token,
)
from app.ntfy_bridge import get_ntfy_config, publish_ntfy_message
from app.storage_gcp import get_gcs_bucket_name, read_proof_from_gcs
from app.tally_export import build_ledger_csv, build_tally_prime_xml
from app.tools import decide_approval, execute_tool, set_latest_visual_proof
from app.tts import GREETING_TEXT, prewarm_common_tts, synthesize_speech_b64
from app.whatsapp import process_whatsapp_voice_note, send_meta_whatsapp_message
from app.whatsapp_workflow import transcribe_audio_note
from app.voip_call import VOIP_CALLS
from app.workflows import (
    evaluate_go_live_readiness,
    is_vertex_configured,
    reset_conversation_memory,
    run_guided_workflow_step,
    run_voice_agent_workflow,
)

BASE_DIR = Path(__file__).resolve().parent.parent
load_dotenv(BASE_DIR / ".env")


@asynccontextmanager
async def lifespan(_app: FastAPI):
    init_db(force_reset=False)
    ensure_commercial_tables(force_reseed=False)
    asyncio.create_task(prewarm_common_tts())
    yield


app = FastAPI(
    title="Raju Bhai — Real-Time Gemini Voice & WhatsApp Field Ops",
    version="2.0.0",
    lifespan=lifespan,
)

raw_origins = os.getenv("CORS_ALLOW_ORIGINS", "*").strip()
allow_origins = [o.strip() for o in raw_origins.split(",") if o.strip()] or ["*"]

app.add_middleware(
    CORSMiddleware,
    allow_origins=allow_origins,
    allow_methods=["*"],
    allow_headers=["*"],
)

init_db(force_reset=False)
ensure_commercial_tables(force_reseed=False)

STATIC_DIR = BASE_DIR / "static"
app.mount("/static", StaticFiles(directory=STATIC_DIR), name="static")


@app.get("/sw.js")
async def service_worker_root():
    return FileResponse(
        STATIC_DIR / "sw.js",
        media_type="application/javascript",
        headers={"Cache-Control": "no-cache", "Service-Worker-Allowed": "/"},
    )


class ApprovalDecisionBody(BaseModel):
    decision: str


class DemoToolBody(BaseModel):
    name: str
    args: Dict[str, Any] = {}
    channel: str = "GEMINI_LIVE_VOICE"


class AgentTurnBody(BaseModel):
    text: str
    driver_name: str = "Raju Kumar"
    active_store: Optional[str] = None
    channel: str = "GEMINI_LIVE_VOICE"
    lookup_only: bool = False
    preferred_language: Optional[str] = None


class ProofPhotoBody(BaseModel):
    data_url: str
    caption: str = "Field Camera Proof (Damaged Bags)"
    customer_name: Optional[str] = None
    damaged_bags: int = 2
    auto_create_approval: bool = True
    driver_name: str = "Raju Kumar"


class WhatsAppChatBody(BaseModel):
    text: Optional[str] = None
    driver_name: str = "Raju Kumar"
    image_data_url: Optional[str] = None
    active_store: Optional[str] = None
    view_once: bool = False
    disappear_sec: int = 0


class ConsumeMessageBody(BaseModel):
    viewer: str = "Recipient"


class SecurityEventBody(BaseModel):
    actor: str = "User"
    event_type: str = "SNAP_SHIELD_ACTIVE"
    detail: str = "Screenshot protection active in Secure Ops Chat"


class OwnerLoginBody(BaseModel):
    pin: str
    actor: str = "Priya Sharma (Area Manager)"


@app.get("/")
async def root():
    return FileResponse(
        STATIC_DIR / "index.html",
        headers={"Cache-Control": "no-store, no-cache, must-revalidate"},
    )


@app.get("/api/geocode")
async def api_geocode(q: str = Query(default="")):
    """Resolves any Google Maps link (including maps.app.goo.gl), raw lat,lng, or Indian street/shop address into exact coordinates."""
    from app.commercial import resolve_coords_from_text_or_url

    query = (q or "").strip()
    if not query:
        return {"ok": False, "error": "Enter an address, coordinates, or Google Maps link"}
    res = await asyncio.to_thread(resolve_coords_from_text_or_url, query)
    if not res:
        return {"ok": False, "error": "Could not locate that address — try dragging the red pin on the map"}
    return {"ok": True, **res}


@app.get("/api/map-embed")
async def api_map_embed(
    name: str = Query(default="Delivery Shop"),
    location: str = Query(default=""),
    lat: Optional[float] = Query(default=None),
    lng: Optional[float] = Query(default=None),
    pick: int = Query(default=0),
):
    """Serves a fast, interactive Google-Maps-tile map pinned to the exact shop location (supports ?pick=1 click/drag pinning)."""
    import html as _html
    import urllib.parse as _up
    import urllib.request as _ur

    resolved_lat = lat
    resolved_lng = lng
    loc_low = f"{name} {location}".lower()

    # Fast built-in Indian market / city coordinates cache + live Nominatim geocode
    _KNOWN_PLACES = {
        "marripalem": (17.7445, 83.2506),
        "visakhapatnam": (17.6868, 83.2185),
        "vizag": (17.6868, 83.2185),
        "chandni chowk": (28.6506, 77.2303),
        "sadar bazar": (28.6590, 77.2116),
        "old delhi": (28.6562, 77.2300),
        "t. nagar": (13.0418, 80.2341),
        "chennai": (13.0827, 80.2707),
        "begum bazar": (17.3753, 78.4711),
        "hyderabad": (17.3850, 78.4867),
        "bengaluru": (12.9716, 77.5946),
        "bangalore": (12.9716, 77.5946),
        "mumbai": (19.0760, 72.8777),
        "pune": (18.5204, 73.8567),
        "kolkata": (22.5726, 88.3639),
        "ahmedabad": (23.0225, 72.5714),
        "jaipur": (26.9124, 75.7873),
    }

    if resolved_lat is None or resolved_lng is None:
        # Try fast Nominatim geocode for arbitrary user-entered addresses
        q_str = (location or name or "").strip()
        if q_str and q_str.lower() not in {"local wholesale market", "wholesale market", "main market"}:
            try:
                geo_url = f"https://nominatim.openstreetmap.org/search?format=json&limit=1&q={_up.quote_plus(q_str + ', India')}"
                req = _ur.Request(geo_url, headers={"User-Agent": "RajuBhaiOpsApp/2.4"})
                with _ur.urlopen(req, timeout=2.5) as resp:
                    items = json.loads(resp.read().decode("utf-8"))
                    if items:
                        resolved_lat = float(items[0]["lat"])
                        resolved_lng = float(items[0]["lon"])
            except Exception:
                pass

    if resolved_lat is None or resolved_lng is None:
        for key, (klat, klng) in _KNOWN_PLACES.items():
            if key in loc_low:
                resolved_lat, resolved_lng = klat, klng
                break

    if resolved_lat is None or resolved_lng is None:
        resolved_lat, resolved_lng = 28.6562, 77.2300  # Default India wholesale hub

    safe_name = _html.escape((name or "Delivery Shop").strip())
    safe_loc = _html.escape((location or "").strip())
    popup_js = json.dumps(f"<b>{safe_name}</b>" + (f"<br><span style='color:#475569;font-size:11px'>{safe_loc}</span>" if safe_loc else ""))

    page_html = f"""<!DOCTYPE html>
<html>
<head>
<meta charset="utf-8" />
<meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no" />
<link rel="stylesheet" href="https://unpkg.com/leaflet@1.9.4/dist/leaflet.css" />
<style>
  html, body, #map {{ margin: 0; padding: 0; width: 100%; height: 100%; background: #e8eef5; font-family: -apple-system, Roboto, sans-serif; }}
  .shop-badge {{
    position: fixed; top: 8px; left: 52px; right: 10px; z-index: 1000;
    background: rgba(255,255,255,0.95); color: #0f172a; border-radius: 10px;
    padding: 6px 10px; font-size: 12px; font-weight: 700;
    box-shadow: 0 2px 8px rgba(15,23,42,0.18); white-space: nowrap; overflow: hidden; text-overflow: ellipsis;
  }}
  .layer-btn {{
    position: fixed; bottom: 10px; left: 10px; z-index: 1000;
    background: rgba(255,255,255,0.95); color: #1e293b; border: 1px solid #cbd5e1;
    border-radius: 8px; padding: 5px 10px; font-size: 11px; font-weight: 700;
    box-shadow: 0 2px 6px rgba(15,23,42,0.15); cursor: pointer;
  }}
</style>
</head>
<body>
<div class="shop-badge">📍 {safe_name}{(" • " + safe_loc) if safe_loc else ""}</div>
<button id="layerBtn" class="layer-btn" onclick="toggleLayer()">🛰️ Satellite</button>
<div id="map"></div>
<script src="https://unpkg.com/leaflet@1.9.4/dist/leaflet.js"></script>
<script>
  var lat = {resolved_lat};
  var lng = {resolved_lng};
  var map = L.map('map', {{ zoomControl: true, attributionControl: false }}).setView([lat, lng], 15);
  var streets = L.tileLayer('https://mt{{s}}.google.com/vt/lyrs=m&x={{x}}&y={{y}}&z={{z}}', {{
    maxZoom: 20, subdomains: ['0','1','2','3']
  }}).addTo(map);
  var satellite = L.tileLayer('https://mt{{s}}.google.com/vt/lyrs=y&x={{x}}&y={{y}}&z={{z}}', {{
    maxZoom: 20, subdomains: ['0','1','2','3']
  }});
  var isSat = false;
  function toggleLayer() {{
    if (isSat) {{
      map.removeLayer(satellite); streets.addTo(map);
      document.getElementById('layerBtn').textContent = '🛰️ Satellite';
    }} else {{
      map.removeLayer(streets); satellite.addTo(map);
      document.getElementById('layerBtn').textContent = '🗺️ Streets';
    }}
    isSat = !isSat;
  }}
  var redPin = L.divIcon({{
    className: '',
    html: '<div style="width:22px;height:22px;background:#ef4444;border:3px solid #ffffff;border-radius:50% 50% 50% 0;transform:rotate(-45deg);box-shadow:0 3px 8px rgba(0,0,0,0.4);"></div>',
    iconSize: [22, 22],
    iconAnchor: [11, 22],
    popupAnchor: [0, -20]
  }});
  var pickMode = {1 if pick else 0};
  var marker = L.marker([lat, lng], {{ icon: redPin, draggable: !!pickMode }}).addTo(map);
  if (!pickMode) {{
    marker.bindPopup({popup_js}).openPopup();
  }} else {{
    var hint = document.createElement('div');
    hint.style.cssText = 'position:fixed;bottom:10px;right:10px;z-index:1000;background:rgba(15,23,42,0.88);color:#34d399;border-radius:8px;padding:5px 9px;font-size:11px;font-weight:700;pointer-events:none;box-shadow:0 2px 6px rgba(0,0,0,0.25);';
    hint.textContent = '🎯 Click map or drag pin for exact shop';
    document.body.appendChild(hint);
    function emitPin(pos) {{
      var pLat = Number(pos.lat.toFixed(6));
      var pLng = Number(pos.lng.toFixed(6));
      hint.textContent = '📌 ' + pLat + ', ' + pLng;
      try {{
        window.parent.postMessage({{ type: 'map_pin_picked', lat: pLat, lng: pLng }}, '*');
      }} catch (e) {{}}
    }}
    marker.on('dragend', function () {{ emitPin(marker.getLatLng()); }});
    map.on('click', function (ev) {{
      marker.setLatLng(ev.latlng);
      emitPin(ev.latlng);
    }});
  }}
</script>
</body>
</html>"""
    return Response(content=page_html, media_type="text/html; charset=utf-8")


@app.get("/api/health")
async def health():
    api_key = os.getenv("GEMINI_API_KEY", "").strip()
    wa_token = os.getenv("WHATSAPP_ACCESS_TOKEN", "").strip()
    use_vertex = is_vertex_configured(api_key)
    db_health = check_db_health()
    audit_info = get_audit_logs(limit=1)
    return {
        "status": "ok" if db_health.get("ok") else "degraded",
        "gemini_configured": bool(api_key),
        "auth_mode": "vertex_ai" if use_vertex else ("ai_studio" if api_key else "workflow_offline"),
        "live_model": os.getenv("GEMINI_LIVE_MODEL", "gemini-3.8-live"),
        "voice_note_model": os.getenv("GEMINI_VOICE_NOTE_MODEL", "gemini-3.8-flash"),
        "whatsapp_configured": bool(wa_token and os.getenv("WHATSAPP_PHONE_NUMBER_ID", "").strip()),
        "environment": os.getenv("ENVIRONMENT", "development").strip().lower(),
        "database_ok": db_health.get("ok", False),
        "storage_mode": get_storage_mode(),
        "gcs_bucket": get_gcs_bucket_name() or None,
        "manager_auth_enforced": is_manager_auth_enforced(),
        "audit_chain_verified": audit_info.get("chain_verified", True),
    }


@app.get("/api/app/version")
async def api_app_version():
    """Returns the latest Android APK metadata + open-source ntfy channel so Raju Bhai apps notify & self-update."""
    ntfy = get_ntfy_config()
    return {
        "app_name": "Raju Bhai",
        "latest_version_code": int(os.getenv("ANDROID_LATEST_VERSION_CODE", "21")),
        "latest_version_name": os.getenv("ANDROID_LATEST_VERSION_NAME", "2.5.3").strip(),
        "apk_url": os.getenv(
            "ANDROID_APK_URL",
            "https://storage.googleapis.com/deliverex-downloads-353183969363/Raju-Bhai-v2.5.3.apk",
        ).strip(),
        "release_notes": os.getenv(
            "ANDROID_RELEASE_NOTES",
            "Raju Bhai v2.5.3: Ultra-low-latency (~50ms relay) binary G.711 u-law VoIP calling with 20ms frames, low-latency AudioTrack, self-healing jitter buffer & screen-off continuity.",
        ).strip(),
        "force_update": os.getenv("ANDROID_FORCE_UPDATE", "false").strip().lower() in {"true", "1", "yes"},
        "ntfy_topic": ntfy["topic"],
        "ntfy_topic_url": ntfy["topic_url"],
    }


@app.post("/api/auth/login")
async def api_auth_login(body: OwnerLoginBody):
    if body.pin.strip() != get_owner_pin():
        raise HTTPException(status_code=401, detail="Invalid Owner/Manager PIN")
    tenant = get_tenant_settings()
    saved_owner = (tenant.get("owner_name") or "Priya Sharma").strip()
    req_actor = (body.actor or "").strip()
    is_default_actor = req_actor.lower() in {"", "priya sharma (area manager)", "priya sharma", "owner"}
    if req_actor and not is_default_actor and req_actor != saved_owner:
        updated = update_tenant_settings({"owner_name": req_actor}, actor=req_actor)
        saved_owner = updated.get("owner_name", req_actor)
        await ACTIVE_SESSIONS.notify_tenant_update(updated)
    effective_actor = saved_owner if is_default_actor else req_actor
    token = issue_token(actor=effective_actor, role="OWNER")
    append_audit_log(
        actor=effective_actor,
        role="OWNER",
        action="OWNER_LOGIN",
        target_id="auth-session",
        summary=f"{effective_actor} authenticated Manager/Owner session",
    )
    return {
        "token": token,
        "role": "OWNER",
        "actor": effective_actor,
        "expires_in": 86400,
    }


@app.get("/api/auth/session")
async def api_auth_session(
    authorization: Optional[str] = Header(default=None),
    x_owner_token: Optional[str] = Header(default=None),
):
    claims = verify_token(extract_bearer(authorization, x_owner_token))
    enforced = is_manager_auth_enforced()
    return {
        "authenticated": bool(claims) or (not enforced),
        "token_valid": bool(claims),
        "auth_enforced": enforced,
        "role": claims.get("role") if claims else ("OWNER" if not enforced else "GUEST"),
        "actor": claims.get("sub") if claims else ("Local Dev" if not enforced else "Guest"),
    }


@app.get("/api/proofs/{proof_name}")
async def api_get_proof(proof_name: str):
    found = read_proof_from_gcs(proof_name)
    if not found:
        raise HTTPException(status_code=404, detail="Proof photo not found")
    content, mime = found
    return Response(
        content=content,
        media_type=mime,
        headers={"Cache-Control": "private, max-age=3600"},
    )


@app.get("/api/audit-logs")
async def api_audit_logs(
    limit: int = Query(default=40, ge=1, le=200),
    _owner: Dict[str, Any] = Depends(require_owner_session),
):
    return get_audit_logs(limit=limit)


@app.get("/api/ledger/export/tally.xml")
async def api_export_tally_xml(owner: Dict[str, Any] = Depends(require_owner_session)):
    entries = get_all_ledger_entries()
    tenant = get_tenant_settings()
    xml_data = build_tally_prime_xml(entries, company_name=tenant.get("company_name", "DeliverEx Wholesale Pvt Ltd"))
    append_audit_log(
        actor=owner.get("sub", "Priya Sharma"),
        role="OWNER",
        action="LEDGER_EXPORTED",
        target_id="tally-xml",
        summary=f"Exported {len(entries)} vouchers as TallyPrime XML ({tenant.get('company_name')})",
    )
    return Response(
        content=xml_data,
        media_type="application/xml",
        headers={"Content-Disposition": "attachment; filename=deliverex_tally_vouchers.xml"},
    )


@app.get("/api/ledger/export/ledger.csv")
async def api_export_ledger_csv(owner: Dict[str, Any] = Depends(require_owner_session)):
    entries = get_all_ledger_entries()
    csv_data = build_ledger_csv(entries)
    append_audit_log(
        actor=owner.get("sub", "Priya Sharma"),
        role="OWNER",
        action="LEDGER_EXPORTED",
        target_id="ledger-csv",
        summary=f"Exported {len(entries)} ledger rows as CSV",
    )
    return Response(
        content=csv_data,
        media_type="text/csv",
        headers={"Content-Disposition": "attachment; filename=deliverex_ledger.csv"},
    )


@app.get("/api/ledger/export/ledger.pdf")
async def api_export_ledger_pdf():
    """Exports a clean, formatted human-readable Ledger Statement PDF with all deliveries, cash, discounts & party balances."""
    from datetime import datetime, timezone

    state = get_full_state()
    entries = get_all_ledger_entries()
    customers = state.get("customers") or []
    tenant = get_tenant_settings()
    stamp = datetime.now(timezone.utc).astimezone().strftime("%Y-%m-%d %H:%M")
    pdf_bytes = build_ledger_statement_pdf(entries, customers, tenant, generated_at=stamp)
    return Response(
        content=pdf_bytes,
        media_type="application/pdf",
        headers={"Content-Disposition": "attachment; filename=RajuBhai_Ledger_Statement.pdf"},
    )


# --- PHASE 1–3 COMMERCIAL SAAS, ONBOARDING, RECONCILIATION, TALLY PUSH, METERING, UPI & GST PDF ---
class RoleLoginBody(BaseModel):
    pin: str
    role: Optional[str] = None
    phone: Optional[str] = None
    tenant_id: str = "default"


class TenantSettingsBody(BaseModel):
    company_name: Optional[str] = None
    owner_name: Optional[str] = None
    gstin: Optional[str] = None
    upi_vpa: Optional[str] = None
    city: Optional[str] = None
    plan: Optional[str] = None
    discount_auto_limit_inr: Optional[int] = None
    cash_auto_limit_inr: Optional[int] = None
    tally_host_url: Optional[str] = None
    voice_idle_timeout_sec: Optional[int] = None
    monthly_voice_quota_min: Optional[int] = None
    business_type: Optional[str] = None
    unit_label: Optional[str] = None
    business_use_case: Optional[str] = None


class RegisterTenantBody(BaseModel):
    company_name: str
    owner_name: str
    owner_phone: str
    owner_pin: str
    gstin: str = ""
    upi_vpa: str = ""
    city: str = "India"
    plan: str = "STARTER"


class TenantUserBody(BaseModel):
    name: str
    phone: str
    role: str = "DRIVER"
    pin: str


class PolicyUpsertBody(BaseModel):
    id: Optional[str] = None
    title: str
    category: str = "custom"
    keywords: Any = []
    rule: str
    auto_limit_inr: Optional[int] = None
    escalation_owner: str = "Priya Sharma (Area Manager)"


class CustomerUpsertBody(BaseModel):
    customer_id: Optional[str] = None
    name: str
    aliases: Optional[str] = None
    location: str = "Wholesale Market"
    route: str = "Route-1"
    phone: str = "+91-98000-00000"
    pending_invoice_id: Optional[str] = None
    invoice_amount: int = 12000
    expected_bags: int = 20
    sku_code: str = "SKU-CEM-50"
    balance_due: Optional[int] = None
    credit_limit: int = 50000
    owner_contact: str = ""
    products_notes: str = ""
    latitude: Optional[float] = None
    longitude: Optional[float] = None
    maps_url: str = ""


class CsvImportBody(BaseModel):
    csv_text: str


class SkuUpsertBody(BaseModel):
    sku_code: str
    item_name: str
    warehouse_stock: int = 100
    damaged_quarantine: int = 0
    unit_price: int = 500


class TallyPushBody(BaseModel):
    tally_host_url: Optional[str] = None


class UsageRecordBody(BaseModel):
    actor: str = "Raju Kumar"
    channel: str = "GEMINI_LIVE_VOICE"
    duration_sec: int = 0
    turns: int = 1
    notes: str = ""


class UpiLinkBody(BaseModel):
    customer_id: str
    amount_inr: Optional[int] = None


class UpiConfirmBody(BaseModel):
    payment_id: str
    utr_ref: str = ""


@app.post("/api/auth/role-login")
async def api_auth_role_login(body: RoleLoginBody):
    user = authenticate_user_pin(body.pin, role=body.role, phone=body.phone, tenant_id=body.tenant_id)
    if not user and body.pin.strip() == get_owner_pin() and (body.role or "OWNER").upper() in {"OWNER", "MANAGER"}:
        user = {
            "user_id": "USR-ENV-OWNER",
            "tenant_id": body.tenant_id,
            "name": "Priya Sharma (Area Manager)",
            "phone": "+91-98100-42420",
            "role": (body.role or "OWNER").upper(),
        }
    if not user:
        raise HTTPException(status_code=401, detail="Invalid PIN for selected role")
    token = issue_token(actor=user["name"], role=user["role"])
    append_audit_log(
        actor=user["name"],
        role=user["role"],
        action="ROLE_LOGIN",
        target_id=user["user_id"],
        summary=f"{user['name']} signed in as {user['role']}",
    )
    return {"token": token, "user": user, "role": user["role"], "actor": user["name"], "expires_in": 86400}


@app.get("/api/tenants")
async def api_list_tenants(_owner: Dict[str, Any] = Depends(require_owner_session)):
    return {"tenants": list_tenants(), "active_tenant": get_tenant_settings()}


@app.post("/api/tenant/register")
async def api_register_tenant(body: RegisterTenantBody):
    if not body.company_name.strip() or not body.owner_name.strip() or len(body.owner_pin.strip()) < 4:
        raise HTTPException(status_code=400, detail="company_name, owner_name, and >=4 digit owner_pin required")
    return register_tenant(
        body.company_name,
        body.owner_name,
        body.owner_phone,
        body.owner_pin,
        gstin=body.gstin,
        upi_vpa=body.upi_vpa,
        city=body.city,
        plan=body.plan,
    )


@app.get("/api/tenant/settings")
async def api_get_tenant_settings():
    return {"tenant": get_tenant_settings(), "policies": get_tenant_policies(), "users": list_tenant_users()}


@app.put("/api/tenant/settings")
async def api_put_tenant_settings(body: TenantSettingsBody, owner: Dict[str, Any] = Depends(require_owner_session)):
    updated = update_tenant_settings(body.model_dump(exclude_none=True), actor=owner.get("sub", "Owner"))
    await ACTIVE_SESSIONS.broadcast_erp_state()
    await ACTIVE_SESSIONS.notify_tenant_update(updated)
    return {"tenant": updated, "policies": get_tenant_policies()}


@app.get("/api/tenant/users")
async def api_get_tenant_users(_owner: Dict[str, Any] = Depends(require_owner_session)):
    return {"users": list_tenant_users()}


@app.post("/api/tenant/users")
async def api_add_tenant_user(body: TenantUserBody, owner: Dict[str, Any] = Depends(require_owner_session)):
    try:
        user = upsert_tenant_user(body.name, body.phone, body.role, body.pin, actor=owner.get("sub", "Owner"))
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc))
    return {"user": user, "users": list_tenant_users()}


@app.get("/api/tenant/policies")
async def api_get_tenant_policies():
    return {"policies": get_tenant_policies()}


@app.put("/api/tenant/policies")
async def api_put_tenant_policy(body: PolicyUpsertBody, owner: Dict[str, Any] = Depends(require_owner_session)):
    saved = upsert_tenant_policy(body.model_dump(), actor=owner.get("sub", "Owner"))
    return {"policy": saved, "policies": get_tenant_policies()}


@app.post("/api/onboarding/customers")
async def api_onboard_customer(body: CustomerUpsertBody, owner: Dict[str, Any] = Depends(require_owner_session)):
    try:
        rec = upsert_customer_record(body.model_dump(), actor=owner.get("sub", "Owner"))
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc))
    await ACTIVE_SESSIONS.broadcast_erp_state()
    await ACTIVE_SESSIONS.notify_new_customer(rec)
    return {"customer": rec, "state": get_full_state()}


@app.post("/api/onboarding/customers/csv")
async def api_onboard_customers_csv(body: CsvImportBody, owner: Dict[str, Any] = Depends(require_owner_session)):
    if not body.csv_text or not body.csv_text.strip():
        raise HTTPException(status_code=400, detail="csv_text is required")
    res = import_customers_csv(body.csv_text, actor=owner.get("sub", "Owner"))
    await ACTIVE_SESSIONS.broadcast_erp_state()
    for rec in res.get("imported") or []:
        await ACTIVE_SESSIONS.notify_new_customer(rec)
    return {**res, "state": get_full_state()}


@app.post("/api/onboarding/skus")
async def api_onboard_sku(body: SkuUpsertBody, owner: Dict[str, Any] = Depends(require_owner_session)):
    try:
        rec = upsert_sku_record(body.model_dump(), actor=owner.get("sub", "Owner"))
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc))
    await ACTIVE_SESSIONS.broadcast_erp_state()
    return {"sku": rec, "state": get_full_state()}


@app.get("/api/reconciliation/eod")
async def api_eod_reconciliation(_owner: Dict[str, Any] = Depends(require_owner_session)):
    return compute_eod_reconciliation()


@app.get("/api/reconciliation/eod.csv")
async def api_eod_reconciliation_csv(owner: Dict[str, Any] = Depends(require_owner_session)):
    data = compute_eod_reconciliation()
    csv_text = build_eod_reconciliation_csv(data)
    append_audit_log(
        actor=owner.get("sub", "Owner"),
        role="OWNER",
        action="EOD_RECONCILIATION_EXPORTED",
        target_id="eod-csv",
        summary=f"Exported EOD Cash Reconciliation (Cash Rs {data['summary']['cash_to_deposit_inr']:,})",
    )
    return Response(
        content=csv_text,
        media_type="text/csv",
        headers={"Content-Disposition": "attachment; filename=deliverex_eod_reconciliation.csv"},
    )


@app.post("/api/tally/push")
async def api_tally_push(body: TallyPushBody, owner: Dict[str, Any] = Depends(require_owner_session)):
    tenant = get_tenant_settings()
    entries = get_all_ledger_entries()
    xml_data = build_tally_prime_xml(entries, company_name=tenant.get("company_name", "DeliverEx Wholesale Pvt Ltd"))
    target_url = (body.tally_host_url or tenant.get("tally_host_url") or "http://127.0.0.1:9000").strip()
    return await push_vouchers_to_tally_http(xml_data, target_url, actor=owner.get("sub", "Owner"), voucher_count=len(entries))


@app.get("/api/usage/summary")
async def api_usage_summary():
    return get_usage_summary()


@app.post("/api/usage/record")
async def api_usage_record(body: UsageRecordBody):
    rec = record_usage_metric(
        actor=body.actor,
        channel=body.channel,
        duration_sec=body.duration_sec,
        turns=body.turns,
        notes=body.notes,
    )
    return {"recorded": rec, "summary": get_usage_summary()}


@app.post("/api/payments/upi-link")
async def api_create_upi_link(body: UpiLinkBody):
    try:
        return create_upi_payment_request(body.customer_id, amount_inr=body.amount_inr)
    except ValueError as exc:
        raise HTTPException(status_code=404, detail=str(exc))


@app.post("/api/payments/upi-confirm")
async def api_confirm_upi(body: UpiConfirmBody, owner: Dict[str, Any] = Depends(require_owner_session)):
    try:
        res = confirm_upi_payment(body.payment_id, utr_ref=body.utr_ref, actor=owner.get("sub", "Owner"))
    except ValueError as exc:
        raise HTTPException(status_code=404, detail=str(exc))
    await ACTIVE_SESSIONS.broadcast_erp_state()
    return {**res, "state": get_full_state()}


@app.get("/api/receipts/latest/pdf")
async def api_latest_receipt_pdf():
    state = get_full_state()
    receipts = state.get("receipts") or []
    if receipts:
        rcpt = receipts[0]
    else:
        ledger = state.get("ledger") or []
        e = ledger[0] if ledger else {}
        rcpt = {
            "receipt_id": f"RCPT-{e.get('entry_id', 'SAMPLE')}",
            "created_at": e.get("timestamp", ""),
            "driver_name": e.get("driver_name", "Raju Kumar"),
            "customer_name": e.get("customer_name", "Bharat Traders"),
            "invoice_id": e.get("invoice_id", "INV-8832"),
            "delivered_qty": e.get("delivered_qty", 12),
            "damaged_qty": e.get("damaged_qty", 0),
            "cash_received": e.get("cash_received", 17400),
            "discount_approved": e.get("discount_amount", 0),
            "balance_remaining": 0,
            "channel": e.get("channel", "GEMINI_LIVE_VOICE"),
        }
    pdf_bytes = build_gst_receipt_pdf(rcpt, get_tenant_settings())
    return Response(
        content=pdf_bytes,
        media_type="application/pdf",
        headers={"Content-Disposition": f"attachment; filename={rcpt['receipt_id']}.pdf"},
    )


@app.get("/api/receipts/{receipt_id}/pdf")
async def api_receipt_pdf(receipt_id: str):
    state = get_full_state()
    rcpt = next((r for r in (state.get("receipts") or []) if r.get("receipt_id") == receipt_id), None)
    if not rcpt:
        raise HTTPException(status_code=404, detail=f"Receipt {receipt_id} not found")
    pdf_bytes = build_gst_receipt_pdf(rcpt, get_tenant_settings())
    return Response(
        content=pdf_bytes,
        media_type="application/pdf",
        headers={"Content-Disposition": f"attachment; filename={receipt_id}.pdf"},
    )


@app.get("/api/go-live-check")
async def api_go_live_check():
    return evaluate_go_live_readiness()


@app.get("/api/state")
async def api_state():
    return {
        "state": get_full_state(),
        "policies": get_active_policies(),
        "tenant": get_tenant_settings(),
        "usage": get_usage_summary(),
    }


class TtsBody(BaseModel):
    text: str = GREETING_TEXT
    language: Optional[str] = "Hinglish (HI+EN)"


@app.post("/api/tts")
async def api_tts(body: TtsBody):
    audio_b64 = await synthesize_speech_b64(body.text, body.language)
    return {
        "audio_b64": audio_b64,
        "audio_mime": "audio/mpeg" if audio_b64 else None,
    }


@app.post("/api/reset")
async def api_reset(
    x_admin_key: Optional[str] = Header(default=None),
    authorization: Optional[str] = Header(default=None),
    x_owner_token: Optional[str] = Header(default=None),
):
    env_mode = os.getenv("ENVIRONMENT", "development").strip().lower()
    allow_demo_reset = os.getenv("ALLOW_DEMO_RESET", "true").strip().lower() == "true"
    admin_key = os.getenv("ADMIN_API_KEY", "").strip()
    owner_claims = verify_token(extract_bearer(authorization, x_owner_token))

    if env_mode == "production" and not allow_demo_reset:
        if not admin_key or x_admin_key != admin_key:
            raise HTTPException(status_code=403, detail="Reset disabled in production without valid X-Admin-Key")
    elif is_manager_auth_enforced():
        valid_admin = bool(admin_key and x_admin_key == admin_key)
        valid_owner = bool(owner_claims and owner_claims.get("role") in {"OWNER", "MANAGER"})
        if not (valid_admin or valid_owner):
            raise HTTPException(status_code=401, detail="Owner sign-in or valid X-Admin-Key required to reset")

    set_latest_visual_proof(None, "")
    reset_conversation_memory()
    init_db(force_reset=True)
    await ACTIVE_SESSIONS.broadcast_erp_state()
    return {"status": "reset", "state": get_full_state()}


@app.post("/api/agent/turn")
async def api_agent_turn(body: AgentTurnBody):
    if not body.text or not body.text.strip():
        raise HTTPException(status_code=400, detail="Agent turn text is required")
    res = await run_voice_agent_workflow(
        body.text,
        driver_name=body.driver_name,
        active_store=body.active_store,
        channel=body.channel,
        lookup_only=body.lookup_only,
        preferred_language=body.preferred_language,
    )
    res["audio_b64"] = await synthesize_speech_b64(res.get("reply_text") or "", res.get("detected_language"))
    res["audio_mime"] = "audio/mpeg" if res["audio_b64"] else None
    await ACTIVE_SESSIONS.broadcast_erp_state()
    return res


@app.post("/api/agent/guided/{step}")
async def api_agent_guided(step: int, preferred_language: Optional[str] = Query(default=None)):
    try:
        res = await run_guided_workflow_step(step, preferred_language=preferred_language)
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc))
    res["audio_b64"] = await synthesize_speech_b64(res.get("reply_text") or "", res.get("detected_language"))
    res["audio_mime"] = "audio/mpeg" if res["audio_b64"] else None
    await ACTIVE_SESSIONS.broadcast_erp_state()
    return res


@app.post("/api/proof-photo")
async def api_proof_photo(body: ProofPhotoBody):
    if not body.data_url or not body.data_url.strip():
        raise HTTPException(status_code=400, detail="data_url is required")
    info = set_latest_visual_proof(
        body.data_url,
        body.caption,
        customer_name=body.customer_name,
        damaged_bags=body.damaged_bags,
        auto_create_approval=body.auto_create_approval,
        driver_name=body.driver_name,
    )
    await ACTIVE_SESSIONS.broadcast_erp_state()
    asyncio.create_task(
        publish_ntfy_message(
            title=f"📷 Torn Bags Photo — {info.get('customer_name') or body.customer_name or 'Shop'}",
            message=f"{body.driver_name} uploaded photo proof ({body.damaged_bags} damaged bags). Open Raju Bhai Manager Portal to approve.",
            tags=["camera", "raju-ops"],
            priority="high",
        )
    )
    return {"proof": info, "state": get_full_state()}


@app.post("/api/demo/tool")
async def api_demo_tool(body: DemoToolBody):
    result, meta = execute_tool(body.name, body.args, channel=body.channel)
    await ACTIVE_SESSIONS.broadcast_erp_state()
    return {"result": result, "meta": meta, "state": get_full_state()}


@app.post("/api/approvals/{approval_id}/decide")
async def api_decide_approval(
    approval_id: str,
    body: ApprovalDecisionBody,
    owner: Dict[str, Any] = Depends(require_owner_session),
):
    try:
        res = decide_approval(approval_id, body.decision, actor=owner.get("sub", "Priya Sharma (Area Manager)"))
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc))

    # Dispatch official receipt & decision via open-source ntfy (WhatsApp alternative)
    receipt = res.get("receipt")
    apr = res.get("approval") or {}
    asyncio.create_task(
        publish_ntfy_message(
            title=f"✅ Approval {body.decision} — {apr.get('customer_name', 'Shop')}",
            message=receipt["message"] if receipt else f"Priya {body.decision} request {approval_id} for {apr.get('customer_name', 'Shop')}.",
            tags=["white_check_mark", "raju-receipt"],
            priority="high",
        )
    )

    # Optional real WhatsApp receipt push if Meta Cloud API credentials are present
    if receipt and os.getenv("WHATSAPP_ACCESS_TOKEN", "").strip():
        manager_or_driver_phone = os.getenv("MANAGER_WHATSAPP_NUMBER", "").strip()
        if manager_or_driver_phone:
            await send_meta_whatsapp_message(manager_or_driver_phone, receipt["message"])

    # Push live approval into Raju's active Gemini Live voice call!
    await ACTIVE_SESSIONS.notify_manager_decision(res)
    return res


class OpsPushBody(BaseModel):
    title: str = "Raju Bhai Ops Update"
    message: str = ""
    tags: Optional[List[str]] = None


@app.post("/api/ops/push-ledger")
async def api_ops_push_ledger():
    """Dispatches the current Account Book / Tally Ledger summary via open-source ntfy."""
    state = get_full_state()
    entries = state.get("ledger", [])
    total_cash = sum(int(e.get("cash_received") or 0) for e in entries)
    total_ok = sum(int(e.get("delivered_qty") or 0) for e in entries)
    total_dmg = sum(int(e.get("damaged_qty") or 0) for e in entries)
    lines = [
        f"📒 Raju Bhai Live Ledger Summary ({len(entries)} entries)",
        f"Cash Collected: Rs {total_cash:,} | Delivered: {total_ok} ok, {total_dmg} dmg",
        "--- Recent Entries ---",
    ]
    for e in entries[:8]:
        lines.append(
            f"• {e.get('customer_name')} ({e.get('invoice_id')}): {e.get('delivered_qty')} bags, Rs {int(e.get('cash_received') or 0):,} [{e.get('tally_status')}]"
        )
    summary_text = "\n".join(lines)
    ntfy_res = await publish_ntfy_message(
        title=f"📒 Raju Bhai Ledger ({len(entries)} entries • Rs {total_cash:,})",
        message=summary_text,
        tags=["ledger", "raju-ledger"],
        priority="high",
    )
    return {"ok": ntfy_res.get("ok", False), "ntfy": ntfy_res, "summary": summary_text}


@app.post("/api/ops/push-receipt")
async def api_ops_push_receipt(body: OpsPushBody):
    """Dispatches a receipt or custom ops message via open-source ntfy."""
    if not body.message.strip():
        raise HTTPException(status_code=400, detail="message is required")
    ntfy_res = await publish_ntfy_message(
        title=body.title or "🧾 Raju Bhai Official Receipt",
        message=body.message.strip(),
        tags=body.tags or ["receipt", "raju-receipt"],
        priority="high",
    )
    return {"ok": ntfy_res.get("ok", False), "ntfy": ntfy_res}


@app.post("/api/ops/push-update")
async def api_ops_push_update():
    """Broadcasts a direct app update push notification to all Raju Bhai phones via ntfy."""
    ver = await api_app_version()
    ntfy_res = await publish_ntfy_message(
        title=f"🚀 Raju Bhai v{ver['latest_version_name']} Update Ready",
        message=f"{ver['release_notes']}\nTap to download & install directly.",
        tags=["rocket", "raju-update"],
        priority="urgent",
        click_url=ver["apk_url"],
    )
    return {"ok": ntfy_res.get("ok", False), "version": ver, "ntfy": ntfy_res}


@app.get("/api/whatsapp/messages")
async def api_whatsapp_messages():
    return {"messages": get_full_state().get("whatsapp_messages", [])}


@app.post("/api/whatsapp/message")
async def api_whatsapp_message(body: WhatsAppChatBody):
    if not (body.text and body.text.strip()) and not body.image_data_url:
        raise HTTPException(status_code=400, detail="Message text or image_data_url is required")
    result = await process_whatsapp_voice_note(
        fallback_text=body.text,
        driver_name=body.driver_name,
        image_data_url=body.image_data_url,
        active_store=body.active_store,
        view_once=body.view_once,
        disappear_sec=body.disappear_sec,
    )
    await ACTIVE_SESSIONS.broadcast_erp_state()
    return result


@app.post("/api/whatsapp/voice-note")
async def api_whatsapp_voice_note(
    file: Optional[UploadFile] = File(default=None),
    image: Optional[UploadFile] = File(default=None),
    text: Optional[str] = Form(default=None),
    image_data_url: Optional[str] = Form(default=None),
    active_store: Optional[str] = Form(default=None),
    driver_name: str = Form(default="Raju Kumar"),
    view_once: bool = Form(default=False),
    disappear_sec: int = Form(default=0),
):
    audio_bytes = await file.read() if file else None
    mime_type = (file.content_type or "audio/mp4") if file else "audio/mp4"
    image_bytes = await image.read() if image else None
    image_mime_type = (image.content_type or "image/jpeg") if image else "image/jpeg"
    result = await process_whatsapp_voice_note(
        audio_bytes=audio_bytes,
        mime_type=mime_type,
        fallback_text=text,
        driver_name=driver_name,
        image_bytes=image_bytes,
        image_mime_type=image_mime_type,
        image_data_url=image_data_url,
        active_store=active_store,
        view_once=view_once,
        disappear_sec=disappear_sec,
    )
    await ACTIVE_SESSIONS.broadcast_erp_state()
    return result


@app.post("/api/chat/manager-send")
async def api_chat_manager_send(
    text: Optional[str] = Form(default=None),
    audio: Optional[UploadFile] = File(default=None),
    document: Optional[UploadFile] = File(default=None),
    attachment_preset: str = Form(default=""),
    sender_name: str = Form(default="Priya Sharma (Owner)"),
    view_once: bool = Form(default=False),
    disappear_sec: int = Form(default=0),
):
    """Two-way Manager/Owner (Priya Ma'am) Ops Chat: send text, voice notes, GST Bills, Tally Ledgers, or any PDF/file."""
    import base64 as _b64
    import time as _time

    clean_text = (text or "").strip()
    preset = (attachment_preset or "").strip().lower()
    msg_type = "text"
    media_data_url: Optional[str] = None
    body = clean_text
    meta: Dict[str, Any] = {
        "sender_label": sender_name,
        "verified": True,
        "channel_scope": "direct",
    }
    if view_once:
        meta["view_once"] = True
        meta["snap_protected"] = True
    if disappear_sec and int(disappear_sec) > 0:
        meta["disappear_sec"] = int(disappear_sec)
        meta["expires_at_ts"] = _time.time() + int(disappear_sec)
        meta["snap_protected"] = True

    if audio is not None:
        audio_bytes = await audio.read()
        if audio_bytes:
            audio_mime = (audio.content_type or "audio/mp4").split(";")[0].strip()
            if audio_mime in {"audio/m4a", "audio/x-m4a", "application/octet-stream"}:
                audio_mime = "audio/mp4"
            msg_type = "audio"
            media_data_url = f"data:{audio_mime};base64,{_b64.b64encode(audio_bytes).decode('ascii')}"
            meta["mime_type"] = audio_mime
            tr_info = await transcribe_audio_note(audio_bytes, audio_mime)
            tr = tr_info.get("transcript", "")
            eng = tr_info.get("english_note", "")
            lang = tr_info.get("detected_language", "")
            if tr:
                meta["transcript"] = tr
                meta["english_note"] = eng or tr
                meta["detected_language"] = lang or "Voice"
                body = f'🎤 "{tr}"' + (f"\n📝 {eng}" if eng and eng.lower() != tr.lower() else "")
            else:
                body = clean_text or "🎤 Voice message from Priya Ma'am (Tap ▶️ to play)"
    elif document is not None:
        doc_bytes = await document.read()
        if doc_bytes:
            doc_name = (document.filename or "Document.pdf").strip()
            doc_mime = (document.content_type or "application/pdf").split(";")[0].strip()
            msg_type = "image" if doc_mime.startswith("image/") else "document"
            media_data_url = f"data:{doc_mime};base64,{_b64.b64encode(doc_bytes).decode('ascii')}"
            meta["file_name"] = doc_name
            meta["mime_type"] = doc_mime
            meta["file_size_bytes"] = len(doc_bytes)
            body = clean_text or f"📄 {doc_name} (Sent by {sender_name})"
    elif preset == "gst_pdf":
        tenant = get_tenant_settings()
        state = get_full_state()
        receipts = state.get("receipts") or []
        ledger = state.get("ledger") or []
        latest = receipts[0] if receipts else (ledger[0] if ledger else {})
        receipt_dict = {
            "receipt_id": str(latest.get("receipt_id") or latest.get("entry_id") or "RCPT-LIVE"),
            "created_at": str(latest.get("created_at") or latest.get("timestamp") or ""),
            "customer_name": str(latest.get("customer_name") or "Krishna Hardware"),
            "invoice_id": str(latest.get("invoice_id") or "INV-8841"),
            "driver_name": str(latest.get("driver_name") or "Raju Kumar"),
            "delivered_qty": int(latest.get("delivered_qty") or 20),
            "damaged_qty": int(latest.get("damaged_qty") or 0),
            "cash_received": int(latest.get("cash_received") or 15000),
            "discount_approved": int(latest.get("discount_approved") or latest.get("discount_amount") or 0),
            "balance_remaining": int(latest.get("balance_remaining") or 0),
            "channel": "PRIYA_OPS_CHAT",
        }
        pdf_bytes = build_gst_receipt_pdf(receipt_dict, tenant)
        fname = f"GST_Bill_{latest.get('invoice_id', 'INV')}.pdf"
        msg_type = "document"
        media_data_url = f"data:application/pdf;base64,{_b64.b64encode(pdf_bytes).decode('ascii')}"
        meta["file_name"] = fname
        meta["mime_type"] = "application/pdf"
        meta["file_size_bytes"] = len(pdf_bytes)
        body = clean_text or f"🧾 Official GST Bill PDF attached ({fname}) — Tap to View/Download"
    elif preset == "ledger_pdf":
        from datetime import datetime, timezone

        state = get_full_state()
        entries = get_all_ledger_entries()
        customers = state.get("customers") or []
        tenant = get_tenant_settings()
        stamp = datetime.now(timezone.utc).astimezone().strftime("%Y-%m-%d %H:%M")
        pdf_bytes = build_ledger_statement_pdf(entries, customers, tenant, generated_at=stamp)
        fname = "RajuBhai_Ledger_Statement.pdf"
        msg_type = "document"
        media_data_url = f"data:application/pdf;base64,{_b64.b64encode(pdf_bytes).decode('ascii')}"
        meta["file_name"] = fname
        meta["mime_type"] = "application/pdf"
        meta["file_size_bytes"] = len(pdf_bytes)
        body = clean_text or f"📄 Formatted Ledger Statement PDF ({len(entries)} deliveries & party balances) — Tap Open / Save"
    elif preset == "tally_xml":
        entries = get_all_ledger_entries()
        tenant = get_tenant_settings()
        xml_str = build_tally_prime_xml(entries, company_name=tenant.get("company_name", "DeliverEx Wholesale Pvt Ltd"))
        xml_bytes = xml_str.encode("utf-8")
        fname = "RajuBhai_Tally_Ledger.xml"
        msg_type = "document"
        media_data_url = f"data:application/xml;base64,{_b64.b64encode(xml_bytes).decode('ascii')}"
        meta["file_name"] = fname
        meta["mime_type"] = "application/xml"
        meta["file_size_bytes"] = len(xml_bytes)
        body = clean_text or f"📒 TallyPrime Ledger XML attached ({len(entries)} vouchers) — Tap to View/Download"
    elif preset == "eod_csv":
        reconcile = compute_eod_reconciliation()
        csv_bytes = build_eod_reconciliation_csv(reconcile).encode("utf-8")
        fname = "RajuBhai_EOD_Reconciliation.csv"
        msg_type = "document"
        media_data_url = f"data:text/csv;base64,{_b64.b64encode(csv_bytes).decode('ascii')}"
        meta["file_name"] = fname
        meta["mime_type"] = "text/csv"
        meta["file_size_bytes"] = len(csv_bytes)
        body = clean_text or f"📊 End-of-Day Cash Reconciliation CSV attached — Tap to View/Download"

    if not body and not media_data_url:
        raise HTTPException(status_code=400, detail="Provide text, audio, document, or attachment_preset")

    msg = add_whatsapp_message(
        sender="manager",
        body=body,
        msg_type=msg_type,
        driver_name=sender_name,
        media_data_url=media_data_url,
        metadata=meta,
    )
    asyncio.create_task(
        publish_ntfy_message(
            title=f"👩‍💼 {sender_name}",
            message=body[:240],
            tags=["briefcase", "raju-ops-chat"],
            priority="high",
        )
    )
    await ACTIVE_SESSIONS.broadcast_erp_state()
    return {"ok": True, "message": msg, "state": get_full_state()}


@app.post("/api/chat/messages/{msg_id}/consume")
async def api_chat_consume_message(msg_id: str, body: ConsumeMessageBody):
    """Snapchat-style View-Once consumption: wipes sensitive message content & media once opened."""
    res = consume_whatsapp_message(msg_id, viewer=body.viewer or "Recipient")
    if not res:
        raise HTTPException(status_code=404, detail="Message not found")
    await ACTIVE_SESSIONS.broadcast_erp_state()
    return {"ok": True, "message": res, "state": get_full_state()}


@app.post("/api/chat/security-event")
async def api_chat_security_event(body: SecurityEventBody):
    """Logs a Snapchat-style security alert (e.g. Snap Shield enabled or screenshot attempt) in Ops Chat."""
    append_audit_log(
        actor=body.actor,
        role="SYSTEM",
        action=body.event_type,
        target_id="secure-ops-chat",
        summary=body.detail,
    )
    return {"ok": True}


@app.post("/api/chat/direct-send")
async def api_chat_direct_send(
    sender_role: str = Form(default="DRIVER"),
    sender_name: str = Form(default="Raju Kumar"),
    text: Optional[str] = Form(default=None),
    audio: Optional[UploadFile] = File(default=None),
    document: Optional[UploadFile] = File(default=None),
    attachment_preset: str = Form(default=""),
    view_once: bool = Form(default=False),
    disappear_sec: int = Form(default=0),
):
    """
    Pure two-way Direct Messaging between Worker (DRIVER) and Owner/Manager (Priya Ma'am).
    Tagged channel_scope='direct' so private Worker <-> AI Assistant chats NEVER leak into Priya's inbox,
    and Direct messages NEVER trigger unwanted AI bot spam!
    """
    import base64 as _b64
    import time as _time

    role_up = (sender_role or "DRIVER").strip().upper()
    is_mgr = role_up == "MANAGER"
    sender_key = "manager" if is_mgr else "driver"
    display_sender = (sender_name or ("Priya Sharma (Owner)" if is_mgr else "Raju Kumar")).strip()

    if is_mgr and attachment_preset:
        return await api_chat_manager_send(
            text=text,
            audio=audio,
            document=document,
            attachment_preset=attachment_preset,
            sender_name=display_sender,
            view_once=view_once,
            disappear_sec=disappear_sec,
        )

    clean_text = (text or "").strip()
    msg_type = "text"
    media_data_url: Optional[str] = None
    body = clean_text
    meta: Dict[str, Any] = {
        "sender_label": display_sender,
        "verified": True,
        "channel_scope": "direct",
        "forwarded_to_owner": not is_mgr,
    }
    if view_once:
        meta["view_once"] = True
        meta["snap_protected"] = True
    if disappear_sec and int(disappear_sec) > 0:
        meta["disappear_sec"] = int(disappear_sec)
        meta["expires_at_ts"] = _time.time() + int(disappear_sec)
        meta["snap_protected"] = True

    if audio is not None:
        audio_bytes = await audio.read()
        if audio_bytes:
            audio_mime = (audio.content_type or "audio/mp4").split(";")[0].strip()
            if audio_mime in {"audio/m4a", "audio/x-m4a", "application/octet-stream"}:
                audio_mime = "audio/mp4"
            msg_type = "audio"
            media_data_url = f"data:{audio_mime};base64,{_b64.b64encode(audio_bytes).decode('ascii')}"
            meta["mime_type"] = audio_mime
            tr_info = await transcribe_audio_note(audio_bytes, audio_mime)
            tr = tr_info.get("transcript", "")
            eng = tr_info.get("english_note", "")
            lang = tr_info.get("detected_language", "")
            if tr:
                meta["transcript"] = tr
                meta["english_note"] = eng or tr
                meta["detected_language"] = lang or "Voice"
                body = f'🎤 "{tr}"' + (f"\n📝 {eng}" if eng and eng.lower() != tr.lower() else "")
            else:
                body = clean_text or f"🎤 Voice message from {display_sender} (Tap ▶️ to play)"
    elif document is not None:
        doc_bytes = await document.read()
        if doc_bytes:
            doc_name = (document.filename or "Attachment.pdf").strip()
            doc_mime = (document.content_type or "application/pdf").split(";")[0].strip()
            msg_type = "image" if doc_mime.startswith("image/") else "document"
            media_data_url = f"data:{doc_mime};base64,{_b64.b64encode(doc_bytes).decode('ascii')}"
            meta["file_name"] = doc_name
            meta["mime_type"] = doc_mime
            meta["file_size_bytes"] = len(doc_bytes)
            body = clean_text or f"📄 {doc_name}"

    if not body and not media_data_url:
        raise HTTPException(status_code=400, detail="Message text, audio, or document required")

    msg = add_whatsapp_message(
        sender=sender_key,
        body=body,
        msg_type=msg_type,
        driver_name=display_sender,
        media_data_url=media_data_url,
        metadata=meta,
    )
    target_label = "Worker" if is_mgr else "Priya Ma'am"
    asyncio.create_task(
        publish_ntfy_message(
            title=f"💬 {display_sender} → {target_label}",
            message=body[:240],
            tags=["speech_balloon", "raju-direct-chat"],
            priority="high",
        )
    )
    await ACTIVE_SESSIONS.broadcast_erp_state()
    return {"ok": True, "message": msg, "state": get_full_state()}


# --- WHATSAPP-STYLE IN-APP TWO-WAY VOIP CALLING (WORKER <-> PRIYA MA'AM) ---
class CallInitiateBody(BaseModel):
    caller_role: str = "DRIVER"  # DRIVER | MANAGER
    caller_name: str = "Raju Kumar"
    callee_role: str = "MANAGER"
    callee_name: str = "Priya Sharma"


class CallAcceptBody(BaseModel):
    acceptor_name: str = "Priya Sharma"


class CallEndBody(BaseModel):
    ended_by: str = "User"
    reason: str = "ended"


@app.get("/api/call/active")
async def api_call_active():
    return {"active_call": VOIP_CALLS.get_active_call()}


@app.post("/api/call/initiate")
async def api_call_initiate(body: CallInitiateBody):
    call = await VOIP_CALLS.initiate_call(
        caller_role=body.caller_role,
        caller_name=body.caller_name,
        callee_role=body.callee_role,
        callee_name=body.callee_name,
    )
    asyncio.create_task(
        publish_ntfy_message(
            title=f"📞 Incoming Call: {call['caller_name']}",
            message=f"{call['caller_name']} is calling you in Raju Bhai Ops Chat. Open the app to pick up!",
            tags=["telephone_receiver", "raju-call"],
            priority="urgent",
        )
    )
    return {"ok": True, "call": call}


@app.post("/api/call/{call_id}/accept")
async def api_call_accept(call_id: str, body: CallAcceptBody):
    call = await VOIP_CALLS.accept_call(call_id, acceptor_name=body.acceptor_name)
    if not call:
        raise HTTPException(status_code=404, detail="Call not found or already ended")
    return {"ok": True, "call": call}


@app.post("/api/call/{call_id}/end")
async def api_call_end(call_id: str, body: CallEndBody):
    call = await VOIP_CALLS.end_call(call_id, ended_by=body.ended_by, reason=body.reason)
    if call:
        dur = int(call.get("duration_sec") or 0)
        mins, secs = divmod(dur, 60)
        label = (
            f"📞 In-App Voice Call ({mins:02d}:{secs:02d}) — {call['caller_name']} ↔ {call['callee_name']}"
            if dur > 0
            else f"📵 Missed / Declined Call — {call['caller_name']} → {call['callee_name']}"
        )
        add_whatsapp_message(
            sender="manager" if call["caller_role"] == "MANAGER" else "driver",
            body=label,
            msg_type="text",
            driver_name=call["caller_name"],
            metadata={
                "channel_scope": "direct",
                "sender_label": call["caller_name"],
                "call_id": call_id,
                "call_duration_sec": dur,
            },
        )
        await ACTIVE_SESSIONS.broadcast_erp_state()
    return {"ok": True, "call": call}


@app.websocket("/ws/p2p-call/{call_id}/{role}")
async def ws_p2p_call(websocket: WebSocket, call_id: str, role: str):
    """Ultra-low-latency full-duplex VoIP relay (supports zero-copy binary μ-law/PCM frames + JSON control/fallback)."""
    await websocket.accept()
    role_key = (role or "DRIVER").upper()
    await VOIP_CALLS.attach_ws(call_id, role_key, websocket)
    try:
        while True:
            packet = await websocket.receive()
            if packet.get("type") == "websocket.disconnect":
                break
            raw_bytes = packet.get("bytes")
            if raw_bytes:
                await VOIP_CALLS.relay_bytes_to_peer(call_id, role_key, raw_bytes)
                continue
            raw_text = packet.get("text")
            if not raw_text:
                continue
            try:
                msg = json.loads(raw_text)
            except Exception:
                continue
            mtype = msg.get("type")
            if mtype in {"audio_chunk", "audio"}:
                await VOIP_CALLS.relay_to_peer(
                    call_id,
                    role_key,
                    {"type": "audio_chunk", "data": msg.get("data", ""), "from": role_key},
                )
            elif mtype == "ping":
                await websocket.send_json({"type": "pong"})
            elif mtype == "mute_state":
                await VOIP_CALLS.relay_to_peer(
                    call_id,
                    role_key,
                    {"type": "peer_muted", "muted": bool(msg.get("muted", False)), "from": role_key},
                )
    except Exception:
        pass
    finally:
        await VOIP_CALLS.detach_ws(call_id, role_key)


# --- Real Meta WhatsApp Cloud API Webhook Endpoints ---
@app.get("/webhook/whatsapp")
async def verify_whatsapp_webhook(
    hub_mode: Optional[str] = Query(default=None, alias="hub.mode"),
    hub_verify_token: Optional[str] = Query(default=None, alias="hub.verify_token"),
    hub_challenge: Optional[str] = Query(default=None, alias="hub.challenge"),
):
    expected = os.getenv("WHATSAPP_VERIFY_TOKEN", "deliverex_hackathon_verify_2026")
    if hub_mode == "subscribe" and hub_verify_token == expected and hub_challenge:
        return PlainTextResponse(content=hub_challenge)
    raise HTTPException(status_code=403, detail="Webhook verification failed")


@app.post("/webhook/whatsapp")
async def receive_whatsapp_webhook(
    request: Request,
    x_hub_signature_256: Optional[str] = Header(default=None, alias="X-Hub-Signature-256"),
):
    """
    Receives real Meta WhatsApp Cloud API webhooks (audio voice notes, images, or text messages),
    verifies X-Hub-Signature-256 when WHATSAPP_APP_SECRET is configured, downloads media from
    Meta Graph API, runs DeliverEx Ops Agent workflow, updates Tally/SAP ERP, and replies.
    """
    raw_body = await request.body()
    app_secret = os.getenv("WHATSAPP_APP_SECRET", "").strip()
    if app_secret:
        if not x_hub_signature_256 or not x_hub_signature_256.startswith("sha256="):
            raise HTTPException(status_code=403, detail="Missing X-Hub-Signature-256 header")
        expected_sig = "sha256=" + hmac.new(
            app_secret.encode("utf-8"), raw_body, hashlib.sha256
        ).hexdigest()
        if not hmac.compare_digest(expected_sig, x_hub_signature_256):
            raise HTTPException(status_code=403, detail="Invalid X-Hub-Signature-256")

    try:
        payload = json.loads(raw_body.decode("utf-8"))
    except Exception:
        raise HTTPException(status_code=400, detail="Invalid JSON webhook payload")

    entries = payload.get("entry", [])
    processed = []

    for entry in entries:
        for change in entry.get("changes", []):
            value = change.get("value", {})
            messages = value.get("messages", [])
            contacts = value.get("contacts", [])
            driver_name = (
                contacts[0].get("profile", {}).get("name", "Raju Kumar")
                if contacts
                else "Raju Kumar"
            )

            for msg in messages:
                sender = msg.get("from", "")
                msg_type = msg.get("type")
                audio_bytes = None
                mime_type = "audio/ogg"
                image_bytes = None
                image_mime_type = "image/jpeg"
                fallback_text = None
                token = os.getenv("WHATSAPP_ACCESS_TOKEN", "").strip()

                if msg_type == "audio":
                    media_id = msg.get("audio", {}).get("id")
                    mime_type = msg.get("audio", {}).get("mime_type", "audio/ogg")
                    if media_id and token:
                        async with httpx.AsyncClient(timeout=20.0) as client:
                            meta_res = await client.get(
                                f"https://graph.facebook.com/v21.0/{media_id}",
                                headers={"Authorization": f"Bearer {token}"},
                            )
                            if meta_res.is_success:
                                media_url = meta_res.json().get("url")
                                if media_url:
                                    bin_res = await client.get(
                                        media_url,
                                        headers={"Authorization": f"Bearer {token}"},
                                    )
                                    if bin_res.is_success:
                                        audio_bytes = bin_res.content
                elif msg_type == "image":
                    media_id = msg.get("image", {}).get("id")
                    image_mime_type = msg.get("image", {}).get("mime_type", "image/jpeg")
                    fallback_text = msg.get("image", {}).get("caption", "") or "Damaged bags photo proof"
                    if media_id and token:
                        async with httpx.AsyncClient(timeout=20.0) as client:
                            meta_res = await client.get(
                                f"https://graph.facebook.com/v21.0/{media_id}",
                                headers={"Authorization": f"Bearer {token}"},
                            )
                            if meta_res.is_success:
                                media_url = meta_res.json().get("url")
                                if media_url:
                                    bin_res = await client.get(
                                        media_url,
                                        headers={"Authorization": f"Bearer {token}"},
                                    )
                                    if bin_res.is_success:
                                        image_bytes = bin_res.content
                elif msg_type == "text":
                    fallback_text = msg.get("text", {}).get("body", "")

                if audio_bytes or image_bytes or fallback_text:
                    res = await process_whatsapp_voice_note(
                        audio_bytes=audio_bytes,
                        mime_type=mime_type,
                        fallback_text=fallback_text,
                        driver_name=driver_name,
                        sender_phone=sender,
                        image_bytes=image_bytes,
                        image_mime_type=image_mime_type,
                    )
                    await ACTIVE_SESSIONS.broadcast_erp_state()
                    processed.append(res["erp_result"])

    return {"status": "received", "processed_count": len(processed), "processed": processed}


@app.websocket("/ws/live-call")
async def ws_live_call(
    websocket: WebSocket,
    driver_name: str = Query(default="Raju Kumar"),
    lang: str = Query(default="Hinglish"),
):
    bridge = LiveBridgeSession(websocket, driver_name=driver_name, preferred_language=lang)
    await bridge.run()
