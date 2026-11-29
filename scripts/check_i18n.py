#!/usr/bin/env python3
"""Verify EN/TA string resource parity, format specifiers, and no hardcoded UI literals."""

import glob
import os
import re
import sys
import xml.etree.ElementTree as ET


def check_xml_parity() -> list[str]:
    errors: list[str] = []
    fmt_re = re.compile(r"%(?:\d+\$)?[sdfxX]")
    res_dirs = sorted(glob.glob("*/src/main/res") + glob.glob("*/*/src/main/res"))
    for mod_res in res_dirs:
        en_files = sorted(glob.glob(f"{mod_res}/values/strings*.xml"))
        for en_f in en_files:
            ta_f = en_f.replace("/values/", "/values-ta/")
            if not os.path.exists(ta_f):
                errors.append(f"Missing Tamil translation file: {ta_f}")
                continue
            en_root = ET.parse(en_f).getroot()
            ta_root = ET.parse(ta_f).getroot()
            en_map = {el.attrib["name"]: (el.text or "") for el in en_root.findall("string")}
            ta_map = {el.attrib["name"]: (el.text or "") for el in ta_root.findall("string")}

            only_en = sorted(set(en_map) - set(ta_map))
            only_ta = sorted(set(ta_map) - set(en_map))
            if only_en:
                errors.append(f"Keys present only in EN ({en_f}): {only_en}")
            if only_ta:
                errors.append(f"Keys present only in TA ({ta_f}): {only_ta}")

            for key in sorted(set(en_map) & set(ta_map)):
                en_fms = fmt_re.findall(en_map[key])
                ta_fms = fmt_re.findall(ta_map[key])
                if len(en_fms) != len(ta_fms):
                    errors.append(
                        f"Format specifier count mismatch in {en_f} -> {key}: EN={en_fms}, TA={ta_fms}"
                    )
                elif len(en_fms) > 1 and any("$" not in m for m in en_fms + ta_fms):
                    errors.append(
                        f"Multi-arg string must use positional format specifiers ({en_f} -> {key})"
                    )
    return errors


def check_hardcoded_literals() -> list[str]:
    errors: list[str] = []
    # Match Text("...") or ShowMessage("...") / showSnackbar("...") without ${ interpolation
    literal_patterns = [
        re.compile(r'Text\(\s*"[^"$]*[A-Za-z]{2,}[^"$]*"\s*[,)]'),
        re.compile(r'ShowMessage\(\s*"'),
        re.compile(r'showSnackbar\(\s*"[^"$]*"'),
    ]
    for path in sorted(glob.glob("**/src/main/**/*.kt", recursive=True)):
        with open(path, encoding="utf-8") as handle:
            for lineno, line in enumerate(handle, start=1):
                stripped = line.strip()
                if stripped.startswith("//") or stripped.startswith("*"):
                    continue
                for pattern in literal_patterns:
                    if pattern.search(line):
                        errors.append(f"Hardcoded UI literal at {path}:{lineno}: {stripped}")
    return errors


def main() -> int:
    errors = check_xml_parity() + check_hardcoded_literals()
    if errors:
        for err in errors:
            print(f"ERROR: {err}", file=sys.stderr)
        return 1
    print("i18n check passed: all EN/TA string resource keys match and no hardcoded UI literals found.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
