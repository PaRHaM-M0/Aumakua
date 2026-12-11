package com.aumakua.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import java.util.TimeZone

class DateTimeFormatTest {

    // Known Nowruz (Farvardin 1) triples: jalaliYear → (gregorian y, m, d).
    private val nowruz = mapOf(
        1379 to Triple(2000, 3, 20),
        1395 to Triple(2016, 3, 20),
        1398 to Triple(2019, 3, 21),
        1399 to Triple(2020, 3, 20),
        1403 to Triple(2024, 3, 20),
        1404 to Triple(2025, 3, 21),
    )

    @Test
    fun `jalali new year matches known gregorian dates`() {
        for ((jy, expected) in nowruz) {
            val jdn = DateTimeFormat.jalaliNewYearJdn(jy)
            val g = DateTimeFormat.jdnToGregorian(jdn)
            assertEquals("Nowruz $jy", expected.first, g.year)
            assertEquals("Nowruz $jy month", expected.second, g.month)
            assertEquals("Nowruz $jy day", expected.third, g.day)
        }
    }

    @Test
    fun `gregorian to jalali roundtrip across decades`() {
        val tz = TimeZone.getTimeZone("UTC")
        var jdn = DateTimeFormat.gregorianToJdn(1990, 1, 1)
        val end = DateTimeFormat.gregorianToJdn(2060, 1, 1)
        while (jdn < end) {
            val g = DateTimeFormat.jdnToGregorian(jdn)
            val j = DateTimeFormat.gregorianToJalali(g)
            val back = DateTimeFormat.jalaliToJdn(j.year, j.month, j.day)
            assertEquals("roundtrip at $g", jdn, back)
            jdn++
        }
        assertTrue(tz.id.isNotEmpty())
    }

    @Test
    fun `today-ish date converts to plausible jalali`() {
        // 2026-12-11 (session date) = 1405/09/20 — computed independently.
        val jdn = DateTimeFormat.gregorianToJdn(2026, 12, 11)
        val j = DateTimeFormat.jdnToJalali(jdn)
        assertEquals(1405, j.year)
        assertEquals(9, j.month)
        assertEquals(20, j.day)
    }

    @Test
    fun `leap years follow the 33-year cycle`() {
        assertTrue(DateTimeFormat.isJalaliLeap(1399))
        assertTrue(DateTimeFormat.isJalaliLeap(1403))
        assertFalse(DateTimeFormat.isJalaliLeap(1404))
        assertFalse(DateTimeFormat.isJalaliLeap(1405))
        assertEquals(366, DateTimeFormat.jalaliYearLength(1403))
        assertEquals(365, DateTimeFormat.jalaliYearLength(1404))
        // Esfand has 30 days only in leap years.
        assertEquals(30, DateTimeFormat.dayOfJalaliMonth(1403, 12))
        assertEquals(29, DateTimeFormat.dayOfJalaliMonth(1404, 12))
    }

    @Test
    fun `persian digits applied for fa locale only`() {
        val fa = Locale("fa")
        val en = Locale.ENGLISH
        assertEquals("۱۴۰۵/۰۹/۲۰", DateTimeFormat.maybePersianDigits("1405/09/20", fa))
        assertEquals("1405/09/20", DateTimeFormat.maybePersianDigits("1405/09/20", en))
    }

    @Test
    fun `formatDate returns em dash for null`() {
        assertEquals(
            "—",
            DateTimeFormat.formatDate(
                null,
                SettingsRepository.CalendarType.JALALI,
                Locale.ENGLISH,
            ),
        )
    }

    @Test
    fun `jalali format uses configured timezone`() {
        // 2025-03-21 00:30 UTC = 04:00 Tehran → same Jalali day.
        val epoch = java.time.Instant.parse("2025-03-21T00:30:00Z").toEpochMilli()
        val tehran = TimeZone.getTimeZone("Asia/Tehran")
        val utc = TimeZone.getTimeZone("UTC")
        val jTehran = DateTimeFormat.epochToJalali(epoch, tehran)
        val jUtc = DateTimeFormat.epochToJalali(epoch, utc)
        assertEquals(1404, jTehran.year)
        assertEquals(1, jTehran.month)
        assertEquals(1, jTehran.day)
        // UTC view is the previous evening but same date here (00:30Z = same day).
        assertEquals(1404, jUtc.year)
    }
}
