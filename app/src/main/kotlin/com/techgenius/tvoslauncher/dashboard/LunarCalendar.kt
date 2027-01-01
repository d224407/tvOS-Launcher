package com.techgenius.tvoslauncher.dashboard

import java.util.ArrayList
import java.util.Calendar

/** Pure-Java Vietnamese Lunar Calendar converter (UTC+7 astronomical algorithm by Ho Ngoc Duc). */
object LunarCalendar {

    private val TIME_ZONE = 7.0

    private val LUNAR_HOLIDAY_KEYS =
        intArrayOf(101, 102, 103, 115, 303, 310, 415, 505, 707, 715, 815, 909, 1010, 1015, 1223)

    private val LUNAR_HOLIDAY_NAMES =
        arrayOf<String?>(
            "T\u1ebft Nguy\u00ean \u0110\u00e1n (1/1 \u00c2L)",
            "M\u00f9ng 2 T\u1ebft (2/1 \u00c2L)",
            "M\u00f9ng 3 T\u1ebft (3/1 \u00c2L)",
            "R\u1eb1m th\u00e1ng Gi\u00eang (15/1 \u00c2L)",
            "T\u1ebft H\u00e0n Th\u1ef1c (3/3 \u00c2L)",
            "Gi\u1ed7 T\u1ed5 H\u00f9ng V\u01b0\u01a1ng (10/3 \u00c2L)",
            "L\u1ec5 Ph\u1eadt \u0110\u1ea3n (15/4 \u00c2L)",
            "T\u1ebft \u0110oan Ng\u1ecd (5/5 \u00c2L)",
            "L\u1ec5 Th\u1ea5t T\u1ecbch (7/7 \u00c2L)",
            "R\u1eb1m th\u00e1ng B\u1ea3y \u00b7 Vu Lan (15/7 \u00c2L)",
            "T\u1ebft Trung thu (15/8 \u00c2L)",
            "T\u1ebft Tr\u00f9ng C\u1eedu (9/9 \u00c2L)",
            "T\u1ebft C\u01a1m m\u1edbi (10/10 \u00c2L)",
            "R\u1eb1m th\u00e1ng M\u01b0\u1eddi \u00b7 H\u1ea1 Nguy\u00ean (15/10 \u00c2L)",
            "\u00d4ng C\u00f4ng \u00d4ng T\u00e1o (23/12 \u00c2L)",
        )

    private val SOLAR_HOLIDAY_KEYS =
        intArrayOf(
            101,
            203,
            214,
            227,
            308,
            326,
            430,
            501,
            507,
            519,
            601,
            628,
            727,
            819,
            902,
            1010,
            1013,
            1020,
            1120,
            1222,
            1224,
            1225,
        )

    private val SOLAR_HOLIDAY_NAMES =
        arrayOf<String?>(
            "T\u1ebft D\u01b0\u01a1ng l\u1ecbch (1/1)",
            "Th\u00e0nh l\u1eadp \u0110\u1ea3ng CSVN (3/2)",
            "L\u1ec5 T\u00ecnh nh\u00e2n (14/2)",
            "Ng\u00e0y Th\u1ea7y thu\u1ed1c VN (27/2)",
            "Qu\u1ed1c t\u1ebf Ph\u1ee5 n\u1eef (8/3)",
            "Th\u00e0nh l\u1eadp \u0110o\u00e0n TNCS (26/3)",
            "Gi\u1ea3i ph\u00f3ng mi\u1ec1n Nam (30/4)",
            "Qu\u1ed1c t\u1ebf Lao \u0111\u1ed9ng (1/5)",
            "Chi\u1ebfn th\u1eafng \u0110i\u1ec7n Bi\u00ean Ph\u1ee7 (7/5)",
            "Ng\u00e0y sinh Ch\u1ee7 t\u1ecbch H\u1ed3 Ch\u00ed Minh (19/5)",
            "Qu\u1ed1c t\u1ebf Thi\u1ebfu nhi (1/6)",
            "Ng\u00e0y Gia \u0111\u00ecnh Vi\u1ec7t Nam (28/6)",
            "Ng\u00e0y Th\u01b0\u01a1ng binh Li\u1ec7t s\u0129 (27/7)",
            "C\u00e1ch m\u1ea1ng Th\u00e1ng T\u00e1m (19/8)",
            "Qu\u1ed1c kh\u00e1nh Vi\u1ec7t Nam (2/9)",
            "Gi\u1ea3i ph\u00f3ng Th\u1ee7 \u0111\u00f4 (10/10)",
            "Ng\u00e0y Doanh nh\u00e2n VN (13/10)",
            "Ng\u00e0y Ph\u1ee5 n\u1eef Vi\u1ec7t Nam (20/10)",
            "Ng\u00e0y Nh\u00e0 gi\u00e1o Vi\u1ec7t Nam (20/11)",
            "Ng\u00e0y Q\u0110ND Vi\u1ec7t Nam (22/12)",
            "\u0110\u00eam Gi\u00e1ng sinh (24/12)",
            "L\u1ec5 Gi\u00e1ng sinh (25/12)",
        )

    class LunarDate(val day: Int, val month: Int, val year: Int, val leap: Boolean) {

        fun shortDayMonth(): String {
            return day.toString() + "/" + month + (if (leap) "*" else "")
        }

        fun formatLong(): String {
            // "<d>/<m>[ nhuan] AL"
            return day.toString() + "/" + month + (if (leap) " nhu\u1eadn" else "") + " \u00c2L"
        }
    }

    class Milestone(val dayStartMs: Long, val id: String?, val title: String?)

    fun today(): LunarDate {
        val cal = Calendar.getInstance()
        return solarToLunar(
            cal.get(Calendar.DAY_OF_MONTH),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.YEAR),
        )
    }

    fun solarToLunar(dd: Int, mm: Int, yy: Int): LunarDate {
        val dayNumber = jdFromDate(dd, mm, yy)
        val k = Math.floor((dayNumber - 2415021.076998695) / 29.530588853).toInt()
        var monthStart = getNewMoonDay(k + 1, TIME_ZONE)
        if (monthStart > dayNumber) {
            monthStart = getNewMoonDay(k, TIME_ZONE)
        }
        var a11 = getLunarMonth11(yy, TIME_ZONE)
        var b11 = a11
        var lunarYear: Int
        if (a11 >= monthStart) {
            lunarYear = yy
            a11 = getLunarMonth11(yy - 1, TIME_ZONE)
        } else {
            lunarYear = yy + 1
            b11 = getLunarMonth11(yy + 1, TIME_ZONE)
        }
        val lunarDay = dayNumber - monthStart + 1
        val diff = Math.floor((monthStart - a11) / 29.0).toInt()
        var lunarLeap = false
        var lunarMonth = diff + 11
        if (b11 - a11 > 365) {
            val leapMonthDiff = getLeapMonthOffset(a11, TIME_ZONE)
            if (diff >= leapMonthDiff) {
                lunarMonth = diff + 10
                if (diff == leapMonthDiff) {
                    lunarLeap = true
                }
            }
        }
        if (lunarMonth > 12) {
            lunarMonth -= 12
        }
        if (lunarMonth >= 11 && diff < 4) {
            lunarYear -= 1
        }
        return LunarDate(lunarDay, lunarMonth, lunarYear, lunarLeap)
    }

    /**
     * Generates Vietnamese lunar & national holiday milestones in [startDayMs, startDayMs + days].
     */
    fun upcomingMilestones(startDayMs: Long, days: Int): List<Milestone?> {
        val out = ArrayList<Milestone?>()
        val cal = Calendar.getInstance()
        cal.setTimeInMillis(startDayMs)
        var ld: LunarDate? =
            solarToLunar(
                cal.get(Calendar.DAY_OF_MONTH),
                cal.get(Calendar.MONTH) + 1,
                cal.get(Calendar.YEAR),
            )
        for (i in 0..days) {
            val dd = cal.get(Calendar.DAY_OF_MONTH)
            val mm = cal.get(Calendar.MONTH) + 1
            val yy = cal.get(Calendar.YEAR)
            val dayMs = cal.getTimeInMillis()

            cal.add(Calendar.DAY_OF_MONTH, 1)
            val nextLd =
                solarToLunar(
                    cal.get(Calendar.DAY_OF_MONTH),
                    cal.get(Calendar.MONTH) + 1,
                    cal.get(Calendar.YEAR),
                )

            val lunarTitle = lunarMilestoneTitle(ld!!, nextLd)
            if (lunarTitle != null) {
                out.add(Milestone(dayMs, "lunar_" + yy + "_" + mm + "_" + dd, lunarTitle))
            }
            val solarTitle = lookupByKey(mm * 100 + dd, SOLAR_HOLIDAY_KEYS, SOLAR_HOLIDAY_NAMES)
            if (solarTitle != null) {
                out.add(Milestone(dayMs, "solar_vn_" + yy + "_" + mm + "_" + dd, solarTitle))
            }
            ld = nextLd
        }
        return out
    }

    private fun lunarMilestoneTitle(ld: LunarDate, nextLd: LunarDate?): String? {
        if (!ld.leap) {
            if (
                (ld.month == 12 &&
                    ld.day >= 29 &&
                    nextLd != null &&
                    !nextLd.leap &&
                    nextLd.month == 1 &&
                    nextLd.day == 1)
            ) {
                return "T\u1ea5t ni\u00ean \u00b7 Giao th\u1eeba (" +
                    ld.day.toString() +
                    "/12 \u00c2L)"
            }
            val match =
                lookupByKey(ld.month * 100 + ld.day, LUNAR_HOLIDAY_KEYS, LUNAR_HOLIDAY_NAMES)
            if (match != null) {
                return match
            }
        }
        if (ld.day == 1) {
            return "M\u00f9ng 1 th\u00e1ng " +
                ld.month +
                (if (ld.leap) " nhu\u1eadn" else "") +
                " \u00c2L"
        }
        if (ld.day == 15) {
            return "R\u1eb1m th\u00e1ng " +
                ld.month +
                (if (ld.leap) " nhu\u1eadn" else "") +
                " \u00c2L"
        }
        return null
    }

    private fun lookupByKey(key: Int, keys: IntArray, names: Array<String?>?): String? {
        for (i in keys.indices) {
            if (keys[i] == key) {
                return names!![i]
            }
        }
        return null
    }

    private fun jdFromDate(dd: Int, mm: Int, yy: Int): Int {
        val a = (14 - mm) / 12
        val y = yy + 4800 - a
        val m = mm + 12 * a - 3
        var jd = dd + (153 * m + 2) / 5 + 365 * y + y / 4 - y / 100 + y / 400 - 32045
        if (jd < 2299161) {
            jd = dd + (153 * m + 2) / 5 + 365 * y + y / 4 - 32083
        }
        return jd
    }

    private fun newMoon(k: Int): Double {
        val T = k / 1236.85
        val T2 = T * T
        val T3 = T2 * T
        val dr = Math.PI / 180.0
        var jd1 = 2415020.75933 + 29.53058868 * k + 0.0001178 * T2 - 0.000000155 * T3
        jd1 += 0.00033 * Math.sin((166.56 + 132.87 * T - 0.009173 * T2) * dr)
        val M = 359.2242 + 29.10535608 * k - 0.0000333 * T2 - 0.00000347 * T3
        val Mpr = 306.0253 + 385.81691806 * k + 0.0107306 * T2 + 0.00001236 * T3
        val F = 21.2964 + 390.67050646 * k - 0.0016528 * T2 - 0.00000239 * T3
        var C1 = (0.1734 - 0.000393 * T) * Math.sin(M * dr) + 0.0021 * Math.sin(2.0 * dr * M)
        C1 -= 0.4068 * Math.sin(Mpr * dr) + 0.0161 * Math.sin(dr * 2.0 * Mpr)
        C1 -= 0.0004 * Math.sin(dr * 3.0 * Mpr)
        C1 += 0.0104 * Math.sin(dr * 2.0 * F) - 0.0051 * Math.sin(dr * (M + Mpr))
        C1 -= 0.0074 * Math.sin(dr * (M - Mpr)) + 0.0004 * Math.sin(dr * (2 * F + M))
        C1 -= 0.0004 * Math.sin(dr * (2 * F - M)) - 0.0006 * Math.sin(dr * (2 * F + Mpr))
        C1 += 0.0010 * Math.sin(dr * (2 * F - Mpr)) + 0.0005 * Math.sin(dr * (2 * Mpr + M))
        val deltat: Double
        if (T < -11) {
            deltat = 0.001 + 0.000839 * T + 0.0002261 * T2 - 0.00000845 * T3 - 0.000000081 * T * T3
        } else {
            deltat = -0.000278 + 0.000265 * T + 0.000262 * T2
        }
        return jd1 + C1 - deltat
    }

    private fun getNewMoonDay(k: Int, timeZone: Double): Int {
        return Math.floor(newMoon(k) + 0.5 + timeZone / 24.0).toInt()
    }

    private fun sunLongitude(jdn: Double): Double {
        val T = (jdn - 2451545.0) / 36525.0
        val T2 = T * T
        val dr = Math.PI / 180.0
        val M = 357.52910 + 35999.05030 * T - 0.0001559 * T2 - 0.00000048 * T * T2
        val L0 = 280.46645 + 36000.76983 * T + 0.0003032 * T2
        var DL = (1.914600 - 0.004817 * T - 0.000014 * T2) * Math.sin(dr * M)
        DL += (0.019993 - 0.000101 * T) * Math.sin(dr * 2.0 * M) + 0.000290 * Math.sin(dr * 3.0 * M)
        var L = (L0 + DL) * dr
        L = L - Math.PI * 2.0 * Math.floor(L / (Math.PI * 2.0))
        return L
    }

    private fun getSunLongitude(dayNumber: Int, timeZone: Double): Int {
        return Math.floor(
                sunLongitude(dayNumber.toDouble() - 0.5 - timeZone / 24.0) / Math.PI * 6.0
            )
            .toInt()
    }

    private fun getLunarMonth11(yy: Int, timeZone: Double): Int {
        val off = jdFromDate(31, 12, yy) - 2415021
        val k = Math.floor(off / 29.530588853).toInt()
        var nm = getNewMoonDay(k, timeZone)
        val sunLong = getSunLongitude(nm, timeZone)
        if (sunLong >= 9) {
            nm = getNewMoonDay(k - 1, timeZone)
        }
        return nm
    }

    private fun getLeapMonthOffset(a11: Int, timeZone: Double): Int {
        val k = Math.floor((a11 - 2415021.076998695) / 29.530588853 + 0.5).toInt()
        var last = 0
        var i = 1
        var arc = getSunLongitude(getNewMoonDay(k + i, timeZone), timeZone)
        do {
            last = arc
            i++
            arc = getSunLongitude(getNewMoonDay(k + i, timeZone), timeZone)
        } while (arc != last && i < 14)
        return i - 1
    }
}
