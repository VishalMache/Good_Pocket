package com.runway.core

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** How quickly one person has paid back in the past. */
data class RepayHistory(val loans: Int, val averageDays: Int)

object Lending {
    /**
     * Repayments close the oldest loans first. Returns how long the last few fully repaid loans took,
     * or null when this person has not yet paid back a whole loan.
     */
    fun history(entries: List<Entry>, personId: Long, recent: Int = 3): RepayHistory? {
        val order = compareBy<Entry>({ it.date }, { it.at }, { it.id })
        val loans = entries.filter { it.personId == personId && it.type == TxnType.LEND }.sortedWith(order)
        val repayments = entries.filter { it.personId == personId && it.type == TxnType.REPAYMENT }.sortedWith(order)
        val left = loans.map { it.amount }.toMutableList()
        val took = ArrayList<Long>()
        var next = 0
        for (payment in repayments) {
            var money = payment.amount
            while (money > 0 && next < loans.size) {
                val used = minOf(money, left[next])
                left[next] -= used
                money -= used
                if (left[next] == 0L) {
                    took += ChronoUnit.DAYS.between(loans[next].date, payment.date).coerceAtLeast(0)
                    next++
                }
            }
        }
        if (took.isEmpty()) return null
        val last = took.takeLast(recent)
        return RepayHistory(last.size, Math.round(last.sum().toDouble() / last.size).toInt())
    }
}

/** One expense, reduced to what the weekly review needs. */
data class Spend(val date: LocalDate, val amount: Long, val category: String)

data class CategoryTotal(val name: String, val amount: Long, val previous: Long)

data class WeeklyReview(
    val from: LocalDate,
    val to: LocalDate,
    val spent: Long,
    val previousSpent: Long,
    /** Biggest first. */
    val categories: List<CategoryTotal>,
    val smallCount: Int,
    val smallTotal: Long,
    val tip: String,
)

object Weekly {
    /** A "small" spend is under this much (₹100). */
    const val SMALL = 10_000L
    private const val MIN_SMALL_COUNT = 5
    private const val ENOUGH_RISE = 20_000L

    /** The seven days ending [today], compared with the seven before. */
    fun review(spends: List<Spend>, today: LocalDate): WeeklyReview {
        val from = today.minusDays(6)
        val previousFrom = today.minusDays(13)
        val week = spends.filter { !it.date.isBefore(from) && !it.date.isAfter(today) }
        val before = spends.filter { !it.date.isBefore(previousFrom) && it.date.isBefore(from) }
        val spent = week.sumOf { it.amount }
        val previousSpent = before.sumOf { it.amount }
        val previousByCategory = before.groupBy { it.category }.mapValues { (_, list) -> list.sumOf { it.amount } }
        val categories = week.groupBy { it.category }
            .map { (name, list) -> CategoryTotal(name, list.sumOf { it.amount }, previousByCategory[name] ?: 0) }
            .sortedByDescending { it.amount }
        val small = week.filter { it.amount < SMALL }
        val smallTotal = small.sumOf { it.amount }
        return WeeklyReview(
            from, today, spent, previousSpent, categories, small.size, smallTotal,
            tip(spent, previousSpent, categories, week.size, small.size, smallTotal),
        )
    }

    private const val FEW = 3

    private fun tip(
        spent: Long,
        previous: Long,
        categories: List<CategoryTotal>,
        count: Int,
        smallCount: Int,
        smallTotal: Long,
    ): String {
        if (spent == 0L) return "Nothing was recorded this week. If that isn't right, check your balances."
        if (count < FEW) return "Only $count ${if (count == 1) "spend was" else "spends were"} recorded. Keep adding them and this review gets sharper."
        if (smallCount >= MIN_SMALL_COUNT && smallTotal * 100 >= spent * 15) {
            return "$smallCount small spends added up to ${Money.format(smallTotal)}. Trimming just a few would show."
        }
        val risen = categories.filter { it.previous > 0 && it.amount * 10 >= it.previous * 13 && it.amount - it.previous >= ENOUGH_RISE }
            .maxByOrNull { it.amount - it.previous }
        if (risen != null) {
            return "${risen.name} went up by ${Money.format(risen.amount - risen.previous)} from last week. Was that planned?"
        }
        if (previous > 0 && spent * 10 <= previous * 9) {
            return "You spent ${Money.format(previous - spent)} less than last week. Keep it up."
        }
        val top = categories.first()
        return "${top.name} was your biggest area, ${top.amount * 100 / spent}% of the week."
    }
}

/** A payment from one payee, used to find ones that repeat. */
data class Charge(val key: String, val name: String, val amount: Long, val date: LocalDate)

data class Recurring(
    val key: String,
    val name: String,
    val amount: Long,
    val every: Frequency,
    val last: LocalDate,
    val next: LocalDate,
)

object Subscriptions {
    private const val LOOKBACK_DAYS = 120L
    private const val SMALLEST = 5_000L
    private val monthly = 26L..35L
    private val weekly = 6L..8L

    /** Payees charged at a steady interval and a steady amount. [ignore] holds keys already handled. */
    fun detect(charges: List<Charge>, today: LocalDate, ignore: Set<String> = emptySet()): List<Recurring> =
        charges.filter { it.key !in ignore && !it.date.isBefore(today.minusDays(LOOKBACK_DAYS)) && !it.date.isAfter(today) }
            .groupBy { it.key }
            .mapNotNull { (key, list) ->
                val recent = list.sortedBy { it.date }.takeLast(4)
                if (recent.size < 2) return@mapNotNull null
                val last = recent.last()
                if (last.amount < SMALLEST) return@mapNotNull null
                val steady = recent.all { abs(it.amount - last.amount) * 10 <= last.amount }
                if (!steady) return@mapNotNull null
                val gaps = recent.zipWithNext { a, b -> ChronoUnit.DAYS.between(a.date, b.date) }
                val every = when {
                    gaps.all { it in monthly } -> Frequency.MONTHLY
                    recent.size >= 3 && gaps.all { it in weekly } -> Frequency.WEEKLY
                    else -> return@mapNotNull null
                }
                val step = if (every == Frequency.MONTHLY) 1L else 7L
                val next = if (every == Frequency.MONTHLY) last.date.plusMonths(step) else last.date.plusDays(step)
                Recurring(key, last.name, last.amount, every, last.date, next)
            }
            .sortedByDescending { it.amount }
}

/** What skipping a little each day would take. */
data class SkipPlan(val perDay: Long, val days: Int)

object Wishlist {
    const val WAIT_HOURS = 48L
    private val tries = listOf(14, 21, 30, 45, 60, 90)
    private const val MOST_OF_A_DAY_PERCENT = 40L

    /** The shortest plan that asks for no more than 40% of a day's allowance. */
    fun skipPlan(price: Long, dailyAllowance: Long): SkipPlan {
        // Whole rupees read better than paise: "skip ₹32 a day".
        val plans = tries.map { days -> SkipPlan(((price + days - 1) / days + 99) / 100 * 100, days) }
        return plans.firstOrNull { it.perDay * 100 <= dailyAllowance * MOST_OF_A_DAY_PERCENT } ?: plans.last()
    }

    /** How many days of spending this is, to one decimal, or null when there is no allowance. */
    fun daysOfSpending(price: Long, dailyAllowance: Long): Double? =
        if (dailyAllowance <= 0) null else Math.round(price * 10.0 / dailyAllowance) / 10.0

    fun readyAt(addedAt: Long): Long = addedAt + WAIT_HOURS * 3_600_000L
}

/** For people with no fixed payday: how long the money lasts at the recent pace. */
data class RunwayEstimate(
    /** Money free to live on. */
    val available: Long,
    /** Average spent a day lately. Zero means nothing has been recorded yet. */
    val perDay: Long,
    val days: Int?,
    val until: LocalDate?,
)

object Runway {
    private const val WINDOW = 30L
    /** One big purchase on the first day should not look like a daily habit. */
    private const val SHORTEST = 7L
    private const val LONGEST_SHOWN = 3650L

    fun estimate(entries: List<Entry>, available: Long, today: LocalDate): RunwayEstimate {
        val first = entries.filter { !it.date.isAfter(today) }.minOfOrNull { it.date } ?: today
        val span = (ChronoUnit.DAYS.between(first, today) + 1).coerceIn(SHORTEST, WINDOW)
        val from = today.minusDays(span - 1)
        val spent = entries.filter { !it.date.isBefore(from) && !it.date.isAfter(today) }.sumOf {
            when {
                it.type == TxnType.EXPENSE -> it.amount
                // Untracked spending found by a balance check counts too.
                it.type == TxnType.ADJUSTMENT && it.amount < 0 -> -it.amount
                else -> 0L
            }
        }
        val perDay = spent / span
        if (perDay <= 0) return RunwayEstimate(available, 0, null, null)
        val days = (available.coerceAtLeast(0) / perDay).coerceAtMost(LONGEST_SHOWN)
        return RunwayEstimate(available, perDay, days.toInt(), today.plusDays(days))
    }
}
