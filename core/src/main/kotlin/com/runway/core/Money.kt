package com.runway.core

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs

/** All money is whole paise in a Long. */
object Money {
    private const val MAX_PAISE = 100_000_000_000L

    /** "1,200.5" -> 120050. Returns null for blank, malformed, negative or absurdly large input. */
    fun parse(text: String): Long? {
        val clean = text.replace(",", "").trim()
        if (!Regex("""\d+(\.\d*)?|\.\d+""").matches(clean)) return null
        val paise = BigDecimal(clean).movePointRight(2).setScale(0, RoundingMode.HALF_UP)
        return if (paise > BigDecimal.valueOf(MAX_PAISE)) null else paise.toLong()
    }

    /** Indian grouping: 12345650 -> "₹1,23,456.50". Paise are shown only when non-zero. */
    fun format(paise: Long): String {
        val sign = if (paise < 0) "-" else ""
        val value = abs(paise)
        val rupees = (value / 100).toString()
        val grouped = if (rupees.length <= 3) rupees else {
            val head = rupees.dropLast(3)
            head.reversed().chunked(2).joinToString(",").reversed() + "," + rupees.takeLast(3)
        }
        val rest = value % 100
        val decimals = if (rest == 0L) "" else "." + rest.toString().padStart(2, '0')
        return "$sign₹$grouped$decimals"
    }

    /** Plain editable form without symbol or grouping: 4050 -> "40.50". */
    fun plain(paise: Long): String {
        val rest = paise % 100
        return if (rest == 0L) (paise / 100).toString()
        else "${paise / 100}.${rest.toString().padStart(2, '0')}"
    }
}
