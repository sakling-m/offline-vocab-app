"""bbdc_export_to_txt.py 的纯标准库单元测试（电脑端运行，不联网、不接触真实账号数据）。

运行：
    python -I tools/migrate/test_bbdc_export_to_txt.py -v
"""

from __future__ import annotations

import io
import json
import sys
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import bbdc_export_to_txt as migrator  # noqa: E402


class TakeoutCsvTests(unittest.TestCase):
    def test_gbk_indexed_csv_with_quoted_comma(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            csv_path = root / "words-2026_12_20-default.csv"
            csv_path.write_bytes(
                "1,apple,n. 苹果\n2,\"banana\",\"n. 香蕉, 香蕉树\"\n3,cat,n. 猫\n".encode("gbk")
            )
            out_path = root / "out.txt"
            stats = migrator.convert_file(csv_path, "csv", out_path)

            self.assertEqual(3, stats.total_rows)
            self.assertEqual(3, stats.written)
            self.assertEqual(0, stats.duplicates)
            data = out_path.read_bytes()
            self.assertFalse(data.startswith(b"\xef\xbb\xbf"))
            self.assertNotIn(b"\r\n", data)
            lines = data.decode("utf-8").split("\n")
            self.assertEqual(["apple\tn. 苹果", "banana\tn. 香蕉, 香蕉树", "cat\tn. 猫", ""], lines)

    def test_utf8_bom_header_case_insensitive_dedupe_and_trim(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            csv_path = root / "words.csv"
            content = "index,word,interpret\n1,Apple,苹果\n2,apple,苹果树\n3, dog , 狗 \n\n"
            csv_path.write_bytes(b"\xef\xbb\xbf" + content.encode("utf-8"))
            out_path = root / "out.txt"
            stats = migrator.convert_file(csv_path, "csv", out_path)

            self.assertEqual(3, stats.total_rows)
            self.assertEqual(2, stats.written)
            self.assertEqual(1, stats.duplicates)
            self.assertEqual(["Apple\t苹果", "dog\t狗"], out_path.read_text(encoding="utf-8").splitlines())

    def test_two_column_csv_and_blank_values(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            csv_path = root / "two.csv"
            csv_path.write_text("word,meaning\ncat,猫\n,\nbird,\n,空单词\n", encoding="utf-8")
            out_path = root / "out.txt"
            stats = migrator.convert_file(csv_path, "csv", out_path)

            self.assertEqual(3, stats.total_rows)
            self.assertEqual(1, stats.written)
            self.assertEqual(1, stats.skipped_blank_word)
            self.assertEqual(1, stats.skipped_blank_meaning)
            self.assertEqual("cat\t猫\n", out_path.read_text(encoding="utf-8"))

    def test_utf16_bom_input_is_decoded(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            csv_path = root / "utf16.csv"
            csv_path.write_bytes(b"\xff\xfe" + "1,word0,释义0\n".encode("utf-16-le"))
            out_path = root / "out.txt"
            stats = migrator.convert_file(csv_path, "csv", out_path)
            self.assertEqual(1, stats.written)
            self.assertEqual("word0\t释义0\n", out_path.read_text(encoding="utf-8"))

    def test_takeout_placeholder_dash_is_kept(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            csv_path = root / "dash.csv"
            csv_path.write_text("1,quokka,-\n2,zealous,a. 热心的\n", encoding="utf-8")
            out_path = root / "out.txt"
            stats = migrator.convert_file(csv_path, "csv", out_path)
            self.assertEqual(2, stats.written)
            self.assertEqual(["quokka\t-", "zealous\ta. 热心的"], out_path.read_text(encoding="utf-8").splitlines())


class McpJsonTests(unittest.TestCase):
    def test_get_words_shape_dedupe_blank_and_newline_collapse(self) -> None:
        payload = {
            "total": 5,
            "returned": 5,
            "mode": "all",
            "words": [
                {"word": "apple", "info": "n. 苹果\nn. 苹果树", "ukpron": "ˈæpl", "updatetime": "1"},
                {"word": "zealous", "info": "a.\t热心的"},
                {"word": "APPLE", "info": "重复"},
                {"word": "  ", "info": "空单词"},
                {"word": "nomae", "info": "   "},
            ],
        }
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            json_path = root / "get_words.json"
            json_path.write_text(json.dumps(payload, ensure_ascii=False), encoding="utf-8")
            out_path = root / "out.txt"
            stats = migrator.convert_file(json_path, "json", out_path)

            self.assertEqual(5, stats.total_rows)
            self.assertEqual(2, stats.written)
            self.assertEqual(1, stats.duplicates)
            self.assertEqual(1, stats.skipped_blank_word)
            self.assertEqual(1, stats.skipped_blank_meaning)
            self.assertEqual(
                ["apple\tn. 苹果 n. 苹果树", "zealous\ta. 热心的"],
                out_path.read_text(encoding="utf-8").splitlines(),
            )

    def test_top_level_list_and_fallback_meaning_keys(self) -> None:
        payload = [
            {"word": "cat", "meaning": "猫"},
            {"word": "dog", "translation": "狗"},
            {"word": "bird", "interpret": "鸟"},
            {"word": "onlyword"},
        ]
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            json_path = root / "list.json"
            json_path.write_text(json.dumps(payload, ensure_ascii=False), encoding="utf-8")
            out_path = root / "out.txt"
            stats = migrator.convert_file(json_path, "json", out_path)

            self.assertEqual(4, stats.total_rows)
            self.assertEqual(3, stats.written)
            self.assertEqual(1, stats.skipped_blank_meaning)
            self.assertEqual(
                ["cat\t猫", "dog\t狗", "bird\t鸟"],
                out_path.read_text(encoding="utf-8").splitlines(),
            )

    def test_invalid_json_raises_value_error(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            json_path = root / "bad.json"
            json_path.write_text("{not json", encoding="utf-8")
            with self.assertRaises(json.JSONDecodeError):
                migrator.convert_file(json_path, "json", root / "out.txt")

    def test_wrong_top_level_shape_raises_value_error(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            json_path = root / "wrong.json"
            json_path.write_text('"just a string"', encoding="utf-8")
            with self.assertRaises(ValueError):
                migrator.convert_file(json_path, "json", root / "out.txt")


class CliAndSecurityTests(unittest.TestCase):
    def test_cli_writes_output_and_reports_summary(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            csv_path = root / "words.csv"
            csv_path.write_text("1,apple,苹果\n2,zealous,热心的\n", encoding="utf-8")
            out_path = root / "nested" / "out.txt"
            stdout = io.StringIO()
            with redirect_stdout(stdout):
                code = migrator.main(["--takeout-csv", str(csv_path), "--output", str(out_path)])
            self.assertEqual(0, code)
            self.assertEqual(["apple\t苹果", "zealous\t热心的"], out_path.read_text(encoding="utf-8").splitlines())
            self.assertIn("写出 2 词", stdout.getvalue())

    def test_cli_rejects_both_or_no_input(self) -> None:
        parser = migrator.build_parser()
        with self.assertRaises(SystemExit) as no_input:
            parser.parse_args(["--output", "x.txt"])
        self.assertEqual(2, no_input.exception.code)
        with self.assertRaises(SystemExit) as both:
            parser.parse_args(["--takeout-csv", "a.csv", "--mcp-json", "b.json", "--output", "x.txt"])
        self.assertEqual(2, both.exception.code)

    def test_cli_returns_error_on_missing_file(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            stderr = io.StringIO()
            with redirect_stderr(stderr):
                code = migrator.main(["--takeout-csv", str(Path(tmp) / "missing.csv"), "--output", str(Path(tmp) / "o.txt")])
            self.assertEqual(1, code)
            self.assertIn("转换失败", stderr.getvalue())

    def test_script_source_has_no_network_or_credential_keywords(self) -> None:
        source = (Path(__file__).resolve().parent / "bbdc_export_to_txt.py").read_text(encoding="utf-8").lower()
        forbidden = (
            "requests",
            "urllib",
            "http.client",
            "httpx",
            "socket",
            "cookie",
            "authorization",
            "bearer",
            "token",
            "password",
            "api_key",
            "secret",
        )
        for keyword in forbidden:
            self.assertNotIn(keyword, source, f"forbidden keyword in migration script: {keyword}")


if __name__ == "__main__":
    unittest.main()
