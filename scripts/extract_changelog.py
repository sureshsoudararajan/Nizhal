#!/usr/bin/env python3
"""Extract the matching ## [x.y.z] section from CHANGELOG.md for release notes."""

import re
import sys
from pathlib import Path


def extract_section(changelog_text: str, version_or_tag: str) -> str:
    clean = version_or_tag.lstrip("v").strip()
    core_version = clean.split("-", 1)[0]
    lines = changelog_text.splitlines()

    for target in (clean, core_version, "Unreleased"):
        pattern = re.compile(rf"^## \[{re.escape(target)}\](?:\s+-\s+.*)?\s*$")
        start_idx = None
        for idx, line in enumerate(lines):
            if pattern.match(line):
                start_idx = idx
                break
        if start_idx is None:
            continue

        body_lines: list[str] = [lines[start_idx]]
        for line in lines[start_idx + 1 :]:
            if line.startswith("## ["):
                break
            body_lines.append(line)

        section = "\n".join(body_lines).strip()
        # Remove trailing --- separator if present
        section = re.sub(r"\n+---\s*$", "", section).strip()
        if section:
            return section + "\n"

    return f"Release {version_or_tag}\n"


def main() -> int:
    if len(sys.argv) < 2:
        print("Usage: extract_changelog.py <tag-or-version> [changelog-path]", file=sys.stderr)
        return 1
    tag = sys.argv[1]
    changelog_path = Path(sys.argv[2]) if len(sys.argv) > 2 else Path("CHANGELOG.md")
    text = changelog_path.read_text(encoding="utf-8")
    sys.stdout.write(extract_section(text, tag))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
