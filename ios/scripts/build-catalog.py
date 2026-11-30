#!/usr/bin/env python3
"""Build the app and App Clip string catalogs from their shared translation tables."""
import argparse
import json
import plistlib
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "Localization"

# A region can override individual entries in its own JSON file. The older
# tables use regional names for some of the project's default translations.
PARENTS = {
    "ar": "ar-SA", "bn": "bn-BD", "de": "de-DE", "es": "es-ES",
    "es-MX": "es-ES", "es-419": "es-MX", "es-US": "es-MX",
    "fr": "fr-FR", "fr-CA": "fr-FR", "gu": "gu-IN", "kn": "kn-IN",
    "ml": "ml-IN", "mr": "mr-IN", "nb": "no", "nl": "nl-NL",
    "or": "or-IN", "pa": "pa-IN", "pt": "pt-BR", "pt-PT": "pt-BR",
    "sl": "sl-SI", "ta": "ta-IN", "te": "te-IN", "ur": "ur-PK",
    "zh-Hant-HK": "zh-Hant", "zh-Hant-TW": "zh-Hant",
    **{f"en-{region}": "en" for region in ("AU", "CA", "GB", "IE", "IN", "NZ", "SG", "US", "ZA")},
}

FORMAT = re.compile(
    r"%(?:(\d+)\$)?[-+ #0]*[\d*]*(?:\.[\d*]+)?"
    r"((?:hh|ll|[hlLzjtq])?[@dDiuUxXoOfeEgGcCsSpaAF%])"
)


def arguments(value):
    """Compare argument types by position so translations may reorder them."""
    result = {}
    sequential = 0
    for match in FORMAT.finditer(value):
        position, kind = match.groups()
        if kind == "%":
            continue
        sequential += 1
        index = int(position) if position else sequential
        if index in result and result[index] != kind:
            raise ValueError(f"Inconsistent argument {index} in {value!r}")
        result[index] = kind
    return result


def read(path):
    return json.loads(path.read_text(encoding="utf-8"))


def translations(locale, tables):
    parent = PARENTS.get(locale)
    inherited = translations(parent, tables) if parent else {}
    return inherited | tables.get(locale, {})


def catalog(tables, locales):
    english = tables["en"]
    strings = {key: {"extractionState": "manual", "localizations": {}} for key in english}
    for locale in sorted(locales):
        table = translations(locale, tables)
        if table.keys() != english.keys():
            raise ValueError(f"{locale}: missing or unknown keys {sorted(table.keys() ^ english.keys())}")
        for key, value in table.items():
            if not value.strip() or arguments(value) != arguments(english[key]):
                raise ValueError(f"{locale} {key}: invalid translation {value!r} of {english[key]!r}")
            strings[key]["localizations"][locale] = {"stringUnit": {"state": "translated", "value": value}}
    return {"sourceLanguage": "en", "strings": strings, "version": "1.0"}


def check_source_keys(english):
    calls = re.compile(r'(?:\bL\.t|AppLanguage\.shared\.text)\(\s*"([^"\\]+)"')
    directories = ("Sources", "App", "Clip")
    required = {key for directory in directories for path in (ROOT / directory).rglob("*.swift")
                for key in calls.findall(path.read_text(encoding="utf-8"))}
    for drill in read(ROOT.parent / "data/endgames.json")["drills"]:
        for field in ("name", "idea"):
            key = f"drill.{drill['id']}.{field}"
            if english.get(key) != drill[field]:
                raise ValueError(f"{key}: catalog and bundled drill differ")
    if missing := required - english.keys():
        raise ValueError(f"Swift sources reference missing localization keys: {sorted(missing)}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="verify the checked-in catalogs without writing")
    args = parser.parse_args()
    tables = {p.stem: read(p) for p in SOURCE.glob("*.json") if p.stem not in {"keys", "infoplist"}}
    tables["en"] = {row["key"]: row["english"] for row in read(SOURCE / "keys.json")}
    check_source_keys(tables["en"])
    locales = set(tables) | PARENTS.keys()
    info = read(SOURCE / "infoplist.json")
    info_tables = {}
    for key, values in info.items():
        for locale, text in values.items():
            info_tables.setdefault(locale, {})[key] = text

    for path in (ROOT / "App/Info.plist", ROOT / "Clip/Info.plist"):
        with path.open("rb") as stream:
            plist = plistlib.load(stream)
        for key, value in plist.items():
            if key.endswith("UsageDescription") and info_tables["en"].get(key) != value:
                raise ValueError(f"{path.name}: missing or outdated English permission description for {key}")

    results = {"Localizable": catalog(tables, locales), "InfoPlist": catalog(info_tables, locales)}
    for name, result in results.items():
        output = ROOT / "App" / f"{name}.xcstrings"
        if args.check:
            if read(output) != result:
                raise SystemExit(f"{output.name} differs from its translation tables")
        else:
            output.write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        print(f"{name}: {len(result['strings'])} keys in {len(locales)} locales")


if __name__ == "__main__":
    main()
