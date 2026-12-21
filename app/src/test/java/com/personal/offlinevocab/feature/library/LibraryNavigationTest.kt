package com.personal.offlinevocab.feature.library

import com.personal.offlinevocab.ui.nav.Routes
import org.junit.Assert.assertEquals
import org.junit.Test

/** 词书模块导航映射与 A08 学习入口路由约定（纯 JVM）。 */
class LibraryNavigationTest {

    @Test
    fun routesNavigator_mapsToFrozenRoutes() {
        val navigated = mutableListOf<String>()
        var backs = 0
        val navigator = RoutesLibraryNavigator(
            navigate = { navigated += it },
            popBackStack = { backs++ },
        )
        navigator.openBookPlan(7)
        navigator.openBookImport()
        navigator.openLearn()
        navigator.back()

        assertEquals(listOf("books/7/plan", "books/import", "learn"), navigated)
        assertEquals(Routes.BOOK_PLAN_PATTERN.replace("{${Routes.ARG_BOOK_ID}}", "7"), navigated[0])
        assertEquals(Routes.BOOK_IMPORT, navigated[1])
        assertEquals(Routes.LEARN, navigated[2])
        assertEquals(1, backs)
    }

    @Test
    fun learningEntryContract_usesLearnRouteWithoutArgs() {
        assertEquals(Routes.LEARN, LearningEntryContract.LEARN_ROUTE)
        assertEquals("learn", LearningEntryContract.LEARN_ROUTE)
    }
}
