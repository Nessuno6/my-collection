package com.nessuno6.mycollection.ai

import com.nessuno6.mycollection.data.AiPrivacyMode
import com.nessuno6.mycollection.data.CollectionItem
import com.nessuno6.mycollection.data.ItemType
import com.nessuno6.mycollection.data.SiIndexedItem
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Privacy-first on-device query scoping, calendar narrowing, and PII redaction engine.
 *
 * Guarantees:
 * - Never scans or dumps the entire calendar or unrelated recent items into a cloud API prompt.
 * - Extracts specific date windows and topic keywords locally on-device before querying.
 * - Keeps sensitive device categories (Calendar, Notifications, Contacts) strictly on-device
 *   unless explicitly permitted by the user.
 * - Redacts personal identifiers (emails, phone numbers, long numeric codes, raw local paths)
 *   before any allowed snippet is sent to a cloud API key.
 */
object PrivacyContextEngine {

    data class QueryScope(
        val rawQuestion: String,
        val isCalendarIntent: Boolean,
        val isExplicitRecentIntent: Boolean,
        val requestedItemType: ItemType?,
        val keywords: List<String>,
        val dateWindow: Pair<Long, Long>?,
        val dateHintToken: String?,
        val narrowSearchQuery: String,
    )

    data class CloudDataPolicy(
        val mode: AiPrivacyMode,
        val allowCollectionItemsInCloud: Boolean,
        val allowCalendarInCloud: Boolean,
        val allowNotificationsContactsInCloud: Boolean,
        val allowPhotosFilesInCloud: Boolean,
        val redactPiiBeforeCloud: Boolean,
        val confirmBeforeCloudSend: Boolean,
    )

    data class ScopedContextPlan(
        val scope: QueryScope,
        val matchedLocalItems: List<CollectionItem>,
        val matchedSiItems: List<SiIndexedItem>,
        val cloudLocalItems: List<CollectionItem>,
        val cloudSiItems: List<SiIndexedItem>,
        val protectedOnDeviceItems: List<SiIndexedItem>,
        val shouldAnswerStrictlyOnDevice: Boolean,
    )

    private val CALENDAR_INTENT_WORDS = setOf(
        "event", "events", "calendar", "appointment", "appointments", "meeting", "meetings",
        "schedule", "scheduled", "agenda", "reminder", "reminders", "dentist", "doctor",
        "flight", "train", "dinner", "lunch", "birthday", "interview", "call", "class",
        "reservation", "booking", "party", "conference", "deadline", "standup", "sync",
        "today", "tomorrow", "tonight", "yesterday", "weekend", "monday", "tuesday",
        "wednesday", "thursday", "friday", "saturday", "sunday",
    )

    private val CALENDAR_PHRASES = listOf(
        "when is", "what time", "do i have", "am i free", "my schedule", "this week",
        "next week", "on my calendar", "coming up", "upcoming event",
    )

    private val RECENT_INTENT_WORDS = setOf(
        "recent", "recently", "latest", "newest", "last", "summarize", "summary", "overview",
        "saved", "upcoming", "codes",
    )

    private val STOP_WORDS = setOf(
        "a", "an", "the", "is", "are", "was", "were", "be", "been", "am", "do", "does", "did",
        "have", "has", "had", "i", "me", "my", "mine", "you", "your", "we", "our", "it", "its",
        "in", "on", "at", "to", "for", "of", "with", "about", "from", "by", "as", "into", "or",
        "and", "but", "if", "so", "than", "that", "this", "these", "those", "there", "here",
        "when", "what", "where", "who", "which", "how", "why", "can", "could", "would", "should",
        "will", "any", "some", "all", "check", "find", "show", "tell", "give", "get", "list",
        "look", "search", "please", "event", "events", "calendar", "schedule", "appointment",
        "appointments", "today", "tomorrow", "tonight", "yesterday", "week", "next", "this",
        "upcoming", "recent", "latest", "saved", "item", "items", "collection", "time", "date",
    )

    private val WEEKDAYS = mapOf(
        "sunday" to Calendar.SUNDAY,
        "monday" to Calendar.MONDAY,
        "tuesday" to Calendar.TUESDAY,
        "wednesday" to Calendar.WEDNESDAY,
        "thursday" to Calendar.THURSDAY,
        "friday" to Calendar.FRIDAY,
        "saturday" to Calendar.SATURDAY,
    )

    private val MONTHS = mapOf(
        "jan" to Calendar.JANUARY, "january" to Calendar.JANUARY,
        "feb" to Calendar.FEBRUARY, "february" to Calendar.FEBRUARY,
        "mar" to Calendar.MARCH, "march" to Calendar.MARCH,
        "apr" to Calendar.APRIL, "april" to Calendar.APRIL,
        "may" to Calendar.MAY,
        "jun" to Calendar.JUNE, "june" to Calendar.JUNE,
        "jul" to Calendar.JULY, "july" to Calendar.JULY,
        "aug" to Calendar.AUGUST, "august" to Calendar.AUGUST,
        "sep" to Calendar.SEPTEMBER, "sept" to Calendar.SEPTEMBER, "september" to Calendar.SEPTEMBER,
        "oct" to Calendar.OCTOBER, "october" to Calendar.OCTOBER,
        "nov" to Calendar.NOVEMBER, "november" to Calendar.NOVEMBER,
        "dec" to Calendar.DECEMBER, "december" to Calendar.DECEMBER,
    )

    private val EMAIL_REGEX = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")
    private val PHONE_REGEX = Regex("""(?<!\d)(?:\+?\d{1,3}[\s.-]?)?\(?\d{3}\)?[\s.-]?\d{3}[\s.-]?\d{4}(?!\d)""")
    private val LONG_SECRET_NUMBER_REGEX = Regex("""(?<!\d)\d(?:[\s-]?\d){11,19}(?!\d)""")
    private val FILE_PATH_REGEX = Regex("""(?:/storage|/sdcard|/data)/[^\s,;]+""")

    fun analyzeQuery(question: String, nowMs: Long = System.currentTimeMillis()): QueryScope {
        val clean = question.trim()
        val lower = clean.lowercase(Locale.US)
        val rawTokens = lower.split(Regex("[^\\p{L}\\p{N}_-]+")).filter { it.isNotBlank() }

        val dateInfo = extractDateWindow(lower, rawTokens, nowMs)
        val isCalendar = dateInfo != null ||
            rawTokens.any { it in CALENDAR_INTENT_WORDS } ||
            CALENDAR_PHRASES.any { lower.contains(it) }

        val isRecent = rawTokens.any { it in RECENT_INTENT_WORDS }
        val requestedType = when {
            rawTokens.any { it == "screenshot" || it == "screenshots" } -> ItemType.SCREENSHOT
            rawTokens.any { it == "link" || it == "links" || it == "url" || it == "website" } -> ItemType.LINK
            rawTokens.any { it == "voice" || it == "audio" || it == "memo" || it == "memos" || it == "recording" } -> ItemType.VOICE
            rawTokens.any { it == "note" || it == "notes" } -> ItemType.NOTE
            rawTokens.any { it == "photo" || it == "photos" || it == "image" || it == "images" } -> ItemType.IMAGE
            rawTokens.any { it == "file" || it == "files" || it == "pdf" || it == "document" || it == "documents" } -> ItemType.FILE
            else -> null
        }

        val keywords = rawTokens
            .filter { token ->
                token.length >= 2 &&
                    token !in STOP_WORDS &&
                    token !in WEEKDAYS &&
                    token !in MONTHS &&
                    !token.all { it.isDigit() }
            }
            .distinct()
            .take(5)

        val narrowParts = buildList {
            addAll(keywords)
            if (dateInfo?.second != null) add(dateInfo.second!!)
        }
        val narrowQuery = narrowParts.joinToString(" ").ifBlank { clean.take(64) }

        return QueryScope(
            rawQuestion = clean,
            isCalendarIntent = isCalendar,
            isExplicitRecentIntent = isRecent,
            requestedItemType = requestedType,
            keywords = keywords,
            dateWindow = dateInfo?.first,
            dateHintToken = dateInfo?.second,
            narrowSearchQuery = narrowQuery,
        )
    }

    /**
     * Strictly narrows System Intelligence hits on-device so we NEVER pass or scan
     * unrelated calendar events or noisy low-relevance device records.
     */
    fun filterSiHits(
        hits: List<SiIndexedItem>,
        scope: QueryScope,
        nowMs: Long = System.currentTimeMillis(),
        maxCalendarHits: Int = 5,
        maxOtherHits: Int = 5,
    ): List<SiIndexedItem> {
        val calendarHits = hits.filter { it.type.equals("CALENDAR", ignoreCase = true) }
        val otherHits = hits.filterNot { it.type.equals("CALENDAR", ignoreCase = true) }

        val filteredCal = calendarHits
            .filter { item ->
                val inWindow = scope.dateWindow?.let { (start, end) ->
                    item.timestampMs in start..end
                } ?: true
                val matchesKeyword = if (scope.keywords.isEmpty()) {
                    // Without specific topic keywords, only keep events within date window or upcoming 7 days
                    scope.dateWindow != null ||
                        (item.timestampMs >= startOfDayMs(nowMs) && item.timestampMs <= nowMs + 7L * DAY_MS)
                } else {
                    val hay = "${item.title} ${item.subtitle} ${item.bodyText} ${item.tags}".lowercase(Locale.US)
                    scope.keywords.any { kw -> hay.contains(kw) } || item.score >= 0.70
                }
                inWindow && matchesKeyword
            }
            .sortedBy { kotlin.math.abs(it.timestampMs - nowMs) }
            .take(maxCalendarHits)

        val filteredOther = otherHits
            .filter { item ->
                if (scope.keywords.isEmpty()) {
                    item.score >= 0.55
                } else {
                    val hay = "${item.title} ${item.subtitle} ${item.shortDescription} ${item.bodyText} ${item.tags}".lowercase(Locale.US)
                    scope.keywords.any { kw -> hay.contains(kw) } || item.score >= 0.65
                }
            }
            .sortedByDescending { it.score }
            .take(maxOtherHits)

        return (filteredCal + filteredOther).distinctBy { it.id }
    }

    /**
     * Strictly limits local Collection items to real matches (never dumps 10 unrelated recent items!).
     */
    fun selectLocalItems(
        ftsMatched: List<CollectionItem>,
        allActiveItems: List<CollectionItem>,
        scope: QueryScope,
        maxItems: Int = 6,
    ): List<CollectionItem> {
        val base = ftsMatched.filterNot { it.isPrivate || it.isTrashed }
        if (base.isNotEmpty()) {
            val typeFiltered = scope.requestedItemType?.let { req ->
                base.filter { it.type == req }.ifEmpty { base }
            } ?: base
            return typeFiltered.take(maxItems)
        }

        // Only fall back to recent collection items if the user explicitly asked for recent/type overview
        if (scope.isExplicitRecentIntent || scope.requestedItemType != null) {
            return allActiveItems
                .filterNot { it.isPrivate || it.isTrashed }
                .filter { scope.requestedItemType == null || it.type == scope.requestedItemType }
                .take(maxItems)
        }

        // Keyword fallback over title/summary/tags for short natural-language queries
        if (scope.keywords.isNotEmpty()) {
            return allActiveItems
                .filterNot { it.isPrivate || it.isTrashed }
                .filter { item ->
                    val hay = "${item.title} ${item.aiSummary} ${item.bodyText} ${item.tags.joinToString(" ")}".lowercase(Locale.US)
                    scope.keywords.any { kw -> hay.contains(kw) }
                }
                .take(maxItems)
        }

        return emptyList()
    }

    fun isSensitiveSiType(type: String): Boolean {
        val upper = type.uppercase(Locale.US)
        return upper == "CALENDAR" || upper == "NOTIFICATION" || upper == "CONTACT"
    }

    fun buildContextPlan(
        scope: QueryScope,
        matchedLocal: List<CollectionItem>,
        matchedSi: List<SiIndexedItem>,
        policy: CloudDataPolicy,
        hasCloudApiKey: Boolean,
    ): ScopedContextPlan {
        if (policy.mode == AiPrivacyMode.ON_DEVICE_ONLY || !hasCloudApiKey) {
            return ScopedContextPlan(
                scope = scope,
                matchedLocalItems = matchedLocal,
                matchedSiItems = matchedSi,
                cloudLocalItems = emptyList(),
                cloudSiItems = emptyList(),
                protectedOnDeviceItems = matchedSi,
                shouldAnswerStrictlyOnDevice = true,
            )
        }

        val cloudLocal = if (policy.allowCollectionItemsInCloud) matchedLocal else emptyList()
        val (cloudSi, protectedSi) = matchedSi.partition { si ->
            isSiItemAllowedInCloud(si.type, policy)
        }

        // Core privacy guarantee:
        // If the user asked about a calendar event (or matched protected Calendar/Notification/Contact items)
        // and Calendar is NOT explicitly opted into Cloud API, keep the entire answer strictly on-device!
        val calendarQueryBlockedFromCloud = scope.isCalendarIntent && !policy.allowCalendarInCloud
        val hasOnlyProtectedHits = protectedSi.isNotEmpty() && cloudLocal.isEmpty() && cloudSi.isEmpty()
        val strictlyOnDevice = calendarQueryBlockedFromCloud || hasOnlyProtectedHits

        return ScopedContextPlan(
            scope = scope,
            matchedLocalItems = matchedLocal,
            matchedSiItems = matchedSi,
            cloudLocalItems = if (strictlyOnDevice) emptyList() else cloudLocal,
            cloudSiItems = if (strictlyOnDevice) emptyList() else cloudSi,
            protectedOnDeviceItems = protectedSi,
            shouldAnswerStrictlyOnDevice = strictlyOnDevice,
        )
    }

    private fun isSiItemAllowedInCloud(type: String, policy: CloudDataPolicy): Boolean {
        if (policy.mode == AiPrivacyMode.ON_DEVICE_ONLY) return false
        return when (type.uppercase(Locale.US)) {
            "CALENDAR" -> policy.allowCalendarInCloud
            "NOTIFICATION", "CONTACT" -> policy.allowNotificationsContactsInCloud
            "PHOTO", "VIDEO", "FILE", "APP" -> policy.allowPhotosFilesInCloud
            else -> false
        }
    }

    /**
     * Strips emails, phone numbers, long numeric identifiers, and internal file paths
     * before sending allowed text snippets to a cloud API.
     */
    fun redactForCloud(text: String): String {
        if (text.isBlank()) return text
        return text
            .replace(EMAIL_REGEX, "[email]")
            .replace(PHONE_REGEX, "[phone]")
            .replace(LONG_SECRET_NUMBER_REGEX, "[redacted-id]")
            .replace(FILE_PATH_REGEX, "[local-file]")
    }

    fun buildDeterministicOnDeviceAnswer(
        scope: QueryScope,
        localItems: List<CollectionItem>,
        siItems: List<SiIndexedItem>,
    ): String {
        val calHits = siItems.filter { it.type.equals("CALENDAR", ignoreCase = true) }
        val otherSi = siItems.filterNot { it.type.equals("CALENDAR", ignoreCase = true) }

        if (calHits.isEmpty() && otherSi.isEmpty() && localItems.isEmpty()) {
            return if (scope.isCalendarIntent) {
                if (scope.keywords.isEmpty() && scope.dateWindow == null) {
                    "To protect your privacy, Ask AI does not scan your whole calendar. Mention a day (like \"tomorrow\" or \"Friday\") or an event keyword (like \"dentist\" or \"flight\")."
                } else {
                    "No matching calendar events were found on-device for \"${scope.narrowSearchQuery}\"."
                }
            } else {
                "No matching items were found on-device for your question."
            }
        }

        return buildString {
            if (calHits.isNotEmpty()) {
                appendLine(if (calHits.size == 1) "Matching event (on-device):" else "${calHits.size} matching events (on-device):")
                calHits.forEach { ev ->
                    val detail = ev.subtitle.ifBlank { formatEventDate(ev.timestampMs) }
                    append("• ${ev.title}")
                    if (detail.isNotBlank()) append(" — $detail")
                    if (ev.bodyText.isNotBlank()) append("\n  ${ev.bodyText.take(120)}")
                    appendLine()
                }
            }
            if (localItems.isNotEmpty()) {
                if (isNotEmpty()) appendLine()
                appendLine("From My Collection:")
                localItems.take(4).forEach { item ->
                    val snippet = item.aiSummary.ifBlank { item.bodyText.take(100) }
                    append("• ${item.title}")
                    if (snippet.isNotBlank()) append(" — $snippet")
                    appendLine()
                }
            }
            if (otherSi.isNotEmpty()) {
                if (isNotEmpty()) appendLine()
                appendLine("From device index:")
                otherSi.take(3).forEach { si ->
                    val snippet = si.shortDescription.ifBlank { si.subtitle }
                    append("• ${si.title}")
                    if (snippet.isNotBlank()) append(" — $snippet")
                    appendLine()
                }
            }
        }.trim()
    }

    private fun extractDateWindow(
        lower: String,
        tokens: List<String>,
        nowMs: Long,
    ): Pair<Pair<Long, Long>, String?>? {
        val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)

        if ("today" in tokens || "tonight" in tokens) {
            val start = startOfDayMs(nowMs)
            return (start to (start + DAY_MS - 1L)) to dateFmt.format(Date(start))
        }
        if ("tomorrow" in tokens) {
            val start = startOfDayMs(nowMs) + DAY_MS
            return (start to (start + DAY_MS - 1L)) to dateFmt.format(Date(start))
        }
        if ("yesterday" in tokens) {
            val start = startOfDayMs(nowMs) - DAY_MS
            return (start to (start + DAY_MS - 1L)) to dateFmt.format(Date(start))
        }
        if (lower.contains("this week")) {
            val start = startOfDayMs(nowMs)
            return (start to (start + 7L * DAY_MS - 1L)) to null
        }
        if (lower.contains("next week")) {
            val start = startOfDayMs(nowMs) + 7L * DAY_MS
            return (start to (start + 7L * DAY_MS - 1L)) to null
        }

        // ISO date yyyy-MM-dd
        Regex("""\b(\d{4})-(\d{2})-(\d{2})\b""").find(lower)?.let { m ->
            val y = m.groupValues[1].toIntOrNull()
            val mo = m.groupValues[2].toIntOrNull()
            val d = m.groupValues[3].toIntOrNull()
            if (y != null && mo in 1..12 && d in 1..31) {
                val cal = Calendar.getInstance().apply {
                    timeInMillis = nowMs
                    set(y, mo!! - 1, d!!, 0, 0, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                val start = cal.timeInMillis
                return (start to (start + DAY_MS - 1L)) to dateFmt.format(Date(start))
            }
        }

        // "Dec 25" or "25 Dec"
        for (i in tokens.indices) {
            val month = MONTHS[tokens[i]] ?: continue
            val dayAfter = tokens.getOrNull(i + 1)?.toIntOrNull()?.takeIf { it in 1..31 }
            val dayBefore = tokens.getOrNull(i - 1)?.toIntOrNull()?.takeIf { it in 1..31 }
            val day = dayAfter ?: dayBefore ?: continue
            val cal = Calendar.getInstance().apply {
                timeInMillis = nowMs
                set(Calendar.MONTH, month)
                set(Calendar.DAY_OF_MONTH, day)
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val start = cal.timeInMillis
            return (start to (start + DAY_MS - 1L)) to dateFmt.format(Date(start))
        }

        // Weekday ("Monday" .. "Sunday") -> nearest upcoming occurrence within next 7 days
        for (tok in tokens) {
            val targetDow = WEEKDAYS[tok] ?: continue
            val cal = Calendar.getInstance().apply {
                timeInMillis = nowMs
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val currentDow = cal.get(Calendar.DAY_OF_WEEK)
            var delta = (targetDow - currentDow + 7) % 7
            if (delta == 0 && lower.contains("next $tok")) delta = 7
            cal.add(Calendar.DAY_OF_YEAR, delta)
            val start = cal.timeInMillis
            return (start to (start + DAY_MS - 1L)) to dateFmt.format(Date(start))
        }

        return null
    }

    private fun startOfDayMs(ts: Long): Long = Calendar.getInstance().apply {
        timeInMillis = ts
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun formatEventDate(ts: Long): String {
        if (ts <= 0L) return ""
        return SimpleDateFormat("EEE, MMM d · HH:mm", Locale.getDefault()).format(Date(ts))
    }

    private const val DAY_MS = 24L * 60L * 60L * 1000L
}
