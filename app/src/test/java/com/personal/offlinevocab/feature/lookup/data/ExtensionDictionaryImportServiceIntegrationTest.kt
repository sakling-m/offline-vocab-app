package com.personal.offlinevocab.feature.lookup.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.personal.offlinevocab.core.database.AppDatabase
import com.personal.offlinevocab.core.model.AppClock
import com.personal.offlinevocab.core.model.DictSourceKind
import com.personal.offlinevocab.core.model.DuplicateDictPolicy
import com.personal.offlinevocab.core.repository.LookupRepository
import com.personal.offlinevocab.core.repository.impl.LookupRepositoryImpl
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.time.ZoneId

private const val T0 = 1797732000000L // 2026-12-20 10:00:00 +08:00
private const val T1 = T0 + 3_600_000L

private class MutableClock(var current: Long, var zone: ZoneId) : AppClock {
    override fun now(): Long = current
    override fun zoneId(): ZoneId = zone
}

/**
 * A11a 集成测试（Robolectric + 内存 Room + A04 真实 LookupRepositoryImpl）：
 * 解析合成样本 → 导入落库 → 查询/重复策略/坏行/管理/时钟注入。
 */
@RunWith(RobolectricTestRunner::class)
class ExtensionDictionaryImportServiceIntegrationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: AppDatabase
    private lateinit var clock: MutableClock
    private lateinit var repository: LookupRepository
    private lateinit var service: ExtensionDictionaryImportService

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = MutableClock(T0, ZoneId.of("Asia/Shanghai"))
        repository = LookupRepositoryImpl(
            db,
            db.dictDao(),
            db.lookupHistoryDao(),
            db.lookupFavoriteDao(),
            db.onlineCacheDao(),
            clock,
        )
        service = ExtensionDictionaryImportService(repository, clock)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun resourceBytes(path: String): ByteArray =
        checkNotNull(javaClass.getResourceAsStream(path)) { "missing test resource $path" }.use { it.readBytes() }

    private fun sampleBytes(): ByteArray = resourceBytes("/feature/lookup/synthetic_lingoes_sample.txt")
    private fun badSampleBytes(): ByteArray = resourceBytes("/feature/lookup/synthetic_bad_lines_sample.txt")
    private fun sampleText(): String = String(sampleBytes(), Charsets.UTF_8)

    private fun bom(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }

    private val cleanDefinition =
        "adj. 好的；优良的<br /><b>n.</b> 好处，利益<br /><i>adv.</i> <font color=\"#CC0000\">well</font> 好地"

    @Test
    fun previewAndImport_utf8Sample_persistsMetaEntriesAndQueries() = runBlocking {
        val preview = service.preview(sampleBytes())
        assertNull(preview.rejection)
        assertTrue(preview.isImportable)
        assertNull(preview.duplicateOf)
        assertFalse(preview.hasDuplicateTitle)
        assertEquals("合成样例词典", preview.title)
        assertEquals(3, preview.entryCount)
        assertEquals(0, preview.failureCount)
        assertEquals(T0, preview.previewedAt)
        assertEquals(DuplicateImportDecision.IMPORT_NEW, preview.decisionFor(DuplicateDictPolicy.SKIP))
        val decoding = preview.parse.decoding!!
        assertEquals(TextEncoding.UTF_8, decoding.encoding)
        assertFalse(decoding.hadBom)
        assertEquals(0, decoding.malformedByteCount)

        val outcome = service.importFromPreview(preview)
        assertEquals(ExtensionImportStatus.IMPORTED, outcome.status)
        assertTrue(outcome.imported)
        assertFalse(outcome.skipped)
        assertFalse(outcome.rejected)
        val sourceId = outcome.sourceId!!
        assertEquals(3, outcome.entryCount)
        assertNull(outcome.duplicateOf)
        assertNull(outcome.replacedEntryCount)
        assertNull(outcome.rejection)
        assertNull(outcome.reason)
        assertEquals(T0, outcome.finishedAt)
        assertEquals(3, outcome.parse.stats.parsedEntryCount)

        val sources = repository.observeDictSources().first()
        assertEquals(1, sources.size)
        val source = sources.single()
        assertEquals(sourceId, source.id)
        assertEquals("合成样例词典", source.title)
        assertEquals("A11a 合成样本（自撰内容，非真实词典）", source.description)
        assertEquals("A11a Test Author", source.author)
        assertEquals("sample@example.invalid", source.email)
        assertEquals("https://example.invalid/sample", source.website)
        assertEquals("Synthetic sample for tests only", source.copyright)
        assertEquals(DictSourceKind.LINGOES_TXT, source.kind)
        assertTrue(source.enabled)
        assertEquals(0, source.sortOrder)
        assertEquals(T0, source.createdAt)
        assertEquals(3, source.entryCount)
        assertEquals(source, repository.getDictSource(sourceId))
        assertEquals(source, repository.findDictSourceByTitle("合成样例词典"))
        assertEquals(source, service.findDuplicateByTitle("  合成样例词典  "))

        val goodHits = repository.queryExtensionDicts("good")
        assertEquals(1, goodHits.size)
        val goodEntry = goodHits.single().entry
        assertEquals(sourceId, goodHits.single().source.id)
        assertEquals("good", goodEntry.headword)
        assertEquals("good", goodEntry.headwordLc)
        assertEquals(listOf("well", "best"), goodEntry.aliases)
        assertEquals(cleanDefinition, goodEntry.definition)

        // 候选词（别名）命中同一主词条，不单独生成词条。
        val wellHits = repository.queryExtensionDicts("well")
        assertEquals(1, wellHits.size)
        assertEquals("good", wellHits.single().entry.headword)
        assertEquals(goodEntry.definition, wellHits.single().entry.definition)
        assertEquals(listOf("good"), repository.queryExtensionDicts("WELL").map { it.entry.headword })
        assertEquals(listOf("good"), repository.queryExtensionDicts("best").map { it.entry.headword })
        assertEquals(listOf("apple"), repository.queryExtensionDicts("apples").map { it.entry.headword })
        assertEquals(listOf("cancel"), repository.queryExtensionDicts("cancel").map { it.entry.headword })
        assertTrue(repository.queryExtensionDicts("missing").isEmpty())

        assertEquals(listOf("good"), repository.queryExtensionPrefix("go", 10))
        assertEquals(listOf("apple"), repository.queryExtensionPrefix("ap", 10))
        assertTrue(repository.queryExtensionPrefix("ju", 10).isEmpty())
    }

    @Test
    fun previewReturnsFailures_badLinesSkippedWithoutAbortingImport() = runBlocking {
        val preview = service.preview(badSampleBytes())
        assertEquals("坏行样例词典", preview.title)
        assertEquals(2, preview.entryCount)
        assertEquals(2, preview.failureCount)
        assertNull(preview.rejection)

        val failures = preview.parse.failures
        assertEquals(2, failures.size)
        val first = failures[0]
        assertEquals(9, first.lineNumber)
        assertEquals(LingoesFailureCode.EMPTY_HEADWORD, first.code)
        assertEquals("|orphan-alias", first.linePreview)
        assertEquals(13, first.lineLength)
        assertTrue(first.reason.isNotBlank())
        val second = failures[1]
        assertEquals(12, second.lineNumber)
        assertEquals(LingoesFailureCode.EMPTY_DEFINITION, second.code)
        assertEquals("missing-def", second.linePreview)
        assertEquals(11, second.lineLength)

        val stats = preview.parse.stats
        assertEquals(15, stats.totalLines)
        assertEquals(5, stats.headerLineCount)
        assertEquals(10, stats.bodyLineCount)
        assertEquals(2, stats.parsedEntryCount)
        assertEquals(2, stats.failureCount)
        assertEquals(3, stats.skippedLineCount)
        assertEquals(1, stats.aliasCount)
        assertEquals(1, stats.entriesWithAliases)

        val outcome = service.importFromPreview(preview)
        assertEquals(ExtensionImportStatus.IMPORTED, outcome.status)
        assertEquals(2, outcome.entryCount)
        assertEquals(2, outcome.failureCount)
        assertEquals(3, outcome.skippedLineCount)
        val sourceId = outcome.sourceId!!
        assertEquals(2, repository.getDictSource(sourceId)!!.entryCount)
        assertEquals(listOf("good"), repository.queryExtensionDicts("good").map { it.entry.headword })
        assertEquals(listOf("cancel"), repository.queryExtensionDicts("cancel").map { it.entry.headword })
        assertTrue(repository.queryExtensionDicts("orphan-alias").isEmpty())
        assertTrue(repository.queryExtensionDicts("missing-def").isEmpty())
        assertEquals(listOf("well"), repository.queryExtensionDicts("well").single().entry.aliases)
        assertEquals("adj. 好的（有效词条）", repository.queryExtensionDicts("good").single().entry.definition)
    }

    @Test
    fun candidateAliasLocatesMainEntry_headwordExactMatchTakesPriority() = runBlocking {
        val text = "###Title\n优先级词典\n\n" +
            "fair|just\nadj. 公平的（合成）\n\n" +
            "just\nadv. 正好（合成）\n\n" +
            "good|well|best\nadj. 好的（合成）\n"
        val outcome = service.importText(text)
        assertEquals(ExtensionImportStatus.IMPORTED, outcome.status)
        assertEquals(3, outcome.entryCount) // 候选词不单独生成词条

        // 同一词典内：headword 精确命中（just）优先于别名命中（fair 的 alias just）。
        val justHits = repository.queryExtensionDicts("just")
        assertEquals(1, justHits.size)
        assertEquals("just", justHits.single().entry.headword)
        assertEquals("adv. 正好（合成）", justHits.single().entry.definition)

        val bestHits = repository.queryExtensionDicts("best")
        assertEquals("good", bestHits.single().entry.headword)
        assertEquals(listOf("well", "best"), bestHits.single().entry.aliases)
        assertEquals("fair", repository.queryExtensionDicts("fair").single().entry.headword)
        assertEquals("good", repository.queryExtensionDicts("well").single().entry.headword)
        // 前缀只针对 headword_lc，不包含别名。
        assertEquals(listOf("just"), repository.queryExtensionPrefix("ju", 10))
        assertEquals(listOf("fair"), repository.queryExtensionPrefix("fa", 10))
        assertEquals(1, repository.queryExtensionPrefix("go", 10).size)
    }

    @Test
    fun duplicateTitle_skipPolicy_keepsExistingDictionaryUnchanged() = runBlocking {
        val first = service.importBytes(sampleBytes())
        assertEquals(ExtensionImportStatus.IMPORTED, first.status)
        val existingId = first.sourceId!!
        val before = repository.getDictSource(existingId)!!

        clock.current = T1
        val preview = service.preview(sampleBytes())
        assertTrue(preview.hasDuplicateTitle)
        assertEquals(existingId, preview.duplicateOf!!.id)
        assertEquals(3, preview.duplicateOf!!.entryCount)
        assertEquals(DuplicateImportDecision.SKIP_EXISTING, preview.decisionFor(DuplicateDictPolicy.SKIP))
        assertEquals(DuplicateImportDecision.OVERWRITE_EXISTING, preview.decisionFor(DuplicateDictPolicy.OVERWRITE))
        assertEquals(T1, preview.previewedAt)

        val skipped = service.importFromPreview(preview) // 默认策略 SKIP
        assertEquals(ExtensionImportStatus.SKIPPED_DUPLICATE, skipped.status)
        assertFalse(skipped.imported)
        assertTrue(skipped.skipped)
        assertFalse(skipped.rejected)
        assertEquals(existingId, skipped.sourceId)
        assertEquals(3, skipped.entryCount)
        assertEquals(existingId, skipped.duplicateOf!!.id)
        assertEquals(DuplicateDictPolicy.SKIP, skipped.duplicatePolicy)
        assertNull(skipped.replacedEntryCount)
        assertNull(skipped.rejection)
        assertNotNull(skipped.reason)
        assertEquals(T1, skipped.finishedAt)
        assertEquals(3, skipped.parse.entries.size) // 新内容的解析结果仍完整返回
        assertEquals(before, repository.getDictSource(existingId)) // 词典行完全不变（含 createdAt/entryCount）
        assertEquals(listOf(existingId), repository.observeDictSources().first().map { it.id })

        // 同名但内容不同 + SKIP：旧内容与条数保持不变，新词条不写入。
        clock.current = T1 + 1000
        val otherText = "###Title\n合成样例词典\n###Author\nA11a Test Author\n\nzebra\nn. 斑马（合成）\n"
        val skipped2 = service.importText(otherText, DuplicateDictPolicy.SKIP)
        assertEquals(ExtensionImportStatus.SKIPPED_DUPLICATE, skipped2.status)
        assertEquals(existingId, skipped2.sourceId)
        assertEquals(3, skipped2.entryCount)
        assertEquals(before, repository.getDictSource(existingId))
        assertTrue(repository.queryExtensionDicts("zebra").isEmpty())
        assertEquals(listOf("good"), repository.queryExtensionDicts("good").map { it.entry.headword })
        assertEquals(existingId, skipped2.duplicateOf!!.id)
    }

    @Test
    fun duplicateTitle_overwritePolicy_replacesOldDictionaryAndEntries() = runBlocking {
        val first = service.importBytes(sampleBytes())
        val oldId = first.sourceId!!
        assertEquals(T0, repository.getDictSource(oldId)!!.createdAt)

        clock.current = T1
        val newText = "###Title\n合成样例词典\n###Description\n覆盖后的新内容\n###Author\nNew Author\n\n" +
            "cancel\nv. 新的取消释义（合成）\n\nzebra|zebras\nn. 斑马（合成）\n"
        val preview = service.previewText(newText)
        assertEquals(oldId, preview.duplicateOf!!.id)
        assertEquals(3, preview.duplicateOf!!.entryCount)
        assertEquals(
            DuplicateImportDecision.OVERWRITE_EXISTING,
            preview.decisionFor(DuplicateDictPolicy.OVERWRITE),
        )

        val over = service.importFromPreview(preview, DuplicateDictPolicy.OVERWRITE)
        assertEquals(ExtensionImportStatus.IMPORTED, over.status)
        assertTrue(over.imported)
        assertFalse(over.skipped)
        assertFalse(over.rejected)
        val newId = over.sourceId!!
        assertNotEquals(oldId, newId)
        assertEquals(2, over.entryCount)
        assertEquals(oldId, over.duplicateOf!!.id)
        assertEquals(3, over.replacedEntryCount)
        assertEquals(2, over.parse.entries.size)
        assertEquals(DuplicateDictPolicy.OVERWRITE, over.duplicatePolicy)
        assertEquals(T1, over.finishedAt)
        assertNull(over.reason)

        assertNull(repository.getDictSource(oldId))
        val sources = repository.observeDictSources().first()
        assertEquals(1, sources.size)
        val current = sources.single()
        assertEquals(newId, current.id)
        assertEquals(2, current.entryCount)
        assertEquals("覆盖后的新内容", current.description)
        assertEquals("New Author", current.author)
        assertEquals("", current.website)
        assertEquals("", current.copyright)
        assertEquals(0, current.sortOrder)
        assertEquals(T1, current.createdAt)

        // 旧词条随旧词典消失，新词条可查。
        assertTrue(repository.queryExtensionDicts("good").isEmpty())
        assertTrue(repository.queryExtensionDicts("well").isEmpty())
        assertTrue(repository.queryExtensionDicts("apples").isEmpty())
        assertEquals("v. 新的取消释义（合成）", repository.queryExtensionDicts("cancel").single().entry.definition)
        assertEquals(listOf("zebra"), repository.queryExtensionDicts("zebras").map { it.entry.headword })
        assertTrue(repository.queryExtensionPrefix("", 10).isEmpty())
        assertEquals(listOf("cancel"), repository.queryExtensionPrefix("ca", 10))
        assertEquals(listOf("zebra"), repository.queryExtensionPrefix("z", 10))
    }

    @Test
    fun nonTitleDuplicates_followA04CountingAndExactTitleMatching() = runBlocking {
        val a = service.importText("###Title\n词典A\n\ngood|well\nA-good\n", DuplicateDictPolicy.SKIP)
        val b = service.importText("###Title\n词典B\n\ngood|well\nB-good\n", DuplicateDictPolicy.SKIP)
        assertEquals(ExtensionImportStatus.IMPORTED, a.status)
        assertEquals(ExtensionImportStatus.IMPORTED, b.status)
        assertNotEquals(a.sourceId, b.sourceId)
        assertEquals(1, a.entryCount)
        assertEquals(1, b.entryCount)

        // 不同标题即便词条完全相同，也不触发重复词典策略：各自落库、各自计数 1。
        val goodHits = repository.queryExtensionDicts("good")
        assertEquals(listOf("词典A", "词典B"), goodHits.map { it.source.title })
        assertEquals(listOf("A-good", "B-good"), goodHits.map { it.entry.definition })
        val aliasHits = repository.queryExtensionDicts("well")
        assertEquals(2, aliasHits.size)
        assertEquals(listOf("good", "good"), aliasHits.map { it.entry.headword })
        assertEquals(2, repository.observeDictSources().first().size)

        // 标题匹配精确（区分大小写，按 A04 findDictSourceByTitle 口径）：大小写不同视为新词典。
        val c = service.importText("###Title\n词典a\n\nword\n释义\n", DuplicateDictPolicy.SKIP)
        assertEquals(ExtensionImportStatus.IMPORTED, c.status)
        assertEquals(3, repository.observeDictSources().first().size)
        assertNull(service.findDuplicateByTitle("词典c"))

        // 同一词典内重复词头：按 A04 全量写入、不去重，条数与解析统计一致。
        val dup = service.importText(
            "###Title\n重复词头词典\n\nword\n释义一\n\nword\n释义二\n",
            DuplicateDictPolicy.SKIP,
        )
        assertEquals(ExtensionImportStatus.IMPORTED, dup.status)
        assertEquals(2, dup.entryCount)
        assertEquals(1, dup.parse.stats.duplicateHeadwordCount)
        assertEquals(2, repository.getDictSource(dup.sourceId!!)!!.entryCount)
        val dupHit = repository.queryExtensionDicts("word").first { it.source.title == "重复词头词典" }
        assertEquals("释义一", dupHit.entry.definition)
    }

    @Test
    fun invalidInputs_areRejectedWithoutWritingOrCrashing() = runBlocking {
        // 1) 空文件
        val emptyPreview = service.preview(ByteArray(0))
        assertEquals(ExtensionImportRejection.MISSING_TITLE, emptyPreview.rejection)
        assertFalse(emptyPreview.isImportable)
        assertNull(emptyPreview.duplicateOf)
        assertEquals(0, emptyPreview.entryCount)
        assertEquals(T0, emptyPreview.previewedAt)
        val emptyOutcome = service.importFromPreview(emptyPreview)
        assertEquals(ExtensionImportStatus.REJECTED, emptyOutcome.status)
        assertTrue(emptyOutcome.rejected)
        assertFalse(emptyOutcome.imported)
        assertFalse(emptyOutcome.skipped)
        assertNull(emptyOutcome.sourceId)
        assertEquals(0, emptyOutcome.entryCount)
        assertEquals(ExtensionImportRejection.MISSING_TITLE, emptyOutcome.rejection)
        assertNotNull(emptyOutcome.reason)
        assertEquals(T0, emptyOutcome.finishedAt)

        // 2) 仅文件头
        val headerOnly = service.previewText("###Title\n只有标题\n###Author\n某人\n")
        assertEquals("只有标题", headerOnly.title)
        assertNull(headerOnly.duplicateOf)
        assertEquals(ExtensionImportRejection.NO_VALID_ENTRIES, headerOnly.rejection)
        assertEquals(0, headerOnly.entryCount)
        val headerOnlyOutcome = service.importFromPreview(headerOnly)
        assertEquals(ExtensionImportStatus.REJECTED, headerOnlyOutcome.status)
        assertEquals(ExtensionImportRejection.NO_VALID_ENTRIES, headerOnlyOutcome.rejection)
        assertNull(headerOnlyOutcome.sourceId)

        // 3) 有标题但全坏行
        val allBadText = "###Title\n全坏行词典\n\n|bad\n坏\n\nlonely\n"
        val allBadPreview = service.previewText(allBadText)
        assertEquals(ExtensionImportRejection.NO_VALID_ENTRIES, allBadPreview.rejection)
        assertEquals(2, allBadPreview.failureCount)
        assertEquals(0, allBadPreview.entryCount)
        val allBadOutcome = service.importFromPreview(allBadPreview)
        assertEquals(ExtensionImportStatus.REJECTED, allBadOutcome.status)
        assertEquals(2, allBadOutcome.failureCount)
        assertTrue(repository.observeDictSources().first().isEmpty())

        // 4) 无文件头但词条有效：缺标题被拒绝，解析结果仍保留
        val noHeaderPreview = service.previewText("apple\n苹果（合成）\n")
        assertEquals("", noHeaderPreview.title)
        assertEquals(1, noHeaderPreview.entryCount)
        assertEquals(ExtensionImportRejection.MISSING_TITLE, noHeaderPreview.rejection)
        assertNull(noHeaderPreview.duplicateOf)
        val noHeaderOutcome = service.importFromPreview(noHeaderPreview)
        assertEquals(ExtensionImportStatus.REJECTED, noHeaderOutcome.status)
        assertEquals(1, noHeaderOutcome.parse.entries.size)
        assertTrue(repository.observeDictSources().first().isEmpty())
        assertTrue(repository.queryExtensionDicts("apple").isEmpty())

        // 5) 一步式便捷入口同样拒绝且不抛异常
        val emptyViaBytes = service.importBytes(ByteArray(0))
        assertEquals(ExtensionImportStatus.REJECTED, emptyViaBytes.status)
        assertEquals(ExtensionImportRejection.MISSING_TITLE, emptyViaBytes.rejection)
        assertTrue(repository.observeDictSources().first().isEmpty())
    }

    @Test
    fun encodingsUtf8Bom_utf16leBe_noBomUtf16_andMixedEol_importCorrectly() = runBlocking {
        val base = sampleText()
        data class Variant(
            val title: String,
            val bytes: ByteArray,
            val expectedEncoding: TextEncoding,
            val expectedBom: Boolean,
        )

        val utf8BomTitle = "编码样本-UTF8-BOM"
        val utf8BomText = base.replace("合成样例词典", utf8BomTitle)
        val utf16leBomTitle = "编码样本-UTF16LE-BOM"
        val utf16leBomText = base.replace("合成样例词典", utf16leBomTitle)
        val utf16beBomTitle = "编码样本-UTF16BE-BOM"
        val utf16beBomText = base.replace("合成样例词典", utf16beBomTitle)
        val utf16leNoBomTitle = "编码样本-UTF16LE-NOBOM"
        val utf16leNoBomText = base.replace("合成样例词典", utf16leNoBomTitle)
        val mixedEolTitle = "编码样本-混合换行"
        val mixedEolText = base.replace("合成样例词典", mixedEolTitle).let { s ->
            val sb = StringBuilder()
            s.forEachIndexed { i, c ->
                if (c == '\n') {
                    sb.append(
                        when (i % 3) {
                            0 -> "\r\n"
                            1 -> "\r"
                            else -> "\n"
                        }
                    )
                } else {
                    sb.append(c)
                }
            }
            sb.toString()
        }

        val variants = listOf(
            Variant(
                utf8BomTitle,
                bom(0xEF, 0xBB, 0xBF) + utf8BomText.toByteArray(Charsets.UTF_8),
                TextEncoding.UTF_8_BOM,
                true,
            ),
            Variant(
                utf16leBomTitle,
                bom(0xFF, 0xFE) + utf16leBomText.toByteArray(Charsets.UTF_16LE),
                TextEncoding.UTF_16_LE_BOM,
                true,
            ),
            Variant(
                utf16beBomTitle,
                bom(0xFE, 0xFF) + utf16beBomText.toByteArray(Charsets.UTF_16BE),
                TextEncoding.UTF_16_BE_BOM,
                true,
            ),
            Variant(
                utf16leNoBomTitle,
                utf16leNoBomText.toByteArray(Charsets.UTF_16LE),
                TextEncoding.UTF_16_LE,
                false,
            ),
            Variant(
                mixedEolTitle,
                mixedEolText.toByteArray(Charsets.UTF_8),
                TextEncoding.UTF_8,
                false,
            ),
        )

        for (variant in variants) {
            val preview = service.preview(variant.bytes)
            val decoding = preview.parse.decoding!!
            assertEquals(variant.title, decoding.encoding, variant.expectedEncoding)
            assertEquals(variant.title, decoding.hadBom, variant.expectedBom)
            assertEquals(0, decoding.malformedByteCount)
            assertEquals(variant.title, variant.title, preview.title)
            assertEquals(3, preview.entryCount)
            assertEquals(0, preview.failureCount)
            assertNull(preview.rejection)
            assertEquals(cleanDefinition, preview.parse.entries.first().definition)

            val outcome = service.importFromPreview(preview)
            assertEquals(ExtensionImportStatus.IMPORTED, outcome.status)
            assertEquals(3, outcome.entryCount)
        }

        val sources = repository.observeDictSources().first()
        assertEquals(variants.map { it.title }, sources.map { it.title })
        assertEquals(List(5) { 3 }, sources.map { it.entryCount })
        val hits = repository.queryExtensionDicts("well")
        assertEquals(5, hits.size)
        assertEquals(List(5) { "good" }, hits.map { it.entry.headword })
        assertTrue(hits.all { it.entry.definition == cleanDefinition })
    }

    @Test
    fun management_enableReorderDeleteAndSnapshot() = runBlocking {
        val a = service.importText(
            "###Title\n管理A\n\nshared|common\nA-shared\n\nalpha\nA-alpha\n",
            DuplicateDictPolicy.SKIP,
        )
        val b = service.importText("###Title\n管理B\n\nshared\nB-shared\n", DuplicateDictPolicy.SKIP)
        val c = service.importText(
            "###Title\n管理C\n\nshared\nC-shared\n\ngamma\nC-gamma\n",
            DuplicateDictPolicy.SKIP,
        )
        val idA = a.sourceId!!
        val idB = b.sourceId!!
        val idC = c.sourceId!!
        assertEquals(listOf(0, 1, 2), repository.observeDictSources().first().map { it.sortOrder })
        assertEquals(listOf("管理A", "管理B", "管理C"), service.observeSources().first().map { it.title })

        clock.current = T1
        val snapshot = service.managementSnapshot()
        assertEquals(T1, snapshot.snapshotAt)
        assertEquals(3, snapshot.totalSourceCount)
        assertEquals(3, snapshot.enabledSourceCount)
        assertEquals(5, snapshot.totalEntryCount)
        assertEquals(listOf(idA, idB, idC), snapshot.sources.map { it.id })
        assertEquals("管理A", service.getSource(idA)!!.title)
        assertNull(service.getSource(999L))

        // 禁用/启用
        service.setEnabled(idA, false)
        assertFalse(repository.getDictSource(idA)!!.enabled)
        assertTrue(repository.queryExtensionDicts("alpha").isEmpty())
        assertEquals(listOf("管理B", "管理C"), repository.queryExtensionDicts("shared").map { it.source.title })
        assertTrue(repository.queryExtensionPrefix("al", 10).isEmpty())
        val disabledSnapshot = service.managementSnapshot()
        assertEquals(3, disabledSnapshot.totalSourceCount)
        assertEquals(2, disabledSnapshot.enabledSourceCount)
        assertEquals(5, disabledSnapshot.totalEntryCount)

        service.setEnabled(idA, true)
        assertEquals(
            listOf("管理A", "管理B", "管理C"),
            repository.queryExtensionDicts("shared").map { it.source.title },
        )
        assertEquals(listOf("alpha"), repository.queryExtensionPrefix("al", 10))

        // 上移/下移
        assertFalse(service.moveUp(idA)) // 已在首位
        assertFalse(service.moveDown(idC)) // 已在末位
        assertFalse(service.moveUp(999L)) // 不存在
        assertTrue(service.moveDown(idA)) // B, A, C
        assertEquals(listOf(idB, idA, idC), repository.observeDictSources().first().map { it.id })
        assertEquals(
            listOf("管理B", "管理A", "管理C"),
            repository.queryExtensionDicts("shared").map { it.source.title },
        )
        assertTrue(service.moveUp(idA)) // A, B, C
        assertEquals(listOf(idA, idB, idC), repository.observeDictSources().first().map { it.id })
        assertTrue(service.moveDown(idA)) // B, A, C
        assertTrue(service.moveDown(idA)) // B, C, A
        assertEquals(listOf(idB, idC, idA), repository.observeDictSources().first().map { it.id })
        assertEquals(
            listOf("管理B", "管理C", "管理A"),
            repository.queryExtensionDicts("shared").map { it.source.title },
        )
        assertFalse(service.moveDown(idA)) // 已在末位

        // reorder 透传（未包含的词典保留末尾并保持相对顺序，A04 口径）
        service.reorder(listOf(idC, idA))
        assertEquals(listOf(idC, idA, idB), repository.observeDictSources().first().map { it.id })
        assertEquals(listOf(0, 1, 2), repository.observeDictSources().first().map { it.sortOrder })
        assertEquals(
            listOf("管理C", "管理A", "管理B"),
            repository.queryExtensionDicts("shared").map { it.source.title },
        )

        // 删除（级联删除词条）
        service.delete(idB)
        assertNull(repository.getDictSource(idB))
        assertNull(service.getSource(idB))
        assertEquals(listOf(idC, idA), repository.observeDictSources().first().map { it.id })
        assertEquals(
            listOf("管理C", "管理A"),
            repository.queryExtensionDicts("shared").map { it.source.title },
        )
        service.delete(999L) // 不存在的 id：无操作、不崩溃
        assertEquals(2, repository.observeDictSources().first().size)
        val finalSnapshot = service.managementSnapshot()
        assertEquals(2, finalSnapshot.totalSourceCount)
        assertEquals(2, finalSnapshot.enabledSourceCount)
        assertEquals(4, finalSnapshot.totalEntryCount) // 管理C 2 + 管理A 2
        assertEquals(listOf("gamma"), repository.queryExtensionPrefix("ga", 10))
    }

    @Test
    fun clockInjection_fixedTimeAndTimezoneSwitch_keepEpochValuesExact() = runBlocking {
        clock.zone = ZoneId.of("America/New_York")
        clock.current = T0
        val preview = service.preview(sampleBytes())
        assertEquals(T0, preview.previewedAt)

        clock.current = T1
        clock.zone = ZoneId.of("Asia/Tokyo")
        val outcome = service.importFromPreview(preview)
        assertEquals(ExtensionImportStatus.IMPORTED, outcome.status)
        assertEquals(T1, outcome.finishedAt)
        val source = repository.getDictSource(outcome.sourceId!!)!!
        assertEquals(T1, source.createdAt) // 落库时间来自注入时钟，不做时区换算

        clock.zone = ZoneId.of("UTC")
        clock.current = T1 + 12_345L
        val snapshot = service.managementSnapshot()
        assertEquals(T1 + 12_345L, snapshot.snapshotAt)
        assertEquals(T1, snapshot.sources.single().createdAt)
        val duplicatePreview = service.preview(sampleBytes())
        assertEquals(T1 + 12_345L, duplicatePreview.previewedAt)
        assertEquals(outcome.sourceId, duplicatePreview.duplicateOf!!.id)
    }

    @Test
    fun inputStreamPreview_matchesBytes_andMalformedBytesTolerated() = runBlocking {
        val clean = sampleBytes()
        val fromBytes = service.preview(clean)
        val fromStream = service.preview(ByteArrayInputStream(clean))
        assertEquals(fromBytes, fromStream)

        val decodedText = LingoesTxtDecoder.decode(clean)
        assertEquals(fromBytes, service.previewDecoded(decodedText))
        assertEquals(fromBytes.parse, LingoesTxtParser.parse(decodedText))

        // 解释行中混入非法 UTF-8 字节：不抛异常，按 U+FFFD 替换后仍成功导入。
        val prefix = "###Title\n容错词典\n\nword\nadj. 好".toByteArray(Charsets.UTF_8)
        val bytes = prefix + byteArrayOf(0xFF.toByte()) + "的\n".toByteArray(Charsets.UTF_8)
        val malformedPreview = service.preview(ByteArrayInputStream(bytes))
        assertEquals("容错词典", malformedPreview.title)
        assertEquals(1, malformedPreview.entryCount)
        assertEquals(0, malformedPreview.failureCount)
        assertEquals(1, malformedPreview.parse.decoding!!.malformedByteCount)
        assertTrue(malformedPreview.parse.decoding!!.hadMalformedBytes)

        val outcome = service.importFromPreview(malformedPreview)
        assertEquals(ExtensionImportStatus.IMPORTED, outcome.status)
        val hit = repository.queryExtensionDicts("word").single()
        assertEquals("adj. 好\uFFFD的", hit.entry.definition)
        assertEquals(outcome.sourceId, hit.source.id)
    }

    @Test
    fun headerWhitespace_trimmedConsistentlyForPreviewLookupAndDuplicate() = runBlocking {
        val text = "###Title\n   间距标题   \n###Author\n  Someone  \n\nword\n释义\n"
        val preview = service.previewText(text)
        assertEquals("间距标题", preview.title)
        assertEquals("间距标题", preview.meta.title)
        assertEquals("Someone", preview.meta.author)
        assertEquals(1, preview.entryCount)

        val imported = service.importFromPreview(preview)
        assertEquals(ExtensionImportStatus.IMPORTED, imported.status)
        val source = repository.getDictSource(imported.sourceId!!)!!
        assertEquals("间距标题", source.title)
        assertEquals("Someone", source.author)
        assertNotNull(repository.findDictSourceByTitle("间距标题"))

        val again = service.previewText(text)
        assertTrue(again.hasDuplicateTitle)
        assertEquals(source.id, again.duplicateOf!!.id)
        assertEquals(DuplicateImportDecision.SKIP_EXISTING, again.decisionFor(DuplicateDictPolicy.SKIP))
        val skipped = service.importFromPreview(again)
        assertEquals(ExtensionImportStatus.SKIPPED_DUPLICATE, skipped.status)
        assertEquals(source.id, skipped.sourceId)
        assertEquals(source, repository.getDictSource(source.id))
    }
}
