import json
import os
from dataclasses import dataclass, field
from datetime import date
from pathlib import Path

CONFIG_DIR = Path(__file__).resolve().parent.parent / "config"

DEMO_EMAIL = "demo@cioli1917.test"
DEMO_PASSWORD = "demo-password"
DEMO_API_TOKEN = "demo-api-token"


@dataclass(frozen=True)
class SectionConfig:
    id: str
    name: str
    capacity_kwp: float
    since: date


@dataclass(frozen=True)
class PlantConfig:
    id: str
    name: str
    capacity_kwp: float
    latitude: float
    longitude: float
    target_performance_ratio: float
    monthly_irradiation: tuple[float, ...]
    since: date
    sections: tuple[SectionConfig, ...]
    partial_telemetry_days: frozenset[date]

    def section(self, section_id: str) -> SectionConfig | None:
        return next((s for s in self.sections if s.id == section_id), None)


def load_plants(path: Path) -> dict[str, PlantConfig]:
    plants = {}
    for raw in json.loads(path.read_text(encoding="utf-8")):
        plants[raw["id"]] = PlantConfig(
            id=raw["id"],
            name=raw["name"],
            capacity_kwp=raw["capacity_kwp"],
            latitude=raw["latitude"],
            longitude=raw["longitude"],
            target_performance_ratio=raw["target_performance_ratio"],
            monthly_irradiation=tuple(raw["monthly_irradiation_kwh_m2_day"]),
            since=date.fromisoformat(raw["since"]),
            sections=tuple(
                SectionConfig(s["id"], s["name"], s["capacity_kwp"], date.fromisoformat(s["since"]))
                for s in raw["sections"]
            ),
            partial_telemetry_days=frozenset(
                date.fromisoformat(d) for d in raw.get("partial_telemetry_days", [])
            ),
        )
        if len(plants[raw["id"]].monthly_irradiation) != 12:
            raise ValueError(f"{raw['id']}: monthly_irradiation_kwh_m2_day needs 12 values")
    return plants


@dataclass(frozen=True)
class Settings:
    mode: str = "mock"
    jwt_secret: str = field(default="mock-only-secret-not-for-production-use", repr=False)
    access_ttl_seconds: int = 900
    refresh_ttl_seconds: int = 30 * 86400
    auth_email: str = DEMO_EMAIL
    auth_password_hash: str = field(default="", repr=False)
    auth_api_token_hash: str = field(default="", repr=False)
    plants_file: Path = CONFIG_DIR / "plants.mock.json"
    incentives_file: Path | None = None
    upstream_url: str = "http://127.0.0.1:3100"
    upstream_timeout_seconds: float = 20.0
    anomaly_lookback_days: int = 365
    today: date | None = None

    @staticmethod
    def from_env(env=os.environ) -> "Settings":
        mode = env.get("API_MODE", "mock")
        if mode not in ("mock", "live"):
            raise RuntimeError("API_MODE must be mock or live")
        common = dict(
            mode=mode,
            access_ttl_seconds=int(env.get("ACCESS_TTL_SECONDS", "900")),
            refresh_ttl_seconds=int(env.get("REFRESH_TTL_SECONDS", str(30 * 86400))),
            anomaly_lookback_days=int(env.get("ANOMALY_LOOKBACK_DAYS", "365")),
        )
        if mode == "mock":
            today = env.get("MOCK_TODAY")
            return Settings(**common, today=date.fromisoformat(today) if today else None)

        required = ("JWT_SECRET", "AUTH_EMAIL", "AUTH_PASSWORD_HASH")
        missing = [k for k in required if not env.get(k)]
        if missing:
            raise RuntimeError(f"missing required variables in live mode: {', '.join(missing)}")
        if len(env["JWT_SECRET"]) < 32:
            raise RuntimeError("JWT_SECRET must be at least 32 characters")
        incentives = env.get("INCENTIVES_FILE")
        return Settings(
            **common,
            jwt_secret=env["JWT_SECRET"],
            auth_email=env["AUTH_EMAIL"],
            auth_password_hash=env["AUTH_PASSWORD_HASH"],
            auth_api_token_hash=env.get("AUTH_API_TOKEN_HASH", ""),
            plants_file=Path(env.get("PLANTS_FILE", CONFIG_DIR / "plants.live.json")),
            incentives_file=Path(incentives) if incentives else None,
            upstream_url=env.get("UPSTREAM_URL", "http://127.0.0.1:3100"),
            upstream_timeout_seconds=float(env.get("UPSTREAM_TIMEOUT_SECONDS", "20")),
        )
