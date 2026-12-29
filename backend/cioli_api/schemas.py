from datetime import date, datetime
from enum import Enum

from pydantic import BaseModel, model_validator


class Granularity(str, Enum):
    day = "day"
    month = "month"
    year = "year"


class IncentiveStatus(str, Enum):
    no_record = "NO_RECORD"
    pending = "PENDING"
    matched = "MATCHED"
    energy_mismatch = "ENERGY_MISMATCH"
    underpaid = "UNDERPAID"
    overpaid = "OVERPAID"


class IrradianceSource(str, Enum):
    satellite = "SATELLITE"
    climatology = "CLIMATOLOGY"
    mixed = "MIXED"
    mock = "MOCK"


class AnomalyType(str, Enum):
    outage = "OUTAGE"
    underperformance = "UNDERPERFORMANCE"
    section_mismatch = "SECTION_MISMATCH"
    data_gap = "DATA_GAP"


class Severity(str, Enum):
    low = "LOW"
    medium = "MEDIUM"
    high = "HIGH"
    critical = "CRITICAL"


class AnomalyStatus(str, Enum):
    open = "OPEN"
    resolved = "RESOLVED"


class AnomalyFilter(str, Enum):
    open = "open"
    resolved = "resolved"
    all = "all"


class LoginRequest(BaseModel):
    email: str | None = None
    password: str | None = None
    api_token: str | None = None

    @model_validator(mode="after")
    def one_method(self):
        if bool(self.api_token) == bool(self.email and self.password):
            raise ValueError("provide either email and password, or api_token")
        return self


class RefreshRequest(BaseModel):
    refresh_token: str


class TokenResponse(BaseModel):
    access_token: str
    refresh_token: str
    token_type: str = "bearer"
    expires_in: int


class Section(BaseModel):
    id: str
    name: str
    capacity_kwp: float


class Plant(BaseModel):
    id: str
    name: str
    capacity_kwp: float
    sections: list[Section]


class SummaryKpi(BaseModel):
    production_kwh: float
    today_kwh: float | None
    compared_kwh: float
    expected_kwh: float
    performance_ratio: float | None
    missing_days: int
    estimated_incentive_eur: float | None
    incentive_status: IncentiveStatus


class SeriesPoint(BaseModel):
    period: str
    production_kwh: float | None
    compared_kwh: float
    expected_kwh: float
    partial: bool


class Summary(BaseModel):
    plant_id: str
    section_id: str | None
    from_date: date
    to_date: date
    granularity: Granularity
    irradiance_source: IrradianceSource
    generated_at: datetime
    kpi: SummaryKpi
    series: list[SeriesPoint]


class ReconciliationMonth(BaseModel):
    period: str
    measured_kwh: float | None
    compared_kwh: float
    expected_kwh: float
    gse_kwh: float | None
    tariff_eur_kwh: float | None
    due_eur: float | None
    paid_eur: float | None
    paid_on: date | None
    status: IncentiveStatus


class Reconciliation(BaseModel):
    plant_id: str
    year: int
    generated_at: datetime
    months: list[ReconciliationMonth]


class Anomaly(BaseModel):
    id: str
    section_id: str | None
    type: AnomalyType
    severity: Severity
    status: AnomalyStatus
    start_date: date
    end_date: date
    title: str
    description: str
    measured_kwh: float | None
    expected_kwh: float | None
    lost_kwh: float | None


class AnomalyList(BaseModel):
    plant_id: str
    generated_at: datetime
    items: list[Anomaly]


class ErrorResponse(BaseModel):
    detail: str
