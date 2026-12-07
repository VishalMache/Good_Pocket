package com.runway.core

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * OPENING, INCOME, REPAYMENT, BORROW add money to [Wallet]; EXPENSE, LEND and PAYBACK remove it;
 * TRANSFER moves it from [Wallet] to the other one; ADJUSTMENT is signed.
 * LEND/REPAYMENT track what friends owe you. BORROW/PAYBACK track what you owe.
 */
enum class TxnType { OPENING, EXPENSE, INCOME, TRANSFER, LEND, REPAYMENT, ADJUSTMENT, BORROW, PAYBACK }

enum class Wallet { BANK, CASH }

/** GOAL is a sinking fund: money set aside gradually until a date. */
enum class Frequency { DAILY, WEEKLY, MONTHLY, GOAL }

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
    /** For borrowed money: the day (as an epoch day) it must be paid back. */
    val dueDay: Long? = null,
)

data class Commitment(
    val id: Long,
    val name: String,
    val amount: Long,
    val frequency: Frequency,
    /** Sinking funds only: the day the money is needed, and the day setting it aside began. */
    val dueOn: LocalDate? = null,
    val since: LocalDate? = null,
) {
    val isFund: Boolean get() = frequency == Frequency.GOAL

    /** What this essential costs over a cycle of [days] days. A fund's amount is its target. */
    fun totalFor(days: Int): Long = when (frequency) {
        Frequency.DAILY -> amount * days
        Frequency.WEEKLY -> amount * ((days + 6) / 7)
        Frequency.MONTHLY -> amount
        Frequency.GOAL -> amount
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
    /** Keeps the first days after payday lower, since that is when most overspending happens. */
    val firstDaysGuard: Boolean = false,
) {
    val cycleDays: Int get() = ChronoUnit.DAYS.between(start, nextPayday).toInt().coerceAtLeast(1)
}

/** How much of one essential's money for this cycle has been used. */
data class EssentialStatus(val id: Long, val total: Long, val paid: Long)

/** A sinking fund: [setAside] is kept out of the daily number now, [perDay] is the pace towards [target]. */
data class FundStatus(
    val id: Long,
    val target: Long,
    val setAside: Long,
    val spent: Long,
    val perDay: Long,
    val due: LocalDate,
)

data class Snapshot(
    val bank: Long,
    val cash: Long,
    val receivable: Long,
    /** Kept for essentials this cycle. Funds and debts are counted separately. */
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
    /** Everything borrowed and not yet paid back. */
    val owing: Long = 0,
    /** The part of [owing] that falls due before the next payday and is kept aside. */
    val debtReserved: Long = 0,
    val fundsReserved: Long = 0,
    val funds: List<FundStatus> = emptyList(),
    /** True while the first-days guard is lowering today's number. */
    val guardActive: Boolean = false,
)

object Ledger {
    /** Used once the payday has passed, so the whole balance is not offered for one day. */
    private const val DAYS_AFTER_PAYDAY = 7
    const val GUARD_DAYS = 5
    private const val GUARD_PERCENT = 80L

    fun balance(entries: List<Entry>, wallet: Wallet): Long = entries.sumOf { e ->
        val own = e.wallet == wallet
        when (e.type) {
            TxnType.OPENING, TxnType.INCOME, TxnType.REPAYMENT, TxnType.ADJUSTMENT, TxnType.BORROW ->
                if (own) e.amount else 0L
            TxnType.EXPENSE, TxnType.LEND, TxnType.PAYBACK -> if (own) -e.amount else 0L
            TxnType.TRANSFER -> if (own) -e.amount else e.amount
        }
    }

    /** What each person still owes. People who owe nothing are left out. */
    fun receivables(entries: List<Entry>): Map<Long, Long> = net(entries, TxnType.LEND, TxnType.REPAYMENT)

    /** What you still owe each person. People you owe nothing are left out. */
    fun debts(entries: List<Entry>): Map<Long, Long> = net(entries, TxnType.BORROW, TxnType.PAYBACK)

    private fun net(entries: List<Entry>, up: TxnType, down: TxnType): Map<Long, Long> = entries
        .filter { it.personId != null && (it.type == up || it.type == down) }
        .groupBy { it.personId!! }
        .mapValues { (_, list) -> list.sumOf { if (it.type == up) it.amount else -it.amount } }
        .filterValues { it > 0 }

    /** The day the latest borrowing from each person must be paid back, if one was given. */
    fun debtDueDays(entries: List<Entry>): Map<Long, Long> = entries
        .filter { it.personId != null && it.type == TxnType.BORROW && it.dueDay != null }
        .groupBy { it.personId!! }
        .mapValues { (_, list) -> list.maxWith(compareBy({ it.date }, { it.at }, { it.id })).dueDay!! }

    private fun days(from: LocalDate, to: LocalDate) = ChronoUnit.DAYS.between(from, to).toInt()

    fun snapshot(entries: List<Entry>, commitments: List<Commitment>, plan: Plan, today: LocalDate): Snapshot {
        val past = entries.filter { !it.date.isAfter(today) }
            .sortedWith(compareBy<Entry>({ it.date }, { it.at }, { it.id }))
        val recurring = commitments.filter { !it.isFund }
        val funds = commitments.filter { it.isFund }
        val totals = recurring.associate { it.id to it.totalFor(plan.cycleDays) }
        val fundsById = funds.associateBy { it.id }

        // Split each expense in this cycle into the part covered by an essential or fund and the flexible rest.
        val paid = HashMap<Long, Long>()
        val fundPaid = HashMap<Long, Long>()
        val flexByDate = HashMap<LocalDate, Long>()
        val coveredByDate = HashMap<LocalDate, Long>()
        for (e in past) {
            if (e.type != TxnType.EXPENSE) continue
            val inCycle = !e.date.isBefore(plan.start)
            val fund = e.commitmentId?.let { fundsById[it] }
            if (fund != null) {
                val before = fundPaid[fund.id] ?: 0L
                fundPaid[fund.id] = before + e.amount
                if (inCycle) {
                    val covered = minOf(e.amount, (fund.amount - before).coerceAtLeast(0))
                    flexByDate.merge(e.date, e.amount - covered, Long::plus)
                }
                continue
            }
            if (!inCycle) continue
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

        fun essentialsReservedAt(date: LocalDate): Long =
            totalReserve - coveredByDate.filterKeys { !it.isAfter(date) }.values.sum()

        fun daysLeftAt(date: LocalDate): Int {
            val days = days(date, plan.nextPayday)
            return if (days > 0) days else DAYS_AFTER_PAYDAY
        }

        // Debts due before the next payday (or in the week after a missed one) are kept aside in full.
        fun debtsAt(date: LocalDate): Pair<Long, Long> {
            val upTo = past.filter { !it.date.isAfter(date) }
            val owed = debts(upTo)
            val due = debtDueDays(upTo)
            val horizon = if (date.isBefore(plan.nextPayday)) plan.nextPayday else date.plusDays(DAYS_AFTER_PAYDAY.toLong())
            val kept = owed.entries.sumOf { (person, amount) ->
                val day = due[person]
                if (day == null || !LocalDate.ofEpochDay(day).isAfter(horizon)) amount else 0L
            }
            return owed.values.sum() to kept
        }

        fun fundSetAsideAt(fund: Commitment, date: LocalDate): Long {
            val since = fund.since ?: plan.start
            val due = fund.dueOn ?: plan.nextPayday
            val total = days(since, due).coerceAtLeast(1)
            val elapsed = (days(since, date) + 1).coerceIn(0, total)
            val accrued = fund.amount * elapsed / total
            val spent = past.filter { it.type == TxnType.EXPENSE && it.commitmentId == fund.id && !it.date.isAfter(date) }
                .sumOf { it.amount }
            return (accrued - spent).coerceAtLeast(0)
        }

        fun fundsReservedAt(date: LocalDate): Long = funds.sumOf { fundSetAsideAt(it, date) }

        fun reservedAt(date: LocalDate): Long =
            essentialsReservedAt(date) + debtsAt(date).second + fundsReservedAt(date)

        // The first days of a cycle run lower on purpose. Saving mode has its own rule, so it is left alone.
        fun guarded(date: LocalDate, raw: Long): Long =
            if (guardOn(plan, date)) raw * GUARD_PERCENT / 100 else raw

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
        val reserved = essentialsReservedAt(today)
        val (owing, debtReserved) = debtsAt(today)
        val fundsReserved = fundsReservedAt(today)
        val safe = bank + cash - reserved - debtReserved - fundsReserved - plan.emergency - saved
        val spentToday = flexByDate[today] ?: 0L
        val daysLeft = daysLeftAt(today)
        val allowance = guarded(today, (safe + spentToday).coerceAtLeast(0) / daysLeft)
        val left = allowance - spentToday
        val setAside = if (plan.rollover == Rollover.SAVE) left.coerceAtLeast(0) else 0L
        val tomorrow = guarded(
            today.plusDays(1),
            (safe - setAside).coerceAtLeast(0) / (daysLeft - 1).coerceAtLeast(1),
        )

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
            essentials = recurring.map { EssentialStatus(it.id, totals.getValue(it.id), paid[it.id] ?: 0) },
            owing = owing,
            debtReserved = debtReserved,
            fundsReserved = fundsReserved,
            funds = funds.map { fund ->
                val since = fund.since ?: plan.start
                val due = fund.dueOn ?: plan.nextPayday
                val perDay = (fund.amount + days(since, due).coerceAtLeast(1) / 2) / days(since, due).coerceAtLeast(1)
                FundStatus(fund.id, fund.amount, fundSetAsideAt(fund, today), fundPaid[fund.id] ?: 0, perDay, due)
            },
            guardActive = guardOn(plan, today),
        )
    }

    private fun guardOn(plan: Plan, date: LocalDate) =
        plan.firstDaysGuard && plan.rollover == Rollover.SPREAD && days(plan.start, date) in 0 until GUARD_DAYS
}

/** Spots money that is probably the start of a new cycle. The user always confirms. */
object Payday {
    private const val SMALLEST = 100_000L
    private const val CLEARLY_MONTHLY = 300_000L
    private const val DAYS_EARLY = 5L

    fun looksLikeMonthlyMoney(amount: Long, date: LocalDate, nextPayday: LocalDate): Boolean =
        amount >= SMALLEST && (amount >= CLEARLY_MONTHLY || !date.isBefore(nextPayday.minusDays(DAYS_EARLY)))
}
