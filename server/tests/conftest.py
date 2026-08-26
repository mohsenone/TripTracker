"""Pytest configuration and fixtures for PeaksTracker Community API tests."""
import os
import sys
import tempfile
from pathlib import Path

import pytest
from httpx import AsyncClient, ASGITransport

# Ensure server/ is on sys.path so `from app...` works when pytest runs from tests/
sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

# Set test environment before importing app
os.environ["PEAKS_DATA_DIR"] = tempfile.mkdtemp(prefix="peaks_test_")
os.environ["PEAKS_JWT_SECRET"] = "test-secret-key-for-testing-only"
os.environ["PEAKS_ADMIN_TOKEN"] = "test-admin-token"
os.environ["PEAKS_PORT"] = "0"  # Not used in test client


@pytest.fixture(scope="session")
def event_loop():
    """Create an instance of the default event loop for the session."""
    import asyncio
    policy = asyncio.get_event_loop_policy()
    loop = policy.new_event_loop()
    yield loop
    loop.close()


@pytest.fixture(scope="function")
async def test_data_dir():
    """Return the test data directory path."""
    return Path(os.environ["PEAKS_DATA_DIR"])


@pytest.fixture(scope="function")
async def db_conn():
    """Provide a fresh database connection for each test."""
    from app.db import get_db, init_db
    with get_db() as conn:
        init_db(conn)
        yield conn


@pytest.fixture(scope="function")
async def client():
    """Async HTTP client for testing the FastAPI app."""
    from app.main import app
    transport = ASGITransport(app=app)
    async with AsyncClient(transport=transport, base_url="http://test") as ac:
        yield ac


@pytest.fixture(scope="function")
async def make_auth_headers(client):
    """Factory to create auth headers for a given user."""
    async def _make(username: str = "testuser", password: str = "testpass123"):
        # Try to register (ignore if already exists)
        resp = await client.post("/auth/register", json={"username": username, "password": password, "display_name": username})
        if resp.status_code not in (200, 409):
            # Unexpected error
            resp.raise_for_status()
        # Now login
        resp = await client.post("/auth/login", json={"username": username, "password": password})
        assert resp.status_code == 200, f"Login failed: {resp.status_code} {resp.text}"
        token = resp.json()["token"]
        return {"Authorization": f"Bearer {token}"}
    return _make


@pytest.fixture(scope="function")
def admin_headers():
    """Headers for admin endpoints."""
    return {"X-Admin-Token": os.environ["PEAKS_ADMIN_TOKEN"]}


@pytest.fixture(autouse=True)
async def _reset_db():
    """Ensure schema exists and clear all tables before each test."""
    from app.db import get_db, init_db
    from app.ratelimit import reset_all_limiters
    # Reset rate limiters so tests don't interfere with each other
    reset_all_limiters()
    with get_db() as conn:
        # The ASGI test transport does not run FastAPI startup events, so the
        # schema must be created here or every query fails with "no such table".
        init_db(conn)
        cursor = conn.cursor()
        # Delete from all tables in reverse order of foreign keys (if any)
        # We know the tables: users, trails, trail_likes, trail_comments, trail_photos, trail_reports
        for table in [
            "trail_reports",
            "trail_photos",
            "trail_comments",
            "trail_likes",
            "trails",
            "users",
        ]:
            cursor.execute(f"DELETE FROM {table}")
        conn.commit()