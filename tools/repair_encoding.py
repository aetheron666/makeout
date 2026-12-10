"""Reverse the Windows-1252/UTF-8 double encoding introduced by rewriting files.

Some project files were read with the system ANSI code page and written back as
UTF-8. Every non-ASCII character (em dash, ellipsis, emoji) therefore turned
into the UTF-8 encoding of its cp1252 reading, e.g.:

    "…"  U+2026  ->  "â€¦"
    "📍" U+1F4CD ->  "ðŸ“<U+008D>"

The transform is fully reversible because .NET's 1252 table maps undefined
bytes (0x81, 0x8D, 0x8F, 0x90, 0x9D) to the matching C1 control codes instead of
losing them. Mapping every character back to its cp1252 byte and decoding the
result as UTF-8 restores the original text byte-for-byte.

Usage:  python tools/repair_encoding.py <file> [<file> ...]
"""
import sys

# .NET-style cp1252 map: undefined bytes keep their C1 code point.
REVERSE = {}
for _b in range(256):
    try:
        _ch = bytes([_b]).decode("cp1252")
    except UnicodeDecodeError:
        _ch = chr(_b)
    REVERSE[_ch] = _b


def repair(path: str) -> int:
    with open(path, encoding="utf-8-sig") as fh:
        text = fh.read()

    out = bytearray()
    non_ascii_before = 0
    for ch in text:
        if ord(ch) > 127:
            non_ascii_before += 1
        byte = REVERSE.get(ch)
        if byte is None:
            print(f"ERROR {path}: unmappable character U+{ord(ch):04X}", file=sys.stderr)
            return 1
        out.append(byte)

    try:
        fixed = out.decode("utf-8")
    except UnicodeDecodeError as exc:
        print(f"ERROR {path}: repaired bytes are not valid UTF-8 ({exc})", file=sys.stderr)
        return 1

    if fixed == text:
        print(f"unchanged {path} (no mojibake)")
        return 0

    with open(path, "w", encoding="utf-8", newline="\n") as fh:
        fh.write(fixed)

    non_ascii_after = sum(1 for ch in fixed if ord(ch) > 127)
    print(f"repaired {path}: {non_ascii_before} mangled chars -> {non_ascii_after} real chars")
    return 0


if __name__ == "__main__":
    if len(sys.argv) < 2:
        print(__doc__)
        raise SystemExit(2)
    failures = 0
    for target in sys.argv[1:]:
        failures += repair(target)
    raise SystemExit(1 if failures else 0)
