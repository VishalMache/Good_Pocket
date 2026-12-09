package com.runway.core

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle
import java.util.Locale

/** One line of a bank statement. [amount] is positive for money in and negative for money out. */
data class StatementRow(val date: LocalDate, val description: String, val amount: Long)

/**
 * Reads a bank statement saved as CSV. Banks name and order their columns differently, so the
 * heading row is found by its words. Lines that are not transactions are skipped.
 */
object Statement {
    fun parse(text: String): List<StatementRow> {
        val lines = text.removePrefix("﻿").lines().filter { it.isNotBlank() }
        for ((index, line) in lines.withIndex()) {
            for (delimiter in charArrayOf(',', ';', '\t')) {
                val columns = Columns.from(split(line, delimiter)) ?: continue
                return lines.drop(index + 1).mapNotNull { columns.read(split(it, delimiter)) }
            }
        }
        return emptyList()
    }

    private class Columns(
        val date: Int,
        val description: Int,
        val debit: Int,
        val credit: Int,
        val amount: Int,
        val direction: Int,
    ) {
        fun read(cells: List<String>): StatementRow? {
            fun cell(i: Int) = cells.getOrNull(i)?.trim().orEmpty()
            val day = date(cell(date)) ?: return null
            val value = if (debit >= 0 && credit >= 0) {
                val out = money(cell(debit))?.let { kotlin.math.abs(it) } ?: 0
                val into = money(cell(credit))?.let { kotlin.math.abs(it) } ?: 0
                into - out
            } else {
                val raw = money(cell(amount)) ?: return null
                val mark = (cell(direction) + " " + cell(amount)).lowercase()
                when {
                    Regex("""\b(dr|debit)\b|\d\s*dr""").containsMatchIn(mark) -> -kotlin.math.abs(raw)
                    Regex("""\b(cr|credit)\b|\d\s*cr""").containsMatchIn(mark) -> kotlin.math.abs(raw)
                    else -> raw
                }
            }
            if (value == 0L) return null
            return StatementRow(day, cell(description).replace(Regex("""\s+"""), " "), value)
        }

        companion object {
            fun from(cells: List<String>): Columns? {
                val names = cells.map { it.trim().lowercase() }
                fun find(vararg words: String): Int {
                    for (word in words) {
                        val at = names.indexOfFirst { Regex("""(?<![a-z])$word(?![a-z])""").containsMatchIn(it) }
                        if (at >= 0) return at
                    }
                    return -1
                }
                val date = find("txn date", "transaction date", "date", "value dt")
                val description = find("narration", "description", "particulars", "remarks", "transaction remarks", "details")
                val debit = find("withdrawal", "withdrawals", "debit", "withdrawal amt", "debit amount")
                val credit = find("deposit", "deposits", "credit", "deposit amt", "credit amount")
                val amount = find("amount", "transaction amount")
                val direction = find("dr / cr", "dr/cr", "cr/dr", "type")
                val hasMoney = (debit >= 0 && credit >= 0 && debit != credit) || amount >= 0
                if (date < 0 || description < 0 || !hasMoney) return null
                return Columns(date, description, debit, credit, amount, direction)
            }
        }
    }

    private fun split(line: String, delimiter: Char): List<String> {
        val cells = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '"' && quoted && line.getOrNull(i + 1) == '"' -> {
                    cell.append('"')
                    i++
                }
                c == '"' -> quoted = !quoted
                c == delimiter && !quoted -> {
                    cells.add(cell.toString())
                    cell.clear()
                }
                else -> cell.append(c)
            }
            i++
        }
        cells.add(cell.toString())
        return cells
    }

    private fun money(text: String): Long? {
        val negative = text.trim().startsWith("-") || text.trim().startsWith("(")
        val digits = Regex("""\d[\d,]*(\.\d+)?""").find(text)?.value?.replace(",", "") ?: return null
        val value = digits.toBigDecimalOrNull()?.movePointRight(2)?.toLong() ?: return null
        if (value > 100_000_000_000L) return null
        return if (negative) -value else value
    }

    // Day comes before month, as Indian banks write it.
    private val formats: List<DateTimeFormatter> = listOf(
        "d/M/uuuu", "d-M-uuuu", "d.M.uuuu", "d/M/uu", "d-M-uu", "uuuu-M-d",
        "d-MMM-uuuu", "d MMM uuuu", "d-MMM-uu", "d MMM uu", "d/MMM/uuuu",
    ).map {
        DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern(it)
            .toFormatter(Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT)
    }

    private fun date(text: String): LocalDate? {
        // A time of day after the date is dropped.
        val clean = text.trim().replace(Regex("""[ T]\d{1,2}:\d{2}.*$"""), "")
        for (format in formats) {
            try {
                val day = LocalDate.parse(clean, format)
                if (day.year in 2000..2100) return day
            } catch (_: DateTimeParseException) {
            }
        }
        return null
    }
}
