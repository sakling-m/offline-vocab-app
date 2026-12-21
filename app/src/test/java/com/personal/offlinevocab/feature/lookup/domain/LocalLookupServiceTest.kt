package com.personal.offlinevocab.feature.lookup.domain

import com.personal.offlinevocab.core.model.DictEntry
import com.personal.offlinevocab.core.model.DictEntryDraft
import com.personal.offlinevocab.core.model.DictHit
import com.personal.offlinevocab.core.model.DictImportResult
import com.personal.offlinevocab.core.model.DictSource
import com.personal.offlinevocab.core.model.DictSourceMeta
import com.personal.offlinevocab.core.model.DuplicateDictPolicy
import com.personal.offlinevocab.core.model.LookupFavorite
import com.personal.offlinevocab.core.model.LookupHistoryItem
import com.personal.offlinevocab.core.model.OnlineCacheEntry
import com.personal.offlinevocab.core.model.RelatedWord
import com.personal.offlinevocab.core.model.Word
import com.personal.offlinevocab.core.model.WordDetail
import com.personal.offlinevocab.core.model.WordForm
import com.personal.offlinevocab.core.model.WordListQuery
import com.personal.offlinevocab.core.model.WordListItem
import com.personal.offlinevocab.core.model.WordRoot
import com.personal.offlinevocab.core.repository.LookupRepository
import com.personal.offlinevocab.core.repository.WordRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 查词顺序编排用的可配置词库替身（纯 JVM）。 */
private class FakeWordRepository : WordRepository {
    val exactBySpelling = mutableMapOf<String, Word>()
    val formsByForm = mutableMapOf<String, List<Word>>()
    val details = mutableMapOf<Long, WordDetail>()
    val prefixResults = mutableListOf<Word>()
    val similarResults = mutableListOf<Word>()

    val exactCalls = mutableListOf<String>()
    val formCalls = mutableListOf<String>()
    val detailCalls = mutableListOf<Long>()
    val prefixCalls = mutableListOf<Pair<String, Int>>()
    val similarCalls = mutableListOf<Triple<String, Int, Int>>()

    override suspend fun getWord(wordId: Long): Word? = details[wordId]?.word

    override suspend fun getWordsByIds(wordIds: List<Long>): List<Word> =
        wordIds.mapNotNull { details[it]?.word }

    override suspend fun findWordBySpelling(spelling: String): Word? {
        exactCalls += spelling
        return exactBySpelling[spelling]
    }

    override suspend fun findWordsByForm(form: String): List<Word> {
        formCalls += form
        return formsByForm[form].orEmpty()
    }

    override suspend fun getWordForms(wordId: Long): List<WordForm> = details[wordId]?.forms.orEmpty()

    override suspend fun getWordDetail(wordId: Long): WordDetail? {
        detailCalls += wordId
        return details[wordId]
    }

    override fun observeWordDetail(wordId: Long): Flow<WordDetail?> = flowOf(details[wordId])

    override fun observeWordList(query: WordListQuery): Flow<List<WordListItem>> = flowOf(emptyList())

    override suspend fun getWordList(query: WordListQuery, limit: Int, offset: Int): List<WordListItem> = emptyList()

    override suspend fun countWordList(query: WordListQuery): Int = 0

    override suspend fun searchByPrefix(prefix: String, limit: Int): List<Word> {
        prefixCalls += prefix to limit
        return prefixResults
    }

    override suspend fun searchSimilar(spelling: String, maxDistance: Int, limit: Int): List<Word> {
        similarCalls += Triple(spelling, maxDistance, limit)
        return similarResults
    }
}

/** 扩展词典/历史/收藏替身（纯 JVM）。 */
private class FakeLookupRepository : LookupRepository {
    val dictHits = mutableListOf<DictHit>()
    val extensionPrefixResults = mutableListOf<String>()
    val recorded = mutableListOf<String>()
    val extensionQueryCalls = mutableListOf<String>()
    val extensionPrefixCalls = mutableListOf<Pair<String, Int>>()

    override fun observeDictSources(): Flow<List<DictSource>> = flowOf(emptyList())
    override suspend fun getDictSource(sourceId: Long): DictSource? = null
    override suspend fun findDictSourceByTitle(title: String): DictSource? = null
    override suspend fun importDictSource(
        meta: DictSourceMeta,
        entries: List<DictEntryDraft>,
        onDuplicateTitle: DuplicateDictPolicy,
    ): DictImportResult = DictImportResult(null, false, false, 0)

    override suspend fun setDictSourceEnabled(sourceId: Long, enabled: Boolean) = Unit
    override suspend fun reorderDictSources(orderedIds: List<Long>) = Unit
    override suspend fun deleteDictSource(sourceId: Long) = Unit

    override suspend fun queryExtensionDicts(queryLc: String): List<DictHit> {
        extensionQueryCalls += queryLc
        return dictHits
    }

    override suspend fun queryExtensionPrefix(prefixLc: String, limit: Int): List<String> {
        extensionPrefixCalls += prefixLc to limit
        return extensionPrefixResults
    }

    override fun observeHistory(limit: Int): Flow<List<LookupHistoryItem>> = flowOf(emptyList())

    override suspend fun recordLookup(query: String) {
        recorded += query
    }

    override suspend fun deleteHistory(query: String) = Unit
    override suspend fun clearHistory() = Unit
    override fun observeFavorites(): Flow<List<LookupFavorite>> = flowOf(emptyList())
    override suspend fun addFavorite(query: String): Boolean = false
    override suspend fun removeFavorite(query: String): Boolean = false
    override suspend fun toggleFavorite(query: String): Boolean = false
    override fun observeIsFavorite(query: String): Flow<Boolean> = flowOf(false)
    override suspend fun getOnlineCache(queryLc: String): OnlineCacheEntry? = null
    override suspend fun putOnlineCache(entry: OnlineCacheEntry) = Unit
    override suspend fun clearOnlineCache() = Unit
}

/**
 * A11b 纯 JVM 单测：LocalLookupService 查询顺序编排（替身仓库）：
 * 规范化校验 → ECDICT 精确 → ECDICT 词形还原 → 扩展词典 → 无命中时的前缀/相近建议。
 */
class LocalLookupServiceTest {

    private val wordRepo = FakeWordRepository()
    private val lookupRepo = FakeLookupRepository()
    private val service = LocalLookupService(wordRepo, lookupRepo)

    private fun word(id: Long, spelling: String, pos: String = "", phonetic: String = "", translation: String = "释义") =
        Word(id = id, spelling = spelling, sw = spelling, phonetic = phonetic, definition = "", translation = translation, pos = pos)

    private fun source(id: Long, title: String, sortOrder: Int = 0) =
        DictSource(id = id, title = title, sortOrder = sortOrder, entryCount = 1)

    private fun hit(source: DictSource, entryId: Long, headword: String, aliases: List<String>, definition: String) =
        DictHit(
            source = source,
            entry = DictEntry(
                id = entryId,
                sourceId = source.id,
                headword = headword,
                headwordLc = headword.lowercase(),
                aliases = aliases,
                definition = definition,
            ),
        )

    @Test
    fun invalidQueries_returnErrorWithoutTouchingRepositories() = runBlocking {
        val cases = listOf(
            "" to LookupQueryError.EMPTY,
            "   " to LookupQueryError.EMPTY,
            "!!!" to LookupQueryError.EMPTY,
            "12345" to LookupQueryError.NOT_A_WORD,
            "hello@world" to LookupQueryError.NOT_A_WORD,
            "a".repeat(65) to LookupQueryError.TOO_LONG,
        )
        for ((raw, error) in cases) {
            val result = service.lookup(raw)
            assertEquals(error, result.error)
            assertEquals(error.message, result.errorMessage)
            assertFalse(result.isValid)
            assertTrue(result.cards.isEmpty())
            assertTrue(result.prefixSuggestions.isEmpty())
            assertTrue(result.similarWords.isEmpty())
        }
        assertTrue(lookupRepo.recorded.isEmpty())
        assertTrue(wordRepo.exactCalls.isEmpty())
        assertTrue(wordRepo.formCalls.isEmpty())
        assertTrue(lookupRepo.extensionQueryCalls.isEmpty())
        assertTrue(wordRepo.prefixCalls.isEmpty())
        assertTrue(wordRepo.similarCalls.isEmpty())
    }

    @Test
    fun lookup_ordersExactThenFormThenExtension_andNormalizesBeforeQuerying() = runBlocking {
        val cancel = word(
            id = 1,
            spelling = "cancel",
            pos = "v:100/n:50",
            phonetic = "ˈkænsəl",
            translation = "v. 取消；撤销\n\nn. 取消\n",
        ).copy(definition = "to decide something will not happen")
        val abandon = word(id = 3, spelling = "abandon", translation = "v. 放弃")
        val cancellation = word(id = 10, spelling = "cancellation", translation = "n. 取消")
        val root = WordRoot(root = "canc-", meaning = "cross out", examples = listOf("cancel", "cancellation"))
        val related = RelatedWord(word = cancellation, relation = "same-root", root = "canc-")
        val formEntity = WordForm(id = 1, wordId = 1, kind = "p", form = "cancelled")
        wordRepo.exactBySpelling["cancel"] = cancel
        wordRepo.formsByForm["cancel"] = listOf(cancel, abandon) // 精确词 id 重复出现应被去重
        wordRepo.details[1] = WordDetail(
            word = cancel,
            forms = listOf(formEntity),
            roots = listOf(root),
            relatedWords = listOf(related),
        )
        wordRepo.details[3] = WordDetail(word = abandon)
        val dictA = source(10, "词典A", 0)
        val dictB = source(20, "词典B", 1)
        lookupRepo.dictHits += hit(dictA, 100, "cancel", listOf("dismiss"), "v. 取消<br/><b>撤销</b>")
        lookupRepo.dictHits += hit(dictB, 200, "Good", listOf("cancel"), "<font color=\"#CC0000\">good</font> 好")

        val result = service.lookup("  CANCEL!!!  ")

        assertTrue(result.isValid)
        assertEquals("cancel", result.normalizedQuery)
        assertEquals(listOf("cancel"), lookupRepo.recorded)
        assertEquals(listOf("cancel"), wordRepo.exactCalls)
        assertEquals(listOf("cancel"), wordRepo.formCalls)
        assertEquals(listOf("cancel"), lookupRepo.extensionQueryCalls)

        // 顺序：ECDICT 精确 → ECDICT 词形还原 → 扩展词典（仓库顺序）。
        assertEquals(
            listOf("ecdict_exact_1", "ecdict_form_3", "ext_10_100", "ext_20_200"),
            result.cards.map { it.key },
        )
        assertEquals(
            listOf(
                LookupCardKind.ECDICT_EXACT,
                LookupCardKind.ECDICT_FORM,
                LookupCardKind.EXTENSION,
                LookupCardKind.EXTENSION,
            ),
            result.cards.map { it.kind },
        )
        assertEquals(listOf(1L, 3L), wordRepo.detailCalls)

        val exact = result.cards[0]
        assertEquals("ECDICT", exact.sourceTitle)
        assertEquals("主词典 · 精确匹配", exact.sourceDetail)
        assertEquals("cancel", exact.headword)
        assertEquals("ˈkænsəl", exact.phonetic)
        assertEquals("v. / n.", exact.partOfSpeech)
        assertEquals(listOf("v. 取消；撤销", "n. 取消"), exact.translationLines)
        assertEquals("to decide something will not happen", exact.englishDefinition)
        assertEquals(listOf(root), exact.roots)
        assertEquals(listOf(related), exact.relatedWords)
        assertEquals(listOf(formEntity), exact.forms)
        assertEquals(1L, exact.wordId)
        assertNull(exact.definition)
        assertNull(exact.matchedAlias)

        val formCard = result.cards[1]
        assertEquals("ECDICT", formCard.sourceTitle)
        assertTrue(formCard.sourceDetail!!.contains("词形还原"))
        assertTrue(formCard.sourceDetail!!.contains("cancel"))
        assertEquals("abandon", formCard.headword)
        assertEquals(3L, formCard.wordId)

        val extA = result.cards[2]
        assertEquals("词典A", extA.sourceTitle)
        assertEquals("扩展词典", extA.sourceDetail)
        assertEquals("cancel", extA.headword)
        assertNull(extA.matchedAlias)
        assertEquals(listOf("dismiss"), extA.entryAliases)
        assertEquals("v. 取消\n撤销", extA.definition!!.plainText())
        assertNull(extA.wordId)
        assertTrue(extA.translationLines.isEmpty())

        val extB = result.cards[3]
        assertEquals("词典B", extB.sourceTitle)
        assertEquals("Good", extB.headword)
        assertEquals("cancel", extB.matchedAlias)
        assertEquals("good 好", extB.definition!!.plainText())
        assertEquals(0xFFCC0000L, extB.definition!!.lines.single().spans.first().colorArgb)

        // 有命中时不计算建议。
        assertTrue(result.prefixSuggestions.isEmpty())
        assertTrue(result.similarWords.isEmpty())
        assertTrue(wordRepo.prefixCalls.isEmpty())
        assertTrue(wordRepo.similarCalls.isEmpty())
        assertTrue(lookupRepo.extensionPrefixCalls.isEmpty())
    }

    @Test
    fun lookup_exactWordAlsoReturnedByForm_isNotDuplicated() = runBlocking {
        val cancel = word(id = 1, spelling = "cancel")
        wordRepo.exactBySpelling["cancel"] = cancel
        wordRepo.formsByForm["cancel"] = listOf(cancel, cancel)
        wordRepo.details[1] = WordDetail(word = cancel)

        val result = service.lookup("cancel")

        assertEquals(listOf("ecdict_exact_1"), result.cards.map { it.key })
        assertEquals(listOf(1L), wordRepo.detailCalls)
    }

    @Test
    fun lookup_formOnly_returnsFormCardWithDetail() = runBlocking {
        val cancel = word(id = 1, spelling = "cancel", translation = "v. 取消")
        wordRepo.formsByForm["cancelled"] = listOf(cancel)
        wordRepo.details[1] = WordDetail(word = cancel, roots = listOf(WordRoot("canc-", "cut")))

        val result = service.lookup("CANCELLED.")

        assertEquals("cancelled", result.normalizedQuery)
        val card = result.cards.single()
        assertEquals(LookupCardKind.ECDICT_FORM, card.kind)
        assertEquals("ecdict_form_1", card.key)
        assertEquals("cancel", card.headword)
        assertEquals(1, card.roots.size)
        assertTrue(card.sourceDetail!!.contains("cancelled"))
    }

    @Test
    fun lookup_noHits_mergesPrefixSuggestionsDedupesAndComputesSimilar() = runBlocking {
        wordRepo.prefixResults += listOf(
            word(id = 1, spelling = "cancel"),
            word(id = 2, spelling = "cancer"),
            word(id = 3, spelling = "cancellation"),
        )
        lookupRepo.extensionPrefixResults += listOf("cancel", "canoe")
        wordRepo.similarResults += listOf(word(id = 5, spelling = "can"))

        val result = service.lookup("CANC")

        assertTrue(result.isValid)
        assertEquals("canc", result.normalizedQuery)
        assertTrue(result.cards.isEmpty())
        assertEquals(listOf("canc" to 8), wordRepo.prefixCalls)
        assertEquals(listOf("canc" to 8), lookupRepo.extensionPrefixCalls)
        assertEquals(listOf(Triple("canc", 2, 5)), wordRepo.similarCalls)
        assertEquals(
            listOf(
                LookupSuggestion("cancel", "ECDICT · 扩展词典"),
                LookupSuggestion("cancer", "ECDICT"),
                LookupSuggestion("cancellation", "ECDICT"),
                LookupSuggestion("canoe", "扩展词典"),
            ),
            result.prefixSuggestions,
        )
        assertEquals(listOf(LookupSuggestion("can", "ECDICT")), result.similarWords)
        assertTrue(result.hasSuggestions)
        assertEquals(listOf("canc"), lookupRepo.recorded)
    }

    @Test
    fun lookup_prefixLimitAndExtensionPrefixLimit_capMergedList() = runBlocking {
        val limited = LocalLookupService(
            wordRepo,
            lookupRepo,
            prefixLimit = 3,
            extensionPrefixLimit = 2,
        )
        wordRepo.prefixResults += listOf(
            word(1, "cana"),
            word(2, "canb"),
            word(3, "canc"),
            word(4, "cand"),
        )
        lookupRepo.extensionPrefixResults += listOf("cane", "canf")

        val result = limited.lookup("can")

        assertEquals(listOf("can" to 3), wordRepo.prefixCalls)
        assertEquals(listOf("can" to 2), lookupRepo.extensionPrefixCalls)
        assertEquals(listOf("cana", "canb", "canc"), result.prefixSuggestions.map { it.text })
    }

    @Test
    fun lookup_dedupesPrefixCaseInsensitively_keepingFirstTextAndMergedLabel() = runBlocking {
        wordRepo.prefixResults += listOf(word(1, "Cancel"))
        lookupRepo.extensionPrefixResults += listOf("cancel", "CANCEL")

        val result = service.lookup("canc")

        assertEquals(1, result.prefixSuggestions.size)
        assertEquals("Cancel", result.prefixSuggestions.single().text)
        assertEquals("ECDICT · 扩展词典", result.prefixSuggestions.single().sourceLabel)
    }

    @Test
    fun lookup_noHitsNoSuggestions_isValidEmptyResult() = runBlocking {
        val result = service.lookup("qwertyuiop")

        assertTrue(result.isValid)
        assertTrue(result.hasLocalHit.not())
        assertTrue(result.cards.isEmpty())
        assertTrue(result.prefixSuggestions.isEmpty())
        assertTrue(result.similarWords.isEmpty())
        assertFalse(result.hasSuggestions)
        assertEquals(listOf("qwertyuiop"), lookupRepo.recorded)
    }

    @Test
    fun lookup_extensionOnlyCard_hasNoEcdictWordFields() = runBlocking {
        val src = source(5, "扩展词典甲")
        lookupRepo.dictHits += hit(src, 50, "well", emptyList(), "adv. 好地")

        val result = service.lookup("well")

        val card = result.cards.single()
        assertEquals(LookupCardKind.EXTENSION, card.kind)
        assertEquals("ext_5_50", card.key)
        assertEquals("扩展词典甲", card.sourceTitle)
        assertEquals("well", card.headword)
        assertNull(card.matchedAlias)
        assertNull(card.wordId)
        assertNull(card.phonetic)
        assertNull(card.partOfSpeech)
        assertNull(card.englishDefinition)
        assertTrue(card.translationLines.isEmpty())
        assertTrue(card.roots.isEmpty())
        assertTrue(card.relatedWords.isEmpty())
        assertTrue(card.forms.isEmpty())
        assertNotNull(card.definition)
        assertEquals("adv. 好地", card.definition!!.plainText())
        assertTrue(wordRepo.detailCalls.isEmpty())
    }

    @Test
    fun lookup_blankPhoneticAndDefinition_becomeNull_andDefensivePrefixDisabled() = runBlocking {
        val w = Word(id = 7, spelling = "plain", sw = "plain", phonetic = "  ", definition = "  ", translation = "n. 朴素")
        wordRepo.exactBySpelling["plain"] = w
        wordRepo.details[7] = WordDetail(word = w)
        lookupRepo.extensionPrefixResults += listOf("should-not-be-used")

        val hitResult = service.lookup("plain")
        val card = hitResult.cards.single()
        assertNull(card.phonetic)
        assertNull(card.englishDefinition)
        assertNull(card.partOfSpeech)
        assertEquals(listOf("n. 朴素"), card.translationLines)

        val noExtPrefix = LocalLookupService(wordRepo, lookupRepo, extensionPrefixLimit = 0)
        val noHit = noExtPrefix.lookup("other")
        assertTrue(noHit.cards.isEmpty())
        assertTrue(lookupRepo.extensionPrefixCalls.isEmpty())
    }
}
