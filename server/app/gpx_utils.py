"""Minimal GPX parser for trail stats (no external deps)."""
from __future__ import annotations

import math
import re
import xml.etree.ElementTree as ET
from dataclasses import dataclass, field
from typing import Optional


@dataclass
class TrackPoint:
    lat: float
    lon: float
    ele: Optional[float] = None
    time_ms: Optional[int] = None


@dataclass
class ParsedGpx:
    name: str = "Trail"
    points: list[TrackPoint] = field(default_factory=list)
    distance_m: float = 0.0
    elev_gain_m: float = 0.0
    elev_loss_m: float = 0.0
    start_lat: Optional[float] = None
    start_lon: Optional[float] = None
    end_lat: Optional[float] = None
    end_lon: Optional[float] = None
    min_lat: Optional[float] = None
    max_lat: Optional[float] = None
    min_lon: Optional[float] = None
    max_lon: Optional[float] = None
    duration_ms: Optional[int] = None


def haversine_m(lat1: float, lon1: float, lat2: float, lon2: float) -> float:
    r = 6_371_000.0
    p1, p2 = math.radians(lat1), math.radians(lat2)
    dphi = math.radians(lat2 - lat1)
    dl = math.radians(lon2 - lon1)
    a = math.sin(dphi / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(dl / 2) ** 2
    return 2 * r * math.asin(min(1.0, math.sqrt(a)))


def _local(tag: str) -> str:
    if "}" in tag:
        return tag.rsplit("}", 1)[-1]
    return tag


# Cap parsed points to bound CPU/memory on the 8MB max upload.
MAX_POINTS = 200_000


def _coord(lat, lon):
    """Validated (lat, lon) tuple, or None if missing / non-finite / out of range."""
    try:
        latf = float(lat)
        lonf = float(lon)
    except (ValueError, TypeError):
        return None
    if not (math.isfinite(latf) and math.isfinite(lonf)):
        return None
    if not (-90.0 <= latf <= 90.0 and -180.0 <= lonf <= 180.0):
        return None
    return latf, lonf


def _parse_iso_ms(s: Optional[str]) -> Optional[int]:
    if not s:
        return None
    s = s.strip()
    # 2024-01-01T12:00:00Z or with fractional / offset
    m = re.match(
        r"(\d{4})-(\d{2})-(\d{2})[T ](\d{2}):(\d{2}):(\d{2})",
        s,
    )
    if not m:
        return None
    try:
        import calendar
        from datetime import datetime, timezone

        dt = datetime(
            int(m.group(1)),
            int(m.group(2)),
            int(m.group(3)),
            int(m.group(4)),
            int(m.group(5)),
            int(m.group(6)),
            tzinfo=timezone.utc,
        )
        return int(calendar.timegm(dt.timetuple()) * 1000)
    except Exception:
        return None


def parse_gpx(content: str | bytes) -> ParsedGpx:
    if isinstance(content, bytes):
        content = content.decode("utf-8", errors="replace")
    # Strip DOCTYPE to reduce XXE surface with default ElementTree
    content = re.sub(r"<!DOCTYPE[^>]*>", "", content, flags=re.I)

    root = ET.fromstring(content)
    out = ParsedGpx()

    # name from metadata or first trk/rte
    for el in root.iter():
        if _local(el.tag) == "name" and el.text and el.text.strip():
            out.name = el.text.strip()[:200]
            break

    points: list[TrackPoint] = []
    for el in root.iter():
        tag = _local(el.tag)
        if tag not in ("trkpt", "rtept", "wpt"):
            continue
        try:
            lat = float(el.attrib["lat"])
            lon = float(el.attrib["lon"])
        except (KeyError, ValueError):
            continue
        c = _coord(el.attrib.get("lat"), el.attrib.get("lon"))
        if c is None:
            continue
        lat, lon = c
        ele = None
        tms = None
        for child in el:
            ct = _local(child.tag)
            if ct == "ele" and child.text:
                try:
                    ele = float(child.text)
                except ValueError:
                    pass
            elif ct == "time":
                tms = _parse_iso_ms(child.text)
        # Skip pure waypoints if we already have track points (wpt often POIs)
        if tag == "wpt" and points:
            continue
        if len(points) >= MAX_POINTS:
            continue
        points.append(TrackPoint(lat=lat, lon=lon, ele=ele, time_ms=tms))

    # Prefer trkpt/rtept only if mixed with many wpts
    trk_only = []
    for el in root.iter():
        if _local(el.tag) in ("trkpt", "rtept"):
            c = _coord(el.attrib.get("lat"), el.attrib.get("lon"))
            if c is None:
                continue
            lat, lon = c
            ele = None
            tms = None
            for child in el:
                ct = _local(child.tag)
                if ct == "ele" and child.text:
                    try:
                        ele = float(child.text)
                    except ValueError:
                        pass
                elif ct == "time":
                    tms = _parse_iso_ms(child.text)
            if len(trk_only) >= MAX_POINTS:
                continue
            trk_only.append(TrackPoint(lat=lat, lon=lon, ele=ele, time_ms=tms))
    if len(trk_only) >= 2:
        points = trk_only

    out.points = points
    if not points:
        return out

    out.start_lat, out.start_lon = points[0].lat, points[0].lon
    out.end_lat, out.end_lon = points[-1].lat, points[-1].lon
    lats = [p.lat for p in points]
    lons = [p.lon for p in points]
    out.min_lat, out.max_lat = min(lats), max(lats)
    out.min_lon, out.max_lon = min(lons), max(lons)

    dist = 0.0
    gain = 0.0
    loss = 0.0
    for i in range(1, len(points)):
        a, b = points[i - 1], points[i]
        dist += haversine_m(a.lat, a.lon, b.lat, b.lon)
        if a.ele is not None and b.ele is not None:
            d = b.ele - a.ele
            if d > 2.0:
                gain += d
            elif d < -2.0:
                loss += -d
    out.distance_m = dist
    out.elev_gain_m = gain
    out.elev_loss_m = loss

    times = [p.time_ms for p in points if p.time_ms is not None]
    if len(times) >= 2:
        out.duration_ms = max(0, max(times) - min(times))

    return out


def points_to_json(points: list[TrackPoint], max_points: int = 2000) -> list[dict]:
    """Downsample for lightweight API geometry."""
    if len(points) <= max_points:
        sel = points
    else:
        step = max(1, len(points) // max_points)
        sel = points[::step]
        if sel[-1] is not points[-1]:
            sel = list(sel) + [points[-1]]
    out = []
    for p in sel:
        d: dict = {"lat": round(p.lat, 6), "lon": round(p.lon, 6)}
        if p.ele is not None:
            d["ele"] = round(p.ele, 1)
        out.append(d)
    return out
