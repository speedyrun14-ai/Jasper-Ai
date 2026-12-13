import base64
import binascii
import json
from dataclasses import dataclass
from typing import Any, Dict, Optional, Tuple


DEFAULT_CLOUDFLARE_IMAGE_MODEL = "@cf/black-forest-labs/flux-1-schnell"


class CloudflareImageError(RuntimeError):
    def __init__(self, message: str, status_code: int = 502) -> None:
        super().__init__(message)
        self.status_code = status_code


@dataclass(frozen=True)
class CloudflareGeneratedImage:
    image_bytes: bytes
    mime_type: str
    model: str

    @property
    def image_base64(self) -> str:
        return base64.b64encode(self.image_bytes).decode("ascii")


def build_cloudflare_endpoint(account_id: str, model: str) -> str:
    clean_account = account_id.strip()
    clean_model = (model or DEFAULT_CLOUDFLARE_IMAGE_MODEL).strip().lstrip("/")
    return f"https://api.cloudflare.com/client/v4/accounts/{clean_account}/ai/run/{clean_model}"


def build_cloudflare_payload(
    prompt: str,
    model: str,
    width: int = 1024,
    height: int = 1024,
    steps: Optional[int] = None,
) -> Dict[str, Any]:
    clean_prompt = prompt.strip()
    model_lower = (model or "").lower()
    if "flux" in model_lower:
        resolved_steps = max(1, min(8, steps if steps is not None else 4))
        return {
            "prompt": clean_prompt,
            "steps": resolved_steps,
        }
    resolved_steps = max(4, min(20, steps if steps is not None else 12))
    return {
        "prompt": clean_prompt,
        "width": max(256, min(1536, int(width))),
        "height": max(256, min(1536, int(height))),
        "num_steps": resolved_steps,
    }


def _sniff_image_mime(raw_bytes: bytes, fallback: str = "image/png") -> str:
    if raw_bytes.startswith(b"\x89PNG\r\n\x1a\n"):
        return "image/png"
    if raw_bytes.startswith(b"\xff\xd8\xff"):
        return "image/jpeg"
    if raw_bytes.startswith(b"RIFF") and raw_bytes[8:12] == b"WEBP":
        return "image/webp"
    return fallback


def parse_cloudflare_image_response(
    status_code: int,
    content_type: str,
    body: bytes,
    model: str,
) -> CloudflareGeneratedImage:
    ct = (content_type or "").lower()

    if status_code == 429:
        raise CloudflareImageError(
            "Cloudflare AI image service is temporarily rate-limited. Please retry in a moment.",
            status_code=429,
        )
    if status_code >= 400:
        detail = _extract_cloudflare_error(body) or f"Cloudflare AI error (HTTP {status_code})."
        mapped_status = 502 if status_code >= 500 else status_code
        raise CloudflareImageError(detail, status_code=mapped_status)

    # Case 1: Direct binary PNG/JPEG/WebP response (SDXL / DreamShaper / Lightning)
    if ct.startswith("image/") or body.startswith((b"\x89PNG\r\n\x1a\n", b"\xff\xd8\xff")):
        if len(body) < 128:
            raise CloudflareImageError("Cloudflare returned an empty image payload.", status_code=502)
        mime = _sniff_image_mime(body, ct.split(";")[0].strip() or "image/png")
        return CloudflareGeneratedImage(image_bytes=body, mime_type=mime, model=model)

    # Case 2: JSON response containing base64 image (FLUX.1-schnell, Lucid Origin, etc.)
    try:
        parsed = json.loads(body.decode("utf-8"))
    except Exception as exc:
        raise CloudflareImageError(
            f"Unexpected response format from Cloudflare AI: {exc}",
            status_code=502,
        ) from exc

    if parsed.get("success") is False:
        errors = parsed.get("errors") or []
        msg = _format_cf_errors(errors) or "Cloudflare AI refused or failed to generate this image."
        raise CloudflareImageError(msg, status_code=502)

    result = parsed.get("result") if isinstance(parsed, dict) else None
    b64_value = ""
    if isinstance(result, dict):
        b64_value = str(result.get("image") or result.get("b64_json") or "").strip()
    elif isinstance(parsed, dict):
        b64_value = str(parsed.get("image") or "").strip()

    if b64_value.startswith("data:") and "," in b64_value:
        b64_value = b64_value.split(",", 1)[1].strip()

    if not b64_value:
        raise CloudflareImageError("Cloudflare AI response did not contain generated image data.", status_code=502)

    try:
        decoded = base64.b64decode(b64_value, validate=True)
    except (binascii.Error, ValueError) as exc:
        raise CloudflareImageError("Cloudflare AI returned invalid base64 image data.", status_code=502) from exc

    if len(decoded) < 128:
        raise CloudflareImageError("Cloudflare AI generated an incomplete image.", status_code=502)

    mime = _sniff_image_mime(decoded, "image/jpeg" if "flux" in model.lower() else "image/png")
    return CloudflareGeneratedImage(image_bytes=decoded, mime_type=mime, model=model)


def _format_cf_errors(errors: Any) -> str:
    if not isinstance(errors, list) or not errors:
        return ""
    messages = []
    for err in errors[:3]:
        if isinstance(err, dict):
            msg = str(err.get("message") or "").strip()
            if msg:
                messages.append(msg)
        elif isinstance(err, str) and err.strip():
            messages.append(err.strip())
    return "; ".join(messages)


def _extract_cloudflare_error(body: bytes) -> str:
    try:
        parsed = json.loads(body.decode("utf-8", errors="ignore"))
        if isinstance(parsed, dict):
            err_text = _format_cf_errors(parsed.get("errors"))
            if err_text:
                return err_text
            detail = parsed.get("detail") or parsed.get("message")
            if isinstance(detail, str) and detail.strip():
                return detail.strip()
    except Exception:
        pass
    return body.decode("utf-8", errors="ignore").strip()[:280]
