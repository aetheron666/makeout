"""Build the hosted legal pages and the copies bundled in the Android app.

One source of truth: legal/*.html plus legal/legal.config.json. This script
substitutes the owner's values, writes deployable pages to legal/dist/, and
writes a body-only copy to app/src/main/res/raw/ for the in-app reader (Compose
cannot render <style>, so the copy is stripped to its content).
"""
import json
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
LEGAL = os.path.join(ROOT, "legal")
RAW = os.path.join(ROOT, "app", "src", "main", "res", "raw")

PENDING = '[to be completed by the operator]'
DOCS = [
    ("privacy-policy.html", "legal_privacy_policy.html"),
    ("terms.html", "legal_terms.html"),
]


def main():
    with open(os.path.join(LEGAL, "legal.config.json"), encoding="utf-8") as fh:
        config = json.load(fh)
    values = {k: v for k, v in config.items() if not k.startswith("_")}

    os.makedirs(os.path.join(LEGAL, "dist"), exist_ok=True)
    os.makedirs(RAW, exist_ok=True)

    used = set()
    for source, _ in DOCS:
        with open(os.path.join(LEGAL, source), encoding="utf-8") as fh:
            used.update(re.findall(r"\{\{(\w+)\}\}", fh.read()))

    missing = sorted(k for k in used if not str(values.get(k, "")).strip())
    if missing:
        print(
            "ERROR: documents reference keys with no configured value: "
            + ", ".join(missing),
            file=sys.stderr,
        )
        return 1

    for source, raw_name in DOCS:
        with open(os.path.join(LEGAL, source), encoding="utf-8") as fh:
            html = fh.read()

        def substitute(match):
            key = match.group(1)
            value = str(values.get(key, "")).strip()
            return value if value else PENDING

        page = re.sub(r"\{\{(\w+)\}\}", substitute, html)

        if PENDING in page:
            print(
                f"ERROR: {source} still renders an unfinished marker",
                file=sys.stderr,
            )
            return 1

        with open(os.path.join(LEGAL, "dist", source), "w", encoding="utf-8", newline="\n") as fh:
            fh.write(page)

        # Body-only copy for the app: strip doctype/head/style, keep content.
        body = re.search(r"<main[^>]*>(.*?)</main>", page, re.S)
        content = body.group(1) if body else page
        content = re.sub(r"<h1[^>]*>.*?</h1>", "", content, count=1, flags=re.S)
        content = re.sub(r'<p class="meta">.*?</p>', "", content, count=1, flags=re.S)
        content = content.strip()
        with open(os.path.join(RAW, raw_name), "w", encoding="utf-8", newline="\n") as fh:
            fh.write(content)
        print(f"wrote legal/dist/{source} and res/raw/{raw_name} ({len(content)} chars)")

    unresolved = 0
    for name in os.listdir(RAW):
        if name.startswith("legal_"):
            with open(os.path.join(RAW, name), encoding="utf-8") as fh:
                text = fh.read()
            unresolved += text.count("{{")
            unresolved += text.count(PENDING)
    if unresolved:
        print(f"ERROR: {unresolved} unsubstituted tokens remain", file=sys.stderr)
        return 1
    print("operator:", values.get("operator_legal_name"))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
