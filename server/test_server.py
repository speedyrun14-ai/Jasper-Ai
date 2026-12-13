import base64
import json
import os
import tempfile
import threading
import unittest

from cloudflare_image import (
    DEFAULT_CLOUDFLARE_IMAGE_MODEL,
    CloudflareImageError,
    build_cloudflare_endpoint,
    build_cloudflare_payload,
    parse_cloudflare_image_response,
)
from quota_store import ImageQuotaStore


class ImageQuotaStoreTests(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.db_path = os.path.join(self.tmp.name, "quota.db")
        self.store = ImageQuotaStore(db_path=self.db_path, daily_limit=7, window_seconds=86400)

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def test_enforces_exact_seven_per_24h_and_resets_after_window(self) -> None:
        t0 = 1_700_000_000_000
        for i in range(7):
            res = self.store.reserve_slot("user_a", f"prompt {i}", DEFAULT_CLOUDFLARE_IMAGE_MODEL, now_ms=t0 + i * 1000)
            self.assertTrue(res.allowed, f"Request {i + 1} should be allowed")
            self.assertEqual(res.remaining, 7 - (i + 1))
            self.store.commit_success(res.reservation_id or "")

        blocked = self.store.reserve_slot("user_a", "prompt 8", DEFAULT_CLOUDFLARE_IMAGE_MODEL, now_ms=t0 + 10_000)
        self.assertFalse(blocked.allowed)
        self.assertEqual(blocked.remaining, 0)
        self.assertEqual(blocked.used, 7)
        self.assertEqual(blocked.reset_at_epoch_ms, t0 + 86_400_000)

        # User B has an isolated independent 7-image quota
        user_b = self.store.reserve_slot("user_b", "sunset lake", DEFAULT_CLOUDFLARE_IMAGE_MODEL, now_ms=t0 + 10_000)
        self.assertTrue(user_b.allowed)
        self.assertEqual(user_b.remaining, 6)

        # After 24h + 1ms from first request, one credit reopens
        after_window = self.store.reserve_slot("user_a", "prompt next", DEFAULT_CLOUDFLARE_IMAGE_MODEL, now_ms=t0 + 86_400_001)
        self.assertTrue(after_window.allowed)
        self.assertEqual(after_window.remaining, 0)

    def test_failed_requests_do_not_consume_quota(self) -> None:
        t0 = 1_700_000_000_000
        for _ in range(5):
            res = self.store.reserve_slot("user_fail", "failing prompt", DEFAULT_CLOUDFLARE_IMAGE_MODEL, now_ms=t0)
            self.assertTrue(res.allowed)
            self.store.release_failure(res.reservation_id or "")

        status = self.store.get_status("user_fail", now_ms=t0 + 500)
        self.assertEqual(status.used, 0)
        self.assertEqual(status.remaining, 7)

    def test_concurrent_requests_never_exceed_daily_limit(self) -> None:
        t0 = 1_700_000_000_000
        allowed_ids = []
        lock = threading.Lock()

        def worker(idx: int) -> None:
            r = self.store.reserve_slot("user_conc", f"p{idx}", DEFAULT_CLOUDFLARE_IMAGE_MODEL, now_ms=t0)
            if r.allowed and r.reservation_id:
                self.store.commit_success(r.reservation_id)
                with lock:
                    allowed_ids.append(r.reservation_id)

        threads = [threading.Thread(target=worker, args=(i,)) for i in range(15)]
        for th in threads:
            th.start()
        for th in threads:
            th.join()

        self.assertEqual(len(allowed_ids), 7)
        status = self.store.get_status("user_conc", now_ms=t0 + 100)
        self.assertEqual(status.used, 7)
        self.assertEqual(status.remaining, 0)


class CloudflareImageParsingTests(unittest.TestCase):
    def test_parses_flux_json_base64_response(self) -> None:
        fake_png = b"\x89PNG\r\n\x1a\n" + b"x" * 256
        payload = json.dumps({"success": True, "result": {"image": base64.b64encode(fake_png).decode("ascii")}}).encode()
        parsed = parse_cloudflare_image_response(200, "application/json", payload, DEFAULT_CLOUDFLARE_IMAGE_MODEL)
        self.assertEqual(parsed.mime_type, "image/png")
        self.assertEqual(parsed.image_bytes, fake_png)

    def test_parses_binary_png_response(self) -> None:
        fake_png = b"\x89PNG\r\n\x1a\n" + b"y" * 256
        parsed = parse_cloudflare_image_response(200, "image/png", fake_png, "@cf/stabilityai/stable-diffusion-xl-base-1.0")
        self.assertEqual(parsed.mime_type, "image/png")
        self.assertEqual(parsed.image_bytes, fake_png)

    def test_raises_on_cloudflare_error(self) -> None:
        err_body = json.dumps({"success": False, "errors": [{"message": "Rate limit exceeded"}]}).encode()
        with self.assertRaises(CloudflareImageError):
            parse_cloudflare_image_response(429, "application/json", err_body, DEFAULT_CLOUDFLARE_IMAGE_MODEL)

    def test_endpoint_and_payload_builder(self) -> None:
        url = build_cloudflare_endpoint("acct_123", "@cf/black-forest-labs/flux-1-schnell")
        self.assertEqual(url, "https://api.cloudflare.com/client/v4/accounts/acct_123/ai/run/@cf/black-forest-labs/flux-1-schnell")
        flux_payload = build_cloudflare_payload("neon dragon", "@cf/black-forest-labs/flux-1-schnell")
        self.assertEqual(flux_payload, {"prompt": "neon dragon", "steps": 4})
        sdxl_payload = build_cloudflare_payload(
            "alpine lake",
            "@cf/stabilityai/stable-diffusion-xl-base-1.0",
            width=1024,
            height=768,
            steps=6,
        )
        self.assertEqual(
            sdxl_payload,
            {"prompt": "alpine lake", "width": 1024, "height": 768, "num_steps": 6},
        )


if __name__ == "__main__":
    unittest.main()
