package app.khutru.core.calendar

import java.time.LocalDate

/**
 * Bikram Sambat month-length table and AD conversion for BS 1970..2100 (AD 1913-04-13 .. 2044-04-12).
 *
 * Data provenance. Month lengths were cross-checked year by year across these open-source tables:
 *  - bikram-sambat 1.8.1 (npm, Medic, Apache-2.0), BS 1970-2090, epoch 1970-01-01 = AD 1913-04-13
 *  - nepali-date-converter 3.4.2 (npm, Subesh Bhandari, MIT), BS 2000-2090
 *  - nepali-datetime 1.0.8.5 (PyPI, Amit Garu, MIT), BS 1975-2100
 *  - @sbmdkl/nepali-date-converter 2.0.5 (npm, MIT), BS 1978-2099
 *  - nepali 1.2.0 (PyPI, opensource-nepal, MIT) and nepali-date-library 1.1.16 (npm, MIT); both repeat older
 *    year patterns from 2084/2085 on, so they were only used up to 2083/2084.
 * and spot-checked against nepalicalendar.rat32.com (based on the Information Department calendar) for
 * 1992-1994, 2062-2063 and 2079-2100. All non-repeating sources agree on every Baisakh 1 in the range.
 *
 * Disagreements and the value used (only month boundaries inside the year differ; year totals agree):
 *  - 1970-1974: single source (bikram-sambat); its total length agrees with the 1975 start of the others.
 *  - 1975: bikram-sambat Bhadra/Asoj 30/31 vs nepali-datetime 31/30. Used bikram-sambat (nepali-datetime was
 *    the outlier against rat32 in 1993 and 2062).
 *  - 1989, 1993: nepali-datetime alone differs; used the majority (rat32 agrees for 1993).
 *  - 1991: Kartik-Poush 30/29/30 (bikram-sambat, sbmdkl) vs 30/30/29 (nepali-datetime, nepali-date-library).
 *    Used bikram-sambat.
 *  - 2062: nepali-datetime has Baisakh/Jestha 31/31; all others and rat32 have 30/32. Used 30/32.
 *  - 2087: Mangsir/Poush 29/30 (nepali-datetime, rat32) vs 30/29 (nepali-date-converter, bikram-sambat,
 *    sbmdkl). Used 29/30 because it matches the rat32 (Information Department based) calendar.
 *  - 2091-2098: nepali-datetime and sbmdkl agree (rat32 agrees except 2095-2097, where it has Chaitra 29/32/29).
 *    Known anomaly kept as published: 2096 totals 364 days in both libraries (Baisakh 1 2097 = AD 2040-04-13;
 *    rat32 says 2040-04-14). Both agree again from 2098 (Baisakh 1 = AD 2041-04-14).
 *  - 2099: nepali-datetime + rat32 vs sbmdkl; used nepali-datetime.
 *  - 2100: nepali-datetime only (rat32 agrees on Baisakh..Falgun).
 * Years after ~2083 are projections in every source and may change when the official Panchang is published.
 */
object BsCalendar {
    const val MIN_YEAR = 1970
    const val MAX_YEAR = 2100

    /** AD date of BS 1970-01-01. */
    val MIN_AD: LocalDate = LocalDate.of(1913, 4, 13)

    private val MONTH_DAYS: Array<IntArray> = arrayOf(
        intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30), // 1970
        intArrayOf(31, 31, 32, 31, 32, 30, 30, 29, 30, 29, 30, 30), // 1971
        intArrayOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 29, 30, 31), // 1972
        intArrayOf(30, 32, 31, 32, 31, 30, 30, 30, 29, 30, 29, 31), // 1973
        intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30), // 1974
        intArrayOf(31, 31, 32, 32, 30, 31, 30, 29, 30, 29, 30, 30), // 1975
        intArrayOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 29, 30, 31), // 1976
        intArrayOf(30, 32, 31, 32, 31, 30, 30, 30, 29, 30, 29, 31), // 1977
        intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30), // 1978
        intArrayOf(31, 31, 32, 32, 31, 30, 30, 29, 30, 29, 30, 30), // 1979
        intArrayOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 29, 30, 31), // 1980
        intArrayOf(31, 31, 31, 32, 31, 31, 29, 30, 30, 29, 30, 30), // 1981
        intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30), // 1982
        intArrayOf(31, 31, 32, 32, 31, 30, 30, 29, 30, 29, 30, 30), // 1983
        intArrayOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 29, 30, 31), // 1984
        intArrayOf(31, 31, 31, 32, 31, 31, 29, 30, 30, 29, 30, 30), // 1985
        intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30), // 1986
        intArrayOf(31, 32, 31, 32, 31, 30, 30, 29, 30, 29, 30, 30), // 1987
        intArrayOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 29, 30, 31), // 1988
        intArrayOf(31, 31, 31, 32, 31, 31, 30, 29, 30, 29, 30, 30), // 1989
        intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30), // 1990
        intArrayOf(31, 32, 31, 32, 31, 30, 30, 29, 30, 29, 30, 30), // 1991
        intArrayOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 30, 29, 31), // 1992
        intArrayOf(31, 31, 31, 32, 31, 31, 30, 29, 30, 29, 30, 30), // 1993
        intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30), // 1994
        intArrayOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 29, 30, 30), // 1995
        intArrayOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 30, 29, 31), // 1996
        intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30), // 1997
        intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30), // 1998
        intArrayOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 29, 30, 31), // 1999
        intArrayOf(30, 32, 31, 32, 31, 30, 30, 30, 29, 30, 29, 31), // 2000
        intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30), // 2001
        intArrayOf(31, 31, 32, 32, 31, 30, 30, 29, 30, 29, 30, 30), // 2002
        intArrayOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 29, 30, 31), // 2003
        intArrayOf(30, 32, 31, 32, 31, 30, 30, 30, 29, 30, 29, 31), // 2004
        intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30), // 2005
        intArrayOf(31, 31, 32, 32, 31, 30, 30, 29, 30, 29, 30, 30), // 2006
        intArrayOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 29, 30, 31), // 2007
        intArrayOf(31, 31, 31, 32, 31, 31, 29, 30, 30, 29, 29, 31), // 2008
        intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30), // 2009
        intArrayOf(31, 31, 32, 32, 31, 30, 30, 29, 30, 29, 30, 30), // 2010
        intArrayOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 29, 30, 31), // 2011
        intArrayOf(31, 31, 31, 32, 31, 31, 29, 30, 30, 29, 30, 30), // 2012
        intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30), // 2013
        intArrayOf(31, 31, 32, 32, 31, 30, 30, 29, 30, 29, 30, 30), // 2014
        intArrayOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 29, 30, 31), // 2015
        intArrayOf(31, 31, 31, 32, 31, 31, 29, 30, 30, 29, 30, 30), // 2016
        intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30), // 2017
        intArrayOf(31, 32, 31, 32, 31, 30, 30, 29, 30, 29, 30, 30), // 2018
        intArrayOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 30, 29, 31), // 2019
        intArrayOf(31, 31, 31, 32, 31, 31, 30, 29, 30, 29, 30, 30), // 2020
        intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30), // 2021
        intArrayOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 29, 30, 30), // 2022
        intArrayOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 30, 29, 31), // 2023
        intArrayOf(31, 31, 31, 32, 31, 31, 30, 29, 30, 29, 30, 30), // 2024
        intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30), // 2025
        intArrayOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 29, 30, 31), // 2026
        intArrayOf(30, 32, 31, 32, 31, 30, 30, 30, 29, 30, 29, 31), // 2027
        intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30), // 2028
        intArrayOf(31, 31, 32, 31, 32, 30, 30, 29, 30, 29, 30, 30), // 2029
        intArrayOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 29, 30, 31), // 2030
        intArrayOf(30, 32, 31, 32, 31, 30, 30, 30, 29, 30, 29, 31), // 2031
        intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30), // 2032
        intArrayOf(31, 31, 32, 32, 31, 30, 30, 29, 30, 29, 30, 30), // 2033
        intArrayOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 29, 30, 31), // 2034
        intArrayOf(30, 32, 31, 32, 31, 31, 29, 30, 30, 29, 29, 31), // 2035
        intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30), // 2036
        intArrayOf(31, 31, 32, 32, 31, 30, 30, 29, 30, 29, 30, 30), // 2037
        intArrayOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 29, 30, 31), // 2038
        intArrayOf(31, 31, 31, 32, 31, 31, 29, 30, 30, 29, 30, 30), // 2039
        intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30), // 2040
        intArrayOf(31, 31, 32, 32, 31, 30, 30, 29, 30, 29, 30, 30), // 2041
        intArrayOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 29, 30, 31), // 2042
        intArrayOf(31, 31, 31, 32, 31, 31, 29, 30, 30, 29, 30, 30), // 2043
        intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30), // 2044
        intArrayOf(31, 32, 31, 32, 31, 30, 30, 29, 30, 29, 30, 30), // 2045
        intArrayOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 29, 30, 31), // 2046
        intArrayOf(31, 31, 31, 32, 31, 31, 30, 29, 30, 29, 30, 30), // 2047
        intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30), // 2048
        intArrayOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 29, 30, 30), // 2049
        intArrayOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 30, 29, 31), // 2050
        intArrayOf(31, 31, 31, 32, 31, 31, 30, 29, 30, 29, 30, 30), // 2051
        intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30), // 2052
        intArrayOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 29, 30, 30), // 2053
        intArrayOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 30, 29, 31), // 2054
        intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30), // 2055
        intArrayOf(31, 31, 32, 31, 32, 30, 30, 29, 30, 29, 30, 30), // 2056
        intArrayOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 29, 30, 31), // 2057
        intArrayOf(30, 32, 31, 32, 31, 30, 30, 30, 29, 30, 29, 31), // 2058
        intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30), // 2059
        intArrayOf(31, 31, 32, 32, 31, 30, 30, 29, 30, 29, 30, 30), // 2060
        intArrayOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 29, 30, 31), // 2061
        intArrayOf(30, 32, 31, 32, 31, 31, 29, 30, 29, 30, 29, 31), // 2062
        intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30), // 2063
        intArrayOf(31, 31, 32, 32, 31, 30, 30, 29, 30, 29, 30, 30), // 2064
        intArrayOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 29, 30, 31), // 2065
        intArrayOf(31, 31, 31, 32, 31, 31, 29, 30, 30, 29, 29, 31), // 2066
        intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30), // 2067
        intArrayOf(31, 31, 32, 32, 31, 30, 30, 29, 30, 29, 30, 30), // 2068
        intArrayOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 29, 30, 31), // 2069
        intArrayOf(31, 31, 31, 32, 31, 31, 29, 30, 30, 29, 30, 30), // 2070
        intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30), // 2071
        intArrayOf(31, 32, 31, 32, 31, 30, 30, 29, 30, 29, 30, 30), // 2072
        intArrayOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 29, 30, 31), // 2073
        intArrayOf(31, 31, 31, 32, 31, 31, 30, 29, 30, 29, 30, 30), // 2074
        intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30), // 2075
        intArrayOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 29, 30, 30), // 2076
        intArrayOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 30, 29, 31), // 2077
        intArrayOf(31, 31, 31, 32, 31, 31, 30, 29, 30, 29, 30, 30), // 2078
        intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30), // 2079
        intArrayOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 29, 30, 30), // 2080
        intArrayOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 30, 29, 31), // 2081
        intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30), // 2082
        intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30), // 2083
        intArrayOf(31, 31, 32, 31, 31, 30, 30, 30, 29, 30, 30, 30), // 2084
        intArrayOf(31, 32, 31, 32, 30, 31, 30, 30, 29, 30, 30, 30), // 2085
        intArrayOf(30, 32, 31, 32, 31, 30, 30, 30, 29, 30, 30, 30), // 2086
        intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 30, 30, 30), // 2087
        intArrayOf(30, 31, 32, 32, 30, 31, 30, 30, 29, 30, 30, 30), // 2088
        intArrayOf(30, 32, 31, 32, 31, 30, 30, 30, 29, 30, 30, 30), // 2089
        intArrayOf(30, 32, 31, 32, 31, 30, 30, 30, 29, 30, 30, 30), // 2090
        intArrayOf(31, 31, 32, 31, 31, 31, 30, 30, 29, 30, 30, 30), // 2091
        intArrayOf(30, 31, 32, 32, 31, 30, 30, 30, 29, 30, 30, 30), // 2092
        intArrayOf(30, 32, 31, 32, 31, 30, 30, 30, 29, 30, 30, 30), // 2093
        intArrayOf(31, 31, 32, 31, 31, 30, 30, 30, 29, 30, 30, 30), // 2094
        intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 30, 30, 30), // 2095
        intArrayOf(30, 31, 32, 32, 31, 30, 30, 29, 30, 29, 30, 30), // 2096
        intArrayOf(31, 32, 31, 32, 31, 30, 30, 30, 29, 30, 30, 30), // 2097
        intArrayOf(31, 31, 32, 31, 31, 31, 29, 30, 29, 30, 29, 31), // 2098
        intArrayOf(31, 31, 32, 31, 31, 31, 30, 29, 29, 30, 30, 30), // 2099
        intArrayOf(31, 32, 31, 32, 30, 31, 30, 29, 30, 29, 30, 30), // 2100
    )

    /** Epoch day (days since AD 1970-01-01) of Baisakh 1 for each BS year, plus one past the end. */
    private val yearStartEpochDay: LongArray = LongArray(MONTH_DAYS.size + 1).also { starts ->
        starts[0] = MIN_AD.toEpochDay()
        for (i in MONTH_DAYS.indices) starts[i + 1] = starts[i] + MONTH_DAYS[i].sum()
    }

    /** AD date of the last supported day (BS 2100 Chaitra end). */
    val MAX_AD: LocalDate = LocalDate.ofEpochDay(yearStartEpochDay.last() - 1)

    fun isSupported(date: LocalDate): Boolean = !date.isBefore(MIN_AD) && !date.isAfter(MAX_AD)

    fun isSupportedYear(year: Int): Boolean = year in MIN_YEAR..MAX_YEAR

    fun daysInMonth(year: Int, month: Int): Int {
        requireYear(year)
        require(month in 1..12) { "BS month must be in 1..12, was $month" }
        return MONTH_DAYS[year - MIN_YEAR][month - 1]
    }

    fun daysInYear(year: Int): Int {
        requireYear(year)
        return (yearStartEpochDay[year - MIN_YEAR + 1] - yearStartEpochDay[year - MIN_YEAR]).toInt()
    }

    fun toLocalDate(date: BsDate): LocalDate = date.toLocalDate()

    fun toBs(date: LocalDate): BsDate = BsDate.fromLocalDate(date)

    internal fun epochDayOf(year: Int, month: Int, day: Int): Long {
        val months = MONTH_DAYS[year - MIN_YEAR]
        var days = yearStartEpochDay[year - MIN_YEAR]
        for (m in 0 until month - 1) days += months[m]
        return days + day - 1
    }

    internal fun fromEpochDay(epochDay: Long): BsDate {
        require(epochDay >= yearStartEpochDay.first() && epochDay < yearStartEpochDay.last()) {
            "AD ${LocalDate.ofEpochDay(epochDay)} outside supported range $MIN_AD..$MAX_AD"
        }
        // Largest i with yearStartEpochDay[i] <= epochDay.
        val found = yearStartEpochDay.binarySearch(epochDay)
        val index = if (found >= 0) found else -found - 2
        var rest = (epochDay - yearStartEpochDay[index]).toInt()
        val months = MONTH_DAYS[index]
        var month = 0
        while (rest >= months[month]) {
            rest -= months[month]
            month++
        }
        return BsDate(MIN_YEAR + index, month + 1, rest + 1)
    }

    private fun requireYear(year: Int) =
        require(isSupportedYear(year)) { "BS year $year outside supported range $MIN_YEAR..$MAX_YEAR" }
}
