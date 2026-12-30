#!/usr/bin/env python3
"""Verify Portal-owned strings and Android format arguments without needing an emulator."""
from collections import Counter
from pathlib import Path
import re
import xml.etree.ElementTree as ET

RES = Path(__file__).resolve().parents[1] / "app/src/main/res"
ANDROID = "{http://schemas.android.com/apk/res/android}"
FORMAT = re.compile(r"%(?:\d+\$)?[-#+ 0,(<]*\d*(?:\.\d+)?(?:[tT])?[a-zA-Z%]")


def strings(folder):
    result = {}
    for path in (RES / folder).glob("*.xml"):
        for element in ET.parse(path).getroot().findall("string"):
            if element.get("translatable") == "false":
                continue
            key = element.attrib["name"]
            assert key not in result, f"{folder}: duplicate {key}"
            result[key] = "".join(element.itertext())
    return result


def main():
    default = strings("values")
    tags = {e.get(ANDROID + "name") for e in ET.parse(RES / "xml/portal_locales.xml").getroot()}
    assert tags == {"tg", "ru", "en"}, tags
    for locale in sorted(tags - {"en"}):
        translations = strings("values-" + locale)
        assert translations.keys() == default.keys(), (locale, translations.keys() ^ default.keys())
        for key, value in default.items():
            translated = translations[key]
            assert translated.strip(), (locale, key, "empty")
            assert Counter(FORMAT.findall(translated)) == Counter(FORMAT.findall(value)), (locale, key, "format")
            assert translated.count(r"\n") == value.count(r"\n"), (locale, key, "line breaks")
        assert translations["portal_locale_tag"] == locale
        print(f"{locale}: {len(translations)} translated entries; format arguments and line breaks verified")
    assert default["portal_locale_tag"] == "en"


if __name__ == "__main__":
    main()
