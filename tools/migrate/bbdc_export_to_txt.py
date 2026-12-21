#!/usr/bin/env python3
"""不背单词个人生词本导出 → 背单词 App 自定义词书 TXT（PC 端一次性格式转换）。

用法（仅读取本地已导出的文件，不访问网络）：
    python tools/migrate/bbdc_export_to_txt.py --takeout-csv words-2026_12_20-default.csv --output bbdc_newword.txt
    python tools/migrate/bbdc_export_to_txt.py --mcp-json get_words.json --output bbdc_newword.txt

输入：
1. BubeiDanci_takeout 导出的 CSV：默认三列 `序号,单词,释义`（中文 Windows 上通常为 GBK/GB18030 编码，
   macOS/Linux 为 UTF-8）；也兼容两列 `单词,释义` 与可选表头行。
2. bbdc-mcp `get_words` 导出的 JSON：`{"total":N,"returned":N,"words":[{"word":"...","info":"..."}],"mode":"all"}`；
   兼容顶层直接是单词对象数组；释义取 `info`（缺失时依次尝试 `meaning` / `translation` / `interpret`）。

输出：
- UTF-8 无 BOM；每行 `word<TAB>中文释义`；仅换行分隔符 LF；
- 去重（英文单词大小写不敏感，保留首次出现的拼写与释义）；
- 丢掉空单词行、空释义行（例如导出时词典未命中的空值；takeout 的占位符 `-` 会原样保留）。

本脚本只做本地格式转换；不联网、不重试、不读取任何凭据；打印处理统计到标准输出。
"""

from __future__ import annotations

import argparse
import csv
import io
import json
import sys
from dataclasses import dataclass
from pathlib import Path

TAKEOUT_HEADER_WORDS = {"word", "spelling", "english", "单词", "英文", "词汇"}
TAKEOUT_HEADER_MEANINGS = {"interpret", "meaning", "translation", "definition", "释义", "中文", "中文释义", "词义", "解释"}
TAKEOUT_HEADER_INDEXES = {"index", "no", "no.", "id", "序号", "#"}
MCP_MEANING_KEYS = ("info", "meaning", "translation", "interpret")


@dataclass
class ConvertStats:
    total_rows: int = 0
    written: int = 0
    duplicates: int = 0
    skipped_blank_word: int = 0
    skipped_blank_meaning: int = 0


def decode_bytes(data: bytes) -> str:
    """按 BOM / UTF-8 / GB18030 顺序解码本地导出文件字节。"""
    if data.startswith(b"\xef\xbb\xbf"):
        return data[3:].decode("utf-8")
    if data.startswith(b"\xff\xfe"):
        return data[2:].decode("utf-16-le")
    if data.startswith(b"\xfe\xff"):
        return data[2:].decode("utf-16-be")
    try:
        return data.decode("utf-8")
    except UnicodeDecodeError:
        return data.decode("gb18030")


def clean_field(value: object) -> str:
    """去首尾空白；把字段内换行/Tab 折叠为单个空格。"""
    if value is None:
        return ""
    text = str(value).replace("\r\n", "\n").replace("\r", "\n").replace("\t", " ")
    return " ".join(text.split())


def _is_header_row(cells: list[str]) -> bool:
    lowered = [c.strip().lower() for c in cells]
    if not lowered:
        return False
    if lowered[0] in TAKEOUT_HEADER_INDEXES and len(lowered) >= 2 and lowered[1] in TAKEOUT_HEADER_WORDS:
        return True
    if lowered[0] in TAKEOUT_HEADER_WORDS and len(lowered) >= 2 and lowered[1] in TAKEOUT_HEADER_MEANINGS:
        return True
    return False


def parse_takeout_csv(path: str | Path) -> tuple[list[tuple[str, str]], ConvertStats]:
    """解析 BubeiDanci_takeout 导出的 CSV（可能为 GBK/GB18030、UTF-8、带 BOM 或 UTF-16）。"""
    raw = Path(path).read_bytes()
    text = decode_bytes(raw)
    stats = ConvertStats()
    entries: list[tuple[str, str]] = []
    reader = csv.reader(io.StringIO(text, newline=""))
    first_non_empty = True
    for row in reader:
        cells = [c.strip() for c in row]
        if all(c == "" for c in cells):
            continue
        if first_non_empty:
            first_non_empty = False
            if _is_header_row(cells):
                continue
        stats.total_rows += 1
        if len(cells) >= 3 and cells[0].isdigit():
            word, meaning = cells[1], cells[2]
        elif len(cells) >= 2:
            word, meaning = cells[0], cells[1]
        else:
            word, meaning = cells[0], ""
        word = clean_field(word)
        meaning = clean_field(meaning)
        if not word:
            stats.skipped_blank_word += 1
            continue
        if not meaning:
            stats.skipped_blank_meaning += 1
            continue
        entries.append((word, meaning))
    return entries, stats


def parse_mcp_json(path: str | Path) -> tuple[list[tuple[str, str]], ConvertStats]:
    """解析 bbdc-mcp get_words 导出的 JSON。"""
    raw = Path(path).read_bytes()
    text = decode_bytes(raw)
    payload = json.loads(text)
    if isinstance(payload, dict):
        words = payload.get("words")
    elif isinstance(payload, list):
        words = payload
    else:
        raise ValueError("JSON 顶层应为 get_words 返回对象或单词数组")
    if not isinstance(words, list):
        raise ValueError("JSON 缺少 words 数组")

    stats = ConvertStats()
    entries: list[tuple[str, str]] = []
    for item in words:
        stats.total_rows += 1
        if isinstance(item, dict):
            word_raw = item.get("word")
            meaning_raw = ""
            for key in MCP_MEANING_KEYS:
                if item.get(key) not in (None, ""):
                    meaning_raw = item.get(key)
                    break
        elif isinstance(item, str):
            word_raw = item
            meaning_raw = ""
        else:
            word_raw = ""
            meaning_raw = ""
        word = clean_field(word_raw)
        meaning = clean_field(meaning_raw)
        if not word:
            stats.skipped_blank_word += 1
            continue
        if not meaning:
            stats.skipped_blank_meaning += 1
            continue
        entries.append((word, meaning))
    return entries, stats


def dedupe_entries(entries: list[tuple[str, str]], stats: ConvertStats) -> list[tuple[str, str]]:
    """英文拼写大小写不敏感去重，保留首次出现。"""
    seen: set[str] = set()
    result: list[tuple[str, str]] = []
    for word, meaning in entries:
        key = word.casefold()
        if key in seen:
            stats.duplicates += 1
            continue
        seen.add(key)
        result.append((word, meaning))
    return result


def convert_file(input_path: str | Path, kind: str, output_path: str | Path) -> ConvertStats:
    """kind 为 'csv'（takeout CSV）或 'json'（bbdc-mcp JSON）。"""
    if kind == "csv":
        entries, stats = parse_takeout_csv(input_path)
    elif kind == "json":
        entries, stats = parse_mcp_json(input_path)
    else:
        raise ValueError(f"unsupported kind: {kind}")
    unique = dedupe_entries(entries, stats)
    out = Path(output_path)
    out.parent.mkdir(parents=True, exist_ok=True)
    with open(out, "w", encoding="utf-8", newline="") as handle:
        for word, meaning in unique:
            handle.write(f"{word}\t{meaning}\n")
    stats.written = len(unique)
    return stats


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="将不背单词个人生词本导出文件转换为 App 自定义词书 TXT（word<TAB>释义，UTF-8 无 BOM）。",
    )
    source = parser.add_mutually_exclusive_group(required=True)
    source.add_argument("--takeout-csv", metavar="PATH", help="BubeiDanci_takeout 导出的 words-*.csv")
    source.add_argument("--mcp-json", metavar="PATH", help="bbdc-mcp get_words 导出的 JSON 文件")
    parser.add_argument("--output", "-o", metavar="PATH", required=True, help="输出的 TXT 文件路径（UTF-8 无 BOM）")
    return parser


def main(argv: list[str] | None = None) -> int:
    args = build_parser().parse_args(argv)
    kind = "csv" if args.takeout_csv else "json"
    input_path = args.takeout_csv or args.mcp_json
    try:
        stats = convert_file(input_path, kind, args.output)
    except (OSError, ValueError, json.JSONDecodeError) as exc:
        print(f"转换失败：{exc}", file=sys.stderr)
        return 1
    print(
        "转换完成："
        f"输入 {stats.total_rows} 行，写出 {stats.written} 词；"
        f"重复跳过 {stats.duplicates}，空单词跳过 {stats.skipped_blank_word}，空释义跳过 {stats.skipped_blank_meaning}。"
        f"输出：{args.output}"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
