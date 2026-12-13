# Raju Bhai — Real-Time Gemini Voice & Open-Source Ops Field Assistant

[![Latest Android Release](https://img.shields.io/badge/Android_App-v2.5.3_(Latest)-16a34a?style=for-the-badge&logo=android&logoColor=white)](https://storage.googleapis.com/deliverex-downloads-353183969363/Raju-Bhai-v2.5.3.apk)
[![Live Web App](https://img.shields.io/badge/Web_App-Cloud_Run_Live-4285F4?style=for-the-badge&logo=googlecloud&logoColor=white)](https://deliverex-live-353183969363.asia-south1.run.app)
[![Version Code](https://img.shields.io/badge/versionCode-21-6d28d9?style=for-the-badge)](https://deliverex-live-353183969363.asia-south1.run.app/api/app/version)

> **📱 Download the Latest Android App (Raju Bhai v2.5.3 — Signed APK, Ready for Any Android Phone):**
> **[⬇️ Download Raju-Bhai-v2.5.3.apk](https://storage.googleapis.com/deliverex-downloads-353183969363/Raju-Bhai-v2.5.3.apk)**
> *Open the link on your Android phone → tap **Download** → tap the `.apk` file → **Install** (allow "Install unknown apps" once). Future updates arrive automatically inside the app as push notifications.*

### Live Links
- **📱 Android App Direct Download (v2.5.3, Signed APK):** https://storage.googleapis.com/deliverex-downloads-353183969363/Raju-Bhai-v2.5.3.apk
- **🌐 Live Web App & Backend (Cloud Run):** https://deliverex-live-353183969363.asia-south1.run.app
- **📡 Open-Source Live Ops Push Channel (`ntfy`):** https://ntfy.sh/rajubhai-ops-353183969363
- **🩺 Health & Version Check:** https://deliverex-live-353183969363.asia-south1.run.app/api/health | https://deliverex-live-353183969363.asia-south1.run.app/api/app/version
- **📊 Official H2S Submission Deck (PDF & PPTX):** [`Raju_Bhai_H2S_Submission.pdf`](./Raju_Bhai_H2S_Submission.pdf) | [`Raju_Bhai_H2S_Submission.pptx`](./Raju_Bhai_H2S_Submission.pptx)
- **📊 Official Pitch Deck (Scaler × Wispr Finale — 100-Point Rubric PPTX):** [`Raju_Bhai_Scaler_Wispr_Finale.pptx`](./Raju_Bhai_Scaler_Wispr_Finale.pptx)
- **🐳 1-Command Docker Start (No API Key / No `.env` Needed):** `docker compose up --build` → open http://localhost:8000
- **🤖 Native Android Source (Kotlin + Jetpack Compose):** [`android-app/`](./android-app) (see [`android-app/PLAY_STORE_RELEASE_GUIDE.md`](./android-app/PLAY_STORE_RELEASE_GUIDE.md))

### Highlights in `v2.5.3` (Android + Web Full Parity)
- **Ultra-Low-Latency (~50ms Relay) Binary μ-Law VoIP Calling + Screen-Off Continuity:** Zero-copy binary G.711 μ-law `20ms` WebSocket frames (~3× smaller bandwidth, zero JSON/Base64), `PERFORMANCE_MODE_LOW_LATENCY` Android `AudioTrack`, self-healing 6-frame jitter catch-up, TCP backpressure guard, plus Foreground Microphone Service + WakeLocks so calls stay instant and loud even when the screen turns off!
- **Editable Owner / Manager Name (Synced Across Android, Web, Firestore & Live AI):** Change your Owner Name from the Owner Login screen, ⚙️ Settings, or **Business → Profile**, and it automatically updates the top bar, Direct Chat, VoIP Calls, Manager Approvals, Worker phones, Web App, and Gemini Live voice!
- **Crystal-Clear Two-Way Mobile VoIP Calling (Worker ↔ Priya):** Full-duplex Android `MODE_IN_COMMUNICATION` audio routing (`MODIFY_AUDIO_SETTINGS`, Android 12+ `setCommunicationDevice` + legacy speakerphone, 40ms low-latency PCM relay, idempotent WebSocket attach), in-call **🔊 Speaker / 📞 Earpiece** toggle + live **`🔊 Two-way voice linked`** indicator, and single-instance Cloud Run affinity for zero call drop.
- **Live Interactive Google Maps & 1-Tap Navigation:** Embedded Google-tile street/satellite shop map right inside the Worker screen with 1-tap **Redirect / Navigate** to Google Maps, plus Priya's **Add / Edit Shop** manager with GPS pinning & live map preview.
- **9 Indian Languages Native Live Voice:** Native greetings and exact delivery logging in **Hinglish, हिंदी, বাংলা (Bangla), मराठी (Marathi), ગુજરાતી, ಕನ್ನಡ, తెలుగు, Tanglish, and English**.
- **Ops Chat 2.0 + Two-Way In-App VoIP Calling:** Direct Worker ↔ Priya chat separated from Private AI Helper, playable voice messages, Snap Shield (View-Once / 60s disappearing), formatted **Account Ledger Statement PDF** & **GST Bill PDF**, and WhatsApp-style in-app two-way calls.
- **Business Use Case & AI Setup + 6 Light/Dark Themes + New Brand Logo:** Industry presets, custom unit labels, Firestore persistence, Daylight Light default with 1-tap Dark toggle, and a clean Location Pin + Parcel + Voice Soundwaves icon.

---

## Why DeliverEx Live (v2) Beats Top Hackathon Winners
Benchmarked against Google Cloud Gemini Live Agent Challenge Grand Prize winners (*ORION*, *OpsVoice*, *drone-copilot*, *ARCHITECT*):
- **True Multimodality — See + Hear + Speak (Gemini Live API):** Bidirectional `16kHz/24kHz` PCM audio + live **Camera / Proof-of-Delivery JPEG video streaming** (`Show 2 Torn Bags` / webcam) so Gemini visually verifies damaged goods and attaches visual evidence directly to **Priya's 1-Tap Manager Approval Card**.
- **Native Real-Time Voice + Barge-In + Latency Sparkline:** Real mid-sentence interruption flush, turn-by-turn **TTFA Latency Sparkline (ms)**, and live **Acoustic Noise Floor (`42 dB` → `78 dB Busy Mandi`)** meter.
- **Pan-India Vernacular Code-Switching:** Live **Hinglish** (*Old Delhi — Krishna Hardware*) AND **Tanglish** (*Chennai T. Nagar — Murugan Builders*) out of the box.
- **Real-Time Understanding HUD + Frontline Staff Coach:** Live Intent, Code-Switch Detector, Sentiment Meter (`CALM → CONCERNED → FRUSTRATED → RESOLVED`), and actionable in-the-moment coaching & suggested de-escalation phrases for the field driver.
- **Grounded Organizational Knowledge + Live ERP + HITL:** Grounded in `SOP-4.2`, `SOP-5.1`, `SOP-2.3`, `SOP-6.0`, live SQLite **Tally/SAP Ledger + Warehouse Stock**, and **Priya's 1-Tap Approval / Reject / Live Call Takeover** looping back into the active call + official **WhatsApp Receipt Card**.
- **WhatsApp Channel & Cloud Run Ready:** Includes real Meta Cloud API webhook (`GET/POST /webhook/whatsapp`), async WhatsApp Voice Note tab, **Field Intelligence + ROI Calculator (Bonus)**, plus 1-command **Google Cloud Run** deployment (`Dockerfile` + `deploy_cloud_run.ps1`).

---

## Quickstart (Runs in 60 Seconds — Python Only, Zero Node Build!)

### 1. Create Virtual Environment & Install Dependencies
```powershell
cd deliverex-live
python -m venv .venv
.\.venv\Scripts\Activate.ps1
pip install -r requirements.txt
```

### 2. Configure Your Gemini API Key
```powershell
copy .env.example .env
```
Open `.env` and paste your key from Google AI Studio (`GEMINI_API_KEY=...`).

> **Note:** Even without a key, the app launches in **Interactive Demo Mode** so teammates can test the 3-panel UI, SQLite Tally/SAP updates, Priya's 1-tap approval, and ROI calculator immediately. Adding `GEMINI_API_KEY` automatically switches to **Live Gemini Voice-to-Voice API**.

### 3. Run the App
```powershell
uvicorn app.main:app --reload --port 8000
```
Open **http://localhost:8000** in Chrome.

---

## 3-Minute Winning Demo Flow
1. Click **🔊 Market Noise: ON** and **📞 Start Live Call**.
2. Speak in Hinglish (or click **Step 1**): *"Krishna Hardware pe 20 bags cement deliver kar diya aur ₹15,000 cash mil gaya."*
3. **Mid-sentence interrupt** while AI is speaking (or click **Step 2 ⚡ Interrupt**): *"Ruko ruko! 20 nahi, 18 bags intact the, 2 bags damaged nikle, aur uncle ₹500 extra discount maang rahe hain!"*
4. Watch **Barge-In** trigger, **SOP-4.2 & SOP-5.1** highlight, **Tally/SAP Ledger & Warehouse Stock** update live, and **Priya's 1-Tap Approval Card** pop up.
5. Click **✅ 1-Tap Approve** — watch the AI immediately speak the approval back to Raju in Hinglish and display the official **WhatsApp Receipt Card**.
6. Switch to **WhatsApp Note** tab (Yogesh's async flow) and **Insights & ROI (Bonus)** tab to close with unit economics (`13.6x ROI`, `₹2.20/call` vs `₹30/call`).
7. Before presenting to the next judge, click **↺ Reset Demo**.

---

## Optional: Connecting Real Meta WhatsApp Cloud API
1. Expose your local server with `ngrok http 8000` (or deploy to Google Cloud Run).
2. In Meta Developer Portal → WhatsApp → Configuration:
   - Callback URL: `https://<your-domain>/webhook/whatsapp`
   - Verify Token: `deliverex_hackathon_verify_2026` (matches `WHATSAPP_VERIFY_TOKEN` in `.env`)
3. Add `WHATSAPP_ACCESS_TOKEN` and `WHATSAPP_PHONE_NUMBER_ID` in `.env`.
