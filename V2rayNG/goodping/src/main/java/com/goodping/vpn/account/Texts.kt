package com.goodping.vpn.account

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.floor

/** Numbers and dates as they are written in Persian. */
internal object Texts {

    data class Day(val year: Int, val month: Int, val day: Int)

    /** @property isGiga in GB, or else in MB. */
    data class Size(val number: String, val isGiga: Boolean)

    /** @property day null for today. */
    data class Moment(val clock: String, val day: Day?)

    fun digits(text: String): String = text.map { if (it in '0'..'9') '۰' + (it - '0') else it }.joinToString("")

    fun digits(number: Int): String = digits(number.toString())

    /** The day in the Persian calendar. */
    fun day(unixSeconds: Long, zone: ZoneId): Day =
        persian(Instant.ofEpochSecond(unixSeconds.coerceAtMost(LAST_SECOND)).atZone(zone).toLocalDate())

    fun moment(unixSeconds: Long, now: Long, zone: ZoneId): Moment {
        val time = Instant.ofEpochSecond(unixSeconds).atZone(zone)
        val today = Instant.ofEpochSecond(now).atZone(zone).toLocalDate()
        return Moment(
            clock = digits(String.format(Locale.ROOT, "%02d:%02d", time.hour, time.minute)),
            day = persian(time.toLocalDate()).takeIf { time.toLocalDate() != today },
        )
    }

    /** A size as a number and its unit: 42 GB, 3٫5 GB, 512 MB. */
    fun size(bytes: Long): Size {
        val isGiga = bytes >= GIGA
        val size = bytes / if (isGiga) GIGA else MEGA
        // Rounded down: what is shown as left is really there.
        val number = if (size >= 10 || !isGiga) {
            floor(size).toLong().toString()
        } else {
            val tenths = floor(size * 10).toLong()
            if (tenths % 10 == 0L) "${tenths / 10}" else "${tenths / 10}٫${tenths % 10}"
        }
        return Size(digits(number), isGiga)
    }

    /**
     * The year begins on the day of the spring equinox. Over 33 years that makes 8 leap years, which
     * holds for the years 1178 to 1633.
     */
    internal fun persian(date: LocalDate): Day {
        val days = date.toEpochDay() - FIRST_DAY
        val cycle = Math.floorDiv(days, CYCLE_DAYS)
        var rest = Math.floorMod(days, CYCLE_DAYS).toInt()
        var year = 0
        while (rest >= length(year)) {
            rest -= length(year)
            year++
        }
        val month = if (rest < 186) rest / 31 else 6 + (rest - 186) / 30
        val day = if (rest < 186) rest % 31 else (rest - 186) % 30
        return Day(FIRST_YEAR + (cycle * 33).toInt() + year, month + 1, day + 1)
    }

    /** Of a year in the cycle that begins with 1375. */
    private fun length(year: Int) = if (year in LEAP_YEARS) 366 else 365

    private const val MEGA = 1024.0 * 1024
    private const val GIGA = MEGA * 1024
    private const val LAST_SECOND = 253402300799
    private const val FIRST_YEAR = 1375
    private const val CYCLE_DAYS = 33L * 365 + 8

    // 1375, 1379, 1383, 1387, 1391, 1395, 1399 and 1403. The next one, 1408, begins the next cycle.
    private val LEAP_YEARS = setOf(0, 4, 8, 12, 16, 20, 24, 28)
    private val FIRST_DAY = LocalDate.of(1996, 3, 20).toEpochDay()
}
