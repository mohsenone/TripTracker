"""Runtime configuration for PeaksTracker community API."""
from __future__ import annotations

import os
import secrets
from pathlib import Path

BASE_DIR = Path(__file__).resolve().parent.parent
DATA_DIR = Path(os.environ.get("PEAKS_DATA_DIR", BASE_DIR / "data"))
DB_PATH = DATA_DIR / "peaks.db"
UPLOAD_DIR = DATA_DIR / "uploads"
GPX_DIR = UPLOAD_DIR / "gpx"
PHOTO_DIR = UPLOAD_DIR / "photos"

# JWT
JWT_SECRET = os.environ.get("PEAKS_JWT_SECRET") or secrets.token_hex(32)
JWT_ALG = "HS256"
JWT_EXPIRE_DAYS = int(os.environ.get("PEAKS_JWT_EXPIRE_DAYS", "30"))

# Bind
HOST = os.environ.get("PEAKS_HOST", "0.0.0.0")
PORT = int(os.environ.get("PEAKS_PORT", "8787"))

# Limits
MAX_GPX_BYTES = 8 * 1024 * 1024  # 8 MiB
MAX_PHOTO_BYTES = 6 * 1024 * 1024
DEFAULT_NEAR_RADIUS_M = 50_000
MAX_NEAR_RADIUS_M = 500_000
MAX_LIST = 100
MAP_GEOMETRY_MAX_POINTS = 80

# Admin moderation token (header X-Admin-Token). Empty = admin routes disabled.
ADMIN_TOKEN = os.environ.get("PEAKS_ADMIN_TOKEN", "").strip()

# Persist secret across restarts when possible
_SECRET_FILE = DATA_DIR / ".jwt_secret"
_ADMIN_FILE = DATA_DIR / ".admin_token"


def load_or_create_admin_token() -> str:
    """Env wins; else reuse file; else generate for first-run convenience."""
    env = os.environ.get("PEAKS_ADMIN_TOKEN", "").strip()
    if env:
        return env
    ensure_dirs()
    if _ADMIN_FILE.exists():
        val = _ADMIN_FILE.read_text(encoding="utf-8").strip()
        if val:
            return val
    val = secrets.token_urlsafe(24)
    _ADMIN_FILE.write_text(val, encoding="utf-8")
    try:
        _ADMIN_FILE.chmod(0o600)
    except OSError:
        pass
    return val


def ensure_dirs() -> None:
    DATA_DIR.mkdir(parents=True, exist_ok=True)
    GPX_DIR.mkdir(parents=True, exist_ok=True)
    PHOTO_DIR.mkdir(parents=True, exist_ok=True)


def load_or_create_jwt_secret() -> str:
    """Use env secret, else reuse file secret, else generate + save."""
    env = os.environ.get("PEAKS_JWT_SECRET")
    if env:
        return env
    ensure_dirs()
    if _SECRET_FILE.exists():
        val = _SECRET_FILE.read_text(encoding="utf-8").strip()
        if val:
            return val
    val = secrets.token_hex(32)
    _SECRET_FILE.write_text(val, encoding="utf-8")
    try:
        _SECRET_FILE.chmod(0o600)
    except OSError:
        pass
    return val
