#!/usr/bin/env python3
"""
Перевірка словників: усі файли є в index.txt (і навпаки), табуляція, дублікати ключів
(у межах розділу, по всіх файлах), цифри поза {n} у ключах, плейсхолдери в перекладі,
яких немає в ключі, незакриті §-коди в кінці.
Запуск: python3 tools/check_dict.py
"""
import os, re, sys
root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
d = os.path.join(root, "src/main/resources/assets/skyblockua/dict")
NUM = re.compile(r'(?<![A-Za-z0-9])[+-]?(?:\d{1,3}(?:,\d{3})+|\d+)(?:\.\d+)?(?:[kKmMbB](?![A-Za-z]))?%?')
PH = re.compile(r'\{(\d+|item2?|any2?|stat2?|known2?|rabbit2?|npc2?|roman2?)\}')
# генеровані файли: дублікати з ними — лише попередження (генератор перезапише файл)
GENERATED = {"rarity.tsv", "reforges.tsv"}


def section(name):
    for p, s in (("names", "NAMES"), ("labels", "LABELS"), ("tokens", "TOKENS"), ("armor_sets", "ARMOR_SETS"),
                 ("npcs", "NPCS"), ("stats", "STATS"), ("rabbits", "RABBITS"), ("reforges", "REFORGES"),
                 ("patterns", "PATTERNS"), ("armor_pieces", "PIECES")):
        if name.startswith(p):
            return s
    return "LINES"


problems = 0
index = [l.strip() for l in open(os.path.join(d, "index.txt"), encoding="utf-8") if l.strip() and not l.startswith("#")]
on_disk = set()
for dirpath, _, files in os.walk(d):
    for f in files:
        rel = os.path.relpath(os.path.join(dirpath, f), d).replace(os.sep, "/")
        if rel not in ("index.txt",):
            on_disk.add(rel)
for rel in sorted(on_disk - set(index)):
    print(f"{rel}: not listed in index.txt"); problems += 1
for rel in index:
    if rel not in on_disk:
        print(f"{rel}: listed in index.txt but missing"); problems += 1

seen = {}   # (розділ, ключ) -> (файл, рядок, значення)
for name in index:
    path = os.path.join(d, name)
    if not os.path.exists(path) or not name.endswith(".tsv"):
        continue
    sec = section(name)
    for n, line in enumerate(open(path, encoding="utf-8"), 1):
        line = line.rstrip("\n")
        line = re.sub(r'\\u([0-9a-fA-F]{4})', lambda m: chr(int(m.group(1), 16)), line)
        if not line.strip() or line == "#" or line.startswith("# "):
            continue
        if "\t" not in line:
            print(f"{name}:{n}: no TAB: {line!r}"); problems += 1; continue
        k, v = line.split("\t", 1)
        v = v.split("\t")[0] if sec not in ("REFORGES",) else v
        k = " ".join(k.split())
        if sec != "PIECES":
            prev = seen.get((sec, k))
            if prev:
                where = f"{prev[0]}:{prev[1]}"
                same = "same value" if prev[2] == v else "DIFFERENT value"
                if name in GENERATED or prev[0] in GENERATED:
                    print(f"{name}:{n}: warning, duplicate of {where} ({same}): {k}")
                else:
                    print(f"{name}:{n}: duplicate of {where} ({same}): {k}"); problems += 1
            seen[(sec, k)] = (name, n, v)
        stripped = PH.sub("", k)
        if NUM.search(stripped) and sec not in ("LABELS", "TOKENS", "NPCS"):
            # рядок шукається й дослівно, тож такий ключ працює лише для цього самого числа
            print(f"{name}:{n}: warning, digits in key outside {{n}} (matches only this exact number): {k}")
        kp = set(PH.findall(k)); vp = set(PH.findall(v))
        if not vp <= kp:
            print(f"{name}:{n}: value uses placeholders not in key: {k} -> {v}"); problems += 1
        if kp and vp != kp and sec not in ("LABELS", "TOKENS", "NPCS"):
            print(f"{name}:{n}: warning, value drops placeholders {kp - vp}: {k}")
        if v.rstrip().endswith("§"):
            print(f"{name}:{n}: dangling § at end"); problems += 1
print("OK" if problems == 0 else f"{problems} problems")
sys.exit(1 if problems else 0)
