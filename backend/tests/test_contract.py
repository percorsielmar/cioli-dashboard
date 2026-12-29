from datetime import date

import pytest
import yaml
from fastapi.testclient import TestClient
from openapi_spec_validator import validate

from cioli_api.config import DEMO_API_TOKEN, DEMO_EMAIL, DEMO_PASSWORD, Settings
from cioli_api.export_openapi import TARGET, render
from cioli_api.main import PREFIX, create_app

TODAY = date(2026, 12, 29)


@pytest.fixture(scope="module")
def client():
    return TestClient(create_app(Settings(today=TODAY)), base_url="http://test")


@pytest.fixture(scope="module")
def auth(client):
    body = {"email": DEMO_EMAIL, "password": DEMO_PASSWORD}
    token = client.post(f"{PREFIX}/auth/login", json=body).json()["access_token"]
    return {"Authorization": f"Bearer {token}"}


def get(client, auth, path, code=200, **params):
    response = client.get(PREFIX + path, headers=auth, params=params)
    assert response.status_code == code, response.text
    return response.json()


def test_published_spec_is_valid_and_current():
    assert TARGET.read_text(encoding="utf-8") == render()
    validate(yaml.safe_load(render()))


def test_login_methods_and_rejections(client):
    url = f"{PREFIX}/auth/login"
    assert client.post(url, json={"api_token": DEMO_API_TOKEN}).status_code == 200
    assert client.post(url, json={"email": DEMO_EMAIL, "password": "no"}).status_code == 401
    assert client.post(url, json={"email": "x@y.z", "password": DEMO_PASSWORD}).status_code == 401
    assert client.post(url, json={"api_token": "no"}).status_code == 401
    assert client.post(url, json={}).status_code == 422


def test_refresh_accepts_only_refresh_tokens(client):
    tokens = client.post(f"{PREFIX}/auth/login", json={"api_token": DEMO_API_TOKEN}).json()
    url = f"{PREFIX}/auth/refresh"
    assert client.post(url, json={"refresh_token": tokens["refresh_token"]}).status_code == 200
    assert client.post(url, json={"refresh_token": tokens["access_token"]}).status_code == 401
    bad = {"Authorization": f"Bearer {tokens['refresh_token']}"}
    assert client.get(f"{PREFIX}/plants", headers=bad).status_code == 401


def test_expired_access_token_is_rejected():
    client = TestClient(create_app(Settings(today=TODAY, access_ttl_seconds=-1)))
    tokens = client.post(f"{PREFIX}/auth/login", json={"api_token": DEMO_API_TOKEN}).json()
    headers = {"Authorization": f"Bearer {tokens['access_token']}"}
    assert client.get(f"{PREFIX}/plants", headers=headers).status_code == 401


@pytest.mark.parametrize(
    "path",
    [
        "/plants",
        "/plants/cioli1917/summary?from=2026-01-01&to=2026-01-31",
        "/plants/cioli1917/reconciliation?year=2026",
        "/plants/cioli1917/anomalies",
    ],
)
def test_data_requires_authentication(client, path):
    assert client.get(PREFIX + path).status_code == 401


@pytest.mark.parametrize("granularity,count", [("day", 59), ("month", 2), ("year", 1)])
def test_summary_series_adds_up(client, auth, granularity, count):
    data = get(
        client, auth, "/plants/cioli1917/summary",
        **{"from": "2026-01-01", "to": "2026-02-28", "granularity": granularity},
    )
    assert len(data["series"]) == count
    total = sum(p["production_kwh"] for p in data["series"])
    assert total == pytest.approx(data["kpi"]["production_kwh"], abs=0.5)
    assert 0.7 < data["kpi"]["performance_ratio"] < 0.9


def test_today_is_reported_but_not_compared(client, auth):
    data = get(client, auth, "/plants/cioli1917/summary", **{"from": "2026-12-29", "to": "2026-12-31"})
    assert data["to_date"] == "2026-12-29"
    assert data["kpi"]["today_kwh"] > 0
    assert data["kpi"]["compared_kwh"] == data["kpi"]["expected_kwh"] == 0
    assert data["kpi"]["performance_ratio"] is None
    assert data["series"][0]["partial"] is True


def test_days_before_installation_are_not_missing(client, auth):
    period = {"from": "2023-12-01", "to": "2024-01-10"}
    data = get(client, auth, "/plants/cioli1917/summary", **period)
    assert data["kpi"]["missing_days"] == 0


def test_section_is_part_of_plant(client, auth):
    period = {"from": "2026-05-01", "to": "2026-05-31"}
    plant = get(client, auth, "/plants/cioli1917/summary", **period)
    parts = [
        get(client, auth, "/plants/cioli1917/summary", section=s, **period)
        for s in ("inv-1", "inv-2", "inv-3")
    ]
    assert sum(p["kpi"]["production_kwh"] for p in parts) == pytest.approx(
        plant["kpi"]["production_kwh"], abs=5
    )


def test_invalid_requests(client, auth):
    path = "/plants/cioli1917/summary"
    get(client, auth, path, 422, **{"from": "2026-02-01", "to": "2026-01-01"})
    get(client, auth, path, 422, **{"from": "2027-02-01", "to": "2027-03-01"})
    get(client, auth, path, 404, section="nope", **{"from": "2026-01-01", "to": "2026-01-02"})
    get(client, auth, "/plants/nope/anomalies", 404)


def test_reconciliation_covers_every_status(client, auth):
    months = get(client, auth, "/plants/cioli1917/reconciliation", year=2026)["months"]
    assert len(months) == 12
    assert {m["status"] for m in months} == {
        "NO_RECORD", "PENDING", "MATCHED", "ENERGY_MISMATCH", "UNDERPAID", "OVERPAID",
    }
    assert get(client, auth, "/plants/cioli1917/reconciliation", year=2030)["months"] == []


def test_anomaly_types_and_filter(client, auth):
    path = "/plants/cioli1917/anomalies"
    every = get(client, auth, path)["items"]
    opened = get(client, auth, path, status="open")["items"]
    resolved = get(client, auth, path, status="resolved")["items"]
    assert {a["type"] for a in every} == {
        "OUTAGE", "UNDERPERFORMANCE", "SECTION_MISMATCH", "DATA_GAP",
    }
    assert opened and all(a["status"] == "OPEN" for a in opened)
    assert len(opened) + len(resolved) == len(every)
    outage = next(a for a in every if a["type"] == "OUTAGE")
    assert (outage["start_date"], outage["end_date"]) == ("2026-12-07", "2026-12-09")
    assert outage["severity"] == "CRITICAL"
