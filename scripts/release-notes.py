#!/usr/bin/env python3
import argparse
import re
import subprocess
from pathlib import Path

TYPE_LABELS = {
    "feat": ("Features", "新增功能"),
    "fix": ("Bug Fixes", "问题修复"),
    "perf": ("Performance", "性能优化"),
    "refactor": ("Refactor", "代码重构"),
    "docs": ("Documentation", "文档"),
    "style": ("Other Changes", "其他变更"),
    "test": ("Other Changes", "其他变更"),
    "chore": ("Other Changes", "其他变更"),
    "build": ("Other Changes", "其他变更"),
    "ci": ("Other Changes", "其他变更"),
    "revert": ("Other Changes", "其他变更"),
    "other": ("Other Changes", "其他变更"),
}

ORDER = ["feat", "fix", "perf", "refactor", "docs", "other"]

COMMIT_RE = re.compile(r"^(?P<type>[a-z]+)(?:\((?P<scope>[^)]+)\))?(!)?:\s+(?P<desc>.+)$")
TRAILER_RE = re.compile(r"(?im)^Release-Note:\s*(.+?)\s*$")


def git(*args):
    result = subprocess.run(["git", *args], check=True, capture_output=True, text=True)
    return result.stdout.strip()


def repo_slug():
    url = git("remote", "get-url", "origin")
    match = re.search(r"[:/]([^/:]+/[^/.]+?)(?:\.git)?$", url)
    return match.group(1) if match else "yoyocat/JebyTV"


def resolve_ref(tag):
    exists = subprocess.run(
        ["git", "show-ref", "--verify", "--quiet", f"refs/tags/{tag}"],
        check=False,
    ).returncode == 0
    if exists:
        return tag, tag
    return "HEAD", git("rev-parse", "--short", "HEAD")


def previous_tag(ref):
    try:
        return git("describe", "--tags", "--abbrev=0", f"{ref}^")
    except subprocess.CalledProcessError:
        tags = [tag for tag in git("tag", "--sort=-version:refname").splitlines() if tag != ref]
        if tags:
            return tags[0]
    raise SystemExit("::error::No previous tag found")


def parse_notes(body):
    notes = []
    for value in TRAILER_RE.findall(body):
        parts = [part.strip() for part in value.split("|")]
        if len(parts) == 2 and all(parts):
            zh, en = parts
        elif parts and parts[0]:
            en = parts[0]
            zh = f"待补中文：{en}"
        else:
            continue
        notes.append((en, zh))
    return notes


def collect(ref, base, local):
    raw = git("log", "--no-merges", "--pretty=format:%s%x1f%h%x1f%b%x1e", f"{base}..{ref}")
    groups = {key: [] for key in ORDER}
    for record in raw.split("\x1e"):
        if not record.strip():
            continue
        fields = record.strip().split("\x1f", 2)
        subject = fields[0]
        sha = fields[1] if len(fields) > 1 else ""
        body = fields[2] if len(fields) > 2 else ""
        match = COMMIT_RE.match(subject)
        if match:
            kind = match.group("type")
            kind = kind if kind in ORDER else "other"
        else:
            kind = "other"
        notes = parse_notes(body)
        if not notes and local and kind == "feat":
            desc = match.group("desc") if match else subject
            notes = [(desc, f"待补中文：{desc}")]
        for en, zh in notes:
            groups[kind].append((en, zh, sha))
    return groups


def render(groups, chinese):
    index = 1 if chinese else 0
    lines = []
    for kind in ORDER:
        items = groups.get(kind, [])
        if not items:
            continue
        lines.append(f"### {TYPE_LABELS[kind][index]}")
        lines.append("")
        for en, zh, sha in items:
            text = zh if chinese else en
            lines.append(f"- {text} ({sha})")
        lines.append("")
    if not lines:
        lines.append("- 本次没有面向用户的改动。" if chinese else "- No user-facing changes were marked.")
    return "\n".join(lines).rstrip()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--tag", required=True)
    parser.add_argument("--repo")
    parser.add_argument("--output")
    parser.add_argument("--ci", action="store_true")
    args = parser.parse_args()

    repo = args.repo or repo_slug()
    ref, url_end = resolve_ref(args.tag)
    base = previous_tag(ref)
    groups = collect(ref, base, local=not args.ci)
    compare = f"https://github.com/{repo}/compare/{base}...{url_end}"

    parts = [
        "## English",
        "",
        render(groups, chinese=False),
        "",
        f"**Full Changelog**: {compare}",
        "",
        "## 中文",
        "",
        render(groups, chinese=True),
        "",
        f"**完整变更记录**: {compare}",
        "",
    ]
    output = Path(args.output) if args.output else Path("docs/release-notes") / f"{args.tag}.md"
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text("\n".join(parts), encoding="utf-8")
    print(f"release notes: {base}...{url_end} -> {output}")


if __name__ == "__main__":
    main()
