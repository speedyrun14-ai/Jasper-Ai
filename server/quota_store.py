import os
import sqlite3
import threading
import time
import uuid
from dataclasses import dataclass
from typing import Optional

DEFAULT_DAILY_LIMIT = 7
DEFAULT_WINDOW_SECONDS = 24 * 60 * 60
PENDING_TTL_MS = 180_000


@dataclass(frozen=True)
class QuotaStatus:
    limit: int
    used: int
    remaining: int
    reset_at_epoch_ms: Optional[int]


@dataclass(frozen=True)
class QuotaReservation:
    allowed: bool
    reservation_id: Optional[str]
    limit: int
    used: int
    remaining: int
    reset_at_epoch_ms: Optional[int]


class ImageQuotaStore:
    """Thread-safe, atomic SQLite rolling 24h image generation quota store per user UID."""

    def __init__(
        self,
        db_path: str = "./jasper_quota.db",
        daily_limit: int = DEFAULT_DAILY_LIMIT,
        window_seconds: int = DEFAULT_WINDOW_SECONDS,
    ) -> None:
        self.db_path = db_path
        self.daily_limit = max(1, int(daily_limit))
        self.window_ms = max(1, int(window_seconds)) * 1000
        self._lock = threading.Lock()
        parent = os.path.dirname(os.path.abspath(db_path))
        if parent:
            os.makedirs(parent, exist_ok=True)
        self._init_db()

    def _connect(self) -> sqlite3.Connection:
        conn = sqlite3.connect(self.db_path, timeout=30.0, isolation_level=None)
        conn.execute("PRAGMA journal_mode=WAL;")
        conn.execute("PRAGMA synchronous=NORMAL;")
        return conn

    def _init_db(self) -> None:
        with self._lock:
            conn = self._connect()
            try:
                conn.execute(
                    """
                    CREATE TABLE IF NOT EXISTS image_generations (
                        id TEXT PRIMARY KEY,
                        uid TEXT NOT NULL,
                        created_at_ms INTEGER NOT NULL,
                        prompt_preview TEXT NOT NULL,
                        model TEXT NOT NULL,
                        status TEXT NOT NULL
                    )
                    """
                )
                conn.execute(
                    """
                    CREATE INDEX IF NOT EXISTS idx_img_gen_uid_time
                    ON image_generations (uid, created_at_ms, status)
                    """
                )
            finally:
                conn.close()

    def _cleanup_stale(self, conn: sqlite3.Connection, now_ms: int) -> None:
        stale_pending_cutoff = now_ms - PENDING_TTL_MS
        retention_cutoff = now_ms - (self.window_ms * 2)
        conn.execute(
            "DELETE FROM image_generations WHERE status = 'pending' AND created_at_ms < ?",
            (stale_pending_cutoff,),
        )
        conn.execute(
            "DELETE FROM image_generations WHERE created_at_ms < ?",
            (retention_cutoff,),
        )

    def get_status(self, uid: str, now_ms: Optional[int] = None) -> QuotaStatus:
        if not uid or not uid.strip():
            raise ValueError("uid must not be empty")
        now = int(now_ms if now_ms is not None else time.time() * 1000)
        window_start = now - self.window_ms
        with self._lock:
            conn = self._connect()
            try:
                conn.execute("BEGIN IMMEDIATE")
                self._cleanup_stale(conn, now)
                rows = conn.execute(
                    """
                    SELECT created_at_ms
                    FROM image_generations
                    WHERE uid = ?
                      AND created_at_ms > ?
                      AND status IN ('succeeded', 'pending')
                    ORDER BY created_at_ms ASC
                    """,
                    (uid, window_start),
                ).fetchall()
                conn.execute("COMMIT")
            except Exception:
                conn.execute("ROLLBACK")
                raise
            finally:
                conn.close()

        used = len(rows)
        remaining = max(0, self.daily_limit - used)
        reset_at = (rows[0][0] + self.window_ms) if rows and remaining == 0 else None
        return QuotaStatus(
            limit=self.daily_limit,
            used=used,
            remaining=remaining,
            reset_at_epoch_ms=reset_at,
        )

    def reserve_slot(
        self,
        uid: str,
        prompt: str,
        model: str,
        now_ms: Optional[int] = None,
    ) -> QuotaReservation:
        if not uid or not uid.strip():
            raise ValueError("uid must not be empty")
        now = int(now_ms if now_ms is not None else time.time() * 1000)
        window_start = now - self.window_ms
        reservation_id = uuid.uuid4().hex
        preview = (prompt or "").strip().replace("\n", " ")[:140]

        with self._lock:
            conn = self._connect()
            try:
                conn.execute("BEGIN IMMEDIATE")
                self._cleanup_stale(conn, now)
                rows = conn.execute(
                    """
                    SELECT created_at_ms
                    FROM image_generations
                    WHERE uid = ?
                      AND created_at_ms > ?
                      AND status IN ('succeeded', 'pending')
                    ORDER BY created_at_ms ASC
                    """,
                    (uid, window_start),
                ).fetchall()
                used = len(rows)
                if used >= self.daily_limit:
                    conn.execute("ROLLBACK")
                    return QuotaReservation(
                        allowed=False,
                        reservation_id=None,
                        limit=self.daily_limit,
                        used=used,
                        remaining=0,
                        reset_at_epoch_ms=rows[0][0] + self.window_ms,
                    )

                conn.execute(
                    """
                    INSERT INTO image_generations (id, uid, created_at_ms, prompt_preview, model, status)
                    VALUES (?, ?, ?, ?, ?, 'pending')
                    """,
                    (reservation_id, uid, now, preview, model),
                )
                conn.execute("COMMIT")
            except Exception:
                try:
                    conn.execute("ROLLBACK")
                except Exception:
                    pass
                raise
            finally:
                conn.close()

        new_used = used + 1
        return QuotaReservation(
            allowed=True,
            reservation_id=reservation_id,
            limit=self.daily_limit,
            used=new_used,
            remaining=max(0, self.daily_limit - new_used),
            reset_at_epoch_ms=None,
        )

    def commit_success(self, reservation_id: str) -> None:
        if not reservation_id:
            return
        with self._lock:
            conn = self._connect()
            try:
                conn.execute("BEGIN IMMEDIATE")
                conn.execute(
                    "UPDATE image_generations SET status = 'succeeded' WHERE id = ?",
                    (reservation_id,),
                )
                conn.execute("COMMIT")
            except Exception:
                conn.execute("ROLLBACK")
                raise
            finally:
                conn.close()

    def release_failure(self, reservation_id: str) -> None:
        if not reservation_id:
            return
        with self._lock:
            conn = self._connect()
            try:
                conn.execute("BEGIN IMMEDIATE")
                conn.execute(
                    "DELETE FROM image_generations WHERE id = ? AND status = 'pending'",
                    (reservation_id,),
                )
                conn.execute("COMMIT")
            except Exception:
                conn.execute("ROLLBACK")
                raise
            finally:
                conn.close()
