package com.runway.core

import java.time.LocalDate

/** Where the money ends up if the recent pace of spending carries on. */
data class Projection(
    /** Free money left on the day the next money arrives. Negative: it runs out first. */
    val endBalance: Long,
    /** The day free money runs out, when it does so before payday. */
    val runsOutOn: LocalDate?,
    val perDay: Long,
    val daysLeft: Int,
)

object Forecast {
    /**
     * [safeToSpend] is free money now (today's spending is already out of it). [perDay] is the recent daily
     * spending that is not a bill. [spentToday] is part of today's pace that has already happened.
     */
    fun project(safeToSpend: Long, perDay: Long, spentToday: Long, daysLeft: Int, today: LocalDate): Projection {
        val days = daysLeft.coerceAtLeast(1)
        val ahead = (perDay * days - spentToday.coerceIn(0, perDay)).coerceAtLeast(0)
        val end = safeToSpend - ahead
        val out = when {
            end >= 0 || perDay <= 0 -> null
            safeToSpend <= 0 -> today
            else -> today.plusDays(safeToSpend / perDay)
        }
        return Projection(end, out, perDay, days)
    }

    /** Daily pace from [spent] over [days] days, never counting less than one day. */
    fun pace(spent: Long, days: Int): Long = spent / days.coerceAtLeast(1)
}

/** A bill still to be paid, and when. */
data class BillDue(val name: String, val amount: Long, val date: LocalDate, val id: Long = 0)

object Bills {
    /** The next time a bill due on [dayOfMonth] falls: this month if it hasn't passed, else next. Short months clamp. */
    fun nextDue(dayOfMonth: Int, today: LocalDate): LocalDate {
        fun inMonth(month: LocalDate) = month.withDayOfMonth(dayOfMonth.coerceIn(1, month.lengthOfMonth()))
        val thisMonth = inMonth(today.withDayOfMonth(1))
        return if (!thisMonth.isBefore(today)) thisMonth else inMonth(today.withDayOfMonth(1).plusMonths(1))
    }

    /** Bills due within [days] days, soonest first. */
    fun within(bills: List<BillDue>, today: LocalDate, days: Long): List<BillDue> =
        bills.filter { !it.date.isBefore(today) && !it.date.isAfter(today.plusDays(days)) }.sortedBy { it.date }

    /** How far the money in hand falls short of the bills due in that time. Zero when it covers them. */
    fun shortfall(bills: List<BillDue>, inHand: Long): Long = (bills.sumOf { it.amount } - inHand).coerceAtLeast(0)
}

/** What spending [amount] would do, before it is spent. */
class Afford(val before: Snapshot, val after: Snapshot, val amount: Long) {
    /** Still inside today's limit afterwards. */
    val fitsToday get() = after.leftToday >= 0

    /** Eats into money kept for bills, debts or the emergency reserve. */
    val dipsIntoReserve get() = after.safeToSpend < 0

    /** How much of the amount comes out of money that was set aside. */
    val shortfall get() = (-after.safeToSpend).coerceIn(0, amount)

    /** How much lower tomorrow's limit becomes. Zero or less when it doesn't change. */
    val tomorrowDrop get() = before.tomorrowAllowance - after.tomorrowAllowance

    /** The most that can be spent today without going over the limit. */
    val mostToday get() = before.leftToday.coerceAtLeast(0)

    companion object {
        fun check(entries: List<Entry>, commitments: List<Commitment>, plan: Plan, today: LocalDate, amount: Long): Afford {
            val before = Ledger.snapshot(entries, commitments, plan, today)
            val spend = Entry(Long.MAX_VALUE, TxnType.EXPENSE, amount, Wallet.BANK, today, Long.MAX_VALUE)
            return Afford(before, Ledger.snapshot(entries + spend, commitments, plan, today), amount)
        }
    }
}

object PayeeMatch {
    private fun words(text: String) = text.lowercase().split(Regex("[^a-z]+")).filter { it.length >= 3 }.toSet()

    /**
     * How well a payment seen in a notification fits the payee of a payment the user started:
     * 2 for the same UPI ID, 1 for a shared word in the name, 0 for nothing in common.
     */
    fun score(merchantKey: String?, merchantName: String?, payeeName: String, payeeUpi: String): Int {
        val upi = payeeUpi.trim().lowercase()
        if (upi.isNotEmpty() && merchantKey != null && merchantKey == upi) return 2
        val seen = words(listOfNotNull(merchantName, merchantKey?.substringBefore('@')).joinToString(" "))
        val wanted = words(payeeName + " " + upi.substringBefore('@'))
        return if (seen.any { it in wanted }) 1 else 0
    }
}
