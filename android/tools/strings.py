#!/usr/bin/env python3
"""Turn the iOS string catalog into the Android app's string tables.

    strings.py <Localizable.xcstrings> <android/localization> <out dir>

One JSON object per language, keyed exactly as on iOS, with Swift's format
specifiers left as they are: the app substitutes them itself (core's `L.t`),
so a translation is never touched on its way from one platform to the other.
Android-only languages and strings live in android/localization/<lang>.json
and override the shared catalog. en.json supplies the Android-only source text.
"""
import json
import sys
from pathlib import Path


def main() -> None:
    catalog_path, extra_dir, out_dir = Path(sys.argv[1]), Path(sys.argv[2]), Path(sys.argv[3])
    catalog = json.loads(catalog_path.read_text(encoding="utf-8"))
    source = catalog.get("sourceLanguage", "en")
    tables: dict[str, dict[str, str]] = {source: {}}
    for key, entry in catalog["strings"].items():
        localizations = entry.get("localizations", {})
        for language, localization in localizations.items():
            unit = localization.get("stringUnit")
            if unit and unit.get("value"):
                tables.setdefault(language, {})[key] = unit["value"]
        # The catalog leaves the source language out when the key is the text.
        tables[source].setdefault(key, key)

    extras: dict[str, dict[str, str]] = {}
    for extra in sorted(extra_dir.glob("*.json")):
        extras[extra.stem] = json.loads(extra.read_text(encoding="utf-8"))

    # Mirror the iOS catalog parent chain so base and regional Android locales
    # inherit Android-only translations too (e.g. de <- de-DE, no <- nb, zh-Hant-TW <- zh-Hant).
    parents = {
        "ar": "ar-SA", "bn": "bn-BD", "de": "de-DE", "es": "es-ES",
        "es-MX": "es-ES", "es-419": "es-MX", "es-US": "es-MX",
        "fr": "fr-FR", "fr-CA": "fr-FR", "gu": "gu-IN", "kn": "kn-IN",
        "ml": "ml-IN", "mr": "mr-IN", "no": "nb", "nl": "nl-NL",
        "or": "or-IN", "pa": "pa-IN", "pt": "pt-BR", "pt-PT": "pt-BR",
        "sl": "sl-SI", "ta": "ta-IN", "te": "te-IN", "ur": "ur-PK",
        "zh-Hant-HK": "zh-Hant", "zh-Hant-TW": "zh-Hant",
        **{f"en-{region}": "en" for region in ("AU", "CA", "GB", "IE", "IN", "NZ", "SG", "US", "ZA")},
    }

    # These store regions share all copy with the parent language.
    region_tables = {"fa-AE": "fa", "fa-IR": "fa", "ms-MY": "ms"}

    def resolve_extra(lang: str) -> dict[str, str]:
        parent = parents.get(lang)
        inherited = resolve_extra(parent) if parent else {}
        return inherited | extras.get(lang, {})

    for language in sorted(set(tables) | set(extras)):
        merged = resolve_extra(language)
        if merged:
            tables.setdefault(language, {}).update(merged)

    for region, parent in region_tables.items():
        if parent in tables:
            tables[region] = tables[parent] | tables.get(region, {})

    out_dir.mkdir(parents=True, exist_ok=True)
    wanted = set()
    for language, table in sorted(tables.items()):
        name = f"{language}.json"
        wanted.add(name)
        text = json.dumps(table, ensure_ascii=False, sort_keys=True, separators=(",", ":"))
        target = out_dir / name
        if not target.exists() or target.read_text(encoding="utf-8") != text:
            target.write_text(text, encoding="utf-8")
    index = json.dumps(sorted(tables), separators=(",", ":"))
    (out_dir / "index.json").write_text(index, encoding="utf-8")
    wanted.add("index.json")
    for stale in out_dir.glob("*.json"):
        if stale.name not in wanted:
            stale.unlink()


if __name__ == "__main__":
    main()
