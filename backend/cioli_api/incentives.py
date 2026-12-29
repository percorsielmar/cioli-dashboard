import csv
from dataclasses import dataclass
from datetime import date
from decimal import ROUND_HALF_UP, Decimal
from pathlib import Path

from .schemas import IncentiveStatus

CENT = Decimal("0.01")
ENERGY_TOLERANCE = 0.02
PAYMENT_TOLERANCE_EUR = Decimal("1.00")


@dataclass(frozen=True)
class IncentiveRecord:
    gse_kwh: Decimal
    tariff_eur_kwh: Decimal
    paid_eur: Decimal | None
    paid_on: date | None

    @property
    def due_eur(self) -> Decimal:
        return (self.gse_kwh * self.tariff_eur_kwh).quantize(CENT, ROUND_HALF_UP)


def load_incentives(path: Path | None) -> dict[tuple[str, str], IncentiveRecord]:
    """CSV columns: plant_id,period(YYYY-MM),gse_kwh,tariff_eur_kwh,paid_eur,paid_on."""
    if path is None:
        return {}
    records = {}
    with path.open(encoding="utf-8-sig", newline="") as handle:
        for row in csv.DictReader(handle):
            date.fromisoformat(f"{row['period']}-01")
            records[(row["plant_id"], row["period"])] = IncentiveRecord(
                gse_kwh=Decimal(row["gse_kwh"]),
                tariff_eur_kwh=Decimal(row["tariff_eur_kwh"]),
                paid_eur=Decimal(row["paid_eur"]) if row["paid_eur"] else None,
                paid_on=date.fromisoformat(row["paid_on"]) if row["paid_on"] else None,
            )
    return records


def classify(measured_kwh: float | None, record: IncentiveRecord | None) -> IncentiveStatus:
    if record is None:
        return IncentiveStatus.no_record
    if measured_kwh is not None:
        gap = abs(float(record.gse_kwh) - measured_kwh)
        if gap > ENERGY_TOLERANCE * max(measured_kwh, 1.0):
            return IncentiveStatus.energy_mismatch
    if record.paid_eur is None:
        return IncentiveStatus.pending
    delta = record.paid_eur - record.due_eur
    if delta < -PAYMENT_TOLERANCE_EUR:
        return IncentiveStatus.underpaid
    if delta > PAYMENT_TOLERANCE_EUR:
        return IncentiveStatus.overpaid
    return IncentiveStatus.matched
