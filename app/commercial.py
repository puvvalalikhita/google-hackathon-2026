import csv
import hashlib
import hmac
import io
import json
import os
import re
import urllib.parse
import uuid
from datetime import datetime, timezone
from typing import Any, Dict, List, Optional

import httpx

from app.database import append_audit_log, find_customer, get_conn, get_full_state

DEFAULT_TENANT_ID = "default"
_PIN_SALT = "deliverex_pin_salt_v1"


def _now_iso() -> str:
    return datetime.now(timezone.utc).astimezone().strftime("%Y-%m-%d %H:%M:%S")


def _hash_pin(pin: str) -> str:
    return hashlib.sha256(f"{_PIN_SALT}:{pin.strip()}".encode("utf-8")).hexdigest()


def _verify_pin(pin: str, pin_hash: str) -> bool:
    return hmac.compare_digest(_hash_pin(pin), pin_hash or "")


def ensure_commercial_tables(force_reseed: bool = False) -> None:
    """Initializes multi-tenant SaaS, RBAC users, custom SOPs, usage metering, and UPI payment tables."""
    conn = get_conn()
    cur = conn.cursor()
    cur.executescript(
        """
        CREATE TABLE IF NOT EXISTS tenants (
            tenant_id TEXT PRIMARY KEY,
            company_name TEXT NOT NULL,
            gstin TEXT NOT NULL DEFAULT '',
            upi_vpa TEXT NOT NULL DEFAULT '',
            city TEXT NOT NULL DEFAULT '',
            plan TEXT NOT NULL DEFAULT 'GROWTH',
            discount_auto_limit_inr INTEGER NOT NULL DEFAULT 200,
            cash_auto_limit_inr INTEGER NOT NULL DEFAULT 50000,
            tally_host_url TEXT NOT NULL DEFAULT 'http://127.0.0.1:9000',
            voice_idle_timeout_sec INTEGER NOT NULL DEFAULT 120,
            monthly_voice_quota_min INTEGER NOT NULL DEFAULT 600,
            created_at TEXT NOT NULL
        );

        CREATE TABLE IF NOT EXISTS users (
            user_id TEXT PRIMARY KEY,
            tenant_id TEXT NOT NULL DEFAULT 'default',
            name TEXT NOT NULL,
            phone TEXT NOT NULL,
            role TEXT NOT NULL,
            pin_hash TEXT NOT NULL,
            active INTEGER NOT NULL DEFAULT 1,
            created_at TEXT NOT NULL
        );

        CREATE TABLE IF NOT EXISTS tenant_policies (
            policy_id TEXT NOT NULL,
            tenant_id TEXT NOT NULL DEFAULT 'default',
            title TEXT NOT NULL,
            category TEXT NOT NULL,
            keywords_json TEXT NOT NULL,
            rule TEXT NOT NULL,
            auto_limit_inr INTEGER,
            escalation_owner TEXT NOT NULL,
            updated_at TEXT NOT NULL,
            PRIMARY KEY (tenant_id, policy_id)
        );

        CREATE TABLE IF NOT EXISTS usage_metrics (
            usage_id TEXT PRIMARY KEY,
            tenant_id TEXT NOT NULL DEFAULT 'default',
            timestamp TEXT NOT NULL,
            actor TEXT NOT NULL,
            channel TEXT NOT NULL,
            duration_sec INTEGER NOT NULL DEFAULT 0,
            turns INTEGER NOT NULL DEFAULT 1,
            estimated_cost_inr REAL NOT NULL DEFAULT 0.0,
            notes TEXT NOT NULL DEFAULT ''
        );

        CREATE TABLE IF NOT EXISTS upi_payments (
            payment_id TEXT PRIMARY KEY,
            tenant_id TEXT NOT NULL DEFAULT 'default',
            created_at TEXT NOT NULL,
            customer_id TEXT NOT NULL,
            customer_name TEXT NOT NULL,
            invoice_id TEXT NOT NULL,
            amount_inr INTEGER NOT NULL,
            upi_vpa TEXT NOT NULL,
            upi_uri TEXT NOT NULL,
            status TEXT NOT NULL DEFAULT 'PENDING',
            utr_ref TEXT
        );
        """
    )

    now = _now_iso()
    if force_reseed:
        cur.execute("DELETE FROM tenants")
        cur.execute("DELETE FROM users")
        cur.execute("DELETE FROM tenant_policies")
        cur.execute("DELETE FROM usage_metrics")
        cur.execute("DELETE FROM upi_payments")

    # Seed default tenant if missing
    if not cur.execute("SELECT 1 FROM tenants WHERE tenant_id = ?", (DEFAULT_TENANT_ID,)).fetchone():
        cur.execute(
            """
            INSERT INTO tenants (
                tenant_id, company_name, gstin, upi_vpa, city, plan,
                discount_auto_limit_inr, cash_auto_limit_inr, tally_host_url,
                voice_idle_timeout_sec, monthly_voice_quota_min, created_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            (
                DEFAULT_TENANT_ID,
                os.getenv("COMPANY_NAME", "DeliverEx Wholesale Pvt Ltd"),
                os.getenv("COMPANY_GSTIN", "07AABCD1234F1Z5"),
                os.getenv("COMPANY_UPI_VPA", "deliverex.ops@icici"),
                "New Delhi",
                "GROWTH",
                200,
                50000,
                os.getenv("TALLY_HOST_URL", "http://127.0.0.1:9000"),
                120,
                600,
                now,
            ),
        )

    # Seed RBAC users (Driver, Manager, Owner)
    if cur.execute("SELECT COUNT(*) FROM users WHERE tenant_id = ?", (DEFAULT_TENANT_ID,)).fetchone()[0] == 0:
        owner_pin = os.getenv("OWNER_PIN", "4242").strip() or "4242"
        seed_users = [
            ("USR-DRV-01", DEFAULT_TENANT_ID, "Raju Kumar", "+91-98100-11111", "DRIVER", _hash_pin("1111"), 1, now),
            ("USR-MGR-01", DEFAULT_TENANT_ID, "Priya Sharma (Area Manager)", "+91-98100-42420", "MANAGER", _hash_pin(owner_pin), 1, now),
            ("USR-OWN-01", DEFAULT_TENANT_ID, "Vikram Mehta (Owner)", "+91-98100-99999", "OWNER", _hash_pin("9999"), 1, now),
        ]
        cur.executemany(
            "INSERT INTO users (user_id, tenant_id, name, phone, role, pin_hash, active, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
            seed_users,
        )

    # Seed editable tenant policies from defaults
    if cur.execute("SELECT COUNT(*) FROM tenant_policies WHERE tenant_id = ?", (DEFAULT_TENANT_ID,)).fetchone()[0] == 0:
        from app.policies import DEFAULT_COMPANY_POLICIES

        for p in DEFAULT_COMPANY_POLICIES:
            cur.execute(
                """
                INSERT INTO tenant_policies (
                    policy_id, tenant_id, title, category, keywords_json,
                    rule, auto_limit_inr, escalation_owner, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    p["id"],
                    DEFAULT_TENANT_ID,
                    p["title"],
                    p["category"],
                    json.dumps(p.get("keywords", [])),
                    p["rule"],
                    p.get("auto_limit_inr"),
                    p.get("escalation_owner", "Priya Sharma (Area Manager)"),
                    now,
                ),
            )

    # Seed 1 baseline usage metric entry so metering dashboard renders immediately
    if cur.execute("SELECT COUNT(*) FROM usage_metrics WHERE tenant_id = ?", (DEFAULT_TENANT_ID,)).fetchone()[0] == 0:
        cur.execute(
            """
            INSERT INTO usage_metrics (
                usage_id, tenant_id, timestamp, actor, channel, duration_sec, turns, estimated_cost_inr, notes
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            (
                "USG-SEED01",
                DEFAULT_TENANT_ID,
                now,
                "Vikram Singh",
                "GEMINI_LIVE_VOICE",
                45,
                3,
                1.85,
                "Morning settlement check-in (Bharat Traders)",
            ),
        )

    conn.commit()

    # Safe idempotent schema migrations for business use-case & rich shop fields
    for ddl in (
        "ALTER TABLE tenants ADD COLUMN owner_name TEXT NOT NULL DEFAULT 'Priya Sharma'",
        "ALTER TABLE tenants ADD COLUMN business_type TEXT NOT NULL DEFAULT 'Wholesale Distribution (Cement & Building Materials)'",
        "ALTER TABLE tenants ADD COLUMN unit_label TEXT NOT NULL DEFAULT 'bags'",
        "ALTER TABLE tenants ADD COLUMN business_use_case TEXT NOT NULL DEFAULT 'Field delivery tracking, spot cash/UPI collection, damaged goods quarantine with photo proof, and manager approval for discounts above limit.'",
        "ALTER TABLE customers ADD COLUMN owner_contact TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE customers ADD COLUMN products_notes TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE customers ADD COLUMN latitude REAL",
        "ALTER TABLE customers ADD COLUMN longitude REAL",
        "ALTER TABLE customers ADD COLUMN maps_url TEXT NOT NULL DEFAULT ''",
    ):
        try:
            cur.execute(ddl)
            conn.commit()
        except Exception:
            pass

    conn.close()


# --- TENANT & ONBOARDING ---
_DEFAULT_TENANT_FALLBACK: Dict[str, Any] = {
    "tenant_id": DEFAULT_TENANT_ID,
    "company_name": "DeliverEx Wholesale Pvt Ltd",
    "owner_name": "Priya Sharma",
    "gstin": "07AABCD1234F1Z5",
    "upi_vpa": "deliverex.ops@icici",
    "city": "New Delhi",
    "plan": "GROWTH",
    "discount_auto_limit_inr": 200,
    "cash_auto_limit_inr": 50000,
    "tally_host_url": "http://127.0.0.1:9000",
    "voice_idle_timeout_sec": 120,
    "monthly_voice_quota_min": 600,
    "business_type": "Wholesale Distribution (Cement & Building Materials)",
    "unit_label": "bags",
    "business_use_case": "Field delivery tracking, spot cash/UPI collection, damaged goods quarantine with photo proof, and manager approval for discounts above limit.",
}


def get_tenant_settings(tenant_id: str = DEFAULT_TENANT_ID) -> Dict[str, Any]:
    from app.database import _get_firestore_store

    fs = _get_firestore_store()
    if fs is not None:
        doc = fs.get_tenant_settings(tenant_id)
        if doc:
            return {**_DEFAULT_TENANT_FALLBACK, **doc}

    ensure_commercial_tables()
    conn = get_conn()
    row = conn.execute("SELECT * FROM tenants WHERE tenant_id = ?", (tenant_id,)).fetchone()
    if not row:
        row = conn.execute("SELECT * FROM tenants ORDER BY created_at ASC LIMIT 1").fetchone()
    conn.close()
    merged = {**_DEFAULT_TENANT_FALLBACK, **(dict(row) if row else {})}
    if fs is not None:
        try:
            fs.upsert_tenant_settings(merged)
        except Exception:
            pass
    return merged


def list_tenants() -> List[Dict[str, Any]]:
    ensure_commercial_tables()
    conn = get_conn()
    rows = [dict(r) for r in conn.execute("SELECT * FROM tenants ORDER BY created_at ASC").fetchall()]
    conn.close()
    return rows


def update_tenant_settings(updates: Dict[str, Any], actor: str = "Owner", tenant_id: str = DEFAULT_TENANT_ID) -> Dict[str, Any]:
    from app.database import _get_firestore_store

    ensure_commercial_tables()
    before = get_tenant_settings(tenant_id)
    allowed = {
        "company_name", "owner_name", "gstin", "upi_vpa", "city", "plan",
        "discount_auto_limit_inr", "cash_auto_limit_inr",
        "tally_host_url", "voice_idle_timeout_sec", "monthly_voice_quota_min",
        "business_type", "unit_label", "business_use_case",
    }
    clean = {k: v for k, v in updates.items() if k in allowed and v is not None}
    if "owner_name" in clean:
        clean["owner_name"] = str(clean["owner_name"]).strip()
        if not clean["owner_name"]:
            clean.pop("owner_name", None)
    if not clean:
        return before

    conn = get_conn()
    set_clause = ", ".join(f"{k} = ?" for k in clean.keys())
    conn.execute(f"UPDATE tenants SET {set_clause} WHERE tenant_id = ?", (*clean.values(), tenant_id))

    if "owner_name" in clean:
        new_owner = clean["owner_name"]
        conn.execute(
            "UPDATE users SET name = ? WHERE tenant_id = ? AND user_id = 'USR-MGR-01'",
            (new_owner, tenant_id),
        )
        conn.execute(
            "UPDATE tenant_policies SET escalation_owner = ?, updated_at = ? WHERE tenant_id = ?",
            (new_owner, _now_iso(), tenant_id),
        )

    # Keep SOP-4.2 auto_limit_inr synced when discount_auto_limit_inr changes
    if "discount_auto_limit_inr" in clean:
        new_cap = int(clean["discount_auto_limit_inr"])
        conn.execute(
            """
            UPDATE tenant_policies
            SET auto_limit_inr = ?,
                rule = ?,
                updated_at = ?
            WHERE tenant_id = ? AND policy_id = 'SOP-4.2'
            """,
            (
                new_cap,
                (
                    f"Field delivery agents may auto-approve spot cash discounts up to Rs {new_cap} per invoice. "
                    f"Any discount above Rs {new_cap} MUST be escalated to Area Manager for 1-tap approval "
                    "before closing the invoice in Tally/SAP."
                ),
                _now_iso(),
                tenant_id,
            ),
        )
    conn.commit()
    conn.close()

    after = {**before, **clean}
    fs = _get_firestore_store()
    if fs is not None:
        fs.upsert_tenant_settings(after)

    append_audit_log(
        actor=actor,
        role="OWNER",
        action="TENANT_SETTINGS_UPDATED",
        target_id=tenant_id,
        summary=f"Updated workspace settings for {after['company_name']} ({after.get('business_type', '')}, discount cap Rs {after['discount_auto_limit_inr']})",
        before_obj=before,
        after_obj=after,
    )
    return after


def register_tenant(
    company_name: str,
    owner_name: str,
    owner_phone: str,
    owner_pin: str,
    *,
    gstin: str = "",
    upi_vpa: str = "",
    city: str = "India",
    plan: str = "STARTER",
) -> Dict[str, Any]:
    ensure_commercial_tables()
    slug = re.sub(r"[^a-z0-9]+", "-", company_name.lower()).strip("-")[:18] or "tenant"
    tenant_id = f"{slug}-{uuid.uuid4().hex[:4]}"
    user_id = f"USR-{uuid.uuid4().hex[:6].upper()}"
    now = _now_iso()

    conn = get_conn()
    conn.execute(
        """
        INSERT INTO tenants (
            tenant_id, company_name, gstin, upi_vpa, city, plan,
            discount_auto_limit_inr, cash_auto_limit_inr, tally_host_url,
            voice_idle_timeout_sec, monthly_voice_quota_min, created_at
        ) VALUES (?, ?, ?, ?, ?, ?, 200, 50000, 'http://127.0.0.1:9000', 120, 600, ?)
        """,
        (tenant_id, company_name.strip(), gstin.strip(), upi_vpa.strip(), city.strip(), plan.upper(), now),
    )
    conn.execute(
        """
        INSERT INTO users (user_id, tenant_id, name, phone, role, pin_hash, active, created_at)
        VALUES (?, ?, ?, ?, 'OWNER', ?, 1, ?)
        """,
        (user_id, tenant_id, owner_name.strip(), owner_phone.strip(), _hash_pin(owner_pin), now),
    )
    from app.policies import DEFAULT_COMPANY_POLICIES

    for p in DEFAULT_COMPANY_POLICIES:
        conn.execute(
            """
            INSERT INTO tenant_policies (
                policy_id, tenant_id, title, category, keywords_json,
                rule, auto_limit_inr, escalation_owner, updated_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            (
                p["id"],
                tenant_id,
                p["title"],
                p["category"],
                json.dumps(p.get("keywords", [])),
                p["rule"],
                p.get("auto_limit_inr"),
                owner_name.strip(),
                now,
            ),
        )
    conn.commit()
    conn.close()
    append_audit_log(
        actor=owner_name.strip(),
        role="OWNER",
        action="TENANT_REGISTERED",
        target_id=tenant_id,
        summary=f"Onboarded new company workspace: {company_name.strip()} ({plan.upper()})",
    )
    return {"tenant": get_tenant_settings(tenant_id), "owner_user_id": user_id}


# --- RBAC USERS ---
def list_tenant_users(tenant_id: str = DEFAULT_TENANT_ID) -> List[Dict[str, Any]]:
    ensure_commercial_tables()
    conn = get_conn()
    rows = conn.execute(
        "SELECT user_id, tenant_id, name, phone, role, active, created_at FROM users WHERE tenant_id = ? ORDER BY role DESC, name ASC",
        (tenant_id,),
    ).fetchall()
    conn.close()
    return [dict(r) for r in rows]


def authenticate_user_pin(pin: str, role: Optional[str] = None, phone: Optional[str] = None, tenant_id: str = DEFAULT_TENANT_ID) -> Optional[Dict[str, Any]]:
    ensure_commercial_tables()
    conn = get_conn()
    params: List[Any] = [tenant_id]
    query = "SELECT * FROM users WHERE tenant_id = ? AND active = 1"
    if role:
        query += " AND UPPER(role) = ?"
        params.append(role.strip().upper())
    if phone:
        query += " AND phone = ?"
        params.append(phone.strip())
    rows = conn.execute(query, params).fetchall()
    conn.close()

    for r in rows:
        if _verify_pin(pin, r["pin_hash"]):
            return {
                "user_id": r["user_id"],
                "tenant_id": r["tenant_id"],
                "name": r["name"],
                "phone": r["phone"],
                "role": r["role"],
            }
    return None


def upsert_tenant_user(name: str, phone: str, role: str, pin: str, actor: str = "Owner", tenant_id: str = DEFAULT_TENANT_ID) -> Dict[str, Any]:
    ensure_commercial_tables()
    role_up = role.strip().upper()
    if role_up not in {"DRIVER", "MANAGER", "OWNER"}:
        raise ValueError("role must be DRIVER, MANAGER, or OWNER")
    user_id = f"USR-{role_up[:3]}-{uuid.uuid4().hex[:4].upper()}"
    now = _now_iso()
    conn = get_conn()
    conn.execute(
        """
        INSERT INTO users (user_id, tenant_id, name, phone, role, pin_hash, active, created_at)
        VALUES (?, ?, ?, ?, ?, ?, 1, ?)
        """,
        (user_id, tenant_id, name.strip(), phone.strip(), role_up, _hash_pin(pin), now),
    )
    conn.commit()
    conn.close()
    append_audit_log(
        actor=actor,
        role="OWNER",
        action="USER_CREATED",
        target_id=user_id,
        summary=f"Added {role_up} user {name.strip()} ({phone.strip()})",
    )
    return {"user_id": user_id, "tenant_id": tenant_id, "name": name.strip(), "phone": phone.strip(), "role": role_up}


# --- EDITABLE SOP POLICIES ---
def get_tenant_policies(tenant_id: str = DEFAULT_TENANT_ID) -> List[Dict[str, Any]]:
    ensure_commercial_tables()
    conn = get_conn()
    rows = conn.execute(
        "SELECT * FROM tenant_policies WHERE tenant_id = ? ORDER BY policy_id ASC",
        (tenant_id,),
    ).fetchall()
    conn.close()
    out: List[Dict[str, Any]] = []
    for r in rows:
        try:
            kws = json.loads(r["keywords_json"] or "[]")
        except Exception:
            kws = []
        out.append(
            {
                "id": r["policy_id"],
                "title": r["title"],
                "category": r["category"],
                "keywords": kws,
                "rule": r["rule"],
                "auto_limit_inr": r["auto_limit_inr"],
                "escalation_owner": r["escalation_owner"],
                "updated_at": r["updated_at"],
            }
        )
    return out


def upsert_tenant_policy(policy: Dict[str, Any], actor: str = "Owner", tenant_id: str = DEFAULT_TENANT_ID) -> Dict[str, Any]:
    ensure_commercial_tables()
    pid = str(policy.get("id") or f"SOP-{uuid.uuid4().hex[:3].upper()}").strip()
    title = str(policy.get("title") or "Custom SOP Rule").strip()
    category = str(policy.get("category") or "custom").strip().lower()
    raw_kw = policy.get("keywords") or []
    if isinstance(raw_kw, str):
        keywords = [k.strip().lower() for k in raw_kw.split(",") if k.strip()]
    else:
        keywords = [str(k).strip().lower() for k in raw_kw if str(k).strip()]
    rule = str(policy.get("rule") or "").strip()
    auto_limit = policy.get("auto_limit_inr")
    auto_limit_int = int(auto_limit) if auto_limit not in (None, "") else None
    owner = str(policy.get("escalation_owner") or "Priya Sharma (Area Manager)").strip()
    now = _now_iso()

    conn = get_conn()
    conn.execute(
        """
        INSERT INTO tenant_policies (
            policy_id, tenant_id, title, category, keywords_json,
            rule, auto_limit_inr, escalation_owner, updated_at
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
        ON CONFLICT(tenant_id, policy_id) DO UPDATE SET
            title=excluded.title,
            category=excluded.category,
            keywords_json=excluded.keywords_json,
            rule=excluded.rule,
            auto_limit_inr=excluded.auto_limit_inr,
            escalation_owner=excluded.escalation_owner,
            updated_at=excluded.updated_at
        """,
        (pid, tenant_id, title, category, json.dumps(keywords), rule, auto_limit_int, owner, now),
    )
    if pid == "SOP-4.2" and auto_limit_int is not None:
        conn.execute(
            "UPDATE tenants SET discount_auto_limit_inr = ? WHERE tenant_id = ?",
            (auto_limit_int, tenant_id),
        )
    conn.commit()
    conn.close()
    append_audit_log(
        actor=actor,
        role="OWNER",
        action="POLICY_UPDATED",
        target_id=pid,
        summary=f"Saved SOP {pid}: {title} (auto limit: {auto_limit_int})",
    )
    return {
        "id": pid,
        "title": title,
        "category": category,
        "keywords": keywords,
        "rule": rule,
        "auto_limit_inr": auto_limit_int,
        "escalation_owner": owner,
    }


def get_discount_auto_limit(tenant_id: str = DEFAULT_TENANT_ID) -> int:
    try:
        settings = get_tenant_settings(tenant_id)
        return max(0, int(settings.get("discount_auto_limit_inr") or 200))
    except Exception:
        return 200


def resolve_coords_from_text_or_url(raw_input: str) -> Optional[Dict[str, Any]]:
    """
    Extracts exact (lat, lng) from:
      1) Raw "lat, lng" coordinates
      2) Full Google Maps URLs (prioritizing !3dLAT!4dLNG exact place pin over @LAT,LNG viewport!)
      3) Shortened Google Maps URLs (maps.app.goo.gl / goo.gl/maps) by following HTTP redirect
      4) Free-text address / shop name via OpenStreetMap Nominatim (India-biased)
    """
    import urllib.parse as _up
    import urllib.request as _ur

    s = (raw_input or "").strip()
    if not s:
        return None

    def _parse_coords(text: str) -> Optional[tuple[float, float]]:
        m = (
            re.search(r"!3d(-?\d+\.\d+)!4d(-?\d+\.\d+)", text)
            or re.search(r"[?&](?:q|ll|destination|query)=(-?\d+\.\d+),(-?\d+\.\d+)", text)
            or re.search(r"@(-?\d+\.\d+),(-?\d+\.\d+)", text)
            or re.search(r"^\s*(-?\d+\.\d+)\s*,\s*(-?\d+\.\d+)\s*$", text)
        )
        if not m:
            return None
        try:
            lat, lng = float(m.group(1)), float(m.group(2))
            if -90.0 <= lat <= 90.0 and -180.0 <= lng <= 180.0:
                return (round(lat, 6), round(lng, 6))
        except Exception:
            pass
        return None

    parsed = _parse_coords(s)
    if parsed:
        return {"lat": parsed[0], "lng": parsed[1], "source": "coords", "resolved_url": s}

    # Resolve shortened Google Maps links (maps.app.goo.gl / goo.gl/maps)
    if s.startswith("http://") or s.startswith("https://"):
        try:
            req = _ur.Request(s, headers={"User-Agent": "Mozilla/5.0 RajuBhaiOps/2.5"})
            with _ur.urlopen(req, timeout=5.0) as resp:
                final_url = resp.geturl() or s
                parsed = _parse_coords(final_url)
                if parsed:
                    return {"lat": parsed[0], "lng": parsed[1], "source": "google_maps_redirect", "resolved_url": final_url}
                # Some Google Maps share pages embed the exact coordinates in meta/HTML
                snippet = resp.read(32768).decode("utf-8", errors="ignore")
                parsed = _parse_coords(snippet)
                if parsed:
                    return {"lat": parsed[0], "lng": parsed[1], "source": "google_maps_page", "resolved_url": final_url}
        except Exception:
            pass
        return None

    # Geocode free-text address using Nominatim (exact street/locality search)
    for query in (f"{s}, India" if "india" not in s.lower() else s, s):
        try:
            geo_url = f"https://nominatim.openstreetmap.org/search?format=json&limit=1&addressdetails=1&q={_up.quote_plus(query)}"
            req = _ur.Request(geo_url, headers={"User-Agent": "RajuBhaiOpsApp/2.5 (field-ops)"})
            with _ur.urlopen(req, timeout=4.0) as resp:
                items = json.loads(resp.read().decode("utf-8"))
                if items:
                    return {
                        "lat": round(float(items[0]["lat"]), 6),
                        "lng": round(float(items[0]["lon"]), 6),
                        "display_name": items[0].get("display_name", ""),
                        "source": "nominatim",
                    }
        except Exception:
            pass
    return None


# --- CUSTOMER & SKU ONBOARDING (CSV + SINGLE) ---
def upsert_customer_record(data: Dict[str, Any], actor: str = "Owner") -> Dict[str, Any]:
    from app.database import _get_firestore_store

    name = str(data.get("name") or "").strip()
    if not name:
        raise ValueError("Customer name is required")
    cid = str(data.get("customer_id") or f"CUST-{uuid.uuid4().hex[:4].upper()}").strip()
    aliases = str(data.get("aliases") or name.lower()).strip()
    location = str(data.get("location") or "Local Wholesale Market").strip()
    route = str(data.get("route") or "Route-1").strip()
    phone = str(data.get("phone") or "+91-98000-00000").strip()
    invoice_id = str(data.get("pending_invoice_id") or f"INV-{uuid.uuid4().hex[:4].upper()}").strip()
    inv_amt = int(float(data.get("invoice_amount") or data.get("balance_due") or 10000))
    bags = int(float(data.get("expected_bags") or 20))
    sku = str(data.get("sku_code") or "SKU-CEM-50").strip()
    bal = int(float(data.get("balance_due") if data.get("balance_due") not in (None, "") else inv_amt))
    credit = int(float(data.get("credit_limit") or 50000))
    status = str(data.get("status") or "OUT_FOR_DELIVERY").strip()
    owner_contact = str(data.get("owner_contact") or "").strip()
    products_notes = str(data.get("products_notes") or "").strip()
    maps_url = str(data.get("maps_url") or "").strip()
    lat_val = data.get("latitude")
    lng_val = data.get("longitude")
    latitude = float(lat_val) if lat_val not in (None, "") else None
    longitude = float(lng_val) if lng_val not in (None, "") else None

    # Auto-extract exact GPS coordinates from Google Maps URL (including maps.app.goo.gl short links) or address
    if (latitude is None or longitude is None) and maps_url:
        geo = resolve_coords_from_text_or_url(maps_url)
        if geo:
            latitude = geo["lat"]
            longitude = geo["lng"]
    if (latitude is None or longitude is None) and location and location.lower() not in {"local wholesale market", "wholesale market", "main market"}:
        geo = resolve_coords_from_text_or_url(location)
        if geo:
            latitude = geo["lat"]
            longitude = geo["lng"]

    if not maps_url:
        from urllib.parse import quote_plus

        if latitude is not None and longitude is not None:
            maps_url = f"https://www.google.com/maps/search/?api=1&query={latitude},{longitude}"
        else:
            q_addr = quote_plus(f"{name}, {location}")
            maps_url = f"https://www.google.com/maps/search/?api=1&query={q_addr}"
    elif re.match(r"^\s*-?\d+\.\d+\s*,\s*-?\d+\.\d+\s*$", maps_url) and latitude is not None and longitude is not None:
        maps_url = f"https://www.google.com/maps/search/?api=1&query={latitude},{longitude}"

    customer_doc = {
        "customer_id": cid,
        "name": name,
        "aliases": aliases,
        "location": location,
        "route": route,
        "phone": phone,
        "pending_invoice_id": invoice_id,
        "invoice_amount": inv_amt,
        "expected_bags": bags,
        "sku_code": sku,
        "balance_due": bal,
        "credit_limit": credit,
        "status": status,
        "owner_contact": owner_contact,
        "products_notes": products_notes,
        "latitude": latitude,
        "longitude": longitude,
        "maps_url": maps_url,
    }

    fs = _get_firestore_store()
    if fs is not None:
        fs.upsert_customer(customer_doc)

    # Also mirror in local SQLite (when customers table exists) so local/hybrid queries stay aligned
    try:
        ensure_commercial_tables()
        conn = get_conn()
        conn.execute(
            """
            INSERT INTO customers (
                customer_id, name, aliases, location, route, phone,
                pending_invoice_id, invoice_amount, expected_bags, sku_code,
                balance_due, credit_limit, status, owner_contact, products_notes,
                latitude, longitude, maps_url
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(customer_id) DO UPDATE SET
                name=excluded.name,
                aliases=excluded.aliases,
                location=excluded.location,
                route=excluded.route,
                phone=excluded.phone,
                pending_invoice_id=excluded.pending_invoice_id,
                invoice_amount=excluded.invoice_amount,
                expected_bags=excluded.expected_bags,
                sku_code=excluded.sku_code,
                balance_due=excluded.balance_due,
                credit_limit=excluded.credit_limit,
                status=excluded.status,
                owner_contact=excluded.owner_contact,
                products_notes=excluded.products_notes,
                latitude=excluded.latitude,
                longitude=excluded.longitude,
                maps_url=excluded.maps_url
            """,
            (
                cid, name, aliases, location, route, phone, invoice_id, inv_amt, bags, sku,
                bal, credit, status, owner_contact, products_notes, latitude, longitude, maps_url,
            ),
        )
        conn.commit()
        conn.close()
    except Exception:
        if fs is None:
            raise

    append_audit_log(
        actor=actor,
        role="OWNER",
        action="CUSTOMER_ONBOARDED",
        target_id=cid,
        summary=f"Onboarded/updated shop {name} ({invoice_id}, Rs {bal:,} due)",
    )
    return customer_doc


def import_customers_csv(csv_text: str, actor: str = "Owner") -> Dict[str, Any]:
    raw_text = (csv_text or "").strip()
    if not raw_text:
        return {"imported_count": 0, "imported": [], "errors": ["Empty shop list"]}

    lines = [ln.strip() for ln in raw_text.splitlines() if ln.strip()]
    first_low = lines[0].lower()
    has_header = any(k in first_low for k in ("name", "shop", "customer_name")) and ("," in first_low)

    imported: List[Dict[str, Any]] = []
    errors: List[str] = []

    if has_header:
        reader = csv.DictReader(io.StringIO(raw_text))
        for idx, row in enumerate(reader, start=2):
            norm = {(k or "").strip().lower(): (v or "").strip() for k, v in row.items()}
            name = norm.get("name") or norm.get("shop") or norm.get("customer_name") or ""
            if not name:
                errors.append(f"Row {idx}: missing customer name")
                continue
            try:
                rec = upsert_customer_record(
                    {
                        "customer_id": norm.get("customer_id") or norm.get("id") or None,
                        "name": name,
                        "aliases": norm.get("aliases") or f"{name.lower()},{norm.get('location','').lower()}".strip(","),
                        "location": norm.get("location") or norm.get("city") or "Wholesale Market",
                        "route": norm.get("route") or "Route-1",
                        "phone": norm.get("phone") or "+91-98000-00000",
                        "pending_invoice_id": norm.get("invoice_id") or norm.get("pending_invoice_id") or None,
                        "invoice_amount": norm.get("invoice_amount") or norm.get("balance_due") or 12000,
                        "expected_bags": norm.get("expected_bags") or norm.get("bags") or 20,
                        "sku_code": norm.get("sku_code") or "SKU-CEM-50",
                        "balance_due": norm.get("balance_due") or norm.get("invoice_amount") or 12000,
                        "credit_limit": norm.get("credit_limit") or 50000,
                    },
                    actor=actor,
                )
                imported.append(rec)
            except Exception as exc:
                errors.append(f"Row {idx}: {exc}")
    else:
        # Friendly fallback: user typed plain shop names (one per line, or "Shop Name, Area")
        for idx, ln in enumerate(lines, start=1):
            parts = [p.strip() for p in ln.split(",") if p.strip()]
            if not parts:
                continue
            try:
                rec = upsert_customer_record(
                    {
                        "name": parts[0],
                        "location": parts[1] if len(parts) > 1 else "Wholesale Market",
                        "route": parts[2] if len(parts) > 2 else "Route-1",
                        "phone": parts[3] if len(parts) > 3 else "+91-98000-00000",
                    },
                    actor=actor,
                )
                imported.append(rec)
            except Exception as exc:
                errors.append(f"Line {idx}: {exc}")
    return {"imported_count": len(imported), "imported": imported, "errors": errors}


def upsert_sku_record(data: Dict[str, Any], actor: str = "Owner") -> Dict[str, Any]:
    from app.database import _get_firestore_store

    sku_code = str(data.get("sku_code") or "").strip().upper()
    item_name = str(data.get("item_name") or "").strip()
    if not sku_code or not item_name:
        raise ValueError("sku_code and item_name are required")
    stock = int(float(data.get("warehouse_stock") or 100))
    dmg = int(float(data.get("damaged_quarantine") or 0))
    price = int(float(data.get("unit_price") or 500))
    now = _now_iso()

    sku_doc = {
        "sku_code": sku_code,
        "item_name": item_name,
        "warehouse_stock": stock,
        "damaged_quarantine": dmg,
        "unit_price": price,
        "updated_at": now,
    }
    fs = _get_firestore_store()
    if fs is not None:
        fs.upsert_sku(sku_doc)

    try:
        conn = get_conn()
        conn.execute(
            """
            INSERT INTO inventory (sku_code, item_name, warehouse_stock, damaged_quarantine, unit_price, updated_at)
            VALUES (?, ?, ?, ?, ?, ?)
            ON CONFLICT(sku_code) DO UPDATE SET
                item_name=excluded.item_name,
                warehouse_stock=excluded.warehouse_stock,
                damaged_quarantine=excluded.damaged_quarantine,
                unit_price=excluded.unit_price,
                updated_at=excluded.updated_at
            """,
            (sku_code, item_name, stock, dmg, price, now),
        )
        conn.commit()
        conn.close()
    except Exception:
        if fs is None:
            raise

    append_audit_log(
        actor=actor,
        role="OWNER",
        action="SKU_UPSERTED",
        target_id=sku_code,
        summary=f"Saved SKU {sku_code} ({item_name}) — stock {stock}, unit Rs {price}",
    )
    return sku_doc


# --- PHASE 2: EOD CASH RECONCILIATION, TALLY PUSH, USAGE METERING & UPI QR ---
def compute_eod_reconciliation(tenant_id: str = DEFAULT_TENANT_ID) -> Dict[str, Any]:
    ensure_commercial_tables()
    state = get_full_state()
    ledger = state.get("ledger", [])
    approvals = state.get("approvals", [])
    customers = state.get("customers", [])

    conn = get_conn()
    upi_rows = [
        dict(r)
        for r in conn.execute(
            "SELECT * FROM upi_payments WHERE tenant_id = ? ORDER BY created_at DESC",
            (tenant_id,),
        ).fetchall()
    ]
    conn.close()

    paid_upi_total = sum(int(u["amount_inr"] or 0) for u in upi_rows if u.get("status") == "PAID")
    by_driver: Dict[str, Dict[str, Any]] = {}

    total_cash = 0
    total_discount = 0
    total_delivered = 0
    total_damaged = 0
    pending_entries = 0

    for row in ledger:
        status = str(row.get("tally_status") or "")
        if "REJECTED" in status:
            continue
        drv = str(row.get("driver_name") or "Raju Kumar")
        cash = int(row.get("cash_received") or 0)
        disc = int(row.get("discount_amount") or 0)
        deliv = int(row.get("delivered_qty") or 0)
        dmg = int(row.get("damaged_qty") or 0)
        is_pending = "PENDING" in status

        total_cash += cash
        total_discount += disc
        total_delivered += deliv
        total_damaged += dmg
        if is_pending:
            pending_entries += 1

        bucket = by_driver.setdefault(
            drv,
            {
                "driver_name": drv,
                "deliveries": 0,
                "delivered_bags": 0,
                "damaged_bags": 0,
                "cash_to_deposit_inr": 0,
                "discounts_inr": 0,
                "pending_approvals": 0,
                "status": "READY_TO_SETTLE",
            },
        )
        bucket["deliveries"] += 1
        bucket["delivered_bags"] += deliv
        bucket["damaged_bags"] += dmg
        bucket["cash_to_deposit_inr"] += cash
        bucket["discounts_inr"] += disc
        if is_pending:
            bucket["pending_approvals"] += 1
            bucket["status"] = "HOLD_PENDING_APPROVAL"

    open_approvals = [a for a in approvals if a.get("status") == "PENDING"]
    total_outstanding = sum(int(c.get("balance_due") or 0) for c in customers)

    return {
        "generated_at": _now_iso(),
        "company": get_tenant_settings(tenant_id)["company_name"],
        "summary": {
            "total_deliveries": sum(d["deliveries"] for d in by_driver.values()),
            "total_delivered_bags": total_delivered,
            "total_damaged_bags": total_damaged,
            "cash_to_deposit_inr": total_cash,
            "upi_reconciled_inr": paid_upi_total,
            "total_collections_inr": total_cash + paid_upi_total,
            "total_discounts_inr": total_discount,
            "pending_approvals_count": len(open_approvals),
            "pending_ledger_entries": pending_entries,
            "total_market_outstanding_inr": total_outstanding,
        },
        "drivers": list(by_driver.values()),
        "upi_payments": upi_rows[:15],
    }


def build_eod_reconciliation_csv(reconcile: Dict[str, Any]) -> str:
    buf = io.StringIO()
    writer = csv.writer(buf)
    writer.writerow(
        [
            "Driver Name",
            "Deliveries",
            "Delivered Bags",
            "Damaged Bags",
            "Cash To Deposit (INR)",
            "Discounts (INR)",
            "Pending Approvals",
            "Settlement Status",
        ]
    )
    for d in reconcile.get("drivers", []):
        writer.writerow(
            [
                d["driver_name"],
                d["deliveries"],
                d["delivered_bags"],
                d["damaged_bags"],
                d["cash_to_deposit_inr"],
                d["discounts_inr"],
                d["pending_approvals"],
                d["status"],
            ]
        )
    s = reconcile.get("summary", {})
    writer.writerow([])
    writer.writerow(["TOTAL CASH TO DEPOSIT (INR)", s.get("cash_to_deposit_inr", 0)])
    writer.writerow(["TOTAL UPI RECONCILED (INR)", s.get("upi_reconciled_inr", 0)])
    writer.writerow(["TOTAL DISCOUNTS (INR)", s.get("total_discounts_inr", 0)])
    writer.writerow(["OPEN MARKET OUTSTANDING (INR)", s.get("total_market_outstanding_inr", 0)])
    return buf.getvalue()


async def push_vouchers_to_tally_http(
    xml_payload: str,
    tally_url: str,
    actor: str = "Owner",
    voucher_count: int = 0,
) -> Dict[str, Any]:
    """Pushes TallyPrime XML vouchers directly to TallyPrime's local XML HTTP server (default port 9000)."""
    target = (tally_url or "http://127.0.0.1:9000").strip()
    try:
        async with httpx.AsyncClient(timeout=3.5) as client:
            resp = await client.post(
                target,
                content=xml_payload.encode("utf-8"),
                headers={"Content-Type": "application/xml"},
            )
            ok = resp.status_code == 200 and "<LINEERROR>" not in resp.text
            append_audit_log(
                actor=actor,
                role="OWNER",
                action="TALLY_HTTP_PUSH",
                target_id=target,
                summary=f"Pushed {voucher_count} vouchers to TallyPrime ({target}) — HTTP {resp.status_code}",
            )
            return {
                "ok": ok,
                "target_url": target,
                "http_status": resp.status_code,
                "vouchers_sent": voucher_count,
                "response_preview": resp.text[:300],
            }
    except Exception as exc:
        is_cloud_run = bool(os.getenv("K_SERVICE"))
        is_localhost = "127.0.0.1" in target or "localhost" in target
        if is_cloud_run and is_localhost:
            hint = (
                f"Cloud Run cannot reach your PC's {target} directly. "
                "Enter your Tally PC tunnel URL (Cloudflare Tunnel / ngrok) in Company Settings, "
                "or tap '⬇️ Tally XML' to download & import directly into TallyPrime."
            )
        else:
            hint = (
                f"TallyPrime HTTP server was not reachable at {target}. "
                "Open TallyPrime (F12 -> Connectivity -> Port 9000) or click Download Tally XML to import manually."
            )
        return {
            "ok": False,
            "target_url": target,
            "vouchers_sent": voucher_count,
            "error": str(exc),
            "hint": hint,
        }


# --- USAGE METERING ---
def record_usage_metric(
    *,
    actor: str = "Raju Kumar",
    channel: str = "GEMINI_LIVE_VOICE",
    duration_sec: int = 0,
    turns: int = 1,
    notes: str = "",
    tenant_id: str = DEFAULT_TENANT_ID,
) -> Dict[str, Any]:
    ensure_commercial_tables()
    dur = max(0, int(duration_sec))
    trn = max(1, int(turns))
    # Estimated blended Indian rupee cost: ~Rs 2.2/min for Gemini Live Audio, ~Rs 0.08/turn for text/Flash
    cost_inr = round((dur / 60.0) * 2.2 + (0.0 if channel == "GEMINI_LIVE_VOICE" else trn * 0.08), 2)
    uid = f"USG-{uuid.uuid4().hex[:6].upper()}"
    now = _now_iso()
    conn = get_conn()
    conn.execute(
        """
        INSERT INTO usage_metrics (
            usage_id, tenant_id, timestamp, actor, channel, duration_sec, turns, estimated_cost_inr, notes
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
        """,
        (uid, tenant_id, now, actor, channel, dur, trn, cost_inr, notes[:180]),
    )
    conn.commit()
    conn.close()
    return {
        "usage_id": uid,
        "duration_sec": dur,
        "turns": trn,
        "estimated_cost_inr": cost_inr,
    }


def get_usage_summary(tenant_id: str = DEFAULT_TENANT_ID) -> Dict[str, Any]:
    ensure_commercial_tables()
    settings = get_tenant_settings(tenant_id)
    conn = get_conn()
    rows = [
        dict(r)
        for r in conn.execute(
            "SELECT * FROM usage_metrics WHERE tenant_id = ? ORDER BY timestamp DESC LIMIT 50",
            (tenant_id,),
        ).fetchall()
    ]
    agg = conn.execute(
        """
        SELECT
            COALESCE(SUM(duration_sec), 0) AS total_sec,
            COALESCE(SUM(turns), 0) AS total_turns,
            COALESCE(SUM(estimated_cost_inr), 0.0) AS total_cost,
            COUNT(*) AS total_sessions
        FROM usage_metrics
        WHERE tenant_id = ?
        """,
        (tenant_id,),
    ).fetchone()
    conn.close()

    total_min = round((agg["total_sec"] or 0) / 60.0, 1)
    quota_min = int(settings.get("monthly_voice_quota_min") or 600)
    return {
        "tenant_id": tenant_id,
        "plan": settings.get("plan", "GROWTH"),
        "voice_minutes_used": total_min,
        "monthly_quota_minutes": quota_min,
        "quota_pct": min(100, round((total_min / max(1, quota_min)) * 100, 1)),
        "total_turns": int(agg["total_turns"] or 0),
        "total_sessions": int(agg["total_sessions"] or 0),
        "estimated_cost_inr": round(float(agg["total_cost"] or 0.0), 2),
        "idle_timeout_sec": int(settings.get("voice_idle_timeout_sec") or 120),
        "recent": rows[:15],
    }


# --- UPI PAYMENT LINK & RECONCILIATION ---
def create_upi_payment_request(
    customer_query: str,
    amount_inr: Optional[int] = None,
    tenant_id: str = DEFAULT_TENANT_ID,
) -> Dict[str, Any]:
    ensure_commercial_tables()
    settings = get_tenant_settings(tenant_id)
    cust = find_customer(customer_query)
    if not cust:
        conn = get_conn()
        row = conn.execute("SELECT * FROM customers WHERE customer_id = ?", (customer_query,)).fetchone()
        conn.close()
        cust = dict(row) if row else None
    if not cust:
        raise ValueError(f"Customer '{customer_query}' not found")

    amt = int(amount_inr) if amount_inr and int(amount_inr) > 0 else max(1, int(cust.get("balance_due") or 1000))
    vpa = settings.get("upi_vpa") or "deliverex.ops@icici"
    payee = settings.get("company_name") or "DeliverEx Wholesale Pvt Ltd"
    inv = cust.get("pending_invoice_id") or "INV"
    pid = f"UPI-{uuid.uuid4().hex[:6].upper()}"
    params = urllib.parse.urlencode(
        {
            "pa": vpa,
            "pn": payee,
            "am": f"{amt:.2f}",
            "cu": "INR",
            "tn": f"{inv} {cust['name']}",
            "tr": pid,
        }
    )
    upi_uri = f"upi://pay?{params}"
    now = _now_iso()

    conn = get_conn()
    conn.execute(
        """
        INSERT INTO upi_payments (
            payment_id, tenant_id, created_at, customer_id, customer_name,
            invoice_id, amount_inr, upi_vpa, upi_uri, status
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'PENDING')
        """,
        (pid, tenant_id, now, cust["customer_id"], cust["name"], inv, amt, vpa, upi_uri),
    )
    conn.commit()
    conn.close()
    append_audit_log(
        actor="DeliverEx Payments",
        role="SYSTEM",
        action="UPI_LINK_CREATED",
        target_id=pid,
        summary=f"Generated UPI payment request {pid} for {cust['name']} ({inv}) — Rs {amt:,}",
    )
    return {
        "payment_id": pid,
        "customer_id": cust["customer_id"],
        "customer_name": cust["name"],
        "invoice_id": inv,
        "amount_inr": amt,
        "upi_vpa": vpa,
        "upi_uri": upi_uri,
        "status": "PENDING",
    }


def confirm_upi_payment(payment_id: str, utr_ref: str = "", actor: str = "UPI Webhook") -> Dict[str, Any]:
    from app.database import _get_firestore_store

    ensure_commercial_tables()
    conn = get_conn()
    row = conn.execute("SELECT * FROM upi_payments WHERE payment_id = ?", (payment_id,)).fetchone()
    if not row:
        conn.close()
        raise ValueError(f"UPI payment '{payment_id}' not found")
    utr = utr_ref.strip() or f"UTR{uuid.uuid4().hex[:10].upper()}"
    conn.execute(
        "UPDATE upi_payments SET status = 'PAID', utr_ref = ? WHERE payment_id = ?",
        (utr, payment_id),
    )
    # Reduce customer's open balance cleanly in SQLite and Firestore
    try:
        conn.execute(
            "UPDATE customers SET balance_due = MAX(0, balance_due - ?) WHERE customer_id = ?",
            (int(row["amount_inr"]), row["customer_id"]),
        )
    except Exception:
        pass
    conn.commit()
    conn.close()

    fs = _get_firestore_store()
    if fs is not None:
        fs.apply_upi_payment(row["customer_id"], int(row["amount_inr"]))
    append_audit_log(
        actor=actor,
        role="OWNER",
        action="UPI_PAYMENT_RECONCILED",
        target_id=payment_id,
        summary=f"Confirmed UPI payment {payment_id} ({utr}) — Rs {int(row['amount_inr']):,} from {row['customer_name']}",
    )
    return {
        "payment_id": payment_id,
        "status": "PAID",
        "utr_ref": utr,
        "customer_name": row["customer_name"],
        "amount_inr": int(row["amount_inr"]),
    }
