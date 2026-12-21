#!/usr/bin/env python3
"""Build offline dict.db from ECDICT (ecdict.csv + wordroot.txt).

Usage:
    python -I build_dict.py <ecdict.csv> <out dict.db> <report.json>
        [--wordroot wordroot.txt] [--license LICENSE] [--built-at ISO8601]

Only Python standard library is used. Inputs are read-only; output db is built in
a temporary file in the same directory and atomically replaced at the end.
"""
from __future__ import annotations

import argparse
import collections
import csv
import datetime as dt
import hashlib
import json
import os
import random
import re
import sqlite3
import sys
import tempfile
from pathlib import Path

csv.field_size_limit(sys.maxsize)

BOOKS = [
    ("zk", "中考"),
    ("gk", "高考"),
    ("cet4", "四级"),
    ("cet6", "六级"),
    ("ky", "考研"),
    ("toefl", "托福"),
    ("ielts", "雅思"),
    ("gre", "GRE"),
]
BOOK_CODES = [c for c, _ in BOOKS]
WORD_RE = re.compile(r"^[A-Za-z][A-Za-z'-]*$")
FORM_KINDS = ("p", "d", "i", "3", "r", "t", "s")
EXPECTED_SIZES = {
    "ecdict.csv": 66009548,
    "wordroot.txt": 370702,
    "LICENSE": 1063,
}
DICT_VERSION = "ecdict-2026-12-20"
SAMPLE_SEED = 20261220

DDL = """
CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT NOT NULL);

CREATE TABLE word(
  id          INTEGER PRIMARY KEY,
  spelling    TEXT    NOT NULL UNIQUE COLLATE NOCASE,
  sw          TEXT    NOT NULL,
  phonetic    TEXT    NOT NULL DEFAULT '',
  definition  TEXT    NOT NULL DEFAULT '',
  translation TEXT    NOT NULL,
  pos         TEXT    NOT NULL DEFAULT '',
  collins     INTEGER NOT NULL DEFAULT 0,
  oxford      INTEGER NOT NULL DEFAULT 0,
  bnc         INTEGER,
  frq         INTEGER,
  tag         TEXT    NOT NULL DEFAULT ''
);

CREATE TABLE word_form(
  id      INTEGER PRIMARY KEY,
  word_id INTEGER NOT NULL REFERENCES word(id) ON DELETE CASCADE,
  kind    TEXT    NOT NULL,
  form    TEXT    NOT NULL
);

CREATE TABLE book(
  id    INTEGER PRIMARY KEY,
  code  TEXT NOT NULL UNIQUE,
  name  TEXT NOT NULL,
  total INTEGER NOT NULL
);

CREATE TABLE book_word(
  book_id  INTEGER NOT NULL REFERENCES book(id),
  word_id  INTEGER NOT NULL REFERENCES word(id),
  position INTEGER NOT NULL,
  PRIMARY KEY(book_id, word_id)
);

-- F15 词根词缀（来源 ECDICT wordroot.txt，MIT）
CREATE TABLE word_root(
  id        INTEGER PRIMARY KEY,
  root      TEXT NOT NULL UNIQUE,
  meaning   TEXT NOT NULL DEFAULT '',
  class     TEXT NOT NULL DEFAULT '',
  origin    TEXT NOT NULL DEFAULT '',
  synonyms  TEXT NOT NULL DEFAULT '',
  antonyms  TEXT NOT NULL DEFAULT '',
  examples  TEXT NOT NULL DEFAULT '[]'
);

CREATE TABLE word_root_rel(
  word_id INTEGER NOT NULL REFERENCES word(id) ON DELETE CASCADE,
  root_id INTEGER NOT NULL REFERENCES word_root(id) ON DELETE CASCADE,
  PRIMARY KEY(word_id, root_id)
);
"""

INDEXES = """
CREATE INDEX idx_word_frq ON word(frq);
CREATE INDEX idx_word_sw  ON word(sw);
CREATE INDEX idx_word_form_word ON word_form(word_id);
CREATE INDEX idx_word_form_form ON word_form(form COLLATE NOCASE);
CREATE INDEX idx_book_word_pos ON book_word(book_id, position);
CREATE INDEX idx_word_root_rel_root ON word_root_rel(root_id);
"""


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def git_blob_sha1(path: Path) -> str:
    size = path.stat().st_size
    h = hashlib.sha1()
    h.update(f"blob {size}\0".encode("ascii"))
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def clean_text(raw: str) -> str:
    """ECDICT uses literal backslash-n separators; normalise to real newlines and trim each line."""
    text = (raw or "").replace("\\r\\n", "\n").replace("\\n", "\n").replace("\\r", "\n")
    text = text.replace("\r\n", "\n").replace("\r", "\n")
    lines = [ln.strip() for ln in text.split("\n")]
    lines = [ln for ln in lines if ln]
    return "\n".join(lines)


def to_int(raw: str, default=None):
    raw = (raw or "").strip()
    if raw == "":
        return default
    try:
        return int(raw)
    except ValueError:
        return default


def to_rank(raw: str):
    """frq / bnc: ECDICT stores 0 (or empty) for 'unranked'; store NULL so sorting puts them last."""
    v = to_int(raw, None)
    if v is None or v <= 0:
        return None
    return v


def parse_exchange(raw: str):
    """Return (forms, lemma_entries, anomalies). forms: list[(kind, value)] forward forms."""
    forms = []
    lemma_entries = []
    anomalies = []
    for item in (raw or "").split("/"):
        item = item.strip()
        if not item:
            continue
        if ":" not in item:
            anomalies.append(item)
            continue
        kind, value = item.split(":", 1)
        kind = kind.strip()
        value = value.strip()
        if kind in FORM_KINDS:
            if value:
                forms.append((kind, value))
        elif kind == "0":
            if value:
                lemma_entries.append(("lemma", value))
        elif kind == "1":
            if value:
                lemma_entries.append(("transform", value))
        else:
            anomalies.append(item)
    return forms, lemma_entries, anomalies


def load_wordroot(path: Path):
    with path.open("r", encoding="utf-8") as f:
        data = json.load(f)
    if not isinstance(data, dict):
        raise SystemExit("wordroot.txt: top-level JSON must be an object")
    rows = []
    for key in sorted(data.keys()):
        v = data[key]
        if not isinstance(v, dict):
            continue
        examples = v.get("example") or []
        if isinstance(examples, str):
            examples = [examples]
        examples = [str(e).strip() for e in examples if str(e).strip()]

        def as_text(val):
            if val is None:
                return ""
            if isinstance(val, list):
                return ", ".join(str(x) for x in val)
            return str(val).strip()

        root_text = str(v.get("root") or key).strip() or str(key).strip()
        rows.append(
            {
                "root": root_text,
                "meaning": as_text(v.get("meaning")),
                "class": as_text(v.get("class")),
                "origin": as_text(v.get("origin")),
                "synonyms": as_text(v.get("synonyms")),
                "antonyms": as_text(v.get("antonyms")),
                "examples": examples,
            }
        )
    # Deduplicate by root text, keep first
    seen = set()
    unique = []
    for r in rows:
        if r["root"] in seen:
            continue
        seen.add(r["root"])
        unique.append(r)
    return unique


def main() -> int:
    ap = argparse.ArgumentParser(description="Build dict.db from ECDICT")
    ap.add_argument("csv_path")
    ap.add_argument("out_db")
    ap.add_argument("report_json")
    ap.add_argument("--wordroot", default=None)
    ap.add_argument("--license", dest="license_path", default=None)
    ap.add_argument("--built-at", default=None, help="ISO8601 UTC timestamp; default now")
    args = ap.parse_args()

    csv_path = Path(args.csv_path).resolve()
    out_db = Path(args.out_db).resolve()
    report_path = Path(args.report_json).resolve()
    script_dir = Path(__file__).resolve().parent
    wordroot_path = Path(args.wordroot).resolve() if args.wordroot else csv_path.parent / "wordroot.txt"
    license_path = Path(args.license_path).resolve() if args.license_path else csv_path.parent / "LICENSE"

    for p, label in ((csv_path, "ecdict.csv"), (wordroot_path, "wordroot.txt"), (license_path, "LICENSE")):
        if not p.exists():
            print(f"ERROR: missing {label}: {p}", file=sys.stderr)
            return 2

    built_at = args.built_at or dt.datetime.now(dt.timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z")

    report = {
        "dict_version": DICT_VERSION,
        "generated_at": dt.datetime.now(dt.timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z"),
        "built_at": built_at,
        "inputs": {},
        "filtering": {},
        "books": [],
        "word_forms": {},
        "word_roots": {},
        "output": {},
        "anomalies": {},
    }

    for name, p in (("ecdict.csv", csv_path), ("wordroot.txt", wordroot_path), ("LICENSE", license_path)):
        size = p.stat().st_size
        report["inputs"][name] = {
            "path": str(p),
            "size": size,
            "expected_size": EXPECTED_SIZES.get(name),
            "size_matches": size == EXPECTED_SIZES.get(name),
            "sha256": sha256_file(p),
            "git_blob_sha1": git_blob_sha1(p),
        }
    if not report["inputs"]["ecdict.csv"]["size_matches"]:
        print("ERROR: ecdict.csv size mismatch; refusing to build", file=sys.stderr)
        return 3

    # ---------- pass 1: read & filter ----------
    stats = collections.Counter()
    raw_tag_counts = collections.Counter()
    rejected_samples = []
    selected = {}  # lower -> record
    duplicate_cases = []

    with csv_path.open("r", encoding="utf-8", newline="") as f:
        reader = csv.DictReader(f)
        expected_cols = ["word", "phonetic", "definition", "translation", "pos",
                         "collins", "oxford", "tag", "bnc", "frq", "exchange", "detail", "audio"]
        if reader.fieldnames != expected_cols:
            print(f"ERROR: unexpected CSV header: {reader.fieldnames}", file=sys.stderr)
            return 4
        for row in reader:
            stats["raw_rows"] += 1
            raw_word = row["word"] or ""
            tags = (row["tag"] or "").split()
            for t in tags:
                raw_tag_counts[t] += 1
            if not WORD_RE.match(raw_word):
                stats["rejected_spelling"] += 1
                if len(rejected_samples) < 20:
                    rejected_samples.append({"word": raw_word[:60], "reason": "spelling"})
                continue
            stats["passed_spelling"] += 1
            raw_tr = row["translation"] or ""
            if "\\n" in raw_tr:
                stats["translation_with_literal_backslash_n"] += 1
            if "\n" in raw_tr:
                stats["translation_with_real_newline"] += 1
            translation = clean_text(raw_tr)
            if not translation:
                stats["rejected_empty_translation"] += 1
                if len(rejected_samples) < 20:
                    rejected_samples.append({"word": raw_word, "reason": "empty_translation"})
                continue
            stats["passed_translation"] += 1
            word_tags = [t for t in BOOK_CODES if t in tags]
            if not word_tags:
                stats["rejected_untagged"] += 1
                continue
            stats["passed_tag"] += 1

            definition = clean_text(row["definition"])
            phonetic = clean_text(row["phonetic"]).replace("\n", " ")
            key = raw_word.lower()
            record = {
                "spelling": raw_word,
                "sw": re.sub(r"[^a-z0-9]", "", key),
                "phonetic": phonetic,
                "definition": definition,
                "translation": translation,
                "pos": (row["pos"] or "").strip(),
                "collins": to_int(row["collins"], 0) or 0,
                "oxford": to_int(row["oxford"], 0) or 0,
                "bnc": to_rank(row["bnc"]),
                "frq": to_rank(row["frq"]),
                "tag": " ".join(word_tags),
                "tags_all": " ".join(tags),
                "exchange": (row["exchange"] or "").strip(),
            }
            prev = selected.get(key)
            if prev is None:
                selected[key] = record
                continue
            stats["duplicates_case_insensitive"] += 1
            duplicate_cases.append([prev["spelling"], record["spelling"]])
            prev_score = (bool(prev["phonetic"]), bool(prev["definition"]))
            new_score = (bool(record["phonetic"]), bool(record["definition"]))
            if new_score > prev_score:
                selected[key] = record

    stats["selected_unique"] = len(selected)
    report["filtering"] = {
        "counts": dict(stats),
        "raw_tag_distribution": dict(sorted(raw_tag_counts.items(), key=lambda kv: (-kv[1], kv[0]))),
        "target_tag_distribution_raw": {c: raw_tag_counts.get(c, 0) for c in BOOK_CODES},
        "duplicate_cases": duplicate_cases[:20],
        "rejected_samples": rejected_samples,
    }

    # deterministic ids: alphabetical (case-insensitive, then original)
    ordered = sorted(selected.values(), key=lambda r: (r["spelling"].lower(), r["spelling"]))
    spelling_to_id = {r["spelling"].lower(): i + 1 for i, r in enumerate(ordered)}

    # ---------- word forms ----------
    form_set = set()
    form_anomalies = []
    reverse_added = 0
    for r in ordered:
        wid = spelling_to_id[r["spelling"].lower()]
        base_key = r["spelling"].lower()
        forms, lemma_entries, anomalies = parse_exchange(r["exchange"])
        if anomalies and len(form_anomalies) < 20:
            form_anomalies.append({"word": r["spelling"], "exchange": r["exchange"][:120], "anomalies": anomalies[:5]})
        for kind, value in forms:
            form = value.strip()
            if not form or form.lower() == base_key:
                continue
            form_set.add((wid, kind, form))
        lemma = None
        transform_kinds = []
        for tag, value in lemma_entries:
            if tag == "lemma":
                lemma = value.strip().lower()
            elif tag == "transform":
                transform_kinds.extend(ch for ch in value.strip() if ch in FORM_KINDS)
        if lemma and lemma != base_key:
            lemma_id = spelling_to_id.get(lemma)
            if lemma_id is not None:
                for kind in transform_kinds:
                    before = len(form_set)
                    form_set.add((lemma_id, kind, r["spelling"]))
                    if len(form_set) > before:
                        reverse_added += 1
    form_rows = sorted(form_set, key=lambda t: (t[0], t[1], t[2].lower(), t[2]))

    # ---------- word roots ----------
    root_rows_raw = load_wordroot(wordroot_path)
    root_rows = []
    root_rel_set = set()
    root_example_hits = 0
    root_example_total = 0
    for idx, rr in enumerate(root_rows_raw, start=1):
        examples_json = json.dumps(rr["examples"], ensure_ascii=False)
        root_rows.append((idx, rr["root"], rr["meaning"], rr["class"], rr["origin"], rr["synonyms"], rr["antonyms"], examples_json))
        for ex in rr["examples"]:
            root_example_total += 1
            wid = spelling_to_id.get(ex.strip().lower())
            if wid is not None:
                root_rel_set.add((wid, idx))
                root_example_hits += 1
    root_rel_rows = sorted(root_rel_set)
    words_with_roots = len({w for w, _ in root_rel_rows})

    # ---------- books ----------
    book_rows = []
    book_word_rows = []
    book_report = []
    for book_id, (code, name) in enumerate(BOOKS, start=1):
        candidates = [r for r in ordered if code in r["tag"].split()]
        candidates.sort(key=lambda r: (
            r["frq"] is None,
            r["frq"] if r["frq"] is not None else 0,
            r["spelling"].lower(),
            r["spelling"],
        ))
        book_rows.append((book_id, code, name, len(candidates)))
        for pos, r in enumerate(candidates, start=1):
            book_word_rows.append((book_id, spelling_to_id[r["spelling"].lower()], pos))
        rng = random.Random(SAMPLE_SEED + book_id)
        picks = sorted(rng.sample(range(len(candidates)), k=min(10, len(candidates))))
        samples = []
        for pi in picks:
            r = candidates[pi]
            samples.append({
                "position": pi + 1,
                "word": r["spelling"],
                "phonetic": r["phonetic"],
                "first_translation_line": r["translation"].split("\n")[0],
                "frq": r["frq"],
            })
        edge_samples = []
        for label, pos in (("first", 1), ("middle", (len(candidates) + 1) // 2), ("last", len(candidates))):
            if 0 < pos <= len(candidates):
                r = candidates[pos - 1]
                edge_samples.append({"where": label, "position": pos, "word": r["spelling"], "frq": r["frq"]})
        book_report.append({
            "id": book_id,
            "code": code,
            "name": name,
            "total": len(candidates),
            "with_frq": sum(1 for r in candidates if r["frq"] is not None),
            "without_frq": sum(1 for r in candidates if r["frq"] is None),
            "edge_samples": edge_samples,
            "samples": samples,
        })

    # ---------- write db ----------
    out_db.parent.mkdir(parents=True, exist_ok=True)
    fd, tmp_name = tempfile.mkstemp(prefix="dict-", suffix=".db.tmp", dir=str(out_db.parent))
    os.close(fd)
    tmp_path = Path(tmp_name)
    try:
        conn = sqlite3.connect(str(tmp_path))
        conn.execute("PRAGMA foreign_keys = ON")
        conn.executescript(DDL)
        conn.executemany(
            "INSERT INTO word(id, spelling, sw, phonetic, definition, translation, pos, collins, oxford, bnc, frq, tag)"
            " VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
            [
                (i + 1, r["spelling"], r["sw"], r["phonetic"], r["definition"], r["translation"],
                 r["pos"], r["collins"], r["oxford"], r["bnc"], r["frq"], r["tag"])
                for i, r in enumerate(ordered)
            ],
        )
        conn.executemany(
            "INSERT INTO word_form(id, word_id, kind, form) VALUES (?,?,?,?)",
            [(i + 1, wid, kind, form) for i, (wid, kind, form) in enumerate(form_rows)],
        )
        conn.executemany("INSERT INTO book(id, code, name, total) VALUES (?,?,?,?)", book_rows)
        conn.executemany("INSERT INTO book_word(book_id, word_id, position) VALUES (?,?,?)", book_word_rows)
        conn.executemany(
            "INSERT INTO word_root(id, root, meaning, class, origin, synonyms, antonyms, examples) VALUES (?,?,?,?,?,?,?,?)",
            root_rows,
        )
        conn.executemany("INSERT INTO word_root_rel(word_id, root_id) VALUES (?,?)", root_rel_rows)
        meta = {
            "dict_version": DICT_VERSION,
            "source_sha256": report["inputs"]["ecdict.csv"]["sha256"],
            "source_git_blob_sha1": report["inputs"]["ecdict.csv"]["git_blob_sha1"],
            "source_size": str(report["inputs"]["ecdict.csv"]["size"]),
            "wordroot_sha256": report["inputs"]["wordroot.txt"]["sha256"],
            "built_at": built_at,
            "word_count": str(len(ordered)),
            "word_form_count": str(len(form_rows)),
            "book_count": str(len(book_rows)),
            "word_root_count": str(len(root_rows)),
            "word_root_rel_count": str(len(root_rel_rows)),
            "license": "MIT (ECDICT, Copyright (c) 2025 Linwei)",
        }
        conn.executemany("INSERT INTO meta(key, value) VALUES (?,?)", sorted(meta.items()))
        conn.executescript(INDEXES)
        conn.execute("PRAGMA user_version = 1")
        conn.commit()
        conn.execute("VACUUM")
        conn.execute("ANALYZE")
        conn.commit()
        conn.close()
        os.replace(tmp_path, out_db)
    finally:
        if tmp_path.exists():
            tmp_path.unlink()

    report["books"] = book_report
    report["word_forms"] = {
        "count": len(form_rows),
        "forward_forms": sum(1 for r in ordered if any(True for _ in parse_exchange(r["exchange"])[0])),
        "reverse_added_from_lemma_rows": reverse_added,
        "unique_base_words_with_forms": len({w for w, _, _ in form_rows}),
        "kind_distribution": dict(sorted(collections.Counter(k for _, k, _ in form_rows).items())),
        "anomalies_sample": form_anomalies,
    }
    report["word_roots"] = {
        "count": len(root_rows),
        "class_distribution": dict(collections.Counter(r[3] or "(empty)" for r in root_rows).most_common()),
        "example_total": root_example_total,
        "example_hits_in_kept_words": root_example_hits,
        "relation_count": len(root_rel_rows),
        "words_with_roots": words_with_roots,
    }
    report["anomalies"] = {
        "translation_with_literal_backslash_n": stats["translation_with_literal_backslash_n"],
        "translation_with_real_newline": stats["translation_with_real_newline"],
        "rejected_spelling_samples": rejected_samples,
        "form_anomalies_sample": form_anomalies,
    }
    report["output"] = {
        "dict_db": str(out_db),
        "size": out_db.stat().st_size,
        "sha256": sha256_file(out_db),
    }
    report_path.parent.mkdir(parents=True, exist_ok=True)
    report_path.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")

    print(f"built {out_db} ({out_db.stat().st_size} bytes)")
    print(f"words={len(ordered)} forms={len(form_rows)} books={[(c, n) for _, c, _, n in book_rows]}")
    print(f"roots={len(root_rows)} root_rels={len(root_rel_rows)} words_with_roots={words_with_roots}")
    print(f"report: {report_path}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
