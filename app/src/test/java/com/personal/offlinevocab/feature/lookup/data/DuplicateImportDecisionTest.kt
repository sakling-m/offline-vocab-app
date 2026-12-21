package com.personal.offlinevocab.feature.lookup.data

import com.personal.offlinevocab.core.model.DictSource
import com.personal.offlinevocab.core.model.DuplicateDictPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A11a 纯 JVM 单测：同名重复导入策略的纯决策与预览判定（不依赖 Room/Android）。 */
class DuplicateImportDecisionTest {

    private val existing = DictSource(id = 7L, title = "同名词典", entryCount = 5)

    @Test
    fun decideDuplicateImport_noExisting_alwaysImportsNew() {
        assertEquals(DuplicateImportDecision.IMPORT_NEW, decideDuplicateImport(null, DuplicateDictPolicy.SKIP))
        assertEquals(DuplicateImportDecision.IMPORT_NEW, decideDuplicateImport(null, DuplicateDictPolicy.OVERWRITE))
    }

    @Test
    fun decideDuplicateImport_existing_followsPolicy() {
        assertEquals(
            DuplicateImportDecision.SKIP_EXISTING,
            decideDuplicateImport(existing, DuplicateDictPolicy.SKIP),
        )
        assertEquals(
            DuplicateImportDecision.OVERWRITE_EXISTING,
            decideDuplicateImport(existing, DuplicateDictPolicy.OVERWRITE),
        )
    }

    @Test
    fun previewDecisionFor_matchesPureDecision() {
        val parse = LingoesTxtParser.parseText("###Title\n词典\n\nword\ndef\n")
        val fresh = ExtensionDictionaryPreview(parse, duplicateOf = null, rejection = null, previewedAt = 10L)
        assertFalse(fresh.hasDuplicateTitle)
        assertTrue(fresh.isImportable)
        assertEquals("词典", fresh.title)
        assertEquals(1, fresh.entryCount)
        assertEquals(0, fresh.failureCount)
        assertEquals(DuplicateImportDecision.IMPORT_NEW, fresh.decisionFor(DuplicateDictPolicy.SKIP))
        assertEquals(DuplicateImportDecision.IMPORT_NEW, fresh.decisionFor(DuplicateDictPolicy.OVERWRITE))

        val duplicated = fresh.copy(duplicateOf = existing, previewedAt = 20L)
        assertTrue(duplicated.hasDuplicateTitle)
        assertEquals(
            DuplicateImportDecision.SKIP_EXISTING,
            duplicated.decisionFor(DuplicateDictPolicy.SKIP),
        )
        assertEquals(
            DuplicateImportDecision.OVERWRITE_EXISTING,
            duplicated.decisionFor(DuplicateDictPolicy.OVERWRITE),
        )

        val rejected = fresh.copy(rejection = ExtensionImportRejection.NO_VALID_ENTRIES)
        assertFalse(rejected.isImportable)
        assertTrue(ExtensionImportRejection.MISSING_TITLE.message.isNotBlank())
        assertTrue(ExtensionImportRejection.NO_VALID_ENTRIES.message.isNotBlank())
    }
}
