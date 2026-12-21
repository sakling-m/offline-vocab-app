# 真实灵格斯 LDF/TXT 源格式样本登记表（仅测试资源，不进 APK）

> 用途：为 A11a `LingoesTxtParser` 提供可复验的真实格式样本。
> 取证日期：2026-12-20（UTC+8）。所有文件仅位于 `app/src/test/resources/`（单元测试资源，不进入 APK），
> **不得**打包进 APK、备份或作为内置词典分发。`LingoesRealSampleTest.kt` 会校验下表 SHA-256。

## 1. 原始样本（仓库原件，未改动）

| 本地文件 | 大小（字节） | SHA-256 | 来源（仓库 @ 提交） | 仓库路径 | 许可/版权状态 |
|---|---:|---|---|---|---|
| `lingoes-official-demo.ldf` | 744 | `0284b24ff8b9c6264c0e6e3bada6c53ca4cd669124cbf384ce20e4cd4ddcbed0` | `pingjiang/opendict` @ `c9deb16cc711aaee6348e3457fb60358e863b749`（<https://github.com/pingjiang/opendict/blob/c9deb16cc711aaee6348e3457fb60358e863b749/src/test/resources/demo.ldf>） | `src/test/resources/demo.ldf` | 仓库未声明许可证；正文是灵格斯官方文档 `dict_format.php` 的示例词典（`###Author: Kevin` / `Copyright © 2007 Lingoes Project`），社区整理的等义文件 |
| `pyglossary-004-bar-escapes.ldf` | 138 | `f8a49a20fe755b95fdfd177adcb3779b2a636ea0855b97618c5f30091df7d7f2` | `ilius/pyglossary-test` @ `a8ed12f89a3dc25b290a3384241911d2ae058779`（<https://github.com/ilius/pyglossary-test/blob/a8ed12f89a3dc25b290a3384241911d2ae058779/004-bar.ldf>） | `004-bar.ldf` | 仓库未声明许可证；由 pyglossary 生成的去标识化转义用例（4 条短词条，无词典正文） |
| `myaamia-dictionary.ldf` | 2937 | `eb7feab0fa3e921b12d82d10ac54669aab8d713d2e0046e3d59c4448b1f98668` | `necrose99/Myaamia` @ `3235dc5e20c659f756bd38701fb94a77bbf42af7`（<https://github.com/necrose99/Myaamia/blob/3235dc5e20c659f756bd38701fb94a77bbf42af7/E-Dictonary_formats/Myaamia-lda-dictionary>） | `E-Dictonary_formats/Myaamia-lda-dictionary` | 仓库根 `License.md` 为 MIT |
| `pyglossary-100-en-fa.ldf` | 30193 | `6eb10ee2ee7029619195bee468a0804ea7c73721cd5544720d07d50f02e087e6` | `ilius/pyglossary-test` @ `a8ed12f89a3dc25b290a3384241911d2ae058779`（<https://github.com/ilius/pyglossary-test/blob/a8ed12f89a3dc25b290a3384241911d2ae058779/100-en-fa.ldf>） | `100-en-fa.ldf` | 文件头 `###Copyright` 字段声明 CC BY-SA 3.0 Unported（Aryanpour 2021 英-法词典样例，100 条）；仓库本身未声明许可证 |

说明：
- 4 份原始样本的“野外原件”都是 **UTF-8 无 BOM、LF 换行**（由 Python 按字节核验）；这与灵格斯官方文档“以 Unicode 字符编码保存”的推荐（Windows 记事本“Unicode”＝UTF-16LE + BOM）不同，说明第三方工具/转换器产出的 LDF 普遍是 UTF-8。
- `pyglossary-004-bar-escapes.ldf`、`myaamia-dictionary.ldf`、`pyglossary-100-en-fa.ldf` 均**没有**文件头与正文之间的空行，且空文件头行写作 `###Description: `（行尾带一个空格，即冒号后为空值）；`lingoes-official-demo.ldf` 有一个空行后再进正文。
- 4 份文件均为严格「词头行 / 解释行 / 空行」三段式，块内恰好 2 行；**未发现**真实文件中的物理多行解释或坏行。
- 样本中实际出现的标记：`<br/>`、`<br>`、`<font color="...">`（以上为官方受支持集合）；`<div>`、`<ol>`、`<li>`、`<a href="bword://...">`（Babylon 转换带入，非官方集合，解析器原样保留并计入 `unsupportedTags`）。样本中**未出现** `<b>`、`<i>`、`<u>`、`<sup>`、`<sub>`、`<ref>`（后 4 个仅在官方 `dict_format.php` 文档中列出）。

## 2. 衍生样本（`derived/`，非野外原件，仅做编码/换行等价性验证）

| 本地文件 | 大小（字节） | SHA-256 | 由何而来 |
|---|---:|---|---|
| `derived/lingoes-official-demo.utf16le-bom.ldf` | 1488 | `8f7a0e6cf709d727e47019f7f089d5f474b976ef50e83eb327315fccd820ddb2` | `lingoes-official-demo.ldf` 文本转码为 UTF-16LE + BOM（模拟记事本“Unicode”保存） |
| `derived/lingoes-official-demo.utf8-bom-crlf.ldf` | 765 | `b3234a319b1b8c65e459400f7e41ebe9ce32a6d9ed81ae30a7a77d1d4d917161` | 同上，转码为 UTF-8 + BOM、LF 改 CRLF |
| `derived/pyglossary-100-en-fa.utf16be-bom.ldf` | 46202 | `2bb7021e947727e2ab84ceb074aa6adcfaba4d188cf4ae535ed468f3d2095aa9` | `pyglossary-100-en-fa.ldf` 文本转码为 UTF-16BE + BOM |

> 这些衍生文件**不是**找到的真实文件，只证明解码器对 UTF-16LE/BE + BOM、UTF-8 + BOM、CRLF 的路径在真实词典内容上与 UTF-8/LF 原件等价；
> 报告与结论中不得把它们计入“野外真实样本的编码分布”。

## 3. 未找到的样本（截至 2026-12-20）

1. **灵格斯词霸/词典编译器（Windows 桌面软件）亲手产出的 UTF-16 + BOM 原始 TXT/LDF**：公开渠道（GitHub 全站代码搜索、Gitee、官方 `lingoes.net` 文档与词库页、通用搜索引擎）未检索到可下载的原件；官方文档只给内联示例文本，不提供 `demo.ldf` 下载链接。  
2. **真实坏行样例**（空词头、空解释、畸形文件头等）：4 份真实样本 0 例；坏行容错仍只由合成样本 `synthetic_bad_lines_sample.txt` 与单测覆盖。  
3. 含 `<b>` / `<i>` / `<u>` / `<sup>` / `<sub>` / `<ref>` 的真实词条：未找到包含这些标记的真实样本，目前只有官方 `dict_format.php` 的文档依据。  
4. 含 `&lt;` / `&gt;` / `&amp;` 实体转义的真实词条：真实样本中未出现（100-en-fa 的链接是 Babylon `bword://` 形式）。

## 4. 检索记录（可复现）

- 官方格式说明：<http://www.lingoes.net/zh/dictionary/dict_format.php>、<http://lingoes.net/en/dictionary/dict_format.php>（页面注明示例文件 `demo.ldf`，但无下载链接）。
- GitHub 代码搜索（`###Title:` + `###Copyright:` + `###Website:` 等多种组合，排除工具仓库后）仅命中 `necrose99/Myaamia`；`ilius/pyglossary-test` 通过 pyglossary 的 `lingoes_ldf` 测试定位；`pingjiang/opendict` 通过 `###Title:` 搜索命中。
- Gitee 仓库搜索 `lingoes` / `灵格斯`：0 结果；通用搜索引擎未返回可下载的 LDF/TXT 源文件。
- 本地参考资料 `references/03-dictionary/pyglossary/pyglossary/plugins/lingoes_ldf/{reader,writer}.py` 与 `utils/text_utils.py` 用于交叉核对真实工具口径：单行 `###Key: value`（按第一个冒号切分）、`<br/>` 转义、`\|`/`\\` 转义，以及 reader 对多物理行解释的容错拼接（官方规范禁止物理多行解释，本解析器按规范保持单行解释口径）。