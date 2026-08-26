"""PeaksTracker Community Trails API — Wikiloc-style catalog + publish."""
from __future__ import annotations

import json
import math
import re
import shutil
import sqlite3
import urllib.request
from pathlib import Path
from typing import Any, Optional

from fastapi import Depends, FastAPI, File, Form, Header, HTTPException, Query, Request, UploadFile
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse, JSONResponse, Response
from fastapi.staticfiles import StaticFiles
from pydantic import BaseModel, Field

from . import config
from .auth import (
    create_access_token,
    hash_password,
    optional_user,
    require_user,
    verify_password,
)
from .db import (
    get_db,
    init_db,
    new_id,
    now_ms,
    trail_detail,
    trail_summary,
    user_public,
)
from .gpx_utils import parse_gpx, points_to_json
from .ratelimit import (
    auth_ip_limiter,
    auth_user_ip_limiter,
    get_client_ip,
    trail_create_limiter,
)

# Resolve JWT secret before first request
config.JWT_SECRET = config.load_or_create_jwt_secret()
config.ADMIN_TOKEN = config.load_or_create_admin_token()
config.ensure_dirs()

app = FastAPI(
    title="PeaksTracker Community API",
    version="0.2.0",
    description="Community hiking trails for PeaksTracker (Wikiloc-style MVP)",
)

app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)

# Only photos are served statically. GPX files are access-controlled (private /
# unlisted trails must not be downloadable without auth), so uploads/gpx is served
# exclusively through GET /trails/{id}/gpx which enforces visibility.
app.mount("/files/photos", StaticFiles(directory=str(config.PHOTO_DIR)), name="files")

DEM_CACHE_DIR = config.DATA_DIR / "dem"
DEM_UPSTREAM = "https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{z}/{x}/{y}.png"
# Whitelisted raster tile providers for the app's offline-map downloads.
# Key = the app's MapTileSources provider name; values = upstream URL templates
# (several = subdomain mirrors, tried in order). Esri services use z/y/x order.
TILE_PROVIDERS: dict[str, list[str]] = {
    "OpenTopoMap": [
        "https://a.tile.opentopomap.org/{z}/{x}/{y}.png",
        "https://b.tile.opentopomap.org/{z}/{x}/{y}.png",
        "https://c.tile.opentopomap.org/{z}/{x}/{y}.png",
    ],
    "OSMFrance": [
        "https://a.tile.openstreetmap.fr/osmfr/{z}/{x}/{y}.png",
        "https://b.tile.openstreetmap.fr/osmfr/{z}/{x}/{y}.png",
        "https://c.tile.openstreetmap.fr/osmfr/{z}/{x}/{y}.png",
    ],
    "OSMStandard": [
        "https://tile.openstreetmap.org/{z}/{x}/{y}.png",
        "https://a.tile.openstreetmap.org/{z}/{x}/{y}.png",
        "https://b.tile.openstreetmap.org/{z}/{x}/{y}.png",
        "https://c.tile.openstreetmap.org/{z}/{x}/{y}.png",
    ],
    "WikimediaMaps": ["https://maps.wikimedia.org/osm-intl/{z}/{x}/{y}.png"],
    "CartoVoyager": [
        "https://a.basemaps.cartocdn.com/rastertiles/voyager/{z}/{x}/{y}.png",
        "https://b.basemaps.cartocdn.com/rastertiles/voyager/{z}/{x}/{y}.png",
        "https://c.basemaps.cartocdn.com/rastertiles/voyager/{z}/{x}/{y}.png",
    ],
    "CartoDark": [
        "https://a.basemaps.cartocdn.com/dark_all/{z}/{x}/{y}.png",
        "https://b.basemaps.cartocdn.com/dark_all/{z}/{x}/{y}.png",
        "https://c.basemaps.cartocdn.com/dark_all/{z}/{x}/{y}.png",
    ],
    "OsmHot": [
        "https://a.tile.openstreetmap.fr/hot/{z}/{x}/{y}.png",
        "https://b.tile.openstreetmap.fr/hot/{z}/{x}/{y}.png",
        "https://c.tile.openstreetmap.fr/hot/{z}/{x}/{y}.png",
    ],
    "CyclOSM": [
        "https://a.tile-cyclosm.openstreetmap.fr/cyclosm/{z}/{x}/{y}.png",
        "https://b.tile-cyclosm.openstreetmap.fr/cyclosm/{z}/{x}/{y}.png",
        "https://c.tile-cyclosm.openstreetmap.fr/cyclosm/{z}/{x}/{y}.png",
    ],
    "OsmDe": ["https://tile.openstreetmap.de/{z}/{x}/{y}.png"],
    "OepnvKarte": ["https://tileserver.memomaps.de/tilegen/{z}/{x}/{y}.png"],
    "EsriWorldTopo": [
        "https://server.arcgisonline.com/ArcGIS/rest/services/World_Topo_Map/MapServer/tile/{z}/{y}/{x}"
    ],
    "EsriSatellite": [
        "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}"
    ],
    "EsriStreets": [
        "https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/{z}/{y}/{x}"
    ],
    "EsriHillshade": [
        "https://server.arcgisonline.com/ArcGIS/rest/services/Elevation/World_Hillshade/MapServer/tile/{z}/{y}/{x}"
    ],
    "EsriTerrain": [
        "https://server.arcgisonline.com/ArcGIS/rest/services/World_Terrain_Base/MapServer/tile/{z}/{y}/{x}"
    ],
}

TILE_CACHE_DIR = config.DATA_DIR / "tiles"
TILE_UA = (
    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/126.0.6478.71 Mobile Safari/537.36"
)


@app.get("/tile/{provider}/{z}/{x}/{y}")
def tile_proxy(provider: str, z: int, x: int, y: int) -> Response:
    """Raster tile proxy for the app's offline downloads.

    Tile CDNs are slow/rate-limited from Iran, while this API host is not —
    same trick as /dem. Upstream tiles are cached on disk forever (tiles are
    static data). Upstream status is passed through so the app can treat
    404 (ocean/empty) as a skip and 429/503 as rate-limit backoff.
    """
    templates = TILE_PROVIDERS.get(provider)
    if not templates:
        raise HTTPException(status_code=404, detail="unknown provider")
    if not (1 <= z <= 20):
        raise HTTPException(status_code=404)
    n = 1 << z
    if not (0 <= x < n and 0 <= y < n):
        raise HTTPException(status_code=404)
    cache = TILE_CACHE_DIR / provider / f"{z}/{x}/{y}"
    if not cache.exists():
        data: bytes | None = None
        status = 502
        for tpl in templates:
            url = tpl.format(z=z, x=x, y=y)
            req = urllib.request.Request(
                url,
                headers={
                    "User-Agent": TILE_UA,
                    "Referer": "https://www.opentopomap.org/",
                    "Accept": "image/webp,image/apng,image/png,image/*,*/*;q=0.8",
                },
            )
            try:
                with urllib.request.urlopen(req, timeout=25) as resp:
                    status = resp.status
                    data = resp.read()
            except Exception:
                data = None
                status = 502
            if data and len(data) >= 100:
                break
            if status == 404:
                # Ocean / genuinely missing upsteam — don't retry mirrors.
                break
            data = None
            status = 502
        if not data:
            if status == 404:
                raise HTTPException(status_code=404)
            raise HTTPException(status_code=status or 502)
        cache.parent.mkdir(parents=True, exist_ok=True)
        cache.write_bytes(data)
    return Response(
        content=cache.read_bytes(),
        media_type="application/octet-stream",
        headers={"Cache-Control": "public, max-age=31536000, immutable"},
    )





@app.get("/dem/{z}/{x}/{y}.png")
def dem_tile(z: int, x: int, y: int) -> Response:
    """Terrarium-encoded DEM tiles for the app's 3D terrain engine.

    The upstream (Mapzen/Tilezen S3) is unreachable from Iran, but this API
    host is not — so we proxy + cache as a mini-CDN. Tiles are cached forever
    on disk (worldwide DEM is static).
    """
    if not (1 <= z <= 15):
        raise HTTPException(status_code=404)
    n = 1 << z
    if not (0 <= x < n and 0 <= y < n):
        raise HTTPException(status_code=404)
    cache = DEM_CACHE_DIR / f"{z}/{x}/{y}.png"
    if not cache.exists():
        req = urllib.request.Request(
            DEM_UPSTREAM.format(z=z, x=x, y=y),
            headers={"User-Agent": "PeaksTracker-DemProxy/1.0"},
        )
        try:
            with urllib.request.urlopen(req, timeout=25) as resp:
                data = resp.read()
        except Exception as exc:  # upstream down/blocked
            raise HTTPException(status_code=502, detail="dem upstream unavailable") from exc
        if not data or len(data) < 100:
            raise HTTPException(status_code=502)
        cache.parent.mkdir(parents=True, exist_ok=True)
        cache.write_bytes(data)
    return Response(
        content=cache.read_bytes(),
        media_type="image/png",
        headers={"Cache-Control": "public, max-age=31536000, immutable"},
    )


@app.on_event("startup")
def _startup() -> None:
    config.ensure_dirs()
    with get_db() as conn:
        init_db(conn)


# ─── Schemas ───────────────────────────────────────────────────────────────

class RegisterBody(BaseModel):
    username: str = Field(min_length=3, max_length=32)
    password: str = Field(min_length=6, max_length=128)
    display_name: Optional[str] = Field(default=None, max_length=64)


class LoginBody(BaseModel):
    username: str
    password: str


class CommentBody(BaseModel):
    body: str = Field(min_length=1, max_length=2000)


class TrailMetaUpdate(BaseModel):
    title: Optional[str] = Field(default=None, max_length=200)
    description: Optional[str] = Field(default=None, max_length=8000)
    activity: Optional[str] = None
    difficulty: Optional[str] = None
    visibility: Optional[str] = None
    peak_name: Optional[str] = Field(default=None, max_length=200)


class ReportBody(BaseModel):
    reason: str = Field(min_length=2, max_length=40)
    details: str = Field(default="", max_length=2000)


class AdminVisibilityBody(BaseModel):
    visibility: str


ACTIVITIES = {
    "hiking",
    "mountaineering",
    "trail_running",
    "walking",
    "cycling",
    "other",
}
DIFFICULTIES = {"easy", "moderate", "difficult", "very_difficult"}
VISIBILITIES = {"public", "unlisted", "private", "hidden"}
REPORT_REASONS = {
    "spam",
    "unsafe",
    "wrong_location",
    "duplicate",
    "offensive",
    "other",
}

USERNAME_RE = re.compile(r"^[a-zA-Z0-9_\u0600-\u06FF]{3,32}$")


def _require_admin(x_admin_token: Optional[str] = Header(default=None, alias="X-Admin-Token")) -> None:
    token = (x_admin_token or "").strip()
    if not config.ADMIN_TOKEN or token != config.ADMIN_TOKEN:
        raise HTTPException(status_code=403, detail="Admin token required")


def _public_base(request: Request) -> str:
    """Build absolute origin, honoring reverse-proxy headers (Caddy / nginx)."""
    proto = request.headers.get("x-forwarded-proto") or request.url.scheme or "http"
    if proto not in ("http", "https"):
        proto = "https"
    requested = request.headers.get("x-forwarded-host") or request.headers.get("host") or ""
    fallback = request.client.host if request.client else "localhost"
    host = config.allowed_host(requested, fallback)
    # When mounted under handle_path /peaks-api, Caddy does not forward a prefix;
    # clients use full base URL including /peaks-api/ themselves.
    return f"{proto}://{host}".rstrip("/")


def _abs_url(request: Request, path: str) -> str:
    if not path:
        return path
    if path.startswith("http://") or path.startswith("https://"):
        return path
    base = _public_base(request)
    # Prefer X-Forwarded-Prefix if a proxy sets it (optional)
    prefix = (request.headers.get("x-forwarded-prefix") or "").rstrip("/")
    if not path.startswith("/"):
        path = "/" + path
    return f"{base}{prefix}{path}"


def _downsample_geometry(geometry_json: str, max_points: int) -> list:
    try:
        pts = json.loads(geometry_json or "[]")
    except json.JSONDecodeError:
        return []
    if not isinstance(pts, list) or len(pts) <= max_points:
        return pts if isinstance(pts, list) else []
    step = max(1, len(pts) // max_points)
    sel = pts[::step]
    if sel and pts and sel[-1] != pts[-1]:
        sel = list(sel) + [pts[-1]]
    return sel


def _valid_username(u: str) -> bool:
    return bool(USERNAME_RE.match(u))


def _haversine_m(lat1: float, lon1: float, lat2: float, lon2: float) -> float:
    r = 6_371_000.0
    p1, p2 = math.radians(lat1), math.radians(lat2)
    dphi = math.radians(lat2 - lat1)
    dl = math.radians(lon2 - lon1)
    a = math.sin(dphi / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(dl / 2) ** 2
    return 2 * r * math.asin(min(1.0, math.sqrt(a)))


def _fetch_author(conn, user_id: str) -> Optional[dict]:
    row = conn.execute("SELECT * FROM users WHERE id = ?", (user_id,)).fetchone()
    return user_public(row) if row else None


# ─── Health ────────────────────────────────────────────────────────────────

@app.get("/health")
def health():
    return {"ok": True, "service": "peaks-community", "version": "0.2.0"}


@app.get("/")
def root():
    return {
        "name": "PeaksTracker Community API",
        "docs": "/docs",
        "health": "/health",
        "endpoints": [
            "POST /auth/register",
            "POST /auth/login",
            "GET  /auth/me",
            "GET  /trails",
            "GET  /trails/{id}",
            "POST /trails",
            "POST /trails/{id}/like",
            "POST /trails/{id}/comments",
            "GET  /trails/{id}/gpx",
        ],
    }


# ─── Auth ──────────────────────────────────────────────────────────────────

@app.post("/auth/register")
def register(body: RegisterBody, request: Request):
    # Rate limit: per username+IP and per IP
    ip = get_client_ip(request)
    username = body.username.strip()
    user_ip_key = f"{username.lower()}:{ip}"
    allowed, _ = auth_user_ip_limiter.check(
        user_ip_key, config.RATE_AUTH_USER_IP_PER_MIN
    )
    if not allowed:
        raise HTTPException(429, "Too many registration attempts for this user from this IP")
    allowed, _ = auth_ip_limiter.check(ip, config.RATE_AUTH_IP_PER_MIN)
    if not allowed:
        raise HTTPException(429, "Too many registration attempts from this IP")

    if not _valid_username(username):
        raise HTTPException(400, "Invalid username (3-32 letters/digits/underscore/Persian)")
    display = (body.display_name or username).strip()[:64]
    with get_db() as conn:
        exists = conn.execute(
            "SELECT id FROM users WHERE username = ? COLLATE NOCASE", (username,)
        ).fetchone()
        if exists:
            raise HTTPException(409, "Username already taken")
        uid = new_id()
        ts = now_ms()
        try:
            conn.execute(
                "INSERT INTO users (id, username, display_name, password_hash, created_at) VALUES (?,?,?,?,?)",
                (uid, username, display, hash_password(body.password), ts),
            )
        except sqlite3.IntegrityError:
            # Lost the check-then-insert race against a concurrent registration.
            raise HTTPException(409, "Username already taken") from None
        token = create_access_token(uid, username)
        return {
            "token": token,
            "user": {"id": uid, "username": username, "display_name": display, "created_at": ts},
        }


@app.post("/auth/login")
def login(body: LoginBody, request: Request):
    # Rate limit: per username+IP and per IP
    ip = get_client_ip(request)
    username = body.username.strip().lower()
    user_ip_key = f"{username}:{ip}"
    allowed, _ = auth_user_ip_limiter.check(
        user_ip_key, config.RATE_AUTH_USER_IP_PER_MIN
    )
    if not allowed:
        raise HTTPException(429, "Too many login attempts for this user from this IP")
    allowed, _ = auth_ip_limiter.check(ip, config.RATE_AUTH_IP_PER_MIN)
    if not allowed:
        raise HTTPException(429, "Too many login attempts from this IP")

    with get_db() as conn:
        row = conn.execute(
            "SELECT * FROM users WHERE username = ? COLLATE NOCASE",
            (username,),
        ).fetchone()
        if not row or not verify_password(body.password, row["password_hash"]):
            raise HTTPException(401, "Invalid username or password")
        token = create_access_token(row["id"], row["username"])
        return {"token": token, "user": user_public(row)}


@app.get("/auth/me")
def me(user: dict = Depends(require_user)):
    with get_db() as conn:
        row = conn.execute("SELECT * FROM users WHERE id = ?", (user["id"],)).fetchone()
        if not row:
            raise HTTPException(401, "User not found")
        return user_public(row)


# ─── Trails list / search ──────────────────────────────────────────────────

@app.get("/trails")
def list_trails(
    lat: Optional[float] = None,
    lon: Optional[float] = None,
    radius_m: float = Query(default=config.DEFAULT_NEAR_RADIUS_M, ge=100, le=config.MAX_NEAR_RADIUS_M),
    activity: Optional[str] = None,
    difficulty: Optional[str] = None,
    q: Optional[str] = None,
    author: Optional[str] = None,
    bbox: Optional[str] = Query(default=None, description="minLon,minLat,maxLon,maxLat"),
    include_geometry: bool = Query(default=False, description="Attach downsampled geometry for map"),
    sort: str = Query(
        default="auto",
        description="auto|nearby|popular|recent — auto picks nearby when lat/lon set else popular",
    ),
    limit: int = Query(default=40, ge=1, le=config.MAX_LIST),
    offset: int = Query(default=0, ge=0),
    user: Optional[dict] = Depends(optional_user),
):
    # hidden trails never appear in public lists
    clauses = ["(visibility = 'public'"]
    params: list[Any] = []
    if user:
        clauses[0] = "(visibility = 'public' OR (author_id = ? AND visibility != 'hidden')"
        params.append(user["id"])
    clauses[0] += ")"

    if activity:
        clauses.append("activity = ?")
        params.append(activity.lower())
    if difficulty:
        clauses.append("difficulty = ?")
        params.append(difficulty.lower())
    if q:
        clauses.append("(title LIKE ? OR description LIKE ? OR peak_name LIKE ?)")
        like = f"%{q.strip()}%"
        params.extend([like, like, like])
    if author:
        clauses.append(
            "author_id IN (SELECT id FROM users WHERE username = ? COLLATE NOCASE)"
        )
        params.append(author.strip())

    if bbox:
        try:
            parts = [float(x) for x in bbox.split(",")]
            if len(parts) != 4:
                raise ValueError
            min_lon, min_lat, max_lon, max_lat = parts
            clauses.append(
                "min_lon <= ? AND max_lon >= ? AND min_lat <= ? AND max_lat >= ?"
            )
            params.extend([max_lon, min_lon, max_lat, min_lat])
        except ValueError:
            raise HTTPException(400, "bbox must be minLon,minLat,maxLon,maxLat")

    sort_key = (sort or "auto").lower().strip()
    if sort_key not in ("auto", "nearby", "popular", "recent"):
        raise HTTPException(400, "sort must be auto|nearby|popular|recent")
    if sort_key == "auto":
        sort_key = "nearby" if lat is not None and lon is not None else "popular"

    where = " AND ".join(clauses)
    if sort_key == "popular":
        order_sql = "ORDER BY likes_count DESC, comments_count DESC, created_at DESC"
    elif sort_key == "recent":
        order_sql = "ORDER BY created_at DESC"
    else:
        # nearby: fetch recent-ish then sort in Python by distance
        order_sql = "ORDER BY created_at DESC"

    fetch_n = limit * 3 if (sort_key == "nearby" and lat is not None) else limit
    sql = f"SELECT * FROM trails WHERE {where} {order_sql} LIMIT ? OFFSET ?"
    params_q = list(params) + [fetch_n, offset if sort_key != "nearby" else 0]

    with get_db() as conn:
        rows = conn.execute(sql, params_q).fetchall()
        items = []
        for row in rows:
            if lat is not None and lon is not None and row["start_lat"] is not None:
                dist = _haversine_m(lat, lon, row["start_lat"], row["start_lon"])
                if sort_key == "nearby" and dist > radius_m:
                    continue
            else:
                dist = None
            author_obj = _fetch_author(conn, row["author_id"])
            item = trail_summary(row, author_obj)
            if dist is not None:
                item["distance_from_me_m"] = dist
            if include_geometry:
                item["geometry"] = _downsample_geometry(
                    row["geometry_json"], config.MAP_GEOMETRY_MAX_POINTS
                )
            items.append(item)
            if len(items) >= limit and sort_key != "nearby":
                break

        if sort_key == "nearby" and lat is not None and lon is not None:
            items.sort(key=lambda x: x.get("distance_from_me_m") or 1e18)
            items = items[offset : offset + limit]
        elif sort_key == "popular":
            # already ordered by SQL; keep
            items = items[:limit]
        else:
            items = items[:limit]

        return {"count": len(items), "sort": sort_key, "items": items}


@app.get("/trails/{trail_id}")
def get_trail(
    trail_id: str,
    request: Request,
    user: Optional[dict] = Depends(optional_user),
):
    with get_db() as conn:
        row = conn.execute("SELECT * FROM trails WHERE id = ?", (trail_id,)).fetchone()
        if not row:
            raise HTTPException(404, "Trail not found")
        vis = row["visibility"]
        if vis == "hidden":
            raise HTTPException(404, "Trail not found")
        if vis == "private" and (not user or user["id"] != row["author_id"]):
            raise HTTPException(404, "Trail not found")
        if vis == "unlisted" and not user:
            pass  # unlisted ok with direct link
        author_obj = _fetch_author(conn, row["author_id"])
        liked = False
        if user:
            liked = (
                conn.execute(
                    "SELECT 1 FROM trail_likes WHERE trail_id = ? AND user_id = ?",
                    (trail_id, user["id"]),
                ).fetchone()
                is not None
            )
        photos = conn.execute(
            "SELECT id, path, created_at FROM trail_photos WHERE trail_id = ? ORDER BY created_at",
            (trail_id,),
        ).fetchall()
        detail = trail_detail(row, author_obj, liked=liked)
        detail["photos"] = [
            {
                "id": p["id"],
                "url": _abs_url(request, f"/files/photos/{Path(p['path']).name}"),
                "created_at": p["created_at"],
            }
            for p in photos
        ]
        return detail


@app.get("/trails/{trail_id}/gpx")
def download_gpx(trail_id: str, user: Optional[dict] = Depends(optional_user)):
    with get_db() as conn:
        row = conn.execute("SELECT * FROM trails WHERE id = ?", (trail_id,)).fetchone()
        if not row:
            raise HTTPException(404, "Trail not found")
        # Hidden (moderated / auto-hidden) trails are invisible — including to their
        # author — so their GPX must not be downloadable either (consistent with GET /trails/{id}).
        if row["visibility"] == "hidden":
            raise HTTPException(404, "Trail not found")
        if row["visibility"] == "private" and (not user or user["id"] != row["author_id"]):
            raise HTTPException(404, "Trail not found")
        gpx_path = row["gpx_path"]
        if not gpx_path:
            raise HTTPException(404, "No GPX on file")
        path = Path(gpx_path)
        if not path.is_file():
            # try relative under GPX_DIR
            path = config.GPX_DIR / Path(gpx_path).name
        if not path.is_file():
            raise HTTPException(404, "GPX file missing")
        return FileResponse(
            path,
            media_type="application/gpx+xml",
            filename=f"{row['title'][:40].replace(' ', '_')}.gpx",
        )


@app.post("/trails")
async def create_trail(
    request: Request,
    title: str = Form(...),
    description: str = Form(""),
    activity: str = Form("hiking"),
    difficulty: str = Form("moderate"),
    visibility: str = Form("public"),
    peak_name: Optional[str] = Form(None),
    gpx: UploadFile = File(...),
    user: dict = Depends(require_user),
):
    # Rate limit: per user
    allowed, _ = trail_create_limiter.check(
        f"user:{user['id']}", config.RATE_TRAIL_CREATE_USER_PER_MIN
    )
    if not allowed:
        raise HTTPException(429, "Too many trail creation attempts")

    activity = activity.lower().strip()
    difficulty = difficulty.lower().strip()
    visibility = visibility.lower().strip()
    if activity not in ACTIVITIES:
        raise HTTPException(400, f"activity must be one of {sorted(ACTIVITIES)}")
    if difficulty not in DIFFICULTIES:
        raise HTTPException(400, f"difficulty must be one of {sorted(DIFFICULTIES)}")
    if visibility not in VISIBILITIES:
        raise HTTPException(400, f"visibility must be one of {sorted(VISIBILITIES)}")

    raw = await gpx.read()
    if len(raw) > config.MAX_GPX_BYTES:
        raise HTTPException(413, "GPX too large (max 8MB)")
    if len(raw) < 50:
        raise HTTPException(400, "GPX empty or too small")

    try:
        parsed = parse_gpx(raw)
    except Exception as e:
        raise HTTPException(400, f"Invalid GPX: {e}") from e
    if len(parsed.points) < 2:
        raise HTTPException(400, "GPX needs at least 2 track points")

    trail_id = new_id()
    gpx_name = f"{trail_id}.gpx"
    gpx_full = config.GPX_DIR / gpx_name

    geom = points_to_json(parsed.points)
    ts = now_ms()
    final_title = (title.strip() or parsed.name or "Trail")[:200]

    with get_db() as conn:
        conn.execute(
            """
            INSERT INTO trails (
              id, author_id, title, description, activity, difficulty,
              distance_m, elev_gain_m, elev_loss_m, duration_ms,
              start_lat, start_lon, end_lat, end_lon,
              min_lat, max_lat, min_lon, max_lon,
              peak_name, geometry_json, gpx_path, visibility,
              likes_count, comments_count, created_at, updated_at
            ) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,0,0,?,?)
            """,
            (
                trail_id,
                user["id"],
                final_title,
                (description or "")[:8000],
                activity,
                difficulty,
                parsed.distance_m,
                parsed.elev_gain_m,
                parsed.elev_loss_m,
                parsed.duration_ms,
                parsed.start_lat,
                parsed.start_lon,
                parsed.end_lat,
                parsed.end_lon,
                parsed.min_lat,
                parsed.max_lat,
                parsed.min_lon,
                parsed.max_lon,
                (peak_name or None),
                json.dumps(geom, ensure_ascii=False),
                str(gpx_full),
                visibility,
                ts,
                ts,
            ),
        )
        row = conn.execute("SELECT * FROM trails WHERE id = ?", (trail_id,)).fetchone()
        author_obj = _fetch_author(conn, user["id"])
        detail = trail_detail(row, author_obj)

    # Persist the GPX file only after the trail row is committed, so a failed
    # insert cannot leave an orphan file behind.
    gpx_full.write_bytes(raw)
    return detail


@app.patch("/trails/{trail_id}")
def update_trail(trail_id: str, body: TrailMetaUpdate, user: dict = Depends(require_user)):
    with get_db() as conn:
        row = conn.execute("SELECT * FROM trails WHERE id = ?", (trail_id,)).fetchone()
        if not row:
            raise HTTPException(404, "Trail not found")
        if row["author_id"] != user["id"]:
            raise HTTPException(403, "Not your trail")
        fields = []
        params: list[Any] = []
        if body.title is not None:
            fields.append("title = ?")
            params.append(body.title.strip()[:200])
        if body.description is not None:
            fields.append("description = ?")
            params.append(body.description[:8000])
        if body.activity is not None:
            if body.activity.lower() not in ACTIVITIES:
                raise HTTPException(400, "bad activity")
            fields.append("activity = ?")
            params.append(body.activity.lower())
        if body.difficulty is not None:
            if body.difficulty.lower() not in DIFFICULTIES:
                raise HTTPException(400, "bad difficulty")
            fields.append("difficulty = ?")
            params.append(body.difficulty.lower())
        if body.visibility is not None:
            if body.visibility.lower() not in VISIBILITIES:
                raise HTTPException(400, "bad visibility")
            fields.append("visibility = ?")
            params.append(body.visibility.lower())
        if body.peak_name is not None:
            fields.append("peak_name = ?")
            params.append(body.peak_name[:200] if body.peak_name else None)
        if not fields:
            raise HTTPException(400, "No fields to update")
        fields.append("updated_at = ?")
        params.append(now_ms())
        params.append(trail_id)
        conn.execute(f"UPDATE trails SET {', '.join(fields)} WHERE id = ?", params)
        row = conn.execute("SELECT * FROM trails WHERE id = ?", (trail_id,)).fetchone()
        return trail_detail(row, _fetch_author(conn, user["id"]))


@app.delete("/trails/{trail_id}")
def delete_trail(trail_id: str, user: dict = Depends(require_user)):
    with get_db() as conn:
        row = conn.execute("SELECT * FROM trails WHERE id = ?", (trail_id,)).fetchone()
        if not row:
            raise HTTPException(404, "Trail not found")
        if row["author_id"] != user["id"]:
            raise HTTPException(403, "Not your trail")
        if row["gpx_path"]:
            p = Path(row["gpx_path"])
            if p.is_file():
                p.unlink(missing_ok=True)
        photos = conn.execute(
            "SELECT path FROM trail_photos WHERE trail_id = ?", (trail_id,)
        ).fetchall()
        for ph in photos:
            Path(ph["path"]).unlink(missing_ok=True)
        conn.execute("DELETE FROM trails WHERE id = ?", (trail_id,))
        return {"ok": True}


@app.post("/trails/{trail_id}/like")
def like_trail(trail_id: str, user: dict = Depends(require_user)):
    with get_db() as conn:
        row = conn.execute("SELECT id FROM trails WHERE id = ?", (trail_id,)).fetchone()
        if not row:
            raise HTTPException(404, "Trail not found")
        existing = conn.execute(
            "SELECT 1 FROM trail_likes WHERE trail_id = ? AND user_id = ?",
            (trail_id, user["id"]),
        ).fetchone()
        if existing:
            conn.execute(
                "DELETE FROM trail_likes WHERE trail_id = ? AND user_id = ?",
                (trail_id, user["id"]),
            )
            conn.execute(
                "UPDATE trails SET likes_count = CASE WHEN likes_count > 0 THEN likes_count - 1 ELSE 0 END WHERE id = ?",
                (trail_id,),
            )
            liked = False
        else:
            conn.execute(
                "INSERT INTO trail_likes (trail_id, user_id, created_at) VALUES (?,?,?)",
                (trail_id, user["id"], now_ms()),
            )
            conn.execute(
                "UPDATE trails SET likes_count = likes_count + 1 WHERE id = ?",
                (trail_id,),
            )
            liked = True
        likes = conn.execute(
            "SELECT likes_count FROM trails WHERE id = ?", (trail_id,)
        ).fetchone()["likes_count"]
        return {"liked": liked, "likes_count": likes}


@app.get("/trails/{trail_id}/comments")
def list_comments(trail_id: str, limit: int = Query(50, ge=1, le=100)):
    with get_db() as conn:
        rows = conn.execute(
            """
            SELECT c.*, u.username, u.display_name
            FROM trail_comments c
            JOIN users u ON u.id = c.user_id
            WHERE c.trail_id = ?
            ORDER BY c.created_at ASC
            LIMIT ?
            """,
            (trail_id, limit),
        ).fetchall()
        return {
            "items": [
                {
                    "id": r["id"],
                    "body": r["body"],
                    "created_at": r["created_at"],
                    "author": {
                        "id": r["user_id"],
                        "username": r["username"],
                        "display_name": r["display_name"],
                    },
                }
                for r in rows
            ]
        }


@app.post("/trails/{trail_id}/comments")
def add_comment(trail_id: str, body: CommentBody, user: dict = Depends(require_user)):
    text = body.body.strip()
    if not text:
        raise HTTPException(400, "Empty comment")
    with get_db() as conn:
        row = conn.execute("SELECT id FROM trails WHERE id = ?", (trail_id,)).fetchone()
        if not row:
            raise HTTPException(404, "Trail not found")
        cid = new_id()
        ts = now_ms()
        conn.execute(
            "INSERT INTO trail_comments (id, trail_id, user_id, body, created_at) VALUES (?,?,?,?,?)",
            (cid, trail_id, user["id"], text[:2000], ts),
        )
        conn.execute(
            "UPDATE trails SET comments_count = comments_count + 1 WHERE id = ?",
            (trail_id,),
        )
        u = _fetch_author(conn, user["id"])
        return {"id": cid, "body": text[:2000], "created_at": ts, "author": u}


@app.post("/trails/{trail_id}/photos")
async def upload_photo(
    trail_id: str,
    request: Request,
    photo: UploadFile = File(...),
    user: dict = Depends(require_user),
):
    with get_db() as conn:
        row = conn.execute("SELECT * FROM trails WHERE id = ?", (trail_id,)).fetchone()
        if not row:
            raise HTTPException(404, "Trail not found")
        if row["author_id"] != user["id"]:
            raise HTTPException(403, "Not your trail")
        raw = await photo.read()
        if len(raw) > config.MAX_PHOTO_BYTES:
            raise HTTPException(413, "Photo too large")
        if len(raw) < 32:
            raise HTTPException(400, "Invalid photo")
        # Photo count caps (per trail / per user) before persisting anything.
        n_trail = conn.execute(
            "SELECT COUNT(*) AS c FROM trail_photos WHERE trail_id = ?", (trail_id,)
        ).fetchone()["c"]
        if n_trail >= config.MAX_PHOTOS_PER_TRAIL:
            raise HTTPException(413, "Photo limit reached for this trail")
        n_user = conn.execute(
            "SELECT COUNT(*) AS c FROM trail_photos WHERE user_id = ?", (user["id"],)
        ).fetchone()["c"]
        if n_user >= config.MAX_PHOTOS_PER_USER:
            raise HTTPException(413, "Photo limit reached for this user")
        # Validate + normalize with Pillow: guarantees a genuinely decodable image
        # and re-encodes to strip any embedded payload / EXIF / polyglot tail.
        from io import BytesIO

        from PIL import Image

        try:
            img = Image.open(BytesIO(raw))
            img.load()
            if img.format not in ("JPEG", "PNG", "WEBP"):
                raise HTTPException(400, "Only JPEG/PNG supported")
            out = BytesIO()
            if img.format == "JPEG":
                img.convert("RGB").save(out, "JPEG", quality=88)
                ext = ".jpg"
            else:
                img.save(out, "PNG", optimize=True)
                ext = ".png"
            normalized = out.getvalue()
        except HTTPException:
            raise
        except Exception:
            raise HTTPException(400, "Invalid or corrupted image")
        if len(normalized) <= 32:
            raise HTTPException(400, "Invalid image")
        pid = new_id()
        fname = f"{trail_id}_{pid}{ext}"
        full = config.PHOTO_DIR / fname
        full.write_bytes(normalized)
        ts = now_ms()
        conn.execute(
            "INSERT INTO trail_photos (id, trail_id, user_id, path, created_at) VALUES (?,?,?,?,?)",
            (pid, trail_id, user["id"], str(full), ts),
        )
        return {
            "id": pid,
            "url": _abs_url(request, f"/files/photos/{fname}"),
            "created_at": ts,
        }


@app.get("/users/{username}/trails")
def user_trails(username: str, limit: int = Query(40, ge=1, le=100)):
    with get_db() as conn:
        u = conn.execute(
            "SELECT * FROM users WHERE username = ? COLLATE NOCASE", (username,)
        ).fetchone()
        if not u:
            raise HTTPException(404, "User not found")
        rows = conn.execute(
            """
            SELECT * FROM trails
            WHERE author_id = ? AND visibility = 'public'
            ORDER BY created_at DESC LIMIT ?
            """,
            (u["id"], limit),
        ).fetchall()
        author_obj = user_public(u)
        return {
            "user": author_obj,
            "items": [trail_summary(r, author_obj) for r in rows],
        }


# ─── Reports (moderation) ──────────────────────────────────────────────────

@app.post("/trails/{trail_id}/report")
def report_trail(
    trail_id: str,
    body: ReportBody,
    user: Optional[dict] = Depends(optional_user),
):
    reason = body.reason.lower().strip()
    if reason not in REPORT_REASONS:
        raise HTTPException(400, f"reason must be one of {sorted(REPORT_REASONS)}")
    with get_db() as conn:
        row = conn.execute(
            "SELECT id, visibility FROM trails WHERE id = ?", (trail_id,)
        ).fetchone()
        if not row or row["visibility"] == "hidden":
            raise HTTPException(404, "Trail not found")
        rid = new_id()
        ts = now_ms()
        conn.execute(
            """
            INSERT INTO trail_reports (id, trail_id, user_id, reason, details, status, created_at)
            VALUES (?,?,?,?,?,'open',?)
            """,
            (
                rid,
                trail_id,
                user["id"] if user else None,
                reason,
                (body.details or "")[:2000],
                ts,
            ),
        )
        open_count = conn.execute(
            "SELECT COUNT(*) AS c FROM trail_reports WHERE trail_id = ? AND status = 'open'",
            (trail_id,),
        ).fetchone()["c"]
        # Auto-hide after enough open reports (spam / abuse threshold)
        if open_count >= 5:
            conn.execute(
                "UPDATE trails SET visibility = 'hidden', updated_at = ? WHERE id = ?",
                (ts, trail_id),
            )
        return {"ok": True, "report_id": rid, "open_reports": open_count}


@app.get("/admin/reports")
def admin_list_reports(
    status: str = Query(default="open"),
    limit: int = Query(default=50, ge=1, le=200),
    _: None = Depends(_require_admin),
):
    with get_db() as conn:
        rows = conn.execute(
            """
            SELECT r.*, t.title AS trail_title, t.visibility AS trail_visibility
            FROM trail_reports r
            JOIN trails t ON t.id = r.trail_id
            WHERE r.status = ?
            ORDER BY r.created_at DESC
            LIMIT ?
            """,
            (status, limit),
        ).fetchall()
        return {
            "count": len(rows),
            "items": [
                {
                    "id": r["id"],
                    "trail_id": r["trail_id"],
                    "trail_title": r["trail_title"],
                    "trail_visibility": r["trail_visibility"],
                    "user_id": r["user_id"],
                    "reason": r["reason"],
                    "details": r["details"],
                    "status": r["status"],
                    "created_at": r["created_at"],
                }
                for r in rows
            ],
        }


@app.post("/admin/trails/{trail_id}/visibility")
def admin_set_visibility(
    trail_id: str,
    body: AdminVisibilityBody,
    _: None = Depends(_require_admin),
):
    vis = body.visibility.lower().strip()
    if vis not in VISIBILITIES:
        raise HTTPException(400, f"visibility must be one of {sorted(VISIBILITIES)}")
    with get_db() as conn:
        row = conn.execute("SELECT id FROM trails WHERE id = ?", (trail_id,)).fetchone()
        if not row:
            raise HTTPException(404, "Trail not found")
        conn.execute(
            "UPDATE trails SET visibility = ?, updated_at = ? WHERE id = ?",
            (vis, now_ms(), trail_id),
        )
        if vis == "hidden":
            conn.execute(
                "UPDATE trail_reports SET status = 'resolved' WHERE trail_id = ? AND status = 'open'",
                (trail_id,),
            )
        return {"ok": True, "id": trail_id, "visibility": vis}


@app.delete("/admin/trails/{trail_id}")
def admin_delete_trail(trail_id: str, _: None = Depends(_require_admin)):
    with get_db() as conn:
        row = conn.execute("SELECT * FROM trails WHERE id = ?", (trail_id,)).fetchone()
        if not row:
            raise HTTPException(404, "Trail not found")
        if row["gpx_path"]:
            Path(row["gpx_path"]).unlink(missing_ok=True)
        for ph in conn.execute(
            "SELECT path FROM trail_photos WHERE trail_id = ?", (trail_id,)
        ).fetchall():
            Path(ph["path"]).unlink(missing_ok=True)
        conn.execute("DELETE FROM trails WHERE id = ?", (trail_id,))
        return {"ok": True}


@app.post("/admin/reports/{report_id}/resolve")
def admin_resolve_report(report_id: str, _: None = Depends(_require_admin)):
    with get_db() as conn:
        row = conn.execute(
            "SELECT id FROM trail_reports WHERE id = ?", (report_id,)
        ).fetchone()
        if not row:
            raise HTTPException(404, "Report not found")
        conn.execute(
            "UPDATE trail_reports SET status = 'resolved' WHERE id = ?",
            (report_id,),
        )
        return {"ok": True}


# Avoid 500 noise on missing favicon
@app.get("/favicon.ico")
def favicon():
    return JSONResponse(status_code=204, content=None)
