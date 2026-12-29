from datetime import date
from decimal import Decimal

import httpx
import pytest

from cioli_api.config import CONFIG_DIR, Settings, load_plants
from cioli_api.incentives import IncentiveRecord, classify, load_incentives
from cioli_api.schemas import IncentiveStatus, IrradianceSource
from cioli_api.sources import LiveSource, UpstreamError

TODAY = date(2026, 12, 29)
PLANT = load_plants(CONFIG_DIR / "plants.live.json")["cioli1917"]


def source(handler):
    client = httpx.Client(transport=httpx.MockTransport(handler))
    return LiveSource("http://upstream", 1, lambda: TODAY, client)


def month(days):
    return httpx.Response(200, json={"days": [{"date": d, "yield": y} for d, y in days]})


def test_missing_day_is_none_and_zero_day_is_zero():
    live = source(lambda _: month([("2026-11-01", 100), ("2026-11-02", 0)]))
    result = live.production(PLANT, None, date(2026, 11, 1), date(2026, 11, 3))
    assert list(result.values()) == [100, 0, None]


def test_section_has_no_data_before_it_was_connected():
    live = source(lambda _: month([("2026-12-16", 0), ("2026-12-17", 140.2)]))
    result = live.production(PLANT, "ES2090009406", date(2026, 12, 16), date(2026, 12, 17))
    assert list(result.values()) == [None, 140.2]


def test_month_is_cached():
    calls = []

    def handler(request):
        calls.append(request)
        return month([("2026-11-01", 1)])

    live = source(handler)
    for _ in range(2):
        live.production(PLANT, None, date(2026, 11, 1), date(2026, 11, 2))
    assert len(calls) == 1


@pytest.mark.parametrize(
    "response", [httpx.Response(200, text="<html>"), httpx.Response(500), httpx.Response(200, json=[])]
)
def test_bad_upstream_is_an_error_not_zero(response):
    with pytest.raises(UpstreamError):
        source(lambda _: response).production(PLANT, None, date(2026, 11, 1), date(2026, 11, 2))


def test_irradiation_falls_back_per_day():
    values = {"20261201": 1.3, "20261202": -999.0}
    body = {"properties": {"parameter": {"ALLSKY_SFC_SW_DWN": values}}}
    live = source(lambda _: httpx.Response(200, json=body))
    sun, kind = live.irradiation(PLANT, date(2026, 12, 1), date(2026, 12, 2))
    assert list(sun.values()) == [1.3, PLANT.monthly_irradiation[11]]
    assert kind == IrradianceSource.mixed


def test_irradiation_survives_provider_outage():
    live = source(lambda _: httpx.Response(503))
    sun, kind = live.irradiation(PLANT, date(2026, 12, 1), date(2026, 12, 1))
    assert list(sun.values()) == [PLANT.monthly_irradiation[11]]
    assert kind == IrradianceSource.climatology


@pytest.mark.parametrize(
    "gse,paid,expected",
    [
        ("1000", "100.00", "MATCHED"),
        ("1000", "99.00", "MATCHED"),
        ("1000", "98.99", "UNDERPAID"),
        ("1000", "101.01", "OVERPAID"),
        ("1000", None, "PENDING"),
        ("979", "97.90", "ENERGY_MISMATCH"),
        ("980", "98.00", "MATCHED"),
    ],
)
def test_classification_boundaries(gse, paid, expected):
    record = IncentiveRecord(Decimal(gse), Decimal("0.1"), Decimal(paid) if paid else None, None)
    assert classify(1000.0, record).value == expected


def test_no_record():
    assert classify(1000.0, None) == IncentiveStatus.no_record


def test_example_incentives_file_loads():
    records = load_incentives(CONFIG_DIR / "incentives.example.csv")
    assert records[("cioli1917", "2026-01")].due_eur == Decimal("1296.29")


def test_live_mode_refuses_to_start_without_secrets():
    with pytest.raises(RuntimeError, match="JWT_SECRET"):
        Settings.from_env({"API_MODE": "live"})
