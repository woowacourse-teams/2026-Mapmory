package com.mapmory.shared.presentation.date

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LocalizedDateDisplayTest {
    @Test
    fun `British and US English dates use regional order and spell out the month`() {
        val date = LocalDate.parse("2026-04-03")

        for (includeWeekday in listOf(false, true)) {
            val british = formatLocalDate(date, "en-GB", includeWeekday)
            val american = formatLocalDate(date, "en-US", includeWeekday)

            assertTrue(Regex("""\b0?3 Apr""").containsMatchIn(british), british)
            assertTrue(Regex("""\bApr\w* 3\b""").containsMatchIn(american), american)
            assertTrue(british.contains("2026"), british)
            assertTrue(american.contains("2026"), american)
            if (includeWeekday) {
                assertTrue(british.contains("Friday"), british)
                assertTrue(american.contains("Friday"), american)
            }
        }
    }

    @Test
    fun `older date values keep their stored calendar day even with a time offset`() {
        val expected = LocalDate.parse("2026-04-03")

        assertEquals(expected, "2026.4.3".toStoredLocalDate())
        assertEquals(expected, "2026/04/03".toStoredLocalDate())
        assertEquals(expected, "2026-04-03T23:59:00-07:00".toStoredLocalDate())
    }

    @Test
    fun `missing invalid and ambiguous values have no display date`() {
        listOf(null, "", "날짜 미상", "2026-02-30", "04/03/2026").forEach { value ->
            assertNull(value.toStoredLocalDate(), value)
        }
    }
}
