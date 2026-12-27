#!/usr/bin/env python3
"""Cuts the editor's Chinese, Japanese and Korean font out of Noto Sans CJK.

The full font is 18 MB. This keeps the everyday characters of each language
(JIS X 0208 level 1, GB 2312 level 1, Big5 level 1, the 2350 KS X 1001
syllables, kana, bopomofo, punctuation, arrows and ASCII, since numbers and
names stand between them), every character in the engine's own translations, and the per-language shapes that OpenType picks with
'locl', so one file serves all four. Rarer characters fall back to the engine's
Unifont. Run it again when TestDesktopWording finds a translation it cannot draw.

Usage: make-cjk-font.py <NotoSansCJK-Medium.ttc> <OpenGGF checkout> <output.otf>
Needs fonttools. The shipped file came from Noto Sans CJK 2.004.
"""
import json
import pathlib
import subprocess
import sys

ALL = range(0xA1, 0xFF)


def characters(encoding, rows, columns=ALL):
    found = set()
    for row in rows:
        for column in columns:
            try:
                text = bytes([row, column]).decode(encoding)
            except UnicodeDecodeError:
                continue
            if len(text) == 1 and ord(text) > 0x7F:
                found.add(text)
    return found


def everyday():
    big5 = [*range(0x40, 0x7F), *ALL]
    return (characters("euc_jp", range(0xA1, 0xD0))
            | characters("euc_kr", [*range(0xA1, 0xA4), *range(0xB0, 0xC9)])
            | characters("gb2312", [*range(0xA1, 0xAA), *range(0xB0, 0xD8)])
            | characters("big5", range(0xA1, 0xC7), big5)
            | {chr(code) for start, end in ((0x3000, 0x3130), (0xFF01, 0xFF65), (0x2190, 0x2194))
               for code in range(start, end)})


def translated(engine):
    found = set()
    for language in ("ja", "ko", "zh-Hans", "zh-Hant"):
        catalogue = pathlib.Path(engine, "src/main/resources/i18n/locales", language + ".arb")
        for key, text in json.loads(catalogue.read_text(encoding="utf-8")).items():
            if isinstance(text, str) and not key.startswith("@"):
                found |= {c for c in text if ord(c) >= 0x2E80}
    return found


def main(source, engine, output):
    ascii = {chr(code) for code in range(0x20, 0x7F)}
    letters = ascii | {c for c in everyday() | translated(engine) if not 0x370 <= ord(c) < 0x530}  # Noto Sans draws Greek and Cyrillic
    codes = ",".join(f"{ord(c):X}" for c in sorted(letters))
    subprocess.run([sys.executable, "-m", "fontTools.subset", source, "--font-number=0", "--unicodes=" + codes,
                    "--layout-features=locl,ccmp", "--no-hinting", "--desubroutinize", "--output-file=" + output], check=True)


if __name__ == "__main__":
    if len(sys.argv) != 4:
        sys.exit(__doc__)
    main(*sys.argv[1:])
