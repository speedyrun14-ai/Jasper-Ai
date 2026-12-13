import asyncio
import json
import os
from contextlib import asynccontextmanager
from typing import Any, AsyncIterator, Dict, List, Optional

import httpx
from fastapi import Depends, FastAPI, Header, HTTPException, status
from fastapi.responses import JSONResponse, StreamingResponse
from google.auth.transport import requests as google_requests
from google.oauth2 import id_token as google_id_token
from pydantic import BaseModel, Field

from cloudflare_image import (
    DEFAULT_CLOUDFLARE_IMAGE_MODEL,
    CloudflareImageError,
    build_cloudflare_endpoint,
    build_cloudflare_payload,
    parse_cloudflare_image_response,
)
from quota_store import DEFAULT_DAILY_LIMIT, DEFAULT_WINDOW_SECONDS, ImageQuotaStore

UPSTREAM_BASE_URL = os.getenv("UPSTREAM_LLM_BASE_URL", "").rstrip("/")
UPSTREAM_API_KEY = os.getenv("UPSTREAM_LLM_API_KEY", "")
DEFAULT_MODEL_ID = os.getenv("JASPER_DEFAULT_MODEL", "qwen2.5-7b-instruct")
GATEWAY_API_TOKEN = os.getenv("JASPER_SERVER_TOKEN", "")
REQUEST_TIMEOUT_SECONDS = float(os.getenv("JASPER_REQUEST_TIMEOUT", "120"))
MAX_CONCURRENT_REQUESTS = int(os.getenv("JASPER_MAX_CONCURRENT", "16"))

FIREBASE_PROJECT_ID = os.getenv("FIREBASE_PROJECT_ID", "gen-lang-client-0423384251").strip()
CLOUDFLARE_ACCOUNT_ID = os.getenv("CLOUDFLARE_ACCOUNT_ID", "").strip()
CLOUDFLARE_API_TOKEN = os.getenv("CLOUDFLARE_API_TOKEN", "").strip()
CLOUDFLARE_IMAGE_MODEL = os.getenv("CLOUDFLARE_IMAGE_MODEL", DEFAULT_CLOUDFLARE_IMAGE_MODEL).strip()
IMAGE_DAILY_LIMIT = int(os.getenv("IMAGE_DAILY_LIMIT", str(DEFAULT_DAILY_LIMIT)))
IMAGE_WINDOW_SECONDS = int(os.getenv("IMAGE_WINDOW_SECONDS", str(DEFAULT_WINDOW_SECONDS)))
QUOTA_DB_PATH = os.getenv("QUOTA_DB_PATH", "/data/jasper_quota.db")
IMAGE_REQUEST_TIMEOUT_SECONDS = float(os.getenv("IMAGE_REQUEST_TIMEOUT_SECONDS", "65"))

_concurrency_semaphore = asyncio.Semaphore(MAX_CONCURRENT_REQUESTS)
_http_client: Optional[httpx.AsyncClient] = None
_google_request_adapter = google_requests.Request()
_quota_store = ImageQuotaStore(
    db_path=QUOTA_DB_PATH,
    daily_limit=IMAGE_DAILY_LIMIT,
    window_seconds=IMAGE_WINDOW_SECONDS,
)


@asynccontextmanager
async def lifespan(_app: FastAPI):
    global _http_client
    limits = httpx.Limits(max_connections=64, max_keepalive_connections=16)
    _http_client = httpx.AsyncClient(timeout=REQUEST_TIMEOUT_SECONDS, limits=limits)
    try:
        yield
    finally:
        await _http_client.aclose()
        _http_client = None


app = FastAPI(
    title="Jasper Private AI & Cloudflare Image Gateway",
    version="2.0.0",
    description="HTTPS gateway for Jasper text completions and Cloudflare Workers AI image generation with per-account daily quota.",
    lifespan=lifespan,
)


class ChatMessage(BaseModel):
    role: str
    content: Any


class ChatCompletionsRequest(BaseModel):
    model: Optional[str] = None
    messages: List[ChatMessage] = Field(min_length=1)
    stream: bool = True
    temperature: float = Field(default=0.62, ge=0.0, le=2.0)
    max_tokens: Optional[int] = Field(default=2048, ge=1, le=32768)


class ImageGenerateRequest(BaseModel):
    prompt: str = Field(min_length=2, max_length=1200)
    aspect_ratio: Optional[str] = Field(default="1:1")
    width: Optional[int] = Field(default=None, ge=256, le=1536)
    height: Optional[int] = Field(default=None, ge=256, le=1536)
    steps: Optional[int] = Field(default=None, ge=1, le=20)


def verify_bearer_token(authorization: Optional[str] = Header(default=None)) -> None:
    if not GATEWAY_API_TOKEN:
        return
    expected = f"Bearer {GATEWAY_API_TOKEN}"
    if authorization != expected:
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Invalid or missing Bearer token.",
        )


def verify_firebase_user_uid(authorization: Optional[str] = Header(default=None)) -> str:
    """Cryptographically verify the caller's Firebase Auth ID token and extract their immutable UID."""
    if not authorization or not authorization.startswith("Bearer "):
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Missing Firebase Authentication Bearer token.",
        )
    raw_token = authorization.split(" ", 1)[1].strip()
    if not raw_token:
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Empty Firebase Authentication token.",
        )
    try:
        claims = google_id_token.verify_firebase_token(
            raw_token,
            _google_request_adapter,
            audience=FIREBASE_PROJECT_ID,
        )
    except Exception as exc:
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail=f"Invalid or expired Firebase Auth session: {exc}",
        ) from exc

    uid = str(claims.get("user_id") or claims.get("sub") or "").strip()
    if not uid:
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Firebase token does not contain a valid user identity.",
        )
    return uid


def _upstream_headers() -> Dict[str, str]:
    headers = {"Content-Type": "application/json"}
    if UPSTREAM_API_KEY:
        headers["Authorization"] = f"Bearer {UPSTREAM_API_KEY}"
    return headers


def _get_client() -> httpx.AsyncClient:
    if _http_client is None:
        return httpx.AsyncClient(timeout=REQUEST_TIMEOUT_SECONDS)
    return _http_client


def _resolve_dimensions(
    aspect_ratio: Optional[str],
    width: Optional[int] = None,
    height: Optional[int] = None,
) -> tuple[int, int]:
    if width is not None and height is not None:
        w = max(256, min(1536, (width // 8) * 8))
        h = max(256, min(1536, (height // 8) * 8))
        return w, h
    ratio = (aspect_ratio or "1:1").strip()
    return {
        "1:1": (1024, 1024),
        "16:9": (1024, 576),
        "9:16": (576, 1024),
        "4:3": (1024, 768),
        "3:4": (768, 1024),
    }.get(ratio, (1024, 1024))


def _quota_headers(
    *,
    limit: int,
    used: int,
    remaining: int,
    reset_at_epoch_ms: Optional[int],
    model: str = CLOUDFLARE_IMAGE_MODEL,
) -> Dict[str, str]:
    headers = {
        "X-Jasper-Quota-Limit": str(limit),
        "X-Jasper-Quota-Used": str(used),
        "X-Jasper-Quota-Remaining": str(remaining),
        "X-Jasper-Image-Model": model,
    }
    if reset_at_epoch_ms is not None:
        headers["X-Jasper-Quota-Reset-At"] = str(reset_at_epoch_ms)
    return headers


def _quota_payload(
    *,
    limit: int,
    used: int,
    remaining: int,
    reset_at_epoch_ms: Optional[int],
) -> Dict[str, Any]:
    return {
        "daily_limit": limit,
        "used_today": used,
        "limit": limit,
        "used": used,
        "remaining": remaining,
        "reset_at_epoch_ms": reset_at_epoch_ms,
        "exhausted": remaining <= 0,
    }


@app.get("/health")
async def health() -> Dict[str, Any]:
    cloudflare_ready = bool(CLOUDFLARE_ACCOUNT_ID and CLOUDFLARE_API_TOKEN)
    llm_configured = bool(UPSTREAM_BASE_URL)
    if not llm_configured and not cloudflare_ready:
        return {
            "status": "degraded",
            "upstream_configured": False,
            "image_generation_configured": False,
            "active_model": DEFAULT_MODEL_ID,
            "image_model": CLOUDFLARE_IMAGE_MODEL,
            "detail": "Configure CLOUDFLARE_ACCOUNT_ID + CLOUDFLARE_API_TOKEN and/or UPSTREAM_LLM_BASE_URL.",
        }

    models: List[str] = []
    llm_status = "unconfigured"
    if llm_configured:
        try:
            resp = await _get_client().get(f"{UPSTREAM_BASE_URL}/models", headers=_upstream_headers(), timeout=10.0)
            resp.raise_for_status()
            payload = resp.json()
            models = [item.get("id") for item in payload.get("data", []) if isinstance(item, dict) and item.get("id")]
            llm_status = "ok"
        except Exception:
            llm_status = "unreachable"

    return {
        "status": "ok" if (cloudflare_ready or llm_status == "ok") else "degraded",
        "upstream_configured": llm_configured,
        "upstream_status": llm_status,
        "image_generation_configured": cloudflare_ready,
        "image_model": CLOUDFLARE_IMAGE_MODEL,
        "image_daily_limit": _quota_store.daily_limit,
        "models": models,
        "active_model": models[0] if models else DEFAULT_MODEL_ID,
    }


@app.get("/v1/images/quota")
async def get_image_quota(uid: str = Depends(verify_firebase_user_uid)) -> JSONResponse:
    q = _quota_store.get_status(uid)
    quota_dict = _quota_payload(
        limit=q.limit,
        used=q.used,
        remaining=q.remaining,
        reset_at_epoch_ms=q.reset_at_epoch_ms,
    )
    return JSONResponse(
        content={
            **quota_dict,
            "quota": quota_dict,
            "model": CLOUDFLARE_IMAGE_MODEL,
            "configured": bool(CLOUDFLARE_ACCOUNT_ID and CLOUDFLARE_API_TOKEN),
        },
        headers=_quota_headers(
            limit=q.limit,
            used=q.used,
            remaining=q.remaining,
            reset_at_epoch_ms=q.reset_at_epoch_ms,
        ),
    )


@app.post("/v1/images/generate")
async def generate_image(
    body: ImageGenerateRequest,
    uid: str = Depends(verify_firebase_user_uid),
):
    if not CLOUDFLARE_ACCOUNT_ID or not CLOUDFLARE_API_TOKEN:
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail={
                "error": "image_backend_unconfigured",
                "message": "Cloudflare Workers AI credentials are not configured on the Jasper gateway server.",
            },
        )

    clean_prompt = body.prompt.strip()
    if len(clean_prompt) < 2:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail={"error": "invalid_prompt", "message": "Please enter a descriptive prompt for the image."},
        )

    reservation = _quota_store.reserve_slot(
        uid=uid,
        prompt=clean_prompt,
        model=CLOUDFLARE_IMAGE_MODEL,
    )
    if not reservation.allowed or not reservation.reservation_id:
        quota_dict = _quota_payload(
            limit=reservation.limit,
            used=reservation.used,
            remaining=0,
            reset_at_epoch_ms=reservation.reset_at_epoch_ms,
        )
        return JSONResponse(
            status_code=status.HTTP_429_TOO_MANY_REQUESTS,
            content={
                "error": "quota_exhausted",
                "code": "quota_exhausted",
                "message": f"You've reached your daily limit of {reservation.limit} generated images.",
                **quota_dict,
                "quota": quota_dict,
            },
            headers=_quota_headers(
                limit=reservation.limit,
                used=reservation.used,
                remaining=0,
                reset_at_epoch_ms=reservation.reset_at_epoch_ms,
            ),
        )

    reservation_id = reservation.reservation_id
    endpoint = build_cloudflare_endpoint(CLOUDFLARE_ACCOUNT_ID, CLOUDFLARE_IMAGE_MODEL)
    width, height = _resolve_dimensions(body.aspect_ratio, body.width, body.height)
    payload = build_cloudflare_payload(
        prompt=clean_prompt,
        model=CLOUDFLARE_IMAGE_MODEL,
        width=width,
        height=height,
        steps=body.steps,
    )
    headers = {
        "Authorization": f"Bearer {CLOUDFLARE_API_TOKEN}",
        "Content-Type": "application/json",
    }

    try:
        async with _concurrency_semaphore:
            cf_resp = await _get_client().post(
                endpoint,
                json=payload,
                headers=headers,
                timeout=IMAGE_REQUEST_TIMEOUT_SECONDS,
            )
        generated = parse_cloudflare_image_response(
            status_code=cf_resp.status_code,
            content_type=cf_resp.headers.get("content-type", ""),
            body=cf_resp.content,
            model=CLOUDFLARE_IMAGE_MODEL,
        )
    except httpx.TimeoutException as exc:
        _quota_store.release_failure(reservation_id)
        raise HTTPException(
            status_code=status.HTTP_504_GATEWAY_TIMEOUT,
            detail={
                "error": "upstream_timeout",
                "message": "Image generation timed out. No daily credit was used.",
            },
        ) from exc
    except CloudflareImageError as exc:
        _quota_store.release_failure(reservation_id)
        raise HTTPException(
            status_code=exc.status_code,
            detail={
                "error": "upstream_image_error",
                "message": f"{exc} No daily credit was used.",
            },
        ) from exc
    except Exception as exc:
        _quota_store.release_failure(reservation_id)
        raise HTTPException(
            status_code=status.HTTP_502_BAD_GATEWAY,
            detail={
                "error": "image_generation_failed",
                "message": f"Image generation failed unexpectedly: {exc}. No daily credit was used.",
            },
        ) from exc

    # Commit the daily quota credit ONLY after valid image bytes were returned.
    _quota_store.commit_success(reservation_id)
    updated_status = _quota_store.get_status(uid)
    quota_dict = _quota_payload(
        limit=updated_status.limit,
        used=updated_status.used,
        remaining=updated_status.remaining,
        reset_at_epoch_ms=updated_status.reset_at_epoch_ms,
    )

    return JSONResponse(
        content={
            "image_base64": generated.image_base64,
            "mime_type": generated.mime_type,
            "model": generated.model,
            **quota_dict,
            "quota": quota_dict,
        },
        headers=_quota_headers(
            limit=updated_status.limit,
            used=updated_status.used,
            remaining=updated_status.remaining,
            reset_at_epoch_ms=updated_status.reset_at_epoch_ms,
            model=generated.model,
        ),
    )


@app.get("/v1/models", dependencies=[Depends(verify_bearer_token)])
async def list_models() -> Dict[str, Any]:
    if not UPSTREAM_BASE_URL:
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="No upstream open-weight model runtime configured (UPSTREAM_LLM_BASE_URL is unset).",
        )

    resp = await _get_client().get(f"{UPSTREAM_BASE_URL}/models", headers=_upstream_headers(), timeout=15.0)
    if resp.status_code >= 400:
        raise HTTPException(status_code=resp.status_code, detail="Failed to query upstream model runtime.")
    return resp.json()


@app.post("/v1/chat/completions", dependencies=[Depends(verify_bearer_token)])
async def chat_completions(body: ChatCompletionsRequest):
    if not UPSTREAM_BASE_URL:
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="No upstream open-weight model runtime is running on this server yet.",
        )

    target_model = DEFAULT_MODEL_ID if not body.model or body.model == "default" else body.model
    upstream_payload = {
        "model": target_model,
        "messages": [m.model_dump() for m in body.messages],
        "stream": body.stream,
        "temperature": body.temperature,
    }
    if body.max_tokens is not None:
        upstream_payload["max_tokens"] = body.max_tokens

    if not body.stream:
        async with _concurrency_semaphore:
            try:
                resp = await _get_client().post(
                    f"{UPSTREAM_BASE_URL}/chat/completions",
                    json=upstream_payload,
                    headers=_upstream_headers(),
                )
            except httpx.TimeoutException:
                raise HTTPException(status_code=status.HTTP_504_GATEWAY_TIMEOUT, detail="Model inference timed out.")
            if resp.status_code >= 400:
                raise HTTPException(status_code=resp.status_code, detail=resp.text[:400])
            return resp.json()

    async def event_stream() -> AsyncIterator[bytes]:
        async with _concurrency_semaphore:
            try:
                async with _get_client().stream(
                    "POST",
                    f"{UPSTREAM_BASE_URL}/chat/completions",
                    json=upstream_payload,
                    headers=_upstream_headers(),
                ) as resp:
                    if resp.status_code >= 400:
                        err_text = (await resp.aread()).decode("utf-8", errors="ignore")[:300]
                        payload = json.dumps({"error": {"message": err_text or f"Upstream HTTP {resp.status_code}"}})
                        yield f"data: {payload}\n\n".encode("utf-8")
                        return
                    async for line in resp.aiter_lines():
                        if line:
                            yield f"{line}\n\n".encode("utf-8")
            except httpx.TimeoutException:
                payload = json.dumps({"error": {"message": "Upstream model timed out."}})
                yield f"data: {payload}\n\n".encode("utf-8")
            except Exception as exc:
                payload = json.dumps({"error": {"message": f"Streaming interrupted: {exc}"}})
                yield f"data: {payload}\n\n".encode("utf-8")

    return StreamingResponse(event_stream(), media_type="text/event-stream")
