"""Convert the Flutter translation JSON files into Android string resources."""

from __future__ import annotations

import json
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
FLUTTER_TRANSLATIONS = Path(r"C:\Nhat Nam\s-map\S-Map\assets\translations")
ANDROID_RES = ROOT / "android" / "core" / "designsystem" / "src" / "main" / "res"


def flatten(value: dict, prefix: str = "") -> dict[str, str]:
    result: dict[str, str] = {}
    for key, item in value.items():
        path = f"{prefix}_{key}" if prefix else key
        if isinstance(item, dict):
            result.update(flatten(item, path))
        elif isinstance(item, (str, int, float)):
            result[path] = str(item)
        else:
            raise ValueError(f"Unsupported translation value at {path}: {type(item).__name__}")
    return result


def resource_name(key: str) -> str:
    name = re.sub(r"([a-z0-9])([A-Z])", r"\1_\2", key).lower()
    name = re.sub(r"[^a-z0-9_]", "_", name)
    name = re.sub(r"_+", "_", name).strip("_")
    if not name or name[0].isdigit():
        name = f"s_{name}"
    return name


def load_translation(locale: str) -> dict[str, str]:
    source = FLUTTER_TRANSLATIONS / f"{locale}.json"
    values = flatten(json.loads(source.read_text(encoding="utf-8")))
    additions = json.loads((ROOT / "android" / "translations" / "android_additions.json").read_text(encoding="utf-8"))
    values.update(additions[locale])
    return values


def render(values: dict[str, str]) -> bytes:
    root = ET.Element("resources")
    names: set[str] = set()
    for key, value in sorted(values.items()):
        name = resource_name(key)
        if name in names:
            raise ValueError(f"Resource name collision: {name}")
        names.add(name)
        positional = 0
        named: dict[str, int] = {}

        def replace_placeholder(match: re.Match[str]) -> str:
            nonlocal positional
            placeholder = match.group(1)
            if placeholder:
                index = named.setdefault(placeholder, len(named) + 1)
            else:
                positional += 1
                index = positional
            return f"%{index}$s"

        value = re.sub(r"\{([a-zA-Z_][a-zA-Z0-9_]*)?\}", replace_placeholder, value)
        value = value.replace("'", "\\'").replace('"', '\\"')
        element = ET.SubElement(root, "string", {"name": name, "formatted": "true"})
        element.text = value
    return ET.tostring(root, encoding="utf-8", xml_declaration=True)


def main() -> int:
    english = load_translation("en")
    vietnamese = load_translation("vi")
    if english.keys() != vietnamese.keys():
        print(f"Only en: {sorted(english.keys() - vietnamese.keys())}", file=sys.stderr)
        print(f"Only vi: {sorted(vietnamese.keys() - english.keys())}", file=sys.stderr)
        return 1

    (ANDROID_RES / "values").mkdir(parents=True, exist_ok=True)
    (ANDROID_RES / "values-vi").mkdir(parents=True, exist_ok=True)
    (ANDROID_RES / "values" / "strings.xml").write_bytes(render(english))
    (ANDROID_RES / "values-vi" / "strings.xml").write_bytes(render(vietnamese))
    print(f"Generated {len(english)} matching English and Vietnamese resources.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
