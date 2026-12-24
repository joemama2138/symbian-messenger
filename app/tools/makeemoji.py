#!/usr/bin/env python3
"""Makes res/emoji16.png and res/emoji24.png from Twemoji pictures (needs Pillow).

Pictures: https://github.com/jdecked/twemoji, assets/72x72, licensed CC BY 4.0.
Usage: makeemoji.py folder-with-pngs   The order comes from Emoji.CODES in the app.
"""
import os
import re
import sys

from PIL import Image

root = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")
source = open(os.path.join(root, "src/nokiamsg/Emoji.java"), encoding="utf-8").read()
codes = "".join(re.findall(r'"([0-9a-f ]+)"', source.split("CODES =")[1].split(";")[0])).split()
for size, count in ((16, len(codes)), (24, 18)):
    sheet = Image.new("RGBA", (size * count, size))
    for i, code in enumerate(codes[:count]):
        icon = Image.open(os.path.join(sys.argv[1], code + ".png")).convert("RGBA")
        sheet.paste(icon.resize((size, size), Image.LANCZOS), (i * size, 0))
    sheet.save(os.path.join(root, "res/emoji%d.png" % size), optimize=True)
