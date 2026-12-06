package com.runway.core

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * OPENING, INCOME, REPAYMENT add money to [Wallet]; EXPENSE and LEND remove it;
 * TRANSFER moves it from [Wallet] to the other one; ADJUSTMENT is signed.
 */
enum class TxnType { OPENING, EXPENSE, INCOME, TRANSFER, LEND, REPAYMENT, ADJUSTMENT }

enum class Wallet { BANK, CASH }

enum class Frequency { DAILY, WEEKLY, MONTHLY }

/** SPREAD: unspent money raises later days. SAVE: unspent money is set aside. */
enum class Rollover { SPREAD, SAVE }

data class Entry(
    val id: Long,
    val type: TxnType,
    val amount: Long,
    val wallet: Wallet,
    val date: LocalDate,
    val at: Long = 0,
    val personId: Long? = null,
    val commitmentId: Long? = null,
)

data class Commitment(val id: Long, val name: String, val amount: Long, val frequency: Frequency) {
    /** What this essential costs over a cycle of [days] days. */
    fun totalFor(days: Int): Long = when (frequency) {
        Frequency.DAILY -> amount * days
        Frequency.WEEKLY -> amount * ((days + 6) / 7)
        Frequency.MONTHLY -> amount
    }
}

data class Plan(
    val start: LocalDate,
    val nextPayday: LocalDate,
    val emergency: Long = 0,
    val rollover: Rollover = Rollover.SPREAD,
    val savedCarried: Long = 0,
    /** Underspending is set aside only from this day, so switching saving on does not reach back. */
    val savingSince: LocalDate = start,
) {
    val cycleDays: Int get() = ChronoUnit.DAYS.between(start, nextPayday).toInt().coerceAtLeast(1)
}

/** How much of one essential's money for this cycle has been used. */
data class EssentialStatus(val id: Long, val total: Long, val paid: Long)

data class Snapshot(
    val bank: Long,
    val cash: Long,
    val receivable: Long,
    val reserved: Long,
    val emergency: Long,
    val saved: Long,
    /** Flexible money for the rest of the cycle. Negative means essentials are not covered. */
    val safeToSpend: Long,
    val todayAllowance: Long,
    val spentToday: Long,
    val leftToday: Long,
    val tomorrowAllowance: Long,
    val weekAllowance: Long,
    val daysLeft: Int,
    val cycleEnded: Boolean,
    val essentials: List<EssentialStatus>,
)

object Ledger {
    /** Used once the payday has passed, so the whole balance is not offered for one day. */
    private const val DAYS_AFTER_PAYDAY = 7

    fun balance(entries: List<Entry>, wallet: Wallet): Long = entries.sumOf { e ->
        val own = e.wallet == wallet
        when (e.type) {
            TxnType.OPENING, TxnType.INCOME, TxnType.REPAYMENT, TxnType.ADJUSTMENT -> if (own) e.amount else 0L
            TxnType.EXPENSE, TxnType.LEND -> if (own) -e.amount else 0L
            TxnType.TRANSFER -> if (own) -e.amount else e.amount
        }
    }

    /** What each person still owes. People who owe nothing are left out. */
    fun receivables(entries: List<Entry>): Map<Long, Long> = entries
        .filter { it.personId != null && (it.type == TxnType.LEND || it.type == TxnType.REPAYMENT) }
        .groupBy { it.personId!! }
        .mapValues { (_, list) -> list.sumOf { if (it.type == TxnType.LEND) it.amount else -it.amount } }
        .filterValues { it > 0 }

    fun snapshot(entries: List<Entry>, commitments: List<Commitment>, plan: Plan, today: LocalDate): Snapshot {
        val past = entries.filter { !it.date.isAfter(today) }
            .sortedWith(compareBy<Entry>({ it.date }, { it.at }, { it.id }))
        val totals = commitments.associate { it.id to it.totalFor(plan.cycleDays) }

        // Split each expense in this cycle into the part covered by an essential and the flexible rest.
        val paid = HashMap<Long, Long>()
        val flexByDate = HashMap<LocalDate, Long>()
        val coveredByDate = HashMap<LocalDate, Long>()
        for (e in past) {
            if (e.type != TxnType.EXPENSE || e.date.isBefore(plan.start)) continue
            val total = e.commitmentId?.let { totals[it] }
            var covered = 0L
            if (total != null) {
                val before = paid[e.commitmentId] ?: 0L
                covered = minOf(e.amount, (total - before).coerceAtLeast(0))
                paid[e.commitmentId!!] = before + e.amount
            }
            flexByDate.merge(e.date, e.amount - covered, Long::plus)
            coveredByDate.merge(e.date, covered, Long::plus)
        }
        val totalReserve = totals.values.sum()

        fun liquidAt(date: LocalDate): Long {
            val upTo = past.filter { !it.date.isAfter(date) }
            return balance(upTo, Wallet.BANK) + balance(upTo, Wallet.CASH)
        }

        fun reservedAt(date: LocalDate): Long =
            totalReserve - coveredByDate.filterKeys { !it.isAfter(date) }.values.sum()

        fun daysLeftAt(date: LocalDate): Int {
            val days = ChronoUnit.DAYS.between(date, plan.nextPayday).toInt()
            return if (days > 0) days else DAYS_AFTER_PAYDAY
        }

        var saved = plan.savedCarried
        if (plan.rollover == Rollover.SAVE) {
            var day = maxOf(plan.start, plan.savingSince)
            while (day.isBefore(today) && day.isBefore(plan.nextPayday)) {
                val spent = flexByDate[day] ?: 0L
                val pool = liquidAt(day) - reservedAt(day) - plan.emergency - saved
                val allowance = (pool + spent).coerceAtLeast(0) / daysLeftAt(day)
                saved += (allowance - spent).coerceAtLeast(0)
                day = day.plusDays(1)
            }
        }

        val bank = balance(past, Wallet.BANK)
        val cash = balance(past, Wallet.CASH)
        val reserved = reservedAt(today)
        val safe = bank + cash - reserved - plan.emergency - saved
        val spentToday = flexByDate[today] ?: 0L
        val daysLeft = daysLeftAt(today)
        val allowance = (safe + spentToday).coerceAtLeast(0) / daysLeft
        val left = allowance - spentToday
        val setAside = if (plan.rollover == Rollover.SAVE) left.coerceAtLeast(0) else 0L
        val tomorrow = (safe - setAside).coerceAtLeast(0) / (daysLeft - 1).coerceAtLeast(1)

        return Snapshot(
            bank = bank,
            cash = cash,
            receivable = receivables(past).values.sum(),
            reserved = reserved,
            emergency = plan.emergency,
            saved = saved,
            safeToSpend = safe,
            todayAllowance = allowance,
            spentToday = spentToday,
            leftToday = left,
            tomorrowAllowance = tomorrow,
            weekAllowance = allowance * minOf(7, daysLeft),
            daysLeft = daysLeft,
            cycleEnded = !today.isBefore(plan.nextPayday),
            essentials = commitments.map { EssentialStatus(it.id, totals.getValue(it.id), paid[it.id] ?: 0) },
        )
    }
}

/** Spots money that is probably the start of a new cycle. The user always confirms. */
object Payday {
    private const val SMALLEST = 100_000L
    private const val CLEARLY_MONTHLY = 300_000L
    private const val DAYS_EARLY = 5L

    fun looksLikeMonthlyMoney(amount: Long, date: LocalDate, nextPayday: LocalDate): Boolean =
        amount >= SMALLEST && (amount >= CLEARLY_MONTHLY || !date.isBefore(nextPayday.minusDays(DAYS_EARLY)))
}
