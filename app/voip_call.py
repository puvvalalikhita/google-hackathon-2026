import asyncio
import time
import uuid
from datetime import datetime, timezone
from typing import Any, Dict, Optional

from fastapi import WebSocket


def _now_iso() -> str:
    return datetime.now(timezone.utc).astimezone().strftime("%Y-%m-%d %H:%M:%S")


class VoipCallManager:
    """
    Lightweight, low-latency, full-duplex two-way VoIP voice call relay between
    Field Worker (DRIVER) and Owner/Manager (MANAGER — Priya Ma'am) directly inside Ops Chat.
    Works like WhatsApp Calling over HTTPS + WebSocket with zero external SIM dialer required.
    """

    def __init__(self) -> None:
        self._active_call: Optional[Dict[str, Any]] = None
        self._sockets: Dict[str, Dict[str, WebSocket]] = {}  # call_id -> {"DRIVER": ws, "MANAGER": ws}
        self._lock = asyncio.Lock()

    def _cleanup_stale(self) -> None:
        if not self._active_call:
            return
        status = self._active_call.get("status")
        now = time.time()
        # Expire unanswered ringing calls after 60s; stale connected calls after 30 min
        if status == "RINGING" and (now - float(self._active_call.get("created_ts") or now)) > 60.0:
            cid = self._active_call["call_id"]
            self._active_call = None
            self._sockets.pop(cid, None)
        elif status == "CONNECTED" and (now - float(self._active_call.get("connected_ts") or now)) > 1800.0:
            cid = self._active_call["call_id"]
            self._active_call = None
            self._sockets.pop(cid, None)
        elif status in {"ENDED", "DECLINED"}:
            self._active_call = None

    def get_active_call(self) -> Optional[Dict[str, Any]]:
        self._cleanup_stale()
        if not self._active_call:
            return None
        out = dict(self._active_call)
        if out.get("status") == "CONNECTED" and out.get("connected_ts"):
            out["duration_sec"] = max(0, int(time.time() - float(out["connected_ts"])))
        else:
            out["duration_sec"] = 0
        return out

    async def initiate_call(
        self,
        *,
        caller_role: str,
        caller_name: str,
        callee_role: str,
        callee_name: str,
    ) -> Dict[str, Any]:
        async with self._lock:
            self._cleanup_stale()
            now_ts = time.time()
            call_id = f"CALL-{uuid.uuid4().hex[:8].upper()}"
            call = {
                "call_id": call_id,
                "status": "RINGING",
                "caller_role": caller_role.upper(),
                "caller_name": caller_name.strip() or ("Priya Sharma" if caller_role.upper() == "MANAGER" else "Raju Kumar"),
                "callee_role": callee_role.upper(),
                "callee_name": callee_name.strip() or ("Raju Kumar" if callee_role.upper() == "DRIVER" else "Priya Sharma"),
                "created_at": _now_iso(),
                "created_ts": now_ts,
                "connected_ts": None,
                "duration_sec": 0,
            }
            self._active_call = call
            self._sockets[call_id] = {}
            return dict(call)

    async def accept_call(self, call_id: str, acceptor_name: str = "") -> Optional[Dict[str, Any]]:
        async with self._lock:
            self._cleanup_stale()
            if not self._active_call or self._active_call["call_id"] != call_id:
                return None
            self._active_call["status"] = "CONNECTED"
            self._active_call["connected_ts"] = time.time()
            if acceptor_name:
                self._active_call["callee_name"] = acceptor_name
            snapshot = dict(self._active_call)
            peers = list(self._sockets.get(call_id, {}).values())

        for ws in peers:
            try:
                await ws.send_json({"type": "call_accepted", "call": snapshot})
            except Exception:
                pass
        return snapshot

    async def end_call(self, call_id: str, ended_by: str = "", reason: str = "ended") -> Optional[Dict[str, Any]]:
        async with self._lock:
            call = self._active_call if (self._active_call and self._active_call["call_id"] == call_id) else None
            if not call:
                return None
            duration = 0
            if call.get("connected_ts"):
                duration = max(1, int(time.time() - float(call["connected_ts"])))
            call["status"] = "DECLINED" if reason == "declined" else "ENDED"
            call["duration_sec"] = duration
            call["ended_by"] = ended_by
            snapshot = dict(call)
            peers = list(self._sockets.pop(call_id, {}).values())
            self._active_call = None

        for ws in peers:
            try:
                await ws.send_json({"type": "call_ended", "call": snapshot, "reason": reason})
            except Exception:
                pass
        return snapshot

    async def attach_ws(self, call_id: str, role: str, ws: WebSocket) -> None:
        r = role.upper()
        async with self._lock:
            bucket = self._sockets.setdefault(call_id, {})
            bucket[r] = ws
            call = dict(self._active_call) if (self._active_call and self._active_call["call_id"] == call_id) else None
            peers = list(bucket.values())
            peer_roles = list(bucket.keys())
        if call:
            try:
                await ws.send_json({"type": "call_state", "call": call, "peers": len(peer_roles)})
            except Exception:
                pass
        if len(peer_roles) >= 2:
            for peer_ws in peers:
                try:
                    await peer_ws.send_json({"type": "peer_joined", "peers": len(peer_roles), "roles": peer_roles})
                except Exception:
                    pass

    async def detach_ws(self, call_id: str, role: str) -> None:
        r = role.upper()
        async with self._lock:
            bucket = self._sockets.get(call_id)
            if bucket and r in bucket:
                bucket.pop(r, None)

    async def relay_to_peer(self, call_id: str, from_role: str, payload: Dict[str, Any]) -> None:
        src = from_role.upper()
        peers = self._sockets.get(call_id) or {}
        for role_key, peer_ws in list(peers.items()):
            if role_key == src:
                continue
            try:
                await asyncio.wait_for(peer_ws.send_json(payload), timeout=0.45)
            except Exception:
                pass

    async def relay_bytes_to_peer(self, call_id: str, from_role: str, data: bytes) -> None:
        """Zero-copy binary VoIP audio frame relay (~1ms overhead, no JSON/Base64)."""
        src = from_role.upper()
        peers = self._sockets.get(call_id) or {}
        for role_key, peer_ws in list(peers.items()):
            if role_key == src:
                continue
            try:
                await asyncio.wait_for(peer_ws.send_bytes(data), timeout=0.35)
            except Exception:
                pass


VOIP_CALLS = VoipCallManager()
