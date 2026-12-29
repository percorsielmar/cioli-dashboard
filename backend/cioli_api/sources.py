import logging
import random
import threading
import time
from concurrent.futures import ThreadPoolExecutor
from datetime import date, timedelta
from typing import Protocol

import httpx

from .config import PlantConfig
from .schemas import IrradianceSource

log = logging.getLogger(__name__)


class UpstreamError(Exception):
    pass


def days_between(start: date, end: date) -> list[date]:
    return [start + timedelta(days=i) for i in range((end - start).days + 1)]


def months_between(start: date, end: date) -> list[tuple[int, int]]:
    first, last = start.year * 12 + start.month - 1, end.year * 12 + end.month - 1
    return [(i // 12, i % 12 + 1) for i in range(first, last + 1)]


class DataSource(Protocol):
    def production(
        self, plant: PlantConfig, section_id: str | None, start: date, end: date
    ) -> dict[date, float | None]:
        """Daily kWh. None means no telemetry, which is not the same as zero production."""

    def irradiation(
        self, plant: PlantConfig, start: date, end: date
    ) -> tuple[dict[date, float], IrradianceSource]:
        """Daily kWh/m2."""


class MockSource:
    """Deterministic synthetic data with one example of each anomaly, relative to today."""

    def __init__(self, today):
        self.today = today

    def irradiation(self, plant, start, end):
        return {d: self._irradiation(plant, d) for d in days_between(start, end)}, IrradianceSource.mock

    def production(self, plant, section_id, start, end):
        sections = [s for s in plant.sections if section_id in (None, s.id)]
        result = {}
        for d in days_between(start, end):
            values = [self._section(plant, s, d) for s in sections]
            result[d] = None if None in values else round(sum(values), 1)
        return result

    def _irradiation(self, plant, d):
        weather = random.Random(f"{plant.id}{d}").uniform(0.6, 1.25)
        return round(plant.monthly_irradiation[d.month - 1] * weather, 3)

    def _section(self, plant, section, d):
        age = (self.today() - d).days
        if age < 0 or d < section.since or 60 <= age <= 61:
            return None
        if 20 <= age <= 22:
            return 0.0
        noise = random.Random(f"{plant.id}{section.id}{d}").uniform(0.94, 1.03)
        value = self._irradiation(plant, d) * section.capacity_kwp
        value *= plant.target_performance_ratio * noise
        if age == 0:
            value *= 0.4
        if section.id == plant.sections[-1].id and age <= 6:
            value *= 0.55
        if 100 <= age <= 112:
            value *= 0.5
        return value


class _TtlCache:
    def __init__(self):
        self._items = {}
        self._lock = threading.Lock()

    def get(self, key):
        with self._lock:
            expires, value = self._items.get(key, (0, None))
        return value if time.monotonic() < expires else None

    def put(self, key, value, ttl):
        with self._lock:
            self._items[key] = (time.monotonic() + ttl, value)


class LiveSource:
    """Reads the existing Cioli1917 dashboard and NASA POWER satellite irradiation."""

    NASA_URL = "https://power.larc.nasa.gov/api/temporal/daily/point"

    def __init__(self, upstream_url, timeout, today, client: httpx.Client | None = None):
        self.upstream_url = upstream_url.rstrip("/")
        self.today = today
        self.client = client or httpx.Client(timeout=timeout)
        self.cache = _TtlCache()

    def production(self, plant, section_id, start, end):
        section = plant.section(section_id) if section_id else None
        since = section.since if section else plant.since
        result = {d: None for d in days_between(start, end)}
        first = max(start, since)
        last = min(end, self.today())
        if first > last:
            return result
        with ThreadPoolExecutor(max_workers=4) as pool:
            months = pool.map(
                lambda ym: self._month(ym[0], ym[1], section_id), months_between(first, last)
            )
            for month in months:
                for d, value in month.items():
                    if first <= d <= last:
                        result[d] = value
        return result

    def _month(self, year, month, section_id):
        key = ("month", year, month, section_id)
        cached = self.cache.get(key)
        if cached is not None:
            return cached
        params = {"year": year, "month": month}
        if section_id:
            params["inverter"] = section_id
        try:
            response = self.client.get(f"{self.upstream_url}/api/history/month", params=params)
            response.raise_for_status()
            values = {
                date.fromisoformat(d["date"]): float(d["yield"] or 0) for d in response.json()["days"]
            }
        except (httpx.HTTPError, ValueError, KeyError, TypeError) as error:
            raise UpstreamError(f"dashboard history unavailable: {type(error).__name__}") from error
        today = self.today()
        recent = (today.year * 12 + today.month) - (year * 12 + month) <= 1
        self.cache.put(key, values, 300 if recent else 6 * 3600)
        return values

    def irradiation(self, plant, start, end):
        satellite = {}
        for year in range(start.year, end.year + 1):
            satellite.update(self._satellite_year(plant, year))
        result, hits = {}, 0
        days = days_between(start, end)
        for d in days:
            if d in satellite:
                hits += 1
            result[d] = satellite.get(d, plant.monthly_irradiation[d.month - 1])
        if hits == len(days):
            return result, IrradianceSource.satellite
        return result, IrradianceSource.mixed if hits else IrradianceSource.climatology

    def _satellite_year(self, plant, year):
        key = ("sun", plant.id, year)
        cached = self.cache.get(key)
        if cached is not None:
            return cached
        end = min(date(year, 12, 31), self.today() - timedelta(days=1))
        if end < date(year, 1, 1):
            return {}
        try:
            response = self.client.get(
                self.NASA_URL,
                params={
                    "parameters": "ALLSKY_SFC_SW_DWN",
                    "community": "RE",
                    "latitude": plant.latitude,
                    "longitude": plant.longitude,
                    "start": f"{year}0101",
                    "end": end.strftime("%Y%m%d"),
                    "format": "JSON",
                },
            )
            response.raise_for_status()
            raw = response.json()["properties"]["parameter"]["ALLSKY_SFC_SW_DWN"]
            values = {
                date(int(k[:4]), int(k[4:6]), int(k[6:])): v for k, v in raw.items() if v >= 0
            }
        except (httpx.HTTPError, ValueError, KeyError, TypeError) as error:
            log.warning("NASA POWER unavailable, using climatology: %s", type(error).__name__)
            self.cache.put(key, {}, 600)
            return {}
        self.cache.put(key, values, 6 * 3600)
        return values
