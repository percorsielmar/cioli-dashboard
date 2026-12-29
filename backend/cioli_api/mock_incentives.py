import calendar
from datetime import date
from decimal import Decimal

from .config import PlantConfig
from .incentives import CENT, IncentiveRecord
from .sources import MockSource

TARIFF = Decimal("0.105")


def mock_incentives(
    source: MockSource, plant: PlantConfig, today: date
) -> dict[tuple[str, str], IncentiveRecord]:
    """24 months of records covering every reconciliation status, counted back from today."""
    records = {}
    current = today.year * 12 + today.month - 1
    for age in range(2, 26):
        year, month = (current - age) // 12, (current - age) % 12 + 1
        end = date(year, month, calendar.monthrange(year, month)[1])
        daily = source.production(plant, None, date(year, month, 1), end)
        measured = sum(v for v in daily.values() if v is not None)
        if not measured:
            continue
        gse_kwh = Decimal(str(round(measured * (0.93 if age == 7 else 1), 1)))
        due = (gse_kwh * TARIFF).quantize(CENT)
        factor = {5: Decimal("0.90"), 9: Decimal("1.05")}.get(age, Decimal(1))
        paid = None if age <= 3 else (due * factor).quantize(CENT)
        pay_index = current - age + 2
        records[(plant.id, f"{year}-{month:02d}")] = IncentiveRecord(
            gse_kwh=gse_kwh,
            tariff_eur_kwh=TARIFF,
            paid_eur=paid,
            paid_on=date(pay_index // 12, pay_index % 12 + 1, 15) if paid is not None else None,
        )
    return records
