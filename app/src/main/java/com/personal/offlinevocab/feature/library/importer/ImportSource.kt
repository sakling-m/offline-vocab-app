package com.personal.offlinevocab.feature.library.importer

/** 自定义词书导入的四类来源（TXT / CSV / TSV / 粘贴）。 */
enum class ImportSource(val label: String) {
    TXT("TXT"),
    CSV("CSV"),
    TSV("TSV"),
    PASTE("粘贴");

    val isFileSource: Boolean get() = this != PASTE

    companion object {
        fun fromName(name: String): ImportSource? = entries.firstOrNull { it.name == name }

        /** 根据文件名后缀推断文件来源；未知后缀按 TXT 处理。 */
        fun fromFileName(fileName: String): ImportSource = when (fileName.substringAfterLast('.', "").lowercase()) {
            "csv" -> CSV
            "tsv", "tab" -> TSV
            else -> TXT
        }
    }
}
