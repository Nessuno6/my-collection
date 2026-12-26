package com.nessuno6.mycollection

import com.nessuno6.mycollection.ai.GeminiClient
import com.nessuno6.mycollection.ai.GeminiRawAction
import com.nessuno6.mycollection.ai.PrivacyContextEngine
import com.nessuno6.mycollection.capture.CaptureHelper
import com.nessuno6.mycollection.data.AiPrivacyMode
import com.nessuno6.mycollection.data.CollectionItem
import com.nessuno6.mycollection.data.ContextualAction
import com.nessuno6.mycollection.data.ContextualActionType
import com.nessuno6.mycollection.data.GeminiApiKeyEntry
import com.nessuno6.mycollection.data.ItemType
import com.nessuno6.mycollection.data.SiIndexedItem
import com.nessuno6.mycollection.updater.GitHubUpdater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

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

    @Test
    fun calendarQueryNarrowsByDateAndKeywordWithoutScanningWholeCalendar() {
        val now = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 23, 10, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val tomorrowNoon = now + 26L * 3600L * 1000L
        val nextMonth = now + 35L * 24L * 3600L * 1000L

        val scope = PrivacyContextEngine.analyzeQuery("When is my dentist appointment tomorrow?", nowMs = now)
        assertTrue(scope.isCalendarIntent)
        assertTrue(scope.keywords.contains("dentist"))
        assertEquals("2026-12-24", scope.dateHintToken)

        val dentistTomorrow = SiIndexedItem(
            id = "cal:1", type = "CALENDAR", title = "Dentist Checkup", subtitle = "2026-12-24 14:30",
            shortDescription = "", bodyText = "Dr. Rossi", tags = "calendar dentist", uri = "", mimeType = "",
            path = "", sizeBytes = 0, timestampMs = tomorrowNoon, score = 0.85, matchSource = "hybrid",
        )
        val unrelatedTomorrow = dentistTomorrow.copy(
            id = "cal:2", title = "Team Standup", bodyText = "Weekly sync", tags = "calendar work", score = 0.35,
        )
        val dentistNextMonth = dentistTomorrow.copy(
            id = "cal:3", title = "Dentist Follow-up", subtitle = "2027-01-27 09:00", timestampMs = nextMonth,
        )

        val filtered = PrivacyContextEngine.filterSiHits(
            hits = listOf(dentistTomorrow, unrelatedTomorrow, dentistNextMonth),
            scope = scope,
            nowMs = now,
        )
        assertEquals(1, filtered.size)
        assertEquals("cal:1", filtered.first().id)
    }

    @Test
    fun privateHybridKeepsCalendarQueriesStrictlyOnDeviceAndNeverTouchesApiKey() {
        val scope = PrivacyContextEngine.analyzeQuery("Do I have a flight tomorrow?")
        val calHit = SiIndexedItem(
            id = "cal:99", type = "CALENDAR", title = "Flight AZ608", subtitle = "2026-12-24 08:15",
            shortDescription = "", bodyText = "", tags = "calendar flight", uri = "", mimeType = "",
            path = "", sizeBytes = 0, timestampMs = System.currentTimeMillis() + 86_400_000L, score = 0.9, matchSource = "hybrid",
        )
        val policy = PrivacyContextEngine.CloudDataPolicy(
            mode = AiPrivacyMode.PRIVATE_HYBRID,
            allowCollectionItemsInCloud = true,
            allowCalendarInCloud = false,
            allowNotificationsContactsInCloud = false,
            allowPhotosFilesInCloud = false,
            redactPiiBeforeCloud = true,
            confirmBeforeCloudSend = false,
        )

        val plan = PrivacyContextEngine.buildContextPlan(
            scope = scope,
            matchedLocal = emptyList(),
            matchedSi = listOf(calHit),
            policy = policy,
            hasCloudApiKey = true,
        )
        assertTrue(plan.shouldAnswerStrictlyOnDevice)
        assertTrue(plan.cloudLocalItems.isEmpty())
        assertTrue(plan.cloudSiItems.isEmpty())
    }

    @Test
    fun localSelectionNeverDumpsUnrelatedRecentItemsOnSpecificQuery() {
        val unrelated = CollectionItem(id = "i1", type = ItemType.NOTE, title = "Grocery list", bodyText = "Milk and bread")
        val scope = PrivacyContextEngine.analyzeQuery("Find my Paris hotel booking")
        val selected = PrivacyContextEngine.selectLocalItems(
            ftsMatched = emptyList(),
            allActiveItems = listOf(unrelated),
            scope = scope,
        )
        assertTrue(selected.isEmpty())
    }

    @Test
    fun cloudPiiRedactionMasksEmailsPhonesIdsAndLocalPaths() {
        val raw = "Contact alice@example.com or +1 555-867-5309 ref 4532 1234 5678 9012 file /storage/emulated/0/Download/secret.pdf"
        val redacted = PrivacyContextEngine.redactForCloud(raw)
        assertFalse(redacted.contains("alice@example.com"))
        assertFalse(redacted.contains("555-867-5309"))
        assertFalse(redacted.contains("4532 1234 5678 9012"))
        assertFalse(redacted.contains("/storage/emulated/0"))
        assertTrue(redacted.contains("[email]"))
        assertTrue(redacted.contains("[phone]"))
        assertTrue(redacted.contains("[redacted-id]"))
        assertTrue(redacted.contains("[local-file]"))
    }

    @Test
    fun bestUrlExtractionPrefersExplicitThenActionThenText() {
        assertEquals(
            "https://youtu.be/abc123",
            CaptureHelper.extractBestUrl(
                explicitUrl = "youtu.be/abc123",
                text = "https://other.example",
            ),
        )
        assertEquals(
            "https://reddit.com/r/LocalLLaMA",
            CaptureHelper.extractBestUrl(
                explicitUrl = "",
                text = "no url here",
                actions = listOf(ContextualAction(ContextualActionType.OPEN_URL, "Open", "reddit.com/r/LocalLLaMA")),
            ),
        )
        assertTrue(CaptureHelper.resolveRedditUrl("r/LocalLLaMA", "Amazon Ergo").startsWith("https://www.reddit.com/r/LocalLLaMA/"))
    }
}
