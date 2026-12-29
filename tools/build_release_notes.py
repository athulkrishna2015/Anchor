#!/usr/bin/env python3
"""Build a GitHub release body from a CHANGELOG.md version section.

The source of truth remains CHANGELOG.md. This script only reformats the
tagged section into Anchor's standard release-page structure:

1. Highlights (optional, max 3)
2. Action Required (only when explicitly present in the source)
3. What's Changed (Keep a Changelog groups only)
4. Upgrade Notes
5. Installation
6. Full Changelog (previous-tag compare + tag link)

It deliberately does not invent features, issue numbers, dates, compatibility
claims, asset names, or permission changes. Historical releases without a
CHANGELOG section are handled by a separate backfill path that preserves
their existing prose.
"""

from __future__ import annotations

import argparse
import pathlib
import re
import sys

REPO = "athulkrishna2015/Anchor"
REPO_URL = f"https://github.com/{REPO}"
AMO_URL = "https://addons.mozilla.org/en-US/firefox/addon/anchor-scroll-reel-blocker/"
CATEGORIES = ("Added", "Changed", "Deprecated", "Removed", "Fixed", "Security")
ACTION_RE = re.compile(
    r"(action required|breaking change|permission|migrat(?:e|ion)|manual step|re-?configure|reset)",
    re.I,
)


def section_for_version(text: str, version: str) -> tuple[str, str]:
    pattern = re.compile(rf"^## \[{re.escape(version)}\](.*)$", re.M)
    match = pattern.search(text)
    if not match:
        raise SystemExit(f"No CHANGELOG.md section for [{version}]")
    nxt = re.search(r"^## \[", text[match.end() :], re.M)
    end = match.end() + nxt.start() if nxt else len(text)
    date = match.group(1).strip().lstrip("-").strip()
    return date, text[match.end() : end].strip()


def split_intro_and_groups(body: str) -> tuple[str, str]:
    match = re.search(
        r"^###\s+(Added|Changed|Deprecated|Removed|Fixed|Security)\s*$", body, re.M
    )
    if not match:
        return body.strip(), ""
    return body[: match.start()].strip(), body[match.start() :].strip()


def clean_inline(text: str) -> str:
    text = " ".join(part.strip() for part in text.splitlines()).strip()
    text = re.sub(r"\s+", " ", text)
    return text


def first_sentence(text: str) -> str:
    text = clean_inline(text)
    match = re.split(r"(?<=[.!?])\s+(?=[A-Z0-9])", text, maxsplit=1)
    return match[0].strip() if match else text


def bold_subject_and_rest(bullet: str) -> tuple[str | None, str]:
    bullet = bullet.strip()
    bold = re.match(r"^\*\*(.+?)\*\*:?\s*(.*)$", bullet)
    if bold:
        return bold.group(1).strip().rstrip(":"), bold.group(2).strip()
    return None, bullet


def highlight_from_bullet(bullet: str) -> str:
    subject, rest = bold_subject_and_rest(bullet)
    sentence = first_sentence(rest or bullet)
    if subject:
        # Strip a leading bold subject from the sentence if it got retained.
        sentence = re.sub(rf"^{re.escape(subject)}\s*:?\s*", "", sentence, flags=re.I)
        result = f"**{subject}:** {sentence}"
    else:
        result = sentence
    # Keep within the style guide when possible without changing words to fit.
    if len(result) > 140:
        cut = result[:137].rsplit(" ", 1)[0].rstrip(" ,;:") + "..."
        return cut
    return result


def choose_highlights(intro: str, groups: str, *, tiny_maintenance: bool) -> list[str]:
    if tiny_maintenance:
        return []

    candidates: list[str] = []
    if intro:
        bullets = re.findall(r"^[-*]\s+(.*)$", intro, re.M)
        if bullets:
            candidates.extend(bullets)
        else:
            # Intro paragraphs are summaries written for humans; cap at two
            # sentences, then each paragraph becomes at most one highlight.
            for para in re.split(r"\n\s*\n", intro):
                para = clean_inline(para)
                if para:
                    candidates.append(first_sentence(para))

    if not candidates and groups:
        bullets = re.findall(r"^[-*]\s+(.*)$", groups, re.M)
        candidates.extend(bullets[:3])

    highlights: list[str] = []
    seen: set[str] = set()
    for candidate in candidates:
        value = highlight_from_bullet(candidate)
        key = value.lower()
        if value and key not in seen:
            highlights.append(value)
            seen.add(key)
        if len(highlights) == 3:
            break
    return highlights


def normalize_groups(groups: str) -> str:
    """Keep only non-empty Keep-a-Changelog groups, in canonical order."""
    if not groups:
        return ""
    found: dict[str, str] = {}
    # Split on category headings while retaining each group heading.
    parts = re.split(r"(?m)^(###\s+(?:Added|Changed|Deprecated|Removed|Fixed|Security)\s*)$", groups)
    # re.split with one capture group yields [prefix, heading, body, heading, body, ...]
    for i in range(1, len(parts) - 1, 2):
        heading = parts[i].strip()
        body = parts[i + 1].strip()
        category = heading.removeprefix("###").strip()
        if category in CATEGORIES and body:
            found[category] = body
    rendered: list[str] = []
    for category in CATEGORIES:
        if category in found:
            rendered.extend([f"### {category}", "", found[category], ""])
    return "\n".join(rendered).strip()


def extract_action_required(intro: str, groups: str) -> list[str]:
    """Return explicit action/permission/migration bullets from the source.

    This intentionally returns [] for ordinary releases. Headings such as
    `### Action Required` in the source are also preserved as bullets if
    present. Nothing is inferred from ordinary Fixed/Changed prose.
    """
    text = "\n".join(x for x in [intro, groups] if x)
    out: list[str] = []

    action_block = re.search(
        r"(?ms)^###\s+(?:Action Required|Breaking Changes?)\s*$"
        r"(.*?)(?=^###\s+|\Z)",
        text,
    )
    blocks: list[str] = []
    if action_block:
        blocks.append(action_block.group(1))

    for bullet in re.findall(r"^[-*]\s+(.*)$", text, re.M):
        if ACTION_RE.search(bullet):
            blocks.append(bullet)

    for block in blocks:
        found = re.findall(r"^[-*]?\s*(.+)$", block, re.M)
        for item in found:
            item = clean_inline(item)
            if not item:
                continue
            sentence = first_sentence(item)
            if sentence and sentence.lower() not in {x.lower() for x in out}:
                out.append(sentence)
    return out[:5]


def is_tiny_maintenance(groups: str) -> bool:
    bullets = re.findall(r"^[-*]\s+", groups, re.M)
    has_only_fixed = bool(re.search(r"^###\s+Fixed\s*$", groups, re.M)) and not re.search(
        r"^###\s+(Added|Changed|Deprecated|Removed|Security)\s*$", groups, re.M
    )
    return has_only_fixed and len(bullets) <= 2


def build_release_body(
    *,
    version: str,
    date: str,
    changelog_body: str,
    previous_version: str | None,
    signed_xpi_name: str | None = None,
    chrome_zip_name: str | None = None,
) -> str:
    intro, raw_groups = split_intro_and_groups(changelog_body)
    groups = normalize_groups(raw_groups)
    tiny = is_tiny_maintenance(groups) if groups else len(re.findall(r"^[-*]\s+", changelog_body, re.M)) <= 2
    highlights = choose_highlights(intro, groups, tiny_maintenance=tiny)
    action_required = extract_action_required(intro, groups)

    lines: list[str] = [f"# Anchor {version} ({date})" if date else f"# Anchor {version}", ""]

    if highlights:
        lines += ["## Highlights", ""]
        lines += [f"- {item}" for item in highlights]
        lines += [""]

    if action_required:
        lines += ["## Action Required", ""]
        lines += [f"- {item}" for item in action_required]
        lines += [""]

    lines += ["## What's Changed", ""]
    if intro:
        lines += [intro, ""]
    if groups:
        lines += [groups, ""]
    elif not intro:
        lines += ["No user-facing changes were recorded for this release.", ""]

    signed_name = signed_xpi_name or "[SIGNED_XPI_FILENAME]"
    signed_label = (
        "Signed XPI"
        if signed_xpi_name and signed_xpi_name.startswith("anchor_scroll_reel_blocker-")
        else "XPI"
    )
    zip_name = chrome_zip_name or "[CHROMIUM_ZIP_FILENAME]"

    lines += [
        "## Upgrade Notes",
        "",
        "- **Automatic updates:** Settings and locally stored stats carry over automatically when updating in place.",
        "- **Permissions / Migration:** No manual action required unless an Action Required section above says otherwise.",
        "",
        "## Installation",
        "",
        f"- **Firefox Add-ons (Recommended):** Install or update directly from [Firefox Add-ons]({AMO_URL}).",
        f"- **Firefox (Manual / {signed_label}):** Download `{signed_name}` from the Assets section below, open `about:addons`, click the gear icon, and choose **Install Add-on From File...**.",
        f"- **Chrome / Chromium (Unpacked ZIP):** Download and extract `{zip_name}` from the Assets section below, open `chrome://extensions`, enable **Developer mode**, click **Load unpacked**, and select the extracted folder.",
        "",
        "## Full Changelog",
        "",
    ]
    prev_tag = previous_version if (not previous_version or previous_version.startswith("v")) else f"v{previous_version}"
    cur_tag = version if version.startswith("v") else f"v{version}"
    if prev_tag:
        lines.append(
            f"- **Compare:** [`{prev_tag}...{cur_tag}`]({REPO_URL}/compare/{prev_tag}...{cur_tag})"
        )
    else:
        lines.append("- **Compare:** No previous tag is available in this repository history.")
    lines.append(f"- **Release Tag:** [`{cur_tag}`]({REPO_URL}/releases/tag/{cur_tag})")
    lines.append("")
    lines.append(
        f"All notable changes are documented in [CHANGELOG.md]({REPO_URL}/blob/master/CHANGELOG.md)."
    )
    return "\n".join(lines).rstrip() + "\n"


def previous_tag(tags: list[str], version: str) -> str | None:
    dotted = sorted(
        {t for t in tags if re.fullmatch(r"v\d+\.\d+\.\d+", t)},
        key=lambda t: tuple(int(part) for part in t[1:].split(".")),
    )
    current = f"v{version}"
    if current not in dotted:
        return dotted[-1] if dotted else None
    idx = dotted.index(current)
    return dotted[idx - 1] if idx > 0 else None


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--version", required=True, help="Version without the leading v, e.g. 4.0.2")
    parser.add_argument("--previous-version", default="", help="Previous tag, e.g. v4.0.1")
    parser.add_argument("--signed-xpi-name", default="", help="Exact signed XPI asset filename")
    parser.add_argument("--chrome-zip-name", default="", help="Exact Chrome ZIP asset filename")
    parser.add_argument("--output", default="release-notes.md")
    parser.add_argument("--changelog", default="CHANGELOG.md")
    args = parser.parse_args()

    text = pathlib.Path(args.changelog).read_text()
    date, body = section_for_version(text, args.version)
    rendered = build_release_body(
        version=args.version,
        date=date,
        changelog_body=body,
        previous_version=args.previous_version or None,
        signed_xpi_name=args.signed_xpi_name or None,
        chrome_zip_name=args.chrome_zip_name or None,
    )
    pathlib.Path(args.output).write_text(rendered)
    print(rendered)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
