#!/usr/bin/env python3
"""Tạo bảng tra Hán Việt cho app: mỗi dòng
   <chữ Hán>\t<pinyin không dấu>=<âm Hán Việt>;<pinyin2>=<âm 2>...
Nguồn: hanviet-pinyin-words (MIT), pypinyin (MIT), OpenCC STCharacters (Apache-2.0).
"""
import json
import re
import sys
import unicodedata

from pypinyin import Style, pinyin
from pypinyin.pinyin_dict import pinyin_dict

hv = json.load(open(sys.argv[1], encoding="utf-8"))
st = {}
for line in open(sys.argv[2], encoding="utf-8"):
    parts = line.rstrip("\n").split("\t")
    if len(parts) == 2:
        st[parts[0]] = parts[1].split(" ")


def toneless(p):
    p = p.lower().replace("ü", "v").replace("u:", "v")
    return re.sub(r"[0-9]", "", p)


def readings_tone3(ch):
    out = []
    for r in pinyin(ch, style=Style.TONE3, heteronym=True, neutral_tone_with_five=True)[0]:
        out.append(r.replace("ü", "v"))
    return out


def lookup(trad, tone3):
    entry = hv.get(trad)
    if not entry:
        return None
    if "*" in entry and entry["*"]:
        return entry["*"][0]
    v = entry.get(tone3)
    if v:
        return v[0]
    base = toneless(tone3)
    for k, vals in entry.items():
        if vals and toneless(k) == base:
            return vals[0]
    return None


rows = {}
chars = set(chr(cp) for cp in pinyin_dict.keys()) | set(hv.keys())
for ch in sorted(chars):
    cp = ord(ch)
    if not (0x3400 <= cp <= 0x9FFF or 0xF900 <= cp <= 0xFAFF):
        continue
    trads = [ch] + st.get(ch, [])
    pairs = []
    seen = set()
    for r in readings_tone3(ch):
        if not re.match(r"^[a-zv]+[0-9]?$", r):
            continue
        base = toneless(r)
        if base in seen:
            continue
        val = None
        for t in trads:
            val = lookup(t, r)
            if val:
                break
        if val:
            seen.add(base)
            pairs.append(f"{base}={unicodedata.normalize('NFC', val)}")
    if pairs:
        rows[ch] = ";".join(pairs)

with open(sys.argv[3], "w", encoding="utf-8") as f:
    f.write("# Bảng Hán Việt: chữ\tpinyin=âm Hán Việt;...  Nguồn: hanviet-pinyin-words (MIT), pypinyin (MIT), OpenCC (Apache-2.0)\n")
    for ch, v in rows.items():
        f.write(f"{ch}\t{v}\n")
print("dòng:", len(rows), file=sys.stderr)
