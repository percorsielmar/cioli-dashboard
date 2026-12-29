import calendar
import hashlib
from datetime import date, datetime, timedelta, timezone
from decimal import Decimal
from statistics import median

from .config import PlantConfig, Settings
from .incentives import IncentiveRecord, classify
from .schemas import (
    Anomaly,
    AnomalyFilter,
    AnomalyList,
    AnomalyStatus,
    AnomalyType,
    Granularity,
    IncentiveStatus,
    Reconciliation,
    ReconciliationMonth,
    SeriesPoint,
    Severity,
    Summary,
    SummaryKpi,
)
from .sources import DataSource, days_between

OUTAGE_RATIO = 0.01
UNDERPERFORMANCE_RATIO = 0.70
UNDERPERFORMANCE_WINDOW = 7
SECTION_RATIO = 0.80
SECTION_MIN_DAYS = 2

STATUS_PRIORITY = [
    IncentiveStatus.underpaid,
    IncentiveStatus.energy_mismatch,
    IncentiveStatus.overpaid,
    IncentiveStatus.pending,
    IncentiveStatus.matched,
    IncentiveStatus.no_record,
]


def _now() -> datetime:
    return datetime.now(timezone.utc)


def _runs(days: list[date], max_gap: int = 1) -> list[tuple[date, date]]:
    runs: list[list[date]] = []
    for d in sorted(days):
        if runs and (d - runs[-1][1]).days <= max_gap:
            runs[-1][1] = d
        else:
            runs.append([d, d])
    return [(a, b) for a, b in runs]


class AnalyticsService:
    def __init__(
        self,
        settings: Settings,
        source: DataSource,
        incentives: dict[tuple[str, str], IncentiveRecord],
        today,
    ):
        self.settings = settings
        self.source = source
        self.incentives = incentives
        self.today = today

    def _comparable(self, plant: PlantConfig, d: date, value: float | None) -> bool:
        return value is not None and d < self.today() and d not in plant.partial_telemetry_days

    def summary(
        self,
        plant: PlantConfig,
        section_id: str | None,
        start: date,
        end: date,
        granularity: Granularity,
    ) -> Summary:
        unit = plant.section(section_id) if section_id else plant
        capacity = unit.capacity_kwp
        today = self.today()
        production = self.source.production(plant, section_id, start, end)
        sun, sun_source = self.source.irradiation(plant, start, end)
        key_length = {Granularity.day: 10, Granularity.month: 7, Granularity.year: 4}[granularity]

        buckets: dict[str, list[date]] = {}
        for d in days_between(start, end):
            buckets.setdefault(d.isoformat()[:key_length], []).append(d)

        def compared(days):
            return sum(production[d] for d in days if self._comparable(plant, d, production[d]))

        def sunlight(days):
            return sum(sun[d] for d in days if self._comparable(plant, d, production[d]))

        series = []
        for period, days in buckets.items():
            known = [production[d] for d in days if production[d] is not None]
            series.append(
                SeriesPoint(
                    period=period,
                    production_kwh=round(sum(known), 1) if known else None,
                    compared_kwh=round(compared(days), 1),
                    expected_kwh=round(
                        sunlight(days) * capacity * plant.target_performance_ratio, 1
                    ),
                    partial=days[-1] >= today
                    or any(not self._comparable(plant, d, production[d]) for d in days),
                )
            )

        all_days = list(production)
        reference = sunlight(all_days) * capacity
        incentive, status = self._incentive(plant, section_id, production)
        return Summary(
            plant_id=plant.id,
            section_id=section_id,
            from_date=start,
            to_date=end,
            granularity=granularity,
            irradiance_source=sun_source,
            generated_at=_now(),
            kpi=SummaryKpi(
                production_kwh=round(sum(v for v in production.values() if v is not None), 1),
                today_kwh=production.get(today),
                compared_kwh=round(compared(all_days), 1),
                expected_kwh=round(reference * plant.target_performance_ratio, 1),
                performance_ratio=round(compared(all_days) / reference, 4) if reference else None,
                missing_days=sum(
                    1 for d, v in production.items() if v is None and unit.since <= d < today
                ),
                estimated_incentive_eur=incentive,
                incentive_status=status,
            ),
            series=series,
        )

    def _incentive(self, plant, section_id, production):
        """Production valued at each month's tariff; statuses only exist at plant level."""
        if section_id:
            return None, IncentiveStatus.no_record
        monthly: dict[str, float] = {}
        for d, value in production.items():
            monthly[d.isoformat()[:7]] = monthly.get(d.isoformat()[:7], 0.0) + (value or 0.0)
        total, statuses = Decimal(0), []
        for period, kwh in monthly.items():
            record = self.incentives.get((plant.id, period))
            if record is None:
                continue
            total += Decimal(str(kwh)) * record.tariff_eur_kwh
            year, month = map(int, period.split("-"))
            statuses.append(classify(self._measured(plant, year, month), record))
        if not statuses:
            return None, IncentiveStatus.no_record
        return float(round(total, 2)), min(statuses, key=STATUS_PRIORITY.index)

    def _measured(self, plant, year, month) -> float | None:
        start = date(year, month, 1)
        end = date(year, month, calendar.monthrange(year, month)[1])
        known = [
            v for v in self.source.production(plant, None, start, end).values() if v is not None
        ]
        return round(sum(known), 1) if known else None

    def reconciliation(self, plant: PlantConfig, year: int) -> Reconciliation:
        today = self.today()
        end = min(date(year, 12, 31), today)
        months = []
        if end >= date(year, 1, 1):
            summary = self.summary(plant, None, date(year, 1, 1), end, Granularity.month)
            for point in summary.series:
                record = self.incentives.get((plant.id, point.period))
                months.append(
                    ReconciliationMonth(
                        period=point.period,
                        measured_kwh=point.production_kwh,
                        compared_kwh=point.compared_kwh,
                        expected_kwh=point.expected_kwh,
                        gse_kwh=float(record.gse_kwh) if record else None,
                        tariff_eur_kwh=float(record.tariff_eur_kwh) if record else None,
                        due_eur=float(record.due_eur) if record else None,
                        paid_eur=float(record.paid_eur)
                        if record and record.paid_eur is not None
                        else None,
                        paid_on=record.paid_on if record else None,
                        status=classify(point.production_kwh, record),
                    )
                )
        return Reconciliation(plant_id=plant.id, year=year, generated_at=_now(), months=months)

    def anomalies(self, plant: PlantConfig, status: AnomalyFilter) -> AnomalyList:
        end = self.today() - timedelta(days=1)
        start = max(plant.since, end - timedelta(days=self.settings.anomaly_lookback_days - 1))
        items: list[Anomaly] = []
        if start <= end:
            production = self.source.production(plant, None, start, end)
            sun, _ = self.source.irradiation(plant, start, end)
            items = self._plant_anomalies(plant, production, sun, end)
            items += self._section_anomalies(plant, start, end)
        if status != AnomalyFilter.all:
            items = [i for i in items if i.status.value.lower() == status.value]
        items.sort(key=lambda i: (i.start_date, i.id), reverse=True)
        return AnomalyList(plant_id=plant.id, generated_at=_now(), items=items)

    def _plant_anomalies(self, plant, production, sun, end) -> list[Anomaly]:
        items = []
        factor = plant.capacity_kwp * plant.target_performance_ratio
        expected = {d: sun[d] * factor for d in production}

        for a, b in _runs([d for d, v in production.items() if v is None]):
            items.append(
                self._anomaly(
                    plant, None, AnomalyType.data_gap, Severity.low, a, b, end,
                    "Telemetria mancante",
                    "Nessuna lettura ricevuta dall'impianto. La produzione reale non è nota.",
                )
            )

        outage = {
            d
            for d, v in production.items()
            if self._comparable(plant, d, v) and v <= OUTAGE_RATIO * expected[d]
        }
        for a, b in _runs(list(outage)):
            days = days_between(a, b)
            items.append(
                self._anomaly(
                    plant, None, AnomalyType.outage,
                    Severity.critical if len(days) >= 2 else Severity.high, a, b, end,
                    "Produzione a zero",
                    "Le letture sono presenti ma la produzione è nulla: fermo impianto "
                    "oppure guasto del contatore. Verificare in sito.",
                    sum(production[d] for d in days), sum(expected[d] for d in days),
                )
            )

        usable = [
            d for d, v in production.items() if self._comparable(plant, d, v) and d not in outage
        ]
        low: set[date] = set()
        for i in range(len(usable) - UNDERPERFORMANCE_WINDOW + 1):
            window = usable[i : i + UNDERPERFORMANCE_WINDOW]
            target = sum(expected[d] for d in window)
            if target and sum(production[d] for d in window) < UNDERPERFORMANCE_RATIO * target:
                low.update(window)
        for a, b in _runs(list(low)):
            days = [d for d in days_between(a, b) if d in low]
            measured, target = sum(production[d] for d in days), sum(expected[d] for d in days)
            items.append(
                self._anomaly(
                    plant, None, AnomalyType.underperformance,
                    Severity.high if measured < 0.5 * target else Severity.medium, a, b, end,
                    "Produzione sotto l'attesa",
                    f"Produzione pari al {measured / target:.0%} dell'attesa da irraggiamento.",
                    measured, target,
                )
            )
        return items

    def _section_anomalies(self, plant, start, end) -> list[Anomaly]:
        """Compares sections with their peers, which cancels out the weather."""
        if len(plant.sections) < 2:
            return []
        first = max(start, min(s.since for s in plant.sections))
        if first > end:
            return []
        yields = {s.id: self.source.production(plant, s.id, first, end) for s in plant.sections}
        items = []
        for section in plant.sections:
            low, target, measured = [], {}, yields[section.id]
            for d in days_between(first, end):
                peers = [
                    yields[p.id][d] / p.capacity_kwp
                    for p in plant.sections
                    if p.id != section.id and self._comparable(plant, d, yields[p.id][d])
                ]
                if not peers or not self._comparable(plant, d, measured[d]):
                    continue
                target[d] = median(peers) * section.capacity_kwp
                if target[d] > 0 and measured[d] < SECTION_RATIO * target[d]:
                    low.append(d)
            for a, b in _runs(low):
                days = days_between(a, b)
                if len(days) < SECTION_MIN_DAYS:
                    continue
                kwh, peer = sum(measured[d] for d in days), sum(target[d] for d in days)
                items.append(
                    self._anomaly(
                        plant, section.id, AnomalyType.section_mismatch,
                        Severity.high if kwh < 0.5 * peer else Severity.medium, a, b, end,
                        f"{section.name} sotto le altre sezioni",
                        f"Produzione pari al {kwh / peer:.0%} di quella delle altre sezioni "
                        "a parità di potenza installata.",
                        kwh, peer,
                    )
                )
        return items

    @staticmethod
    def _anomaly(
        plant, section_id, kind, severity, start, end, last_day, title, description,
        measured=None, expected=None,
    ) -> Anomaly:
        identity = f"{plant.id}|{section_id}|{kind.value}|{start}"
        return Anomaly(
            id=hashlib.sha256(identity.encode()).hexdigest()[:16],
            section_id=section_id,
            type=kind,
            severity=severity,
            status=AnomalyStatus.open if end >= last_day else AnomalyStatus.resolved,
            start_date=start,
            end_date=end,
            title=title,
            description=description,
            measured_kwh=None if measured is None else round(measured, 1),
            expected_kwh=None if expected is None else round(expected, 1),
            lost_kwh=None if measured is None else round(max(expected - measured, 0), 1),
        )
