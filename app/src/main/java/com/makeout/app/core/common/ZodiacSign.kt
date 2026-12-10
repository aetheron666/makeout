package com.makeout.app.core.common

import java.time.LocalDate
import java.time.MonthDay

/**
 * Zodiac calculation. Users may also choose their sign manually — many people
 * identify with a sign that differs from the astronomical date cut-offs.
 */
enum class ZodiacSign(val displayName: String, val emoji: String, val startMonthDay: MonthDay) {
    ARIES("Aries", "♈", MonthDay.of(3, 21)),
    TAURUS("Taurus", "♉", MonthDay.of(4, 20)),
    GEMINI("Gemini", "♊", MonthDay.of(5, 21)),
    CANCER("Cancer", "♋", MonthDay.of(6, 21)),
    LEO("Leo", "♌", MonthDay.of(7, 23)),
    VIRGO("Virgo", "♍", MonthDay.of(8, 23)),
    LIBRA("Libra", "♎", MonthDay.of(9, 23)),
    SCORPIO("Scorpio", "♏", MonthDay.of(10, 23)),
    SAGITTARIUS("Sagittarius", "♐", MonthDay.of(11, 22)),
    CAPRICORN("Capricorn", "♑", MonthDay.of(12, 22)),
    AQUARIUS("Aquarius", "♒", MonthDay.of(1, 20)),
    PISCES("Pisces", "♓", MonthDay.of(2, 19));

    companion object {
        fun fromBirthDate(date: LocalDate): ZodiacSign {
            val md = MonthDay.from(date)
            // Iterate reversed so the latest start boundary wins.
            return entries.sortedByDescending { it.startMonthDay }.firstOrNull { md >= it.startMonthDay }
                ?: CAPRICORN
        }

        fun fromKey(key: String?): ZodiacSign? =
            entries.firstOrNull { it.name.equals(key, ignoreCase = true) }

        val ordered: List<ZodiacSign> = entries.toList()
    }
}
