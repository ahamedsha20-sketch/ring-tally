package com.ringtally

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Due-date maths for the widget. */
object Pregnancy {
    val DUE: LocalDate = LocalDate.of(2027, 5, 26)

    fun daysLeft(today: LocalDate = LocalDate.now()): Long = ChronoUnit.DAYS.between(today, DUE)

    /** Gestational age in weeks (fractional), counted back from the due date at 40 weeks. */
    fun weeks(today: LocalDate = LocalDate.now()): Float {
        val days = (280L - daysLeft(today)).coerceIn(0L, 294L)
        return days / 7f
    }

    fun arrivalText(today: LocalDate = LocalDate.now()): String {
        val d = daysLeft(today)
        return when {
            d > 1L -> "$d days for arrival"
            d == 1L -> "1 day for arrival"
            d == 0L -> "Due today"
            else -> "Any day now"
        }
    }
}
