package com.nessuno6.mycollection

import com.nessuno6.mycollection.ai.GeminiClient
import com.nessuno6.mycollection.ai.GeminiRawAction
import com.nessuno6.mycollection.capture.CaptureHelper
import com.nessuno6.mycollection.data.ContextualActionType
import com.nessuno6.mycollection.data.GeminiApiKeyEntry
import com.nessuno6.mycollection.data.SiIndexedItem
import com.nessuno6.mycollection.updater.GitHubUpdater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MyCollectionUnitTest {

    @Test
    fun versionComparisonHandlesSemverAndPrefix() {
        assertTrue(GitHubUpdater.isNewerVersion("v1.0.1", "1.0.0"))
        assertTrue(GitHubUpdater.isNewerVersion("2.0.0", "1.9.9"))
        assertFalse(GitHubUpdater.isNewerVersion("v1.0.0", "1.0.0"))
        assertFalse(GitHubUpdater.isNewerVersion("0.9.5", "1.0.0"))
    }

    @Test
    fun heuristicActionExtractionFindsUrlEmailAndPhone() {
        val text = "Flight confirmation at https://airline.example/trip?id=42 contact help@airline.example or +1 555-234-5678"
        val url = CaptureHelper.extractFirstUrl(text)
        assertEquals("https://airline.example/trip?id=42", url)

        val actions = CaptureHelper.extractHeuristicActions(text)
        assertTrue(actions.any { it.type == ContextualActionType.OPEN_URL && it.value == url })
        assertTrue(actions.any { it.type == ContextualActionType.SEND_EMAIL && it.value == "help@airline.example" })
        assertTrue(actions.any { it.type == ContextualActionType.CALL_PHONE })
    }

    @Test
    fun geminiRawActionMappingFiltersInvalidTypes() {
        val mapped = GeminiClient.mapRawActions(
            listOf(
                GeminiRawAction(type = "CALENDAR_EVENT", label = "Add Flight", value = "Flight AZ608", extra = "2026-12-25 10:00"),
                GeminiRawAction(type = "COPY_CODE", label = "", value = "PNR-9942"),
                GeminiRawAction(type = "UNKNOWN_ACTION", label = "Bad", value = "foo"),
                GeminiRawAction(type = "OPEN_MAPS", label = "Directions", value = ""),
            ),
        )
        assertEquals(2, mapped.size)
        assertEquals(ContextualActionType.CALENDAR_EVENT, mapped[0].type)
        assertEquals("Copy code", mapped[1].label)
    }

    @Test
    fun apiKeyMaskingNeverExposesFullSecret() {
        val entry = GeminiApiKeyEntry(id = "k1", label = "Primary", apiKey = "AIzaSyD1234567890abcdefghijklmno")
        val masked = entry.maskedKey()
        assertTrue(masked.startsWith("AIzaSy"))
        assertTrue(masked.endsWith("lmno"))
        assertFalse(masked.contains("1234567890"))
    }

    @Test
    fun systemIntelligenceScreenshotDetectionWorks() {
        val shot = SiIndexedItem(
            id = "1",
            type = "PHOTO",
            title = "Screenshot_20261222_Chrome.png",
            subtitle = "",
            shortDescription = "",
            bodyText = "",
            tags = "",
            uri = "",
            mimeType = "image/png",
            path = "/storage/emulated/0/DCIM/Screenshots/Screenshot_20261222_Chrome.png",
            sizeBytes = 100L,
            timestampMs = 0L,
            score = 1.0,
            matchSource = "recent",
        )
        val cameraPhoto = shot.copy(title = "20261222_140000.jpg", path = "/storage/emulated/0/DCIM/Camera/20261222_140000.jpg")
        assertTrue(shot.isLikelyScreenshot())
        assertFalse(cameraPhoto.isLikelyScreenshot())
    }
}
