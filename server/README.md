# Jasper AI Gateway & Cloudflare Image Generation Backend

This directory contains a deployable FastAPI gateway (`app.py`, `cloudflare_image.py`, `quota_store.py`) that provides:
- **Cloudflare Workers AI image generation** (`POST /v1/images/generate` and `GET /v1/images/quota`) verified via Firebase Auth ID tokens (`Authorization: Bearer <firebase_id_token>`), keeping `CLOUDFLARE_ACCOUNT_ID` and `CLOUDFLARE_API_TOKEN` strictly on the server—never inside the Android APK.
- **Atomic 7-images / 24h rolling quota per user UID** backed by SQLite (`QUOTA_DB_PATH`). Failed or timed-out upstream generations automatically release their reservation and never deduct credits.
- **OpenAI-compatible text chat proxy** (`/health`, `/v1/models`, `/v1/chat/completions`) for self-hosted open-weight models via Ollama or vLLM.

## Quick Start

```bash
export CLOUDFLARE_ACCOUNT_ID="your-cloudflare-account-id"
export CLOUDFLARE_API_TOKEN="your-cloudflare-workers-ai-api-token"
export FIREBASE_PROJECT_ID="gen-lang-client-0423384251"
docker compose up -d --build
```

## Connecting from the Jasper Android App

1. Host the gateway behind HTTPS (for example `https://api.yourdomain.com`).
2. Add `JASPER_BACKEND_URL=https://api.yourdomain.com` in the AI Studio **Secrets panel** before building the APK, or enter the HTTPS Gateway URL inside **Jasper → Settings → AI Models / Image Generation Gateway**.
3. Never embed Cloudflare API tokens in Android `.env`, `BuildConfig`, or Kotlin source files.
