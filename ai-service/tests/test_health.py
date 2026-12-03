import pytest
from httpx import ASGITransport, AsyncClient

from app.config import get_settings
from app.main import app
from app.services.providers import build_provider


async def test_ai_health_endpoint():
    transport = ASGITransport(app=app)
    async with AsyncClient(transport=transport, base_url="http://test") as ac:
        response = await ac.get("/api/v1/ai/health")
    assert response.status_code == 200
    data = response.json()
    assert data["status"] == "UP"
    assert data["service"] == "tournado-ai-service"
    assert data["provider"] == "mock"


async def test_ai_health_defaults_to_real_groq_provider(monkeypatch):
    monkeypatch.delenv("AI_PROVIDER", raising=False)
    transport = ASGITransport(app=app)
    async with AsyncClient(transport=transport, base_url="http://test") as ac:
        response = await ac.get("/api/v1/ai/health")
    assert response.json()["provider"] == "groq"


def test_unknown_provider_is_rejected_instead_of_falling_back_to_mock(monkeypatch):
    monkeypatch.setenv("AI_PROVIDER", "gorq")
    with pytest.raises(ValueError, match="Unsupported AI_PROVIDER 'gorq'"):
        build_provider(get_settings())


async def test_ai_health_reports_unconfigured_groq(monkeypatch):
    monkeypatch.setenv("AI_PROVIDER", "groq")
    transport = ASGITransport(app=app)
    async with AsyncClient(transport=transport, base_url="http://test") as ac:
        response = await ac.get("/api/v1/ai/health")
    assert response.json()["providerConfigured"] is False
