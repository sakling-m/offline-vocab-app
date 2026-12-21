#!/usr/bin/env python3
"""Validate dict.db against blueprint §6.7 (+ extra integrity checks).

Usage:
    python -I validate_dict.py <dict.db> [--report report.json]

Exit code 0 only if every required check passes. When --report is given, the
validation section is merged into that JSON report (file is rewritten).
"""
from __future__ import annotations

import argparse
import datetime as dt
import json
import random
import re
import sqlite3
import sys
from pathlib import Path

BOOKS = ["zk", "gk", "cet4", "cet6", "ky", "toefl", "ielts", "gre"]
SPELLING_RE = re.compile(r"^[A-Za-z][A-Za-z'-]*$")
FORM_KINDS = {"p", "d", "i", "3", "r", "t", "s"}
SAMPLE_SEED = 19491001


def main() -> int:
    ap = argparse.ArgumentParser(description="Validate dict.db")
    ap.add_argument("db_path")
    ap.add_argument("--report", default=None)
    args = ap.parse_args()

    db_path = Path(args.db_path).resolve()
    if not db_path.exists():
        print(f"ERROR: db not found: {db_path}", file=sys.stderr)
        return 2

    conn = sqlite3.connect(f"file:{db_path.as_posix()}?mode=ro", uri=True)
    conn.row_factory = sqlite3.Row
    checks = []

    def check(name: str, ok: bool, detail: str, required: bool = True):
        checks.append({"name": name, "pass": bool(ok), "required": required, "detail": detail})
        print(f"[{'PASS' if ok else ('FAIL' if required else 'WARN')}] {name}: {detail}")

    # 1. integrity_check
    rows = [r[0] for r in conn.execute("PRAGMA integrity_check")]
    check("integrity_check", rows == ["ok"], f"result={rows}")

    # 2. foreign_key_check
    fk = conn.execute("PRAGMA foreign_key_check").fetchall()
    check("foreign_key_check", len(fk) == 0, f"rows={len(fk)}" + (f" sample={[tuple(r) for r in fk[:3]]}" if fk else ""))

    # 3. user_version / tables
    uv = conn.execute("PRAGMA user_version").fetchone()[0]
    check("user_version_is_1", uv == 1, f"user_version={uv}")
    tables = {r[0] for r in conn.execute("SELECT name FROM sqlite_master WHERE type='table'")}
    required_tables = {"meta", "word", "word_form", "book", "book_word", "word_root", "word_root_rel"}
    check("required_tables_present", required_tables <= tables, f"missing={sorted(required_tables - tables)} tables={sorted(tables)}")

    # 4. books: 8 rows, totals match
    books = conn.execute("SELECT id, code, name, total FROM book ORDER BY id").fetchall()
    codes = [b["code"] for b in books]
    check("eight_books_present", len(books) == 8 and codes == BOOKS, f"books={[(b['code'], b['total']) for b in books]}")
    mismatches = []
    for b in books:
        actual = conn.execute("SELECT COUNT(*) FROM book_word WHERE book_id = ?", (b["id"],)).fetchone()[0]
        if actual != b["total"]:
            mismatches.append((b["code"], b["total"], actual))
    check("book_total_matches_book_word", not mismatches, f"mismatches={mismatches}")

    # 5. no empty translation
    empty_tr = conn.execute("SELECT COUNT(*) FROM word WHERE trim(translation) = ''").fetchone()[0]
    check("no_empty_translation", empty_tr == 0, f"count={empty_tr}")
    literal_n = conn.execute("SELECT COUNT(*) FROM word WHERE translation LIKE '%\\n%' OR definition LIKE '%\\n%'").fetchone()[0]
    check("no_literal_backslash_n_left", literal_n == 0, f"count={literal_n}")
    leading_ws = conn.execute(
        "SELECT COUNT(*) FROM word WHERE translation <> trim(translation) OR translation LIKE '%' || char(10) || char(10) || '%'"
    ).fetchone()[0]
    check("translation_lines_clean", leading_ws == 0, f"count={leading_ws}", required=False)

    # 6. spelling format (blueprint query + stricter)
    bad_fmt = conn.execute(
        "SELECT COUNT(*) FROM word WHERE spelling NOT GLOB '[A-Za-z]*' OR spelling LIKE '% %'"
    ).fetchone()[0]
    check("spelling_format_blueprint", bad_fmt == 0, f"count={bad_fmt}")
    all_spellings = [r[0] for r in conn.execute("SELECT spelling FROM word")]
    bad_strict = [w for w in all_spellings if not SPELLING_RE.match(w)]
    check("spelling_format_strict", not bad_strict, f"count={len(bad_strict)} sample={bad_strict[:5]}", required=False)
    lower_set = {w.lower() for w in all_spellings}
    check("spelling_case_insensitive_unique", len(lower_set) == len(all_spellings), f"rows={len(all_spellings)} distinct_lower={len(lower_set)}")

    # 7. word_form FK (explicit) & kinds
    orphan_forms = conn.execute(
        "SELECT COUNT(*) FROM word_form wf LEFT JOIN word w ON w.id = wf.word_id WHERE w.id IS NULL"
    ).fetchone()[0]
    check("word_form_orphans", orphan_forms == 0, f"count={orphan_forms}")
    bad_kinds = conn.execute(
        "SELECT COUNT(*) FROM word_form WHERE kind NOT IN ('p','d','i','3','r','t','s') OR form = ''"
    ).fetchone()[0]
    check("word_form_kinds_and_nonempty", bad_kinds == 0, f"count={bad_kinds}")
    no_form_words = conn.execute(
        "SELECT COUNT(*) FROM word w WHERE NOT EXISTS (SELECT 1 FROM word_form wf WHERE wf.word_id = w.id)"
    ).fetchone()[0]
    check("words_have_at_least_one_form_info", True, f"words_without_forms={no_form_words} (informational)", required=False)

    # 8. sorting per book: sample positions 1/mid/last + full sequence
    sort_problems = []
    edge_report = {}
    for b in books:
        total = b["total"]
        if total == 0:
            sort_problems.append((b["code"], "empty book"))
            continue
        def frq_at(pos: int):
            return conn.execute(
                "SELECT w.frq FROM book_word bw JOIN word w ON w.id = bw.word_id WHERE bw.book_id=? AND bw.position=?",
                (b["id"], pos),
            ).fetchone()[0]
        p_mid = (total + 1) // 2
        edges = {"first": frq_at(1), "middle": frq_at(p_mid), "last": frq_at(total)}
        edge_report[b["code"]] = edges
        seq = [(r["position"], r["frq"]) for r in conn.execute(
            "SELECT bw.position, w.frq FROM book_word bw JOIN word w ON w.id = bw.word_id WHERE bw.book_id=? ORDER BY bw.position",
            (b["id"],),
        )]
        positions = [p for p, _ in seq]
        if positions != list(range(1, total + 1)):
            sort_problems.append((b["code"], "positions not contiguous"))
        # NULL must come last; non-null frq must be non-decreasing
        seen_null = False
        prev = None
        for p, frq in seq:
            if frq is None:
                seen_null = True
                continue
            if seen_null:
                sort_problems.append((b["code"], f"non-null frq after NULL at position {p}"))
                break
            if prev is not None and frq < prev:
                sort_problems.append((b["code"], f"frq decreases at position {p}: {prev} -> {frq}"))
                break
            prev = frq
        edges_vals = [edges["first"], edges["middle"], edges["last"]]
        non_null_edges = [(k, v) for k, v in edges.items() if v is not None]
        # sampled edges must not decrease among non-null, and last non-null <= ... ; note last is usually NULL
        if any(non_null_edges[i][1] > non_null_edges[i + 1][1] for i in range(len(non_null_edges) - 1)):
            sort_problems.append((b["code"], f"edge samples decrease: {edges}"))
    check("book_sort_frq_non_decreasing_null_last", not sort_problems, f"problems={sort_problems[:5]} edges={edge_report}")

    # 9. meta consistency
    meta = {r["key"]: r["value"] for r in conn.execute("SELECT key, value FROM meta")}
    word_count = conn.execute("SELECT COUNT(*) FROM word").fetchone()[0]
    meta_ok = (
        meta.get("word_count") == str(word_count)
        and bool(meta.get("dict_version"))
        and bool(meta.get("source_sha256"))
        and bool(meta.get("built_at"))
    )
    check("meta_consistent", meta_ok, f"meta.word_count={meta.get('word_count')} actual={word_count} dict_version={meta.get('dict_version')}")

    # 10. word_root tables
    root_count = conn.execute("SELECT COUNT(*) FROM word_root").fetchone()[0]
    rel_count = conn.execute("SELECT COUNT(*) FROM word_root_rel").fetchone()[0]
    orphan_rel = conn.execute(
        "SELECT COUNT(*) FROM word_root_rel r LEFT JOIN word w ON w.id=r.word_id LEFT JOIN word_root rr ON rr.id=r.root_id "
        "WHERE w.id IS NULL OR rr.id IS NULL"
    ).fetchone()[0]
    check("word_root_tables_populated", root_count > 0 and rel_count > 0 and orphan_rel == 0,
          f"roots={root_count} relations={rel_count} orphan_rel={orphan_rel}")

    # 11. text sanity: replacement chars / control chars
    bad_text = 0
    for r in conn.execute("SELECT spelling, translation, definition FROM word"):
        for v in (r["spelling"], r["translation"], r["definition"]):
            if "\ufffd" in v or any(ord(ch) < 32 and ch not in "\n\t" for ch in v):
                bad_text += 1
                break
    check("no_replacement_or_control_chars", bad_text == 0, f"count={bad_text}")

    # 12. sample 10 words per book (human inspection)
    samples = {}
    print("\n--- 抽样 10 词/书（单词 | 音标 | 释义第一行）---")
    for b in books:
        rows = conn.execute(
            "SELECT bw.position, w.spelling, w.phonetic, w.translation, w.frq FROM book_word bw JOIN word w ON w.id=bw.word_id "
            "WHERE bw.book_id=? ORDER BY bw.position",
            (b["id"],),
        ).fetchall()
        rng = random.Random(SAMPLE_SEED + b["id"])
        picks = sorted(rng.sample(range(len(rows)), k=min(10, len(rows))))
        out = []
        print(f"[{b['code']}] {b['name']} total={b['total']}")
        for pi in picks:
            r = rows[pi]
            first = r["translation"].split("\n")[0]
            out.append({"position": r["position"], "word": r["spelling"], "phonetic": r["phonetic"], "first_line": first, "frq": r["frq"]})
            print(f"  {r['position']:>5} {r['spelling']:<22} /{r['phonetic']}/  {first}")
        samples[b["code"]] = out

    # Check sampled first lines are non-empty and contain CJK or at least printable content
    empty_first = sum(1 for arr in samples.values() for s in arr if not s["first_line"].strip())
    check("sample_first_lines_nonempty", empty_first == 0, f"empty={empty_first}")

    size = db_path.stat().st_size
    print(f"\ndict.db size: {size} bytes")
    required_failed = [c for c in checks if c["required"] and not c["pass"]]
    all_passed = not required_failed
    print(f"RESULT: {'ALL REQUIRED CHECKS PASSED' if all_passed else 'FAILED: ' + ', '.join(c['name'] for c in required_failed)}")

    if args.report:
        rp = Path(args.report).resolve()
        if rp.exists():
            report = json.loads(rp.read_text(encoding="utf-8"))
        else:
            report = {}
        report["validation"] = {
            "validated_at": dt.datetime.now(dt.timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z"),
            "db_path": str(db_path),
            "db_size": size,
            "all_passed": all_passed,
            "checks": checks,
            "edge_samples": edge_report,
            "samples": samples,
        }
        rp.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
        print(f"report updated: {rp}")

    conn.close()
    return 0 if all_passed else 1


if __name__ == "__main__":
    raise SystemExit(main())
