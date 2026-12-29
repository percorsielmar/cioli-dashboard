from pathlib import Path

import yaml

from .config import Settings
from .main import create_app

TARGET = Path(__file__).resolve().parents[2] / "openapi" / "cioli1917.yaml"


def render() -> str:
    return yaml.safe_dump(create_app(Settings()).openapi(), sort_keys=False, allow_unicode=True)


if __name__ == "__main__":
    TARGET.write_text(render(), encoding="utf-8")
