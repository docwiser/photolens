package com.photolens.data

import com.photolens.data.local.adapters.GemmaAdapter
import com.photolens.data.local.safeEnum
import com.photolens.data.model.AppSettings
import com.photolens.data.model.AppTheme
import com.photolens.data.repository.PhotoRepository
import org.junit.Assert.*
import org.junit.Test

class ParsingTest {
    @Test fun buildResultUsesToolArgs() {
        val r = GemmaAdapter.buildResult("", mapOf("description" to "A dog", "categories" to listOf("Pets", "Nature")))
        assertEquals("A dog", r.getString("description"))
        assertEquals(2, r.getJSONArray("categories").length())
    }

    @Test fun buildResultDefaultsCategories() {
        val r = GemmaAdapter.buildResult("A cat", mapOf("description" to "A cat"))
        assertEquals("Other", r.getJSONArray("categories").getString(0))
    }

    @Test fun buildResultExtractsJsonFromText() {
        val r = GemmaAdapter.buildResult("Sure! {\"description\":\"Beach\",\"categories\":[\"Travel\"]} done", null)
        assertEquals("Beach", r.getString("description"))
        assertEquals("Travel", r.getJSONArray("categories").getString(0))
    }

    @Test fun buildResultWrapsPlainText() {
        val r = GemmaAdapter.buildResult("Just text", null)
        assertEquals("Just text", r.getString("description"))
        assertEquals("Other", r.getJSONArray("categories").getString(0))
    }

    @Test fun parseCategoriesCleansInput() {
        assertEquals(listOf("Food", "a b"), PhotoRepository.parseCategories("{\"categories\":[\"Food\",\"Food\",\" \",\"a,b\"]}"))
        assertEquals(listOf("Other"), PhotoRepository.parseCategories("not json"))
        assertEquals(listOf("Other"), PhotoRepository.parseCategories("{\"categories\":[]}"))
    }

    @Test fun safeEnumFallsBack() {
        assertEquals(AppTheme.DARK, safeEnum("DARK", AppTheme.SYSTEM))
        assertEquals(AppTheme.SYSTEM, safeEnum("Dark Mode", AppTheme.SYSTEM))
        assertEquals(AppTheme.SYSTEM, safeEnum(null, AppTheme.SYSTEM))
    }

    @Test fun withDefaultFiltersKeepsOtherSettings() {
        val s = AppSettings(showVideos = false, minWidth = 500, mimeTypes = setOf("image/png"), theme = AppTheme.DARK, gridColumns = 5)
        val r = s.withDefaultFilters()
        assertTrue(r.showVideos)
        assertEquals(0, r.minWidth)
        assertTrue(r.mimeTypes.isEmpty())
        assertEquals(AppTheme.DARK, r.theme)
        assertEquals(5, r.gridColumns)
    }
}
