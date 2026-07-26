"""Tests for authentication endpoints."""
import pytest
from httpx import AsyncClient

@pytest.mark.asyncio
async def test_register_login_me(client, make_auth_headers):
    username = "newuser"
    password = "newpass123"
    resp = await client.post("/auth/register", json={
        "username": username,
        "password": password,
        "display_name": "New User"
    })
    assert resp.status_code == 200
    data = resp.json()
    assert "token" in data
    assert data["user"]["username"] == username

    # Login
    resp = await client.post("/auth/login", json={"username": username, "password": password})
    assert resp.status_code == 200
    token = resp.json()["token"]

    # /auth/me
    resp = await client.get("/auth/me", headers={"Authorization": f"Bearer {token}"})
    assert resp.status_code == 200
    assert resp.json()["username"] == username

@pytest.mark.asyncio
async def test_login_wrong_password(client, make_auth_headers):
    await client.post("/auth/register", json={"username": "u1", "password": "p1"})
    resp = await client.post("/auth/login", json={"username": "u1", "password": "wrong"})
    assert resp.status_code == 401

@pytest.mark.asyncio
async def test_duplicate_username(client, make_auth_headers):
    await client.post("/auth/register", json={"username": "dup", "password": "password123"})
    resp = await client.post("/auth/register", json={"username": "dup", "password": "password456"})
    assert resp.status_code == 409