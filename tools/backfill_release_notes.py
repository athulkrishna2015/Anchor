#!/usr/bin/env python3
"""Backfill all existing GitHub releases to Anchor's standard body format.

CHANGELOG-backed releases use tools/build_release_notes.py. Releases without
a CHANGELOG section keep only their existing substantive prose/bullets; no
features, dates, issue numbers, or compatibility claims are invented.
"""

from __future__ import annotations

import json
import pathlib
import re
import subprocess
import sys
import time

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[1]))
from tools.build_release_notes import (  # noqa: E402
    REPO,
    build_release_body,
    section_for_version,
)

CHANGELOG = pathlib.Path(__file__).resolve().parents[1] / "CHANGELOG.md"


def gh_api(method: str, path: str, payload: dict | None = None) -> dict:
    cmd = ["gh", "api", path, "-X", method]
    data = None
    if payload is not None:
        cmd += ["--input", "-"]
        data = json.dumps(payload).encode()
    last = ""
    for attempt in range(4):
        out = subprocess.run(cmd, input=data, capture_output=True)
        if out.returncode == 0:
            return json.loads(out.stdout or b"{}")
        last = out.stderr.decode(errors="ignore")[:500]
        if "TLS handshake" not in last and "timeout" not in last.lower():
            break
        time.sleep(4 * (attempt + 1))
    raise RuntimeError(last)


def preferred_assets(release: dict) -> tuple[str | None, str | None]:
    names = [a.get("name", "") for a in release.get("assets", [])]
    signed = next(
        (
            n
            for n in names
            if n.startswith("anchor_scroll_reel_blocker-") and n.endswith(".xpi")
        ),
        None,
    )
    # Older releases only ship the unsigned Firefox build. Use that exact
    # asset name for the manual-install link; the formatter labels it "XPI",
    # not "Signed XPI", unless it is the signed Anchor asset above.
    if signed is None:
        signed = next((n for n in names if n.startswith("anchor_firefox") and n.endswith(".xpi")), None)
    zip_name = next((n for n in names if n.startswith("anchor_chrome") and n.endswith(".zip")), None)
    return signed, zip_name


def strip_old_tail(body: str) -> str:
    body = (body or "").replace("\r\n", "\n").strip()
    cut = len(body)
    for marker in (
        "\n## Installation",
        "\n## Upgrade Notes",
        "\n## Upgrade notes",
        "\n## Downloads",
        "\nAll notable changes are documented",
        "\nFull Changelog:",
        "\n**Full Changelog**",
    ):
        idx = body.find(marker)
        if idx >= 0:
            cut = min(cut, idx)
    body = body[:cut].strip()
    body = re.sub(r"^#\s+Anchor\s+[^\n]*\n+", "", body)
    body = re.sub(r"^## \[[^\]]+\](?:[^\n]*)?\n+", "", body)
    body = re.sub(r"^### v[^\n]*\n+", "", body)
    body = re.sub(r"^## Highlights\s*$", "", body, flags=re.M).strip()
    body = re.sub(r"^## What's Changed\s*$", "", body, flags=re.M).strip()
    return body.strip()


def legacy_body(raw: str) -> str:
    body = strip_old_tail(raw)
    if not body:
        return ""
    # If this already contains Keep-a-Changelog groups, let the normal builder
    # group it. Otherwise preserve it as a Changed note, without inventing a
    # more specific category than the source supports.
    return body


def _semver_key(tag: str) -> tuple[int, ...]:
    nums = re.findall(r"\d+", tag)
    return tuple(int(n) for n in nums) if nums else (0,)


def ordered_tags(releases: list[dict]) -> dict[str, str | None]:
    tags = sorted((r["tag_name"] for r in releases), key=_semver_key)
    return {tag: (tags[i - 1] if i else None) for i, tag in enumerate(tags)}


def main() -> int:
    changelog = CHANGELOG.read_text()
    releases = gh_api("GET", f"repos/{REPO}/releases?per_page=100")
    previous = ordered_tags(releases)
    updated = 0

    for release in releases:
        tag = release["tag_name"]
        version = tag[1:] if tag.startswith("v") else tag
        signed_name, zip_name = preferred_assets(release)
        try:
            date, section_body = section_for_version(changelog, version)
            body = build_release_body(
                version=version,
                date=date,
                changelog_body=section_body,
                previous_version=previous.get(tag),
                signed_xpi_name=signed_name,
                chrome_zip_name=zip_name,
            )
            source = "CHANGELOG"
        except SystemExit:
            legacy = legacy_body(release.get("body") or "")
            # Build through the same formatter so section order remains exact.
            # Date is empty because legacy releases do not reliably carry one
            # in their notes; do not invent it.
            body = build_release_body(
                version=version,
                date="",
                changelog_body=legacy,
                previous_version=previous.get(tag),
                signed_xpi_name=signed_name,
                chrome_zip_name=zip_name,
            )
            source = "legacy-notes"
        name = release.get("name") or f"Anchor {tag}"
        if re.fullmatch(r"v?\d+\.\d+\.\d+", name.strip()):
            name = f"Anchor {tag}"
        gh_api(
            "PATCH",
            f"repos/{REPO}/releases/{release['id']}",
            {
                "tag_name": tag,
                "name": name,
                "body": body,
                "draft": False,
                "prerelease": bool(release.get("prerelease")),
            },
        )
        updated += 1
        print(f"updated {tag} via {source} ({len(body)} chars)")
        time.sleep(0.35)
    print(f"updated {updated} releases")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
