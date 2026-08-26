"""Tests for rate limiting."""
import pytest
from httpx import AsyncClient, ASGITransport


@pytest.fixture
async def client():
    """Async test client for the FastAPI app."""
    from app.main import app
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as ac:
        yield ac


@pytest.mark.asyncio
async def test_register_rate_limit_user_ip(client):
    """Test rate limit per username+IP (10/min)."""
    for i in range(10):
        resp = await client.post("/auth/register", json={
            "username": f"ratelimituser",
            "password": "pass1234",
            "display_name": "Test"
        })
        assert resp.status_code in (200, 409), f"Request {i+1} failed: {resp.status_code} {resp.text}"

    # 11th request should be rate limited
    resp = await client.post("/auth/register", json={
        "username": "ratelimituser",
        "password": "pass1234",
        "display_name": "Test"
    })
    assert resp.status_code == 429, f"Expected 429, got {resp.status_code}: {resp.text}"
    assert "Too many" in resp.json().get("detail", "")


@pytest.mark.asyncio
async def test_login_rate_limit_user_ip(client):
    """Test login rate limit per username+IP (10/min)."""
    # First register a user (this counts as 1 towards the limit)
    await client.post("/auth/register", json={
        "username": "loginuser",
        "password": "pass1234",
        "display_name": "Test"
    })

    # 9 more login attempts (1 register + 9 login = 10 total)
    for i in range(9):
        resp = await client.post("/auth/login", json={
            "username": "loginuser",
            "password": "pass1234"
        })
        assert resp.status_code == 200, f"Request {i+1} failed: {resp.status_code} {resp.text}"

    # 10th login (11th total) should be rate limited
    resp = await client.post("/auth/login", json={
        "username": "loginuser",
        "password": "pass1234"
    })
    assert resp.status_code == 429, f"Expected 429, got {resp.status_code}: {resp.text}"
    assert "Too many" in resp.json().get("detail", "")


@pytest.mark.asyncio
async def test_register_rate_limit_ip(client):
    """Test rate limit per IP (50/min)."""
    # Register 50 different users from same IP
    for i in range(50):
        resp = await client.post("/auth/register", json={
            "username": f"ipuser{i}",
            "password": "pass1234",
            "display_name": "Test"
        })
        assert resp.status_code in (200, 409), f"Request {i+1} failed: {resp.status_code} {resp.text}"

    # 51st request should be rate limited
    resp = await client.post("/auth/register", json={
        "username": "ipuser51",
        "password": "pass1234",
        "display_name": "Test"
    })
    assert resp.status_code == 429, f"Expected 429, got {resp.status_code}: {resp.text}"
    assert "Too many" in resp.json().get("detail", "")


@pytest.mark.asyncio
async def test_create_trail_rate_limit(client):
    """Test trail creation rate limit per user (20/min)."""
    # Register and login
    await client.post("/auth/register", json={
        "username": "trailuser",
        "password": "pass1234",
        "display_name": "Test"
    })
    resp = await client.post("/auth/login", json={
        "username": "trailuser",
        "password": "pass1234"
    })
    token = resp.json()["token"]
    headers = {"Authorization": f"Bearer {token}"}

    gpx = b"""<?xml version="1.0"?>
<gpx version="1.1" creator="test">
  <trk><name>Test</name><trkseg>
    <trkpt lat="35.7219" lon="51.3347"><ele>1200</ele></trkpt>
    <trkpt lat="35.7220" lon="51.3348"><ele>1210</ele></trkpt>
  </trkseg></trk>
</gpx>"""

    for i in range(20):
        files = {"gpx": (f"trail{i}.gpx", gpx, "application/gpx+xml")}
        data = {"title": f"Trail {i}", "activity": "hiking", "difficulty": "easy", "visibility": "public"}
        resp = await client.post("/trails", headers=headers, files=files, data=data)
        assert resp.status_code == 200, f"Request {i+1} failed: {resp.status_code} {resp.text}"

    # 21st request should be rate limited
    files = {"gpx": ("trail21.gpx", gpx, "application/gpx+xml")}
    data = {"title": "Trail 21", "activity": "hiking", "difficulty": "easy", "visibility": "public"}
    resp = await client.post("/trails", headers=headers, files=files, data=data)
    assert resp.status_code == 429, f"Expected 429, got {resp.status_code}: {resp.text}"
    assert "Too many" in resp.json().get("detail", "")