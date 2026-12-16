#!/usr/bin/env python3
"""Checks the Markdown files of the repository: relative links, link anchors, and repository paths in the main documents.

Run it in the repository: python3 scripts/check_docs.py. Exit code 1 when a target does not exist.
"""
import os
import re
import subprocess
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
PATH_DOCS = ("CLAUDE.md", "README.md", "docs/architecture.md", "docs/development-plan.md", "docs/guide/",
             "docs/history.md", "docs/integration-test.md")


def prose(text):
    """The lines outside code fences."""
    out, fence = [], False
    for line in text.split("\n"):
        if line.lstrip().startswith("```"):
            fence = not fence
        elif not fence:
            out.append(line)
    return out


def anchors(text):
    """The anchors that GitHub gives to the headings."""
    seen, out = {}, set()
    for line in prose(text):
        m = re.match(r"#{1,6} +(.*?)\s*$", line)
        if not m:
            continue
        slug = re.sub(r"[^\w\- ]", "", m.group(1).lower()).replace(" ", "-")
        n = seen.get(slug, 0)
        seen[slug] = n + 1
        out.add(slug if n == 0 else "%s-%d" % (slug, n))
    return out


# Local files that Git does not hold: the design audits of impeccable (".impeccable/audit/.gitignore" has "*").
LOCAL = (".impeccable/audit/",)


def main():
    os.chdir(ROOT)
    files = subprocess.check_output(["git", "ls-files", "-co", "--exclude-standard", "*.md"]).decode("utf-8").split("\n")
    texts = {}
    for name in files:
        if name and os.path.exists(name):
            with open(name, encoding="utf-8") as f:
                texts[name] = f.read()
    problems = []
    for name, text in sorted(texts.items()):
        body = re.sub(r"`[^`\n]*`", "", "\n".join(prose(text)))
        for target in re.findall(r"\]\(([^)\s]+)\)", body):
            if re.match(r"[a-z]+:", target):
                continue
            path, _, anchor = target.partition("#")
            full = os.path.normpath(os.path.join(os.path.dirname(name), path)) if path else name
            if not os.path.exists(full):
                problems.append("%s: no file %s" % (name, target))
            elif anchor and full in texts and anchor not in anchors(texts[full]):
                problems.append("%s: no heading %s" % (name, target))
        if name.startswith(PATH_DOCS):
            for path in sorted(set(re.findall(r"`((?:docs|scripts|smoker-[a-z]+|\.impeccable|\.github)/[A-Za-z0-9_./-]+|PRODUCT\.md|DESIGN\.md|pom\.xml)`", text))):
                if not os.path.exists(path) and "/target/" not in path and not path.startswith(LOCAL):
                    problems.append("%s: no path %s" % (name, path))
    for p in problems:
        print(p)
    print("%d files checked, %d problems" % (len(texts), len(problems)))
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
