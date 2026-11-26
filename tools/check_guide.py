#!/usr/bin/env python3
"""Check a combined session guide against docs/guide-format.md.

Usage:  python3 tools/check_guide.py <session folder | README.md> [more …]
Exit status 1 if any guide has a problem.
"""

from __future__ import annotations

import re
import sys
from pathlib import Path

MARKERS = ["<!-- portal:study-notes -->", "<!-- /portal:study-notes -->",
           "<!-- portal:hands-on-lab -->", "<!-- /portal:hands-on-lab -->"]
LAB_PARTS = ["Problem", "Concept", "Steps", "Verify", "Watch out", "Challenge", "In the real world"]
LAB_OPENERS = ["What you ship today", "Feature brief", "Before the session"]
LAB_CLOSERS = ["Ship it", "Wrap-up", "Next session", "Troubleshooting"]


def slug(heading: str) -> str:
    """GitHub's heading anchor, as the portal computes it."""
    text = re.sub(r"<[^>]+>", "", heading)
    text = re.sub(r"[`*_~]", "", text)
    text = re.sub(r"\[([^\]]*)\]\([^)]*\)", r"\1", text).strip().lower()
    text = re.sub(r"[^\w\s-]", "", text, flags=re.UNICODE)
    return re.sub(r"\s", "-", text)


def headings(text: str) -> list[tuple[int, str]]:
    found, fence = [], False
    for line in text.splitlines():
        if re.match(r"\s*(```|~~~)", line):
            fence = not fence
        match = None if fence else re.match(r"(#{1,3})\s+(.*?)\s*#*\s*$", line)
        if match:
            found.append((len(match.group(1)), match.group(2)))
    return found


def check(readme: Path) -> list[str]:
    text = readme.read_text(encoding="utf-8")
    problems: list[str] = []

    positions = [text.find(marker) for marker in MARKERS]
    if -1 in positions:
        return [f"missing marker: {MARKERS[positions.index(-1)]}"]
    if positions != sorted(positions):
        return ["markers are out of order"]
    for marker in MARKERS:
        if text.count(marker) != 1:
            problems.append(f"marker appears {text.count(marker)} times: {marker}")
        if not re.search(rf"^{re.escape(marker)}$", text, flags=re.MULTILINE):
            problems.append(f"marker must be alone on its line: {marker}")

    header = text[: positions[0]]
    notes = text[positions[0]: positions[1]]
    lab = text[positions[2]: positions[3]]

    all_headings = headings(text)
    if sum(1 for level, _ in all_headings if level == 1) != 1:
        problems.append("exactly one '#' title is allowed")
    if [h for h in headings(header) if h[0] != 1]:
        problems.append("no '##' or '###' heading may come before the study-notes marker")
    if text[positions[1] + len(MARKERS[1]): positions[2]].strip():
        problems.append("nothing may sit between the two parts")
    if text[positions[3] + len(MARKERS[3]):].strip():
        problems.append("nothing may follow the closing hands-on-lab marker")

    h2 = [title for level, title in all_headings if level == 2]
    for title in sorted({t for t in h2 if h2.count(t) > 1}):
        problems.append(f"'## {title}' is not unique")

    note_h2 = [t for level, t in headings(notes) if level == 2]
    note_h3 = [t for level, t in headings(notes) if level == 3]
    for title in sorted({t for t in note_h3 if note_h3.count(t) > 1}):
        problems.append(f"study notes: '### {title}' is not unique")
    if not note_h2 or note_h2[-1] != "Interview questions":
        problems.append("study notes must end with '## Interview questions'")
    if re.search(r"TODO\(lab-", notes):
        problems.append("study notes must not mention TODO(lab-…) markers")

    lab_h = headings(lab)
    lab_h2 = [t for level, t in lab_h if level == 2]
    labs = [t for t in lab_h2 if re.match(r"Lab \d+ · ", t)]
    if not labs:
        problems.append("no '## Lab N · …' sections")
    for index, title in enumerate(labs, start=1):
        if not title.startswith(f"Lab {index} · "):
            problems.append(f"labs must be numbered in order: found '{title}' at position {index}")
        if not re.search(r"\(\d+ min\)$", title):
            problems.append(f"'{title}' needs its minutes: '(20 min)'")
    numbered = [t for t in note_h2 if re.match(r"\d+ · ", t)]
    if len(numbered) < len(labs):
        problems.append(f"{len(labs)} labs but only {len(numbered)} numbered study-notes topics")
    for opener in LAB_OPENERS:
        if not any(t.startswith(opener) for t in lab_h2[: len(LAB_OPENERS) + 2]):
            problems.append(f"hands-on lab must open with '## {opener}'")
    for closer in LAB_CLOSERS:
        if not any(t.startswith(closer) for t in lab_h2):
            problems.append(f"hands-on lab is missing '## {closer}'")

    current, parts = None, {}
    for level, title in lab_h:
        if level == 2:
            current = title if title in labs else None
        elif current:
            parts.setdefault(current, []).append(title)
    for title in labs:
        got = [re.sub(r"\s*\(.*\)$", "", part) for part in parts.get(title, [])]
        if got != LAB_PARTS:
            problems.append(f"'{title}': parts are {got}, expected {LAB_PARTS}")

    allowed = {slug(t) for t in h2} | {slug(t) for t in note_h3}
    for anchor in re.findall(r"\]\(#([^)\s]+)\)", text):
        if anchor not in allowed:
            problems.append(f"link '#{anchor}' does not point at a '##' heading or a study-notes '###'")
    for index, title in enumerate(labs, start=1):
        body = lab.split(f"## {title}", 1)[1].split("\n## ", 1)[0]
        concept = body.split("### Concept", 1)[1].split("\n### ", 1)[0] if "### Concept" in body else ""
        if not any(a in {slug(t) for t in note_h2} | {slug(t) for t in note_h3}
                   for a in re.findall(r"\]\(#([^)\s]+)\)", concept)):
            problems.append(f"Lab {index}: '### Concept' must link to its study-notes topic")
    return problems


def main(arguments: list[str]) -> int:
    if not arguments:
        print(__doc__)
        return 2
    failed = False
    for argument in arguments:
        path = Path(argument)
        readme = path / "README.md" if path.is_dir() else path
        problems = check(readme)
        print(f"{'FAIL' if problems else 'ok  '} {readme}")
        for problem in problems:
            print(f"       - {problem}")
        failed = failed or bool(problems)
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
