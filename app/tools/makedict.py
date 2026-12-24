#!/usr/bin/env python3
"""Makes res/pl.dic and res/en.dic, the T9 dictionaries, from word frequency lists.

Lists: https://github.com/hermitdave/FrequencyWords (content/2018, *_50k.txt),
content licensed CC BY-SA 4.0.   Usage: makedict.py list.txt out.dic max-words
File: 4 bytes length of the rest, then per word: letters, rank, one code per letter.
Words are sorted by their keys, then by falling rank.
"""
import math
import sys

ALPHA = "abcdefghijklmnopqrstuvwxyząćęłńóśżź"
KEYS = "22233344455566677778889999" + "223566799"
SINGLE = set("aiouwz")

rows = [line.split() for line in open(sys.argv[1], encoding="utf-8")]
total = sum(int(r[1]) for r in rows if len(r) == 2)
words = {}
for word, count in (r for r in rows if len(r) == 2):
    if len(words) < int(sys.argv[3]) and len(word) <= 24 and all(c in ALPHA for c in word) \
            and (len(word) > 1 or word in SINGLE):
        words[word] = max(1, min(255, round(12 * math.log(int(count) / total * 1e9))))
key = lambda w: "".join(KEYS[ALPHA.index(c)] for c in w)
out = b"".join(bytes([len(w), words[w]] + [ALPHA.index(c) for c in w])
               for w in sorted(words, key=lambda w: (key(w), -words[w], w)))
with open(sys.argv[2], "wb") as f:
    f.write(len(out).to_bytes(4, "big") + out)
print(len(words), "words,", len(out), "bytes")
