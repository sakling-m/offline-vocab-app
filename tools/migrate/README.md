# tools/migrate · 不背单词个人生词本一次性迁移（PC 端）

本目录只做**本地格式转换**：把你自己用导出工具得到的生词本文件转换为 App「导入词书」可直接读取的 TXT，
再由 App 导入为自定义词书（U6 / M7.5）。不联网，不包含任何账号凭据，不做日常同步。

## 1. 准备导出文件（任选其一）

- **首选：BubeiDanci_takeout**：按该工具 README 在 PC 上导出 `words-YYYY_MM_DD-*.csv`（三列：序号、单词、释义；
  中文 Windows 上为 GBK 编码，macOS/Linux 为 UTF-8）。
- **备选：bbdc-mcp**：调用 `get_words`（不传 `count` 获取全部）保存其返回的 JSON，结构为
  `{"total":N,"returned":N,"words":[{"word":"...","info":"..."}],"mode":"all"}`。

> 导出工具属于外部仓库，本脚本不调用它们、不代为登录、不保存任何登录态；
> 请仅迁移**自己的**数据一次，导出工具的登录凭据按该工具说明自行处理，不要写入本目录任何文件或产物。

## 2. 转换为 App 导入用 TXT

在本工程根目录执行（Windows 上 `python` 即 Python 3）：

```bash
# takeout CSV（GBK / UTF-8 / UTF-16 自动识别）
python -I tools/migrate/bbdc_export_to_txt.py \
  --takeout-csv "path/to/words-2026_12_20-default.csv" \
  --output "path/to/bbdc_newword.txt"

# 或 bbdc-mcp JSON
python -I tools/migrate/bbdc_export_to_txt.py \
  --mcp-json "path/to/get_words.json" \
  --output "path/to/bbdc_newword.txt"
```

输出格式：**UTF-8 无 BOM**，每行 `word<TAB>中文释义`，LF 换行；英文词大小写不敏感去重（保留首次出现）；
空单词 / 空释义行会被跳过并计入统计（takeout 在词典未命中时写出的 `-` 占位符会原样保留，App 中显示为 `-`）。
命令行会打印输入行数、写出词数、重复/跳过数量。

## 3. 导入 App

1. 把生成的 `bbdc_newword.txt` 传到手机；
2. 打开 App「词书 → 导入词书」，来源选 `TXT`，点「选择文件」选中该 TXT；
3. 词书名填 `不背单词生词本`（可自定），来源标记可选「不背单词迁移」；
4. 查看「导入预览」识别率与未收录词数后点「保存词书」；
5. 同名再次导入默认不覆盖、不写库；如需更新，在冲突提示后点「覆盖已有词书」并确认。

## 4. 测试

纯标准库 unittest（不需要第三方包、不联网）：

```bash
python -I -B tools/migrate/test_bbdc_export_to_txt.py -v
```

测试覆盖：takeout CSV 的 GBK / UTF-8 BOM / UTF-8 / UTF-16 编码与表头/引号/序号列、bbdc-mcp JSON（对象与数组）、
大小写不敏感去重、空单词/空释义跳过、换行与 Tab 折叠、CLI 参数校验，以及脚本源码不含联网模块或凭据关键字。
