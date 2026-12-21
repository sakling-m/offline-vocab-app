package com.personal.offlinevocab.feature.lookup.domain

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.personal.offlinevocab.feature.lookup.data.DuplicateImportDecision
import com.personal.offlinevocab.feature.lookup.data.ExtensionImportRejection
import com.personal.offlinevocab.feature.lookup.data.ExtensionImportStatus
import com.personal.offlinevocab.feature.lookup.data.TextEncoding
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.ZoneId

/**
 * A11b 集成测试（Robolectric + 内存 Room + A04 真实 RepositoryImpl + A11a 真实
 * ExtensionDictionaryImportService + A11b 真实 LocalLookupService）：
 * - 验收 29：导入灵格斯官方示例（含 good|well|best）→ 搜 well 命中主词条 good，headword 精确优先于别名；
 * - 验收 30 数据面：cancel 同时命中 ECDICT + 导入扩展词典；多词典排序/禁用/删除/重排；
 * - 历史去重倒序/删清、收藏切换/持久化；词形还原；前缀/相近建议；固定时钟 + 时区切换；坏文件/编码变体。
 */
@RunWith(RobolectricTestRunner::class)
class LocalLookupServiceIntegrationTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var g: LookupTestGraph

    @Before
    fun setUp() {
        g = LookupTestGraph(context)
        seedLookupEcdict(g)
    }

    @After
    fun tearDown() {
        g.close()
    }

    @Test
    fun officialDemo_importThenWellHitsGoodAlias_bestPrefersOwnHeadword() = runBlocking {
        val bytes = officialDemoBytes()
        val preview = g.importService.preview(bytes)
        assertNull(preview.rejection)
        assertFalse(preview.hasDuplicateTitle)
        assertEquals(OFFICIAL_DEMO_TITLE, preview.title)
        assertEquals(4, preview.entryCount)
        assertEquals(0, preview.failureCount)
        assertEquals(LOOKUP_T0, preview.previewedAt)
        assertEquals(TextEncoding.UTF_8, preview.parse.decoding!!.encoding)
        assertEquals(DuplicateImportDecision.IMPORT_NEW, preview.decisionFor(com.personal.offlinevocab.core.model.DuplicateDictPolicy.SKIP))

        val outcome = g.importService.importFromPreview(preview)
        assertEquals(ExtensionImportStatus.IMPORTED, outcome.status)
        assertEquals(4, outcome.entryCount)
        assertEquals(LOOKUP_T0, outcome.finishedAt)
        val sourceId = outcome.sourceId!!
        val stored = g.lookup.queryExtensionDicts("good").single()
        assertEquals(sourceId, stored.source.id)
        assertEquals("good", stored.entry.headword)
        assertEquals(listOf("well", "best"), stored.entry.aliases)
        // A11a 只读存储：原文标记保持不变。
        assertTrue(stored.entry.definition.contains("<br/>"))

        // 验收 29：搜 well（规范化 WELL! → well）命中主词条 good（别名命中）。
        val wellResult = g.lookupService.lookup("  WELL! ")
        assertEquals("well", wellResult.normalizedQuery)
        val card = wellResult.cards.single()
        assertEquals(LookupCardKind.EXTENSION, card.kind)
        assertEquals(OFFICIAL_DEMO_TITLE, card.sourceTitle)
        assertEquals("good", card.headword)
        assertEquals("well", card.matchedAlias)
        assertEquals(listOf("well", "best"), card.entryAliases)
        assertNull(card.wordId)
        assertEquals(
            "n. benefit; goodness\n" +
                "adj. estimable, honorable, respectable (deserving of esteem and respect)",
            card.definition!!.plainText(),
        )
        assertFalse(card.definition!!.plainText().contains("<"))

        // best：同词典内存在自己的 headword「best」，headword 精确优先于 good 的别名 best。
        val bestResult = g.lookupService.lookup("best")
        val bestCard = bestResult.cards.single()
        assertEquals("best", bestCard.headword)
        assertNull(bestCard.matchedAlias)
        assertTrue(bestCard.definition!!.plainText().contains("the supreme effort one can make"))

        // bevel 主词精确命中。
        val bevel = g.lookupService.lookup("BEVEL.").cards.single()
        assertEquals("bevel", bevel.headword)
        assertNull(bevel.matchedAlias)

        // 查词历史按规范化查询串入库。
        assertEquals(listOf("bevel", "best", "well"), g.lookup.observeHistory(10).first().map { it.query })
    }

    @Test
    fun syntheticImport_queryCancel_hitsEcdictAndExtensionInOrder_acceptance30Data() = runBlocking {
        val imported = g.importSyntheticSample()
        assertEquals(ExtensionImportStatus.IMPORTED, imported.status)
        assertEquals(SYNTHETIC_SAMPLE_TITLE, imported.title)
        assertEquals(3, imported.entryCount)

        val result = g.lookupService.lookup("Cancel!")
        assertEquals("cancel", result.normalizedQuery)
        assertEquals(2, result.cards.size)

        val ecdictCard = result.cards[0]
        assertEquals(LookupCardKind.ECDICT_EXACT, ecdictCard.kind)
        assertEquals("ecdict_exact_$LOOKUP_CANCEL_ID", ecdictCard.key)
        assertEquals("ECDICT", ecdictCard.sourceTitle)
        assertEquals("主词典 · 精确匹配", ecdictCard.sourceDetail)
        assertEquals("cancel", ecdictCard.headword)
        assertEquals("ˈkænsəl", ecdictCard.phonetic)
        assertEquals("v. / n.", ecdictCard.partOfSpeech)
        assertEquals(listOf("v. 取消；撤销", "n. 取消"), ecdictCard.translationLines)
        assertEquals("to decide that something will not happen", ecdictCard.englishDefinition)
        assertEquals(LOOKUP_CANCEL_ID, ecdictCard.wordId)
        assertEquals(listOf("canc-"), ecdictCard.roots.map { it.root })
        assertEquals("cross out / cancel", ecdictCard.roots.single().meaning)
        assertEquals(listOf("cancel", "cancellation"), ecdictCard.roots.single().examples)
        val related = ecdictCard.relatedWords.single()
        assertEquals("cancellation", related.word.spelling)
        assertEquals("same-root", related.relation)
        assertEquals("canc-", related.root)
        assertEquals(listOf("cancelled", "cancelling", "cancels"), ecdictCard.forms.map { it.form })
        assertNull(ecdictCard.definition)
        assertNull(ecdictCard.matchedAlias)

        val extensionCard = result.cards[1]
        assertEquals(LookupCardKind.EXTENSION, extensionCard.kind)
        assertTrue(extensionCard.key.startsWith("ext_${imported.sourceId}_"))
        assertEquals(SYNTHETIC_SAMPLE_TITLE, extensionCard.sourceTitle)
        assertEquals("扩展词典", extensionCard.sourceDetail)
        assertEquals("cancel", extensionCard.headword)
        assertNull(extensionCard.matchedAlias)
        assertTrue(extensionCard.entryAliases.isEmpty())
        assertEquals("v. 取消；撤销\ncancel a plan", extensionCard.definition!!.plainText())
        assertTrue(extensionCard.definition!!.lines[1].spans.first { it.text == "cancel" }.bold)
        assertNull(extensionCard.wordId)
        assertTrue(extensionCard.translationLines.isEmpty())

        // 别名命中（合成样本无独立 well 词条）：well → good。
        val well = g.lookupService.lookup("well").cards.single()
        assertEquals("good", well.headword)
        assertEquals("well", well.matchedAlias)
        assertEquals(listOf("well", "best"), well.entryAliases)
        assertEquals(
            "adj. 好的；优良的\nn. 好处，利益\nadv. well 好地",
            well.definition!!.plainText(),
        )
        assertEquals(0xFFCC0000L, well.definition!!.lines.last().spans.first { it.text.trim() == "well" }.colorArgb)

        // apples 别名 → apple；大小写/标点不敏感。
        val apples = g.lookupService.lookup("Apples?").cards.single()
        assertEquals("apple", apples.headword)
        assertEquals("apples", apples.matchedAlias)
    }

    @Test
    fun ecdictFormLemmatization_orderIsExactThenForm() = runBlocking {
        val cancelled = g.lookupService.lookup("Cancelled.")
        assertEquals("cancelled", cancelled.normalizedQuery)
        val formCard = cancelled.cards.single()
        assertEquals(LookupCardKind.ECDICT_FORM, formCard.kind)
        assertEquals("ecdict_form_$LOOKUP_CANCEL_ID", formCard.key)
        assertEquals("ECDICT", formCard.sourceTitle)
        assertTrue(formCard.sourceDetail!!.contains("词形还原"))
        assertTrue(formCard.sourceDetail!!.contains("cancelled"))
        assertEquals("cancel", formCard.headword)
        assertEquals(LOOKUP_CANCEL_ID, formCard.wordId)
        assertEquals(listOf("canc-"), formCard.roots.map { it.root })
        assertTrue(formCard.translationLines.contains("v. 取消；撤销"))

        // abandoned 既是独立词条（精确）又是 abandon 的变形 → 精确卡片在前，词形还原卡片在后。
        val abandoned = g.lookupService.lookup("abandoned")
        assertEquals(
            listOf("ecdict_exact_$LOOKUP_ABANDONED_ID", "ecdict_form_$LOOKUP_ABANDON_ID"),
            abandoned.cards.map { it.key },
        )
        assertEquals(listOf(LookupCardKind.ECDICT_EXACT, LookupCardKind.ECDICT_FORM), abandoned.cards.map { it.kind })
        val exact = abandoned.cards[0]
        assertEquals("abandoned", exact.headword)
        assertEquals(listOf("ab-"), exact.roots.map { it.root })
        assertEquals(listOf("abandon"), exact.relatedWords.map { it.word.spelling })
        val form = abandoned.cards[1]
        assertEquals("abandon", form.headword)
        assertEquals(listOf("ab-"), form.roots.map { it.root })
        assertTrue(form.sourceDetail!!.contains("abandoned"))

        // cancels（词形 s）→ cancel。
        val cancels = g.lookupService.lookup("cancels").cards.single()
        assertEquals(LookupCardKind.ECDICT_FORM, cancels.kind)
        assertEquals("cancel", cancels.headword)
    }

    @Test
    fun multiDictionary_orderFollowsSortOrder_disabledExcluded_moveAndDeleteAffectLookup() = runBlocking {
        val synthetic = g.importSyntheticSample()
        val second = g.importService.importText(
            "###Title: 第二词典\n\ncancel\n第二词典释义：取消\n",
        )
        assertEquals(ExtensionImportStatus.IMPORTED, second.status)
        val syntheticId = synthetic.sourceId!!
        val secondId = second.sourceId!!
        assertTrue(syntheticId != secondId)

        // 初始顺序：按导入顺序 synthetic(0) → second(1)。
        val initial = g.lookupService.lookup("cancel").cards
        assertEquals(3, initial.size)
        assertEquals(listOf("ECDICT", SYNTHETIC_SAMPLE_TITLE, "第二词典"), initial.map { it.sourceTitle })

        // 禁用 synthetic：其词条不再出结果；第二词典保留。
        g.importService.setEnabled(syntheticId, false)
        assertFalse(g.importService.getSource(syntheticId)!!.enabled)
        val afterDisable = g.lookupService.lookup("cancel").cards
        assertEquals(listOf("ECDICT", "第二词典"), afterDisable.map { it.sourceTitle })
        assertEquals("第二词典释义：取消", afterDisable[1].definition!!.plainText())

        // 再禁用第二词典：仅剩 ECDICT。
        g.importService.setEnabled(secondId, false)
        assertEquals(listOf("ECDICT"), g.lookupService.lookup("cancel").cards.map { it.sourceTitle })

        // 恢复启用：重新出现，顺序仍按 sortOrder。
        g.importService.setEnabled(syntheticId, true)
        g.importService.setEnabled(secondId, true)
        assertEquals(
            listOf("ECDICT", SYNTHETIC_SAMPLE_TITLE, "第二词典"),
            g.lookupService.lookup("cancel").cards.map { it.sourceTitle },
        )

        // 上移第二词典：扩展词典卡片顺序交换。
        assertTrue(g.importService.moveUp(secondId))
        assertEquals(listOf("第二词典", SYNTHETIC_SAMPLE_TITLE), g.lookupService.lookup("cancel").cards.drop(1).map { it.sourceTitle })
        assertEquals(listOf(secondId, syntheticId), g.importService.observeSources().first().map { it.id })
        // 边界：第二词典已在首位不能上移；synthetic 已在末位不能下移。
        assertFalse(g.importService.moveUp(secondId))
        assertFalse(g.importService.moveDown(syntheticId))
        assertTrue(g.importService.moveDown(secondId))
        assertEquals(
            listOf(SYNTHETIC_SAMPLE_TITLE, "第二词典"),
            g.lookupService.lookup("cancel").cards.drop(1).map { it.sourceTitle },
        )

        // 整表重排（reorder）：第二词典在前。
        g.importService.reorder(listOf(secondId, syntheticId))
        assertEquals(
            listOf("第二词典", SYNTHETIC_SAMPLE_TITLE),
            g.lookupService.lookup("cancel").cards.drop(1).map { it.sourceTitle },
        )

        // 删除第二词典：词典行与词条级联消失，查词不再命中。
        g.importService.delete(secondId)
        assertNull(g.importService.getSource(secondId))
        assertEquals(listOf(syntheticId), g.importService.observeSources().first().map { it.id })
        val afterDelete = g.lookupService.lookup("cancel").cards
        assertEquals(listOf("ECDICT", SYNTHETIC_SAMPLE_TITLE), afterDelete.map { it.sourceTitle })
        // 仅第二词典有的词不可查。
        assertEquals(0, g.lookupService.lookup("第二词典释义").cards.size)
        // 删除不存在的 id 无副作用。
        g.importService.delete(9999L)
        assertEquals(listOf(syntheticId), g.importService.observeSources().first().map { it.id })
    }

    @Test
    fun history_recordLookupDedupesCaseInsensitively_ordersNewestFirst_deleteAndClear() = runBlocking {
        g.lookup.recordLookup("Cancel")
        g.clock.current = LOOKUP_T0 + LOOKUP_HOUR_MS
        g.lookup.recordLookup("cancel")
        var history = g.lookup.observeHistory(10).first()
        assertEquals(1, history.size)
        assertEquals("cancel", history.single().query)
        assertEquals(LOOKUP_T0 + LOOKUP_HOUR_MS, history.single().lookedAt)

        g.clock.current = LOOKUP_T0 + 2 * LOOKUP_HOUR_MS
        g.lookup.recordLookup("good")
        g.lookup.recordLookup("   ")
        history = g.lookup.observeHistory(10).first()
        assertEquals(listOf("good", "cancel"), history.map { it.query })
        assertEquals(listOf(LOOKUP_T0 + 2 * LOOKUP_HOUR_MS, LOOKUP_T0 + LOOKUP_HOUR_MS), history.map { it.lookedAt })

        g.clock.current = LOOKUP_T0 + 3 * LOOKUP_HOUR_MS
        g.lookup.recordLookup("  apple  ")
        assertEquals(listOf("apple", "good", "cancel"), g.lookup.observeHistory(10).first().map { it.query })

        g.lookup.deleteHistory("good")
        assertEquals(listOf("apple", "cancel"), g.lookup.observeHistory(10).first().map { it.query })
        g.lookup.clearHistory()
        assertTrue(g.lookup.observeHistory(10).first().isEmpty())

        // LocalLookupService 在查询时记录规范化查询；非法查询不记录。
        g.clock.current = LOOKUP_T0 + 4 * LOOKUP_HOUR_MS
        g.lookupService.lookup("Abandon!")
        g.lookupService.lookup("   ")
        g.lookupService.lookup("12345")
        val recorded = g.lookup.observeHistory(10).first()
        assertEquals(listOf("abandon"), recorded.map { it.query })
        assertEquals(LOOKUP_T0 + 4 * LOOKUP_HOUR_MS, recorded.single().lookedAt)
    }

    @Test
    fun favorites_toggleAddRemove_andPersistAcrossRepositoryInstances() = runBlocking {
        assertTrue(g.lookup.toggleFavorite("cancel"))
        assertTrue(g.lookup.observeIsFavorite("cancel").first())
        var favorites = g.lookup.observeFavorites().first()
        assertEquals(listOf("cancel"), favorites.map { it.query })
        assertEquals(LOOKUP_T0, favorites.single().addedAt)

        assertFalse(g.lookup.toggleFavorite("cancel"))
        assertFalse(g.lookup.observeIsFavorite("cancel").first())
        assertTrue(g.lookup.observeFavorites().first().isEmpty())

        g.clock.current = LOOKUP_T0 + LOOKUP_HOUR_MS
        assertTrue(g.lookup.addFavorite("good"))
        assertFalse(g.lookup.addFavorite("good")) // 幂等
        assertFalse(g.lookup.addFavorite("   "))
        assertFalse(g.lookup.toggleFavorite("   "))

        g.clock.current = LOOKUP_T0 + 2 * LOOKUP_HOUR_MS
        assertTrue(g.lookup.toggleFavorite("cancel"))
        favorites = g.lookup.observeFavorites().first()
        assertEquals(listOf("cancel", "good"), favorites.map { it.query })
        assertEquals(listOf(LOOKUP_T0 + 2 * LOOKUP_HOUR_MS, LOOKUP_T0 + LOOKUP_HOUR_MS), favorites.map { it.addedAt })

        assertTrue(g.lookup.removeFavorite("cancel"))
        assertFalse(g.lookup.removeFavorite("cancel"))
        assertFalse(g.lookup.observeIsFavorite("cancel").first())
        assertTrue(g.lookup.observeIsFavorite("good").first())

        // 重新构造仓库实例读取同一数据库：收藏/收藏状态持久化。
        val reopened = g.newLookupRepository()
        assertEquals(listOf("good"), reopened.observeFavorites().first().map { it.query })
        assertTrue(reopened.observeIsFavorite("good").first())
        assertFalse(reopened.observeIsFavorite("cancel").first())
    }

    @Test
    fun suggestions_whenNoLocalHit_prefixFromEcdictAndExtension_andSimilarFromEcdict() = runBlocking {
        g.importSyntheticSample()

        val canc = g.lookupService.lookup("canc")
        assertTrue(canc.isValid)
        assertTrue(canc.cards.isEmpty())
        assertEquals(
            listOf(
                LookupSuggestion("cancel", "ECDICT · 扩展词典"),
                LookupSuggestion("cancer", "ECDICT"),
                LookupSuggestion("cancellation", "ECDICT"),
            ),
            canc.prefixSuggestions,
        )
        val expectedSimilar = g.words.searchSimilar("canc", 2, 5).map { LookupSuggestion(it.spelling, "ECDICT") }
        assertEquals(expectedSimilar, canc.similarWords)
        assertTrue(canc.similarWords.any { it.text == "can" })
        assertEquals(canc.similarWords.map { it.text }, canc.similarWords.map { it.text }.distinct())

        val typo = g.lookupService.lookup("cancle")
        assertTrue(typo.cards.isEmpty())
        val typoSimilar = g.words.searchSimilar("cancle", 2, 5).map { LookupSuggestion(it.spelling, "ECDICT") }
        assertEquals(typoSimilar, typo.similarWords)
        assertTrue("expected cancel in ${typo.similarWords}", typo.similarWords.any { it.text == "cancel" })
        assertTrue(typo.prefixSuggestions.isEmpty())

        val nothing = g.lookupService.lookup("qwertyuiop")
        assertTrue(nothing.isValid)
        assertTrue(nothing.cards.isEmpty())
        assertTrue(nothing.prefixSuggestions.isEmpty())
        assertTrue(nothing.similarWords.isEmpty())
        assertFalse(nothing.hasSuggestions)
    }

    @Test
    fun boundaries_emptyNonWordTooLongAndNoResult_doNotCrashOrRecordHistory() = runBlocking {
        val empty = g.lookupService.lookup("")
        assertEquals(LookupQueryError.EMPTY, empty.error)
        assertEquals(LookupQueryError.EMPTY.message, empty.errorMessage)
        assertFalse(empty.isValid)
        assertTrue(empty.cards.isEmpty())

        assertEquals(LookupQueryError.EMPTY, g.lookupService.lookup("   ").error)
        assertEquals(LookupQueryError.EMPTY, g.lookupService.lookup("!!!").error)
        assertEquals(LookupQueryError.NOT_A_WORD, g.lookupService.lookup("12345").error)
        assertEquals(LookupQueryError.NOT_A_WORD, g.lookupService.lookup("hello@world").error)
        assertEquals(LookupQueryError.TOO_LONG, g.lookupService.lookup("a".repeat(65)).error)
        assertEquals(LookupQueryError.TOO_LONG, g.lookupService.lookup("x".repeat(400)).error)
        assertEquals(LookupQueryError.EMPTY, g.lookupService.lookup(" ".repeat(400)).error)
        assertTrue(g.lookup.observeHistory(10).first().isEmpty())

        // 合法但无结果：不抛异常、无卡片、历史仍记录查询。
        val noResult = g.lookupService.lookup("zzzzzzz")
        assertTrue(noResult.isValid)
        assertTrue(noResult.cards.isEmpty())
        assertEquals(listOf("zzzzzzz"), g.lookup.observeHistory(10).first().map { it.query })
    }

    @Test
    fun fixedClock_andTimezoneSwitch_keepEpochTimestampsAndChangeDisplayLabels() = runBlocking {
        val preview = g.importService.preview(syntheticSampleBytes())
        assertEquals(LOOKUP_T0, preview.previewedAt)
        val outcome = g.importService.importFromPreview(preview)
        assertEquals(LOOKUP_T0, outcome.finishedAt)
        val createdAt = g.importService.getSource(outcome.sourceId!!)!!.createdAt ?: -1L
        assertEquals(LOOKUP_T0, createdAt)

        val previewUi = mapDictionaryImportPreview(preview, g.clock.zoneId())
        val outcomeUi = mapDictionaryImportOutcome(outcome, g.clock.zoneId())
        assertEquals("2026-12-20 10:00", previewUi.previewedAtLabel)
        assertEquals("2026-12-20 10:00", outcomeUi.finishedAtLabel)
        assertEquals("今天 10:00", formatLookupTimeLabel(LOOKUP_T0, g.clock.now(), g.clock.zoneId()))

        // 切换时区（同一时刻）：展示标签变化，存储 epoch 不变。
        g.clock.zone = ZoneId.of("UTC")
        assertEquals("今天 02:00", formatLookupTimeLabel(LOOKUP_T0, g.clock.now(), g.clock.zoneId()))
        assertEquals("2026-12-20 02:00", mapDictionaryImportOutcome(outcome, g.clock.zoneId()).finishedAtLabel)
        assertEquals(LOOKUP_T0, g.importService.getSource(outcome.sourceId!!)!!.createdAt ?: -1L)

        // 切换时区到纽约（EST）：同一时刻为 12-19 21:00。
        g.clock.zone = ZoneId.of("America/New_York")
        assertEquals("2026-12-19 21:00", mapDictionaryImportPreview(preview, g.clock.zoneId()).previewedAtLabel)
        assertEquals("今天 21:00", formatLookupTimeLabel(LOOKUP_T0, g.clock.now(), g.clock.zoneId()))

        // 推进时钟到次日：新预览使用新时间，历史文案随 now 变为“昨天”。
        g.clock.zone = ZoneId.of("Asia/Shanghai")
        g.clock.current = LOOKUP_T0 + LOOKUP_DAY_MS
        assertEquals("昨天 10:00", formatLookupTimeLabel(LOOKUP_T0, g.clock.now(), g.clock.zoneId()))
        val nextPreview = g.importService.previewText("###Title: 次日词典\n\nword\n释义\n")
        assertEquals(LOOKUP_T0 + LOOKUP_DAY_MS, nextPreview.previewedAt)
        assertEquals("2026-12-21 10:00", mapDictionaryImportPreview(nextPreview, g.clock.zoneId()).previewedAtLabel)
        assertTrue(nextPreview.hasDuplicateTitle.not())
    }

    @Test
    fun badFilesAndEncodingVariants_previewRejectionsFailuresAndForcedEncoding() = runBlocking {
        // 空文件 → 缺标题；仅文件头 → 无有效词条；全坏行 → 无有效词条；无标题有效词条 → 缺标题。
        val empty = g.importService.preview(ByteArray(0))
        assertEquals(ExtensionImportRejection.MISSING_TITLE, empty.rejection)
        assertEquals(0, empty.entryCount)
        assertEquals(ExtensionImportStatus.REJECTED, g.importService.importFromPreview(empty).status)

        val headerOnly = g.importService.previewText("###Title: 只有标题\n###Author: 某\n\n")
        assertEquals(ExtensionImportRejection.NO_VALID_ENTRIES, headerOnly.rejection)
        assertEquals(ExtensionImportStatus.REJECTED, g.importService.importFromPreview(headerOnly).status)

        val allBad = g.importService.previewText("###Title: 全坏\n\n|alias\n释义\n\nmissing\n")
        assertEquals(ExtensionImportRejection.NO_VALID_ENTRIES, allBad.rejection)
        assertEquals(2, allBad.parse.failures.size)
        assertEquals(0, allBad.entryCount)
        assertEquals(ExtensionImportStatus.REJECTED, g.importService.importFromPreview(allBad).status)

        val noTitle = g.importService.previewText("word\n释义\n")
        assertEquals(ExtensionImportRejection.MISSING_TITLE, noTitle.rejection)
        assertEquals(1, noTitle.entryCount)
        assertEquals(ExtensionImportStatus.REJECTED, g.importService.importFromPreview(noTitle).status)

        // 以上全部被拒绝：仓库无任何词典/词条。
        assertTrue(g.importService.observeSources().first().isEmpty())

        // 坏行样本：2 条失败行（第 9 行空词头 / 第 12 行空解释），2 条有效词条正常导入。
        val badPreview = g.importService.preview(badLinesSampleBytes())
        assertNull(badPreview.rejection)
        assertEquals(2, badPreview.entryCount)
        assertEquals(2, badPreview.failureCount)
        assertEquals(listOf(9, 12), badPreview.parse.failures.map { it.lineNumber })
        assertEquals(listOf("空词头", "空解释"), badPreview.parse.failures.map { it.code.label })
        assertEquals(TextEncoding.UTF_8, badPreview.parse.decoding!!.encoding)
        val badOutcome = g.importService.importFromPreview(badPreview)
        assertEquals(ExtensionImportStatus.IMPORTED, badOutcome.status)
        assertEquals(2, badOutcome.entryCount)
        assertEquals(2, badOutcome.failureCount)
        assertEquals(3, badOutcome.skippedLineCount)
        val mappedOutcome = mapDictionaryImportOutcome(badOutcome, ZoneId.of("Asia/Shanghai"))
        assertTrue(mappedOutcome.message.contains("跳过 2 行无法解析的内容"))
        // 有效词条可查（ECDICT 与扩展词典并排），坏行词头不可查。
        val goodCards = g.lookupService.lookup("good").cards
        assertEquals(listOf("ECDICT", "坏行样例词典"), goodCards.map { it.sourceTitle })
        assertTrue(goodCards.all { it.headword == "good" })
        val cancelCards = g.lookupService.lookup("cancel").cards
        assertEquals(listOf("ECDICT", "坏行样例词典"), cancelCards.map { it.sourceTitle })
        assertTrue(cancelCards.all { it.headword == "cancel" })
        assertTrue(g.lookupService.lookup("orphan-alias").cards.isEmpty())
        assertTrue(g.lookupService.lookup("missing-def").cards.isEmpty())

        // 编码：UTF-16LE + BOM 衍生样本自动检测；强制 UTF-8 覆盖后解析失败（缺标题），强制 UTF-16LE 恢复。
        val utf16Bom = officialDemoUtf16LeBomBytes()
        val auto = g.importService.preview(utf16Bom)
        assertEquals(TextEncoding.UTF_16_LE_BOM, auto.parse.decoding!!.encoding)
        assertEquals(OFFICIAL_DEMO_TITLE, auto.title)
        assertEquals(4, auto.entryCount)
        assertEquals(0, auto.parse.decoding!!.malformedByteCount)

        val forcedUtf8 = g.importService.preview(utf16Bom, forcedEncoding = TextEncoding.UTF_8)
        assertEquals(TextEncoding.UTF_8, forcedUtf8.parse.decoding!!.encoding)
        assertNotEquals(OFFICIAL_DEMO_TITLE, forcedUtf8.title)
        assertEquals(ExtensionImportRejection.MISSING_TITLE, forcedUtf8.rejection)
        assertEquals("UTF-8", mapDictionaryImportPreview(forcedUtf8, ZoneId.of("Asia/Shanghai")).encodingLabel)

        val forcedLe = g.importService.preview(utf16Bom, forcedEncoding = TextEncoding.UTF_16_LE)
        assertEquals(TextEncoding.UTF_16_LE_BOM, forcedLe.parse.decoding!!.encoding)
        assertEquals(OFFICIAL_DEMO_TITLE, forcedLe.title)
        assertEquals(4, forcedLe.entryCount)
        assertNull(forcedLe.rejection)

        val forcedBe = g.importService.preview(utf16Bom, forcedEncoding = TextEncoding.UTF_16_BE)
        assertEquals(TextEncoding.UTF_16_BE, forcedBe.parse.decoding!!.encoding)
        assertNotEquals(OFFICIAL_DEMO_TITLE, forcedBe.title)

        // 无 BOM UTF-16LE：启发式自动识别（ASCII 头存在 0x00 证据）。
        val noBom = officialDemoUtf16LeNoBomBytes()
        val autoNoBom = g.importService.preview(noBom)
        assertEquals(TextEncoding.UTF_16_LE, autoNoBom.parse.decoding!!.encoding)
        assertEquals(OFFICIAL_DEMO_TITLE, autoNoBom.title)
        assertEquals(4, autoNoBom.entryCount)
        assertEquals(0, autoNoBom.parse.decoding!!.malformedByteCount)

        // 100-en-fa 真实样本：100 条、版权 HTML 降级、未支持标记统计。
        val realPreview = g.importService.preview(real100EnFaBytes())
        assertNull(realPreview.rejection)
        assertEquals(100, realPreview.entryCount)
        assertEquals(0, realPreview.failureCount)
        val realUi = mapDictionaryImportPreview(realPreview, ZoneId.of("Asia/Shanghai"))
        assertTrue(realUi.title.contains("Aryanpour"))
        assertTrue(realUi.copyright.contains("Creative Commons Attribution-ShareAlike 3.0 Unported"))
        assertFalse(realUi.copyright.contains("<"))
        assertFalse(realUi.copyright.contains("href"))
        assertTrue(realUi.stats.markupUnsupportedTagsLabel.contains("div×400"))
        assertTrue(realUi.stats.markupUnsupportedTagsLabel.contains("ol×90"))
        assertTrue(realUi.stats.markupUnsupportedTagsLabel.contains("li×256"))
        assertTrue(realUi.stats.markupUnsupportedTagsLabel.contains("a×6"))
        assertNotNull(realUi.previewedAtLabel)
    }
}
