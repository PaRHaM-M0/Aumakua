package com.aumakua.app.core

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Date/time formatting with optional Jalali (Solar Hijri) calendar and
 * Persian digits for the Persian locale.
 *
 * Jalali conversion: arithmetic Persian calendar using the 33-year leap cycle
 * (leap years at y mod 33 ∈ {1,5,9,13,17,22,26,30}) anchored at
 * Farvardin 1, 1404 = 2025-03-21. Verified against known Nowruz dates in
 * unit tests (1398/1399/1403/1404).
 */
object DateTimeFormat {

    /** Formats epoch millis as "yyyy/MM/dd HH:mm" (or Jalali equivalent). */
    fun format(
        epochMillis: Long?,
        calendar: SettingsRepository.CalendarType,
        locale: Locale,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String {
        if (epochMillis == null || epochMillis <= 0L) return "—"
        return when (calendar) {
            SettingsRepository.CalendarType.GREGORIAN -> {
                val f = java.text.SimpleDateFormat("yyyy/MM/dd HH:mm", locale).apply {
                    this.timeZone = timeZone
                }
                maybePersianDigits(f.format(java.util.Date(epochMillis)), locale)
            }
            SettingsRepository.CalendarType.JALALI -> {
                val j = epochToJalali(epochMillis, timeZone)
                val time = java.text.SimpleDateFormat("HH:mm", Locale.ROOT).apply {
                    this.timeZone = timeZone
                }.format(java.util.Date(epochMillis))
                val raw = "%04d/%02d/%02d %s".format(Locale.ROOT, j.year, j.month, j.day, time)
                maybePersianDigits(raw, locale)
            }
        }
    }

    /** Short form for lists: "yyyy/MM/dd" (Jalali or Gregorian). */
    fun formatDate(
        epochMillis: Long?,
        calendar: SettingsRepository.CalendarType,
        locale: Locale,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String {
        if (epochMillis == null || epochMillis <= 0L) return "—"
        return when (calendar) {
            SettingsRepository.CalendarType.GREGORIAN -> {
                val f = java.text.SimpleDateFormat("yyyy/MM/dd", locale).apply {
                    this.timeZone = timeZone
                }
                maybePersianDigits(f.format(java.util.Date(epochMillis)), locale)
            }
            SettingsRepository.CalendarType.JALALI -> {
                val j = epochToJalali(epochMillis, timeZone)
                maybePersianDigits(
                    "%04d/%02d/%02d".format(Locale.ROOT, j.year, j.month, j.day),
                    locale,
                )
            }
        }
    }

    fun maybePersianDigits(text: String, locale: Locale): String {
        if (locale.language != "fa") return text
        val digits = charArrayOf('۰', '۱', '۲', '۳', '۴', '۵', '۶', '۷', '۸', '۹')
        return buildString(text.length) {
            for (ch in text) {
                append(if (ch in '0'..'9') digits[ch - '0'] else ch)
            }
        }
    }

    data class JalaliDate(val year: Int, val month: Int, val day: Int)
    data class GregorianDate(val year: Int, val month: Int, val day: Int)

    fun epochToJalali(epochMillis: Long, timeZone: TimeZone = TimeZone.getDefault()): JalaliDate {
        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = epochMillis }
        return gregorianToJalali(
            GregorianDate(
                cal.get(Calendar.YEAR),
                cal.get(Calendar.MONTH) + 1,
                cal.get(Calendar.DAY_OF_MONTH),
            ),
        )
    }

    // ------------------------------------------------------------------
    // Persian (Jalali) arithmetic calendar
    // ------------------------------------------------------------------

    private const val ANCHOR_JALALI_YEAR = 1404
    private val LEAP_RESIDUES = setOf(1, 5, 9, 13, 17, 22, 26, 30)

    fun isJalaliLeap(year: Int): Boolean {
        val r = ((year % 33) + 33) % 33
        return r in LEAP_RESIDUES
    }

    fun jalaliYearLength(year: Int): Int = if (isJalaliLeap(year)) 366 else 365

    /** JDN of Farvardin 1 of the given Jalali year. */
    internal fun jalaliNewYearJdn(year: Int): Int {
        // Anchor: Farvardin 1, 1404 == 2025-03-21.
        val anchor = gregorianToJdn(2025, 3, 21)
        if (year == ANCHOR_JALALI_YEAR) return anchor
        var jdn = anchor
        if (year > ANCHOR_JALALI_YEAR) {
            for (y in ANCHOR_JALALI_YEAR until year) jdn += jalaliYearLength(y)
        } else {
            for (y in ANCHOR_JALALI_YEAR downTo year + 1) jdn -= jalaliYearLength(y - 1)
        }
        return jdn
    }

    /** Jalali → Gregorian. */
    fun jalaliToGregorian(j: JalaliDate): GregorianDate {
        val jdn = jalaliToJdn(j.year, j.month, j.day)
        return jdnToGregorian(jdn)
    }

    /** Gregorian → Jalali. */
    fun gregorianToJalali(g: GregorianDate): JalaliDate {
        return jdnToJalali(gregorianToJdn(g.year, g.month, g.day))
    }

    internal fun jalaliToJdn(jy: Int, jm: Int, jd: Int): Int {
        require(jm in 1..12 && jd in 1..dayOfJalaliMonth(jy, jm)) {
            "invalid Jalali date $jy-$jm-$jd"
        }
        val dayOfYear = if (jm <= 6) {
            (jm - 1) * 31 + (jd - 1)
        } else {
            186 + (jm - 7) * 30 + (jd - 1)
        }
        return jalaliNewYearJdn(jy) + dayOfYear
    }

    internal fun jdnToJalali(jdn: Int): JalaliDate {
        // Estimate the year, then correct by walking at most a couple steps.
        val anchor = gregorianToJdn(2025, 3, 21)
        var year = ANCHOR_JALALI_YEAR + Math.floor((jdn - anchor) / 365.24219888).toInt()
        // Correct so that jalaliNewYearJdn(year) <= jdn < jalaliNewYearJdn(year+1)
        while (jdn < jalaliNewYearJdn(year)) year--
        while (jdn >= jalaliNewYearJdn(year + 1)) year++
        val dayOfYear = jdn - jalaliNewYearJdn(year)
        return if (dayOfYear < 186) {
            JalaliDate(year, dayOfYear / 31 + 1, dayOfYear % 31 + 1)
        } else {
            val d = dayOfYear - 186
            JalaliDate(year, d / 30 + 7, d % 30 + 1)
        }
    }

    fun dayOfJalaliMonth(year: Int, month: Int): Int = when {
        month <= 6 -> 31
        month <= 11 -> 30
        else -> if (isJalaliLeap(year)) 30 else 29
    }

    // ------------------------------------------------------------------
    // Gregorian ⇄ JDN
    // ------------------------------------------------------------------

    internal fun gregorianToJdn(y: Int, m: Int, d: Int): Int {
        val a = (14 - m) / 12
        val y2 = y + 4800 - a
        val m2 = m + 12 * a - 3
        return d + (153 * m2 + 2) / 5 + 365 * y2 + y2 / 4 - y2 / 100 + y2 / 400 - 32045
    }

    internal fun jdnToGregorian(jdn: Int): GregorianDate {
        var a = jdn + 32044
        val b = (4 * a + 3) / 146097
        val c = a - (146097 * b) / 4
        val d = (4 * c + 3) / 1461
        val e = c - (1461 * d) / 4
        val m = (5 * e + 2) / 153
        val day = e - (153 * m + 2) / 5 + 1
        val month = m + 3 - 12 * (m / 10)
        val year = 100 * b + d - 4800 + m / 10
        return GregorianDate(year, month, day)
    }
}
